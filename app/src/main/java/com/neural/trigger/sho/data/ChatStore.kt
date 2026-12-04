package com.neural.trigger.sho.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ChatMessage(val id: String = UUID.randomUUID().toString(), val role: String, val text: String, val time: Long = System.currentTimeMillis())

class ChatStore(context: Context) {
    private val p = context.getSharedPreferences("sho_chat", Context.MODE_PRIVATE)
    private fun k(id: String) = "c_$id"
    fun ids() = p.all.keys.filter { it.startsWith("c_") }.map { it.removePrefix("c_") }.sortedByDescending { p.getLong("u_$it", 0L) }
    fun newId() = UUID.randomUUID().toString().also { save(it, emptyList()) }
    fun delete(id: String) { p.edit().remove(k(id)).remove("u_$id").remove("t_$id").apply() }
    fun rename(id: String, title: String) { p.edit().putString("t_$id", title.trim().take(80)).apply() }
    fun title(id: String): String = p.getString("t_$id", null)?.takeIf { it.isNotBlank() }
        ?: load(id).firstOrNull { it.role == "user" }?.text?.take(42)?.replace('\n', ' ')
        ?: "Chat ${id.take(8)}"
    fun save(id: String, list: List<ChatMessage>) {
        val a = JSONArray()
        list.takeLast(60).forEach { a.put(JSONObject().put("id", it.id).put("role", it.role).put("text", it.text.take(60_000)).put("time", it.time)) }
        while (a.length() > 1 && a.toString().length > 400_000) a.remove(0)
        p.edit().putString(k(id), a.toString()).putLong("u_$id", System.currentTimeMillis()).apply()
    }
    fun load(id: String): List<ChatMessage> = try {
        val a = JSONArray(p.getString(k(id), "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { ChatMessage(it.optString("id"), it.optString("role"), it.optString("text"), it.optLong("time")) } }
    } catch (_: Exception) { emptyList() }
}
