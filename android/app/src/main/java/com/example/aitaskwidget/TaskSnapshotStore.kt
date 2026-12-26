package com.example.aitaskwidget

import android.content.Context
import org.json.JSONObject

data class TaskSnapshot(val tasks: List<Task>, val fetchedAt: Long, val agents: List<String>, val agentLimits: List<AgentLimit> = emptyList(), val activities: List<AgentActivity> = emptyList(), val activityError: String? = null, val done:List<Done>?=null)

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
                id = item.optString("id"), dueAt = item.opt("dueAt") as? String,
                title = item.getString("title"),
                scheduledAt = item.opt("scheduledAt") as? String,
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
        val rawLimits = root.optJSONArray("agentLimits")
        if (root.has("agentLimits") && rawLimits == null) return null
        val limits = (0 until (rawLimits?.length() ?: 0)).map { index ->
            val item = rawLimits!!.getJSONObject(index)
            val agent = item.optString("agent").takeIf { it.isNotBlank() } ?: return null
            if (item.opt("resting") !is Boolean) return null
            fun text(key: String) = item.optString(key).takeIf { it.isNotBlank() && it != "null" }
            val remaining = (item.opt("remaining") as? Number)?.toDouble()?.takeIf { it.isFinite() && it in 0.0..100.0 }
            AgentLimit(agent,item.getBoolean("resting"),remaining,text("basis"),text("checkedAt"),text("resetAt"),text("url"))
        }
        if (limits.map { it.agent }.distinct().size != limits.size) return null
        val activities = root.optJSONArray("activities")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val name = item.optString("agent").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
                fun text(key:String) = item.optString(key).takeIf { it.isNotBlank() && it != "null" }
                AgentActivity(name,text("status"),text("summary"),text("checkedAt"),text("source"),text("url"))
            }
        }.orEmpty()
        val done = root.optJSONArray("completions")?.let { a ->
            List(a.length()) { i -> a.getJSONObject(i).run {
                Done(getString("id"),getString("agent"),opt("at") as? String)
            } }.distinctBy { it.id }
        }
        return TaskSnapshot(tasks, time, agents, limits, activities, root.optString("activityError").takeIf { it.isNotBlank() && it != "null" },done)
    }
}
