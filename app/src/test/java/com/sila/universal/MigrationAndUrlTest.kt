package com.sila.universal

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sila.universal.data.AppDatabase
import com.sila.universal.ui.validateExecUrl
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, sdk = [34])
class MigrationAndUrlTest {

    @Test
    fun validAppsScriptUrls_areAccepted() {
        assertNull(validateExecUrl("https://script.google.com/macros/s/AKfycbx-123_abc/exec"))
        assertNull(validateExecUrl("https://script.google.com/a/macros/sila.com/s/AKfycbx123/exec"))
        assertNull(validateExecUrl("https://script.google.com/macros/s/AKfycbx123/exec?page=site"))
        assertNull(validateExecUrl("  https://script.google.com/macros/s/AKfycbx123/dev  "))
    }

    @Test
    fun invalidUrls_areRejected() {
        assertNotNull(validateExecUrl(""))
        assertNotNull(validateExecUrl("http://script.google.com/macros/s/AKfycbx123/exec"))
        assertNotNull(validateExecUrl("https://evil.example.com/macros/s/AKfycbx123/exec"))
        assertNotNull(validateExecUrl("https://script.google.com/home/projects/123"))
    }

    /** Builds a real v1 database (projects table without the v2 columns) and opens it with v2 code. */
    @Test
    fun migration1to2_keepsProjects() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "migration_test.db"
        ctx.deleteDatabase(name)
        // 1. create the current schema with Room, then turn the projects table back into its v1 shape
        AppDatabase.build(ctx, name).apply { openHelper.writableDatabase; close() }
        val raw = SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE)
        raw.execSQL("DROP TABLE projects")
        raw.execSQL(
            "CREATE TABLE IF NOT EXISTS `projects` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `execUrl` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `offlineCapable` INTEGER NOT NULL, " +
                "`lastSyncAt` INTEGER NOT NULL, `changesCursor` INTEGER NOT NULL, `lastSyncStatus` TEXT NOT NULL, " +
                "`lastSyncMessage` TEXT, PRIMARY KEY(`id`))"
        )
        raw.execSQL("CREATE INDEX IF NOT EXISTS `index_projects_execUrl` ON `projects` (`execUrl`)")
        raw.execSQL(
            "INSERT INTO projects VALUES ('p1','Old project','https://script.google.com/macros/s/X/exec',1,1,0,0,0,'IDLE',NULL)"
        )
        raw.version = 1
        raw.close()

        // 2. open with the v2 code: migration must run and Room's schema validation must pass
        val db = AppDatabase.build(ctx, name)
        val p = db.projects().get("p1")!!
        assertEquals("Old project", p.name)
        assertEquals("dashboard", p.icon)
        assertEquals("", p.description)
        assertEquals(0L, p.lastOpenedAt)
        db.close()
    }

    /** v2 database (no downloads table) opened with v3 code: history table is created, projects kept. */
    @Test
    fun migration2to3_addsDownloadHistory() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "migration23_test.db"
        ctx.deleteDatabase(name)
        AppDatabase.build(ctx, name).apply {
            projects().upsert(com.sila.universal.data.ProjectEntity("p2", "Kept", "https://script.google.com/macros/s/Y/exec", 1, 1))
            close()
        }
        val raw = SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE)
        raw.execSQL("DROP TABLE downloads")
        raw.version = 2
        raw.close()

        val db = AppDatabase.build(ctx, name)
        assertEquals("Kept", db.projects().get("p2")!!.name)
        com.sila.universal.data.DownloadRepository(db, ctx, false).record("p2", "After migration.pdf", "application/pdf", byteArrayOf(1))
        assertEquals(1, db.downloads().list("p2").size)
        db.close()
    }
}
