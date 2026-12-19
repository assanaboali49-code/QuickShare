package com.quickshare.app.util

import android.content.Context
import com.quickshare.app.model.HistoryItem
import org.json.JSONArray
import org.json.JSONObject

class HistoryManager(context: Context) {
    private val prefs = context.getSharedPreferences("quickshare_history", Context.MODE_PRIVATE)

    fun getItems(): List<HistoryItem> {
        val raw = prefs.getString("items", "[]") ?: "[]"
        val out = mutableListOf<HistoryItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                out.add(
                    HistoryItem(
                        name = obj.optString("name"),
                        size = obj.optLong("size"),
                        peerName = obj.optString("peerName"),
                        isIncoming = obj.optBoolean("isIncoming"),
                        timestamp = obj.optLong("timestamp"),
                        savedUri = obj.optString("savedUri")
                    )
                )
            }
        } catch (_: Exception) { }
        return out
    }

    fun addItem(item: HistoryItem) {
        val list = getItems().toMutableList()
        list.add(0, item)
        val trimmed = list.take(150)
        val arr = JSONArray()
        for (h in trimmed) {
            arr.put(
                JSONObject().apply {
                    put("name", h.name)
                    put("size", h.size)
                    put("peerName", h.peerName)
                    put("isIncoming", h.isIncoming)
                    put("timestamp", h.timestamp)
                    put("savedUri", h.savedUri)
                }
            )
        }
        prefs.edit().putString("items", arr.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove("items").apply()
    }
}
