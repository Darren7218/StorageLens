package com.example.storagelens.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CleanupRecord(val time: Long, val files: Int, val bytes: Long, val skipped: Int, val folders: Int)

class CleanupPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("cleanup", Context.MODE_PRIVATE)
    fun exclusions(): Set<String> = prefs.getStringSet("excluded", emptySet())?.toSet() ?: emptySet()
    fun saveExclusions(paths: Set<String>) { prefs.edit().putStringSet("excluded", paths).apply() }
    fun history(): List<CleanupRecord> = runCatching {
        val array = JSONArray(prefs.getString("history", "[]"))
        (0 until array.length()).map { index ->
            val obj = array.getJSONObject(index)
            CleanupRecord(obj.getLong("time"), obj.getInt("files"), obj.getLong("bytes"), obj.getInt("skipped"), obj.optInt("folders"))
        }
    }.getOrDefault(emptyList())
    fun record(record: CleanupRecord): List<CleanupRecord> {
        val records = (listOf(record) + history()).take(30)
        val json = JSONArray()
        records.forEach { r -> json.put(JSONObject().put("time", r.time).put("files", r.files).put("bytes", r.bytes).put("skipped", r.skipped).put("folders", r.folders)) }
        prefs.edit().putString("history", json.toString()).apply()
        return records
    }
}
