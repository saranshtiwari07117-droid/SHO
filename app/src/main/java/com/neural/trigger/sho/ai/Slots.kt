package com.neural.trigger.sho.ai

import android.content.Context
import com.neural.trigger.sho.data.SecurePrefs
import org.json.JSONObject

/** What we learned about one key box. */
data class SlotInfo(val provider: String = "", val kind: String = "", val model: String = "", val base: String = "", val status: String = "")

/** 10 key boxes: 0..5 AI, 6..9 web search. Providers must match the box family; unknown formats use an explicit provider:KEY hint. */
class SlotStore(ctx: Context) {
    private val sec = SecurePrefs(ctx)
    private val meta = ctx.getSharedPreferences("sho_slots", Context.MODE_PRIVATE)

    init { migrate() }

    fun key(i: Int): String = sec.get("slot_$i")

    fun saveKey(i: Int, raw: String) {
        val k = KeyRouter.clean(raw)
        if (k != sec.get("slot_$i")) meta.edit().remove("m_$i").apply()
        sec.put("slot_$i", k)
    }

    fun info(i: Int): SlotInfo {
        val s = meta.getString("m_$i", null) ?: return SlotInfo()
        return try {
            val j = JSONObject(s)
            SlotInfo(j.str("p"), j.str("k"), j.str("m"), j.str("b"), j.str("s"))
        } catch (_: Exception) { SlotInfo() }
    }

    fun saveInfo(i: Int, info: SlotInfo) {
        if (info.provider.isBlank()) { meta.edit().remove("m_$i").apply(); return }
        val j = JSONObject().put("p", info.provider).put("k", info.kind).put("m", info.model).put("b", info.base).put("s", info.status)
        meta.edit().putString("m_$i", j.toString()).apply()
    }

    fun modelOverride(i: Int): String = meta.getString("o_$i", "") ?: ""
    fun setModelOverride(i: Int, v: String) { meta.edit().putString("o_$i", v.trim()).apply() }

    /** Moves keys saved by V1.3 (fixed provider boxes) into the new slots once. */
    private fun migrate() {
        if (meta.getBoolean("migrated", false)) return
        var next = 0
        for (id in listOf("groq", "openrouter", "gemini", "deepseek")) {
            val k = sec.get("key_$id")
            if (k.isNotBlank() && next < AI_SLOTS) { saveKey(next, k); next++ }
        }
        val w = sec.get("web_key")
        if (w.isNotBlank()) saveKey(AI_SLOTS, w)
        meta.edit().putBoolean("migrated", true).apply()
    }
}
