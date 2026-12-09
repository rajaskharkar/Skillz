package com.kingkharnivore.skillz.utils.arc

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.FlowQueue
import com.kingkharnivore.skillz.model.state.flow.QueuedFlow
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** The queue belongs to one Arc (or to the initial draft before it starts an Arc). */
internal class ArcFlowQueuePrefs(private val store: DataStore<Preferences>) {
    private val key = stringPreferencesKey("arc_flow_queue")

    suspend fun load(owner: String?, draft: String?): FlowQueue {
        val json = store.data.first()[key]?.let(::JSONObject) ?: return FlowQueue()
        if (json.optString("owner") !in listOfNotNull(owner, draft)) return FlowQueue()
        val items = json.getJSONArray("items")
        return FlowQueue(
            items = List(items.length()) { decode(items.getJSONObject(it)) },
            launched = json.optJSONObject("launched")?.let(::decode),
            launchedFlowId = json.optString("flowId").takeIf(String::isNotEmpty),
            nextId = json.optString("next").takeIf(String::isNotEmpty)
        )
    }

    suspend fun save(owner: String, queue: FlowQueue) {
        store.edit { prefs ->
            if (queue.items.isEmpty() && queue.launched == null) prefs.remove(key)
            else prefs[key] = JSONObject().put("owner", owner)
                .put("items", JSONArray(queue.items.map(::encode)))
                .put("launched", queue.launched?.let(::encode)).put("flowId", queue.launchedFlowId)
                .put("next", queue.nextId).toString()
        }
    }

    private fun encode(item: QueuedFlow) = JSONObject().put("id", item.id).put("title", item.title)
        .put("journey", item.journey).put("mode", item.mode.name)
        .put("activityId", item.activityId).put("kind", item.activityKind)

    private fun decode(json: JSONObject) = QueuedFlow(
        id = json.getString("id"), title = json.getString("title"), journey = json.getString("journey"),
        mode = FlowMode.valueOf(json.getString("mode")),
        activityId = json.optLong("activityId").takeIf { it > 0 },
        activityKind = json.optString("kind").takeIf(String::isNotEmpty)
    )
}
