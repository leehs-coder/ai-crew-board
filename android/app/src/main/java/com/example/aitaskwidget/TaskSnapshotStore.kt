package com.example.aitaskwidget

import android.content.Context
import org.json.JSONObject

data class TaskSnapshot(val tasks: List<Task>, val fetchedAt: Long, val agents: List<String>)

sealed interface SnapshotRead {
    data object Missing : SnapshotRead
    data object Invalid : SnapshotRead
    data class Ready(val snapshot: TaskSnapshot) : SnapshotRead
}

class TaskSnapshotStore(context: Context) {
    private val prefs = context.getSharedPreferences("task_snapshot", Context.MODE_PRIVATE)

    // Only a fully fetched and validated response may replace the last good snapshot.
    fun saveCompleteJson(json: String): Boolean = try {
        val snapshot = parseSnapshot(json)
        if (snapshot == null) false else prefs.edit().putString("json", json).commit()
    } catch (_: org.json.JSONException) {
        false
    }

    fun read(): SnapshotRead {
        val json = prefs.getString("json", null) ?: return SnapshotRead.Missing
        return try {
            val snapshot = parseSnapshot(json)
            if (snapshot == null) SnapshotRead.Invalid else SnapshotRead.Ready(snapshot)
        } catch (_: org.json.JSONException) {
            SnapshotRead.Invalid
        }
    }

    private fun parseSnapshot(json: String): TaskSnapshot? {
        val root = JSONObject(json)
        if (!root.optBoolean("complete", false)) return null
        val time = root.optLong("fetchedAt", 0)
        if (time <= 0) return null
        val array = root.optJSONArray("tasks") ?: return null
        val tasks = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            if (!item.has("title") || item.isNull("title")) return null
            Task(
                agent = item.optString("agent").takeIf { it.isNotBlank() && it != "null" },
                title = item.getString("title"),
                kind = item.optString("kind"),
                priority = item.optString("priority"),
                requested = item.optString("requestedAt").removePrefix("null"),
                status = item.optString("status").takeIf { it.isNotBlank() && it != "null" },
                url = item.optString("url").takeIf { it.isNotBlank() && it != "null" },
            )
        }
        if (root.has("agents") && root.optJSONArray("agents") == null) return null
        val agents = root.optJSONArray("agents")?.let { names ->
            List(names.length()) { (names.get(it) as? String)?.takeIf(String::isNotBlank) ?: return null }
        } ?: TaskPresentation.defaults
        return TaskSnapshot(tasks, time, agents)
    }
}
