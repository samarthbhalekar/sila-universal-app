package com.sila.universal

import com.sila.universal.net.ApiException
import com.sila.universal.net.PingResult
import com.sila.universal.net.SilaApi
import org.json.JSONArray
import org.json.JSONObject

/**
 * In-memory implementation of the SILA Sync API with the same rules as apps-script/SilaSync.gs:
 * txnId de-duplication, version checks (conflicts), soft delete, photo upload de-duplication.
 * One instance can serve several "scripts" (keyed by exec URL) to test project isolation.
 */
class FakeServer : SilaApi {
    data class Row(var version: Long, var updatedAt: Long, var deleted: Boolean, val data: JSONObject, var txn: String)

    class Script {
        val rows = mutableMapOf<String, MutableMap<String, Row>>()   // entity -> id -> row
        val txns = mutableMapOf<String, JSONObject>()
        val photos = mutableMapOf<String, String>()                  // txnId -> url
        var clock = 1_000L
    }

    val scripts = mutableMapOf<String, Script>()
    var capable = true
    /** When > 0, the next N sync calls are applied on the server but the response is "lost". */
    var loseResponses = 0
    var calls = 0

    fun script(url: String) = scripts.getOrPut(url) { Script() }

    override suspend fun ping(execUrl: String) = PingResult(true, capable, if (capable) "SILA Sync API found" else "online only")

    override suspend fun call(execUrl: String, action: String, payload: JSONObject, token: String?, deviceId: String): JSONObject {
        calls++
        val s = script(execUrl)
        val out = when (action) {
            "getInitialData" -> JSONObject()
                .put("entities", JSONArray().put(
                    JSONObject().put("name", "inspections").put("label", "Inspections").put("fields", JSONArray()
                        .put(JSONObject().put("name", "Site").put("type", "text").put("required", true))
                        .put(JSONObject().put("name", "Photo").put("type", "photo")))
                ))
                .put("records", JSONObject().put("inspections", JSONArray()))
                .put("serverTime", s.clock)
            "getChanges" -> {
                val since = payload.optLong("since")
                val recs = JSONObject()
                s.rows.forEach { (entity, m) ->
                    val arr = JSONArray()
                    m.filter { it.value.updatedAt > since }.forEach { (id, r) -> arr.put(rowJson(id, r)) }
                    recs.put(entity, arr)
                }
                JSONObject().put("records", recs).put("serverTime", s.clock)
            }
            "uploadPhoto" -> {
                val txn = payload.getString("txnId")
                val url = s.photos.getOrPut(txn) { "https://drive.example/${s.photos.size + 1}" }
                JSONObject().put("txnId", txn).put("status", "applied").put("url", url).put("fileId", url.substringAfterLast('/'))
            }
            "syncPendingRecords" -> {
                val ops = payload.getJSONArray("ops")
                val results = JSONArray()
                for (i in 0 until ops.length()) results.put(apply(s, ops.getJSONObject(i)))
                if (loseResponses > 0) { loseResponses--; throw ApiException("Network: connection reset", true) }
                JSONObject().put("results", results)
            }
            else -> throw ApiException("Unknown action $action", false)
        }
        return out.put("ok", true)
    }

    private fun apply(s: Script, op: JSONObject): JSONObject {
        val txn = op.getString("txnId")
        s.txns[txn]?.let { return JSONObject(it.toString()).put("status", "duplicate") }
        val entity = op.getString("entity")
        val id = op.getString("recordId")
        val table = s.rows.getOrPut(entity) { mutableMapOf() }
        val row = table[id]
        s.clock++
        val res: JSONObject = when (op.getString("op")) {
            "create" -> {
                if (row != null) return JSONObject().put("txnId", txn).put("status", "conflict").put("record", rowJson(id, row))
                val r = Row(1, s.clock, false, op.getJSONObject("data"), txn)
                table[id] = r
                ok(txn, id, r)
            }
            "update", "delete" -> {
                if (row == null) return JSONObject().put("txnId", txn).put("status", "error").put("message", "not found")
                if (!op.optBoolean("force") && op.getLong("baseVersion") != row.version)
                    return JSONObject().put("txnId", txn).put("status", "conflict").put("record", rowJson(id, row))
                row.version++; row.updatedAt = s.clock; row.txn = txn
                if (op.getString("op") == "delete") row.deleted = true
                else op.getJSONObject("data").let { d -> d.keys().forEach { k -> row.data.put(k, d.get(k)) } }
                ok(txn, id, row)
            }
            else -> throw ApiException("bad op", false)
        }
        s.txns[txn] = res
        return res
    }

    /** Simulates someone editing the record in the web dashboard. */
    fun serverEdit(url: String, entity: String, id: String, field: String, value: String) {
        val s = script(url)
        val r = s.rows[entity]!![id]!!
        s.clock++
        r.version++; r.updatedAt = s.clock; r.data.put(field, value)
    }

    private fun ok(txn: String, id: String, r: Row) =
        JSONObject().put("txnId", txn).put("status", "applied").put("recordId", id).put("version", r.version).put("record", rowJson(id, r))

    private fun rowJson(id: String, r: Row) = JSONObject()
        .put("id", id).put("version", r.version).put("updatedAt", r.updatedAt).put("deleted", r.deleted)
        .put("data", JSONObject(r.data.toString()))
}
