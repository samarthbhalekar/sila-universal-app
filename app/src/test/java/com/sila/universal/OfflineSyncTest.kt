package com.sila.universal

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sila.universal.data.OpStatus
import com.sila.universal.data.OpType
import com.sila.universal.data.PhotoStatus
import com.sila.universal.sync.SyncOutcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Offline data-entry + synchronisation framework, end to end against FakeServer
 * (same rules as apps-script/SilaSync.gs).
 */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, sdk = [34])
class OfflineSyncTest {
    private lateinit var app: TestApp
    private val g get() = app.graph
    private val urlA = "https://script.google.com/macros/s/AAA/exec"
    private val urlB = "https://script.google.com/macros/s/BBB/exec"

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun data(vararg kv: Pair<String, Any>) = JSONObject().apply { kv.forEach { put(it.first, it.second) } }

    @Test
    fun offlineCreate_thenEdit_isCoalescedIntoOneOperation() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        val id = g.offline.save(p.id, "inspections", null, data("Site" to "Worli"))
        g.offline.save(p.id, "inspections", id, data("Site" to "Worli 2"))
        val ops = g.db.ops().open(p.id)
        assertEquals(1, ops.size)
        assertEquals(OpType.CREATE, ops[0].op)
        assertEquals("Worli 2", JSONObject(ops[0].dataJson).getString("Site"))
    }

    @Test
    fun deletingANeverSyncedRecord_removesItLocally_andSendsNothing() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        val id = g.offline.save(p.id, "inspections", null, data("Site" to "X"))
        g.offline.delete(p.id, "inspections", id)
        assertTrue(g.db.ops().open(p.id).isEmpty())
        assertNull(g.offline.record(p.id, "inspections", id))
    }

    @Test
    fun queuedRecordWithPhoto_syncs_photoFirst_andIsMarkedDone() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        g.projects.setOfflineCapable(p.id, true)
        val rid = "R-1"
        val f = File(g.offline.photoDir(p.id), "x.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val token = g.offline.attachPhoto(p.id, "inspections", rid, "Photo", f)
        g.offline.save(p.id, "inspections", rid, data("Site" to "Worli", "Photo" to token))

        assertEquals(SyncOutcome.SUCCESS, g.syncEngine.syncProject(p.id))

        val row = app.server.script(urlA).rows["inspections"]!![rid]!!
        assertEquals("Worli", row.data.getString("Site"))
        assertTrue("photo token replaced by Drive URL", row.data.getString("Photo").startsWith("https://drive.example/"))
        assertTrue(g.db.ops().open(p.id).isEmpty())
        assertEquals(PhotoStatus.UPLOADED, g.db.photos().allForProject(p.id).single().status)
        val local = g.offline.record(p.id, "inspections", rid)!!
        assertEquals(1L, local.version)
        assertFalse(local.hasPendingChanges)
    }

    @Test
    fun lostAcknowledgement_isRetried_withoutCreatingADuplicate() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        g.projects.setOfflineCapable(p.id, true)
        g.offline.save(p.id, "inspections", "R-dup", data("Site" to "A"))
        app.server.loseResponses = 1

        assertEquals(SyncOutcome.RETRY, g.syncEngine.syncProject(p.id))
        assertEquals(1, g.db.ops().open(p.id).size)               // still queued, safe on device

        assertEquals(SyncOutcome.SUCCESS, g.syncEngine.syncProject(p.id))
        assertEquals(1, app.server.script(urlA).rows["inspections"]!!.size) // exactly one row on server
        assertTrue(g.db.ops().open(p.id).isEmpty())
    }

    @Test
    fun createThenUpdateInQueue_areChained_withoutFalseConflict() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        g.projects.setOfflineCapable(p.id, true)
        g.offline.save(p.id, "inspections", "R-c", data("Site" to "A"))
        // mark the create as already attempted once so the edit becomes a separate UPDATE op
        val create = g.db.ops().open(p.id).single()
        g.db.ops().update(create.copy(attempts = 1))
        g.offline.save(p.id, "inspections", "R-c", data("Site" to "B"))
        assertEquals(2, g.db.ops().open(p.id).size)

        assertEquals(SyncOutcome.SUCCESS, g.syncEngine.syncProject(p.id))
        val row = app.server.script(urlA).rows["inspections"]!!["R-c"]!!
        assertEquals(2L, row.version)
        assertEquals("B", row.data.getString("Site"))
    }

    @Test
    fun conflict_isNeverSilentlyOverwritten_andUserChoiceIsApplied() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        g.projects.setOfflineCapable(p.id, true)
        g.offline.save(p.id, "inspections", "R-x", data("Site" to "v1"))
        g.syncEngine.syncProject(p.id)

        g.offline.save(p.id, "inspections", "R-x", data("Site" to "phone"))   // offline edit
        app.server.serverEdit(urlA, "inspections", "R-x", "Site", "web")       // edit on server

        assertEquals(SyncOutcome.FAILURE, g.syncEngine.syncProject(p.id))
        val op = g.db.ops().open(p.id).single()
        assertEquals(OpStatus.CONFLICT, op.status)
        assertEquals("web", app.server.script(urlA).rows["inspections"]!!["R-x"]!!.data.getString("Site"))
        assertNotNull(op.conflictServerJson)

        g.offline.resolveConflict(op.seq, keepServer = false)   // user: "Use mine"
        assertEquals(SyncOutcome.SUCCESS, g.syncEngine.syncProject(p.id))
        assertEquals("phone", app.server.script(urlA).rows["inspections"]!!["R-x"]!!.data.getString("Site"))
    }

    @Test
    fun keepServer_discardsLocalChange_andAdoptsServerCopy() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        g.projects.setOfflineCapable(p.id, true)
        g.offline.save(p.id, "inspections", "R-k", data("Site" to "v1"))
        g.syncEngine.syncProject(p.id)
        g.offline.save(p.id, "inspections", "R-k", data("Site" to "phone"))
        app.server.serverEdit(urlA, "inspections", "R-k", "Site", "web")
        g.syncEngine.syncProject(p.id)
        val op = g.db.ops().open(p.id).single()
        g.offline.resolveConflict(op.seq, keepServer = true)
        assertTrue(g.db.ops().open(p.id).isEmpty())
        assertEquals("web", JSONObject(g.offline.record(p.id, "inspections", "R-k")!!.dataJson).getString("Site"))
    }

    @Test
    fun syncedDelete_isSoftDeleteOnServer() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        g.projects.setOfflineCapable(p.id, true)
        g.offline.save(p.id, "inspections", "R-d", data("Site" to "v1"))
        g.syncEngine.syncProject(p.id)
        g.offline.delete(p.id, "inspections", "R-d")
        assertEquals(SyncOutcome.SUCCESS, g.syncEngine.syncProject(p.id))
        assertTrue(app.server.script(urlA).rows["inspections"]!!["R-d"]!!.deleted)
        assertNull(g.offline.record(p.id, "inspections", "R-d"))
    }

    @Test
    fun twoProjects_neverMixData() = runBlocking {
        val a = g.projects.save(null, "A", urlA)
        val b = g.projects.save(null, "B", urlB)
        g.projects.setOfflineCapable(a.id, true)
        g.projects.setOfflineCapable(b.id, true)
        g.offline.save(a.id, "inspections", "RA", data("Site" to "a"))
        g.offline.save(b.id, "inspections", "RB", data("Site" to "b"))
        g.syncEngine.syncAll()
        assertEquals(setOf("RA"), app.server.script(urlA).rows["inspections"]!!.keys)
        assertEquals(setOf("RB"), app.server.script(urlB).rows["inspections"]!!.keys)
        assertTrue(g.offline.records(a.id, "inspections").first().none { it.recordId == "RB" })
    }

    @Test
    fun failedOperation_canBeRetriedManually() = runBlocking {
        val p = g.projects.save(null, "A", urlA)
        g.projects.setOfflineCapable(p.id, true)
        // update of a record the server does not have -> server error -> FAILED
        g.db.records().upsert(com.sila.universal.data.LocalRecordEntity(p.id, "inspections", "R-missing", "{}", 3, 0))
        g.offline.save(p.id, "inspections", "R-missing", data("Site" to "x"))
        g.syncEngine.syncProject(p.id)
        val failed = g.db.ops().open(p.id).single()
        assertEquals(OpStatus.FAILED, failed.status)
        g.offline.retryAllFailed(p.id)
        assertEquals(OpStatus.PENDING, g.db.ops().open(p.id).single().status)
    }

    @Test
    fun pendingData_survivesRestart_inPersistentDatabase() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "restart_test.db"
        ctx.deleteDatabase(name)
        val db1 = com.sila.universal.data.AppDatabase.build(ctx, name)
        val repo1 = com.sila.universal.data.OfflineRepository(db1, ctx)
        repo1.save("P1", "inspections", "R-r", data("Site" to "kept"))
        db1.close()                                   // app killed
        val db2 = com.sila.universal.data.AppDatabase.build(ctx, name)
        assertEquals(1, db2.ops().open("P1").size)    // app restarted: still queued
        db2.close()
    }
}
