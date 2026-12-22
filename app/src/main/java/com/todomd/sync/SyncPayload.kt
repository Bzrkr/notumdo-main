package com.todomd.sync

import com.todomd.Folder
import com.todomd.Md
import com.todomd.Store
import com.todomd.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object SyncPayload {
    suspend fun serialize(store: Store): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("version", 1)
        root.put("timestamp", System.currentTimeMillis())
        val arr = JSONArray()
        val entities = store.allEntitiesSuspend()
        for (entity in entities) {
            val task = entity.toTask()
            val item = JSONObject()
            item.put("id", task.id)
            item.put("folder", entity.folder.name)
            item.put("md", Md.write(task))
            arr.put(item)
        }
        root.put("tasks", arr)
        root.toString()
    }

    suspend fun deserializeAndApply(store: Store, jsonStr: String): Int = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonStr)
        val arr = root.getJSONArray("tasks")
        val parsed = ArrayList<Pair<Task, Folder>>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching {
                val item = arr.getJSONObject(i)
                val id = item.getString("id")
                val folder = runCatching { Folder.valueOf(item.getString("folder")) }.getOrDefault(Folder.PLANNED)
                val md = item.getString("md")
                val task = Md.parse(id, md)
                parsed.add(task to folder)
            }
        }
        store.saveBatchSuspend(parsed)
        parsed.size
    }
}
