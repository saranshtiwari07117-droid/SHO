package com.neural.trigger.sho.ai

import android.content.Context
import com.neural.trigger.sho.data.ChatMessage
import com.neural.trigger.sho.data.SecurePrefs
import com.neural.trigger.sho.files.Workspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Chat engine. Keys come from 10 boxes (see SlotStore); known prefixes are detected automatically,
 * and unknown formats require an explicit provider hint. Box order = priority order (box 1 is tried first).
 */
class ProviderClient(ctx: Context) {
    private val app = ctx.applicationContext
    private val slots = SlotStore(app)
    private val secure = SecurePrefs(app)
    private val settings = app.getSharedPreferences("sho_ai", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(240, TimeUnit.SECONDS).callTimeout(420, TimeUnit.SECONDS).build()
    private val jsonType = "application/json".toMediaType()

    /** Resolves every filled box to a provider (detecting lazily if it was never verified). Blocking: call on IO. */
    private fun resolved(): List<Active> {
        val out = ArrayList<Active>()
        val airouterKey = secure.get("airouter_api_key").trim()
        val airouterModel = settings.getString("airouter_model", "").orEmpty().trim()
        if (airouterKey.isNotBlank()) {
            val router = Catalog.byId("airouter")
                ?: error("AIRouter provider configuration is missing.")
            out.add(Active(-1, router, airouterKey, airouterModel))
        }
        for (i in 0 until TOTAL_SLOTS) {
            val stored = slots.key(i)
            if (stored.isBlank()) continue
            var info = slots.info(i)
            if (info.provider.isBlank()) {
                val d = KeyRouter.detect(stored, i >= AI_SLOTS)
                val p = d.first ?: continue
                info = SlotInfo(p.id, if (p.isSearch) "search" else "chat", d.second.model.ifBlank { p.defModel }, p.base, if (d.second.ok) "ok" else d.second.msg)
                slots.saveInfo(i, info)
            }
            val prov = Catalog.byId(info.provider) ?: continue
            val expectedSearch = i >= AI_SLOTS
            if (prov.isSearch != expectedSearch) continue
            val model = slots.modelOverride(i).ifBlank { info.model.ifBlank { prov.defModel } }
            if (!prov.base.startsWith("https://")) continue
            out.add(Active(i, prov, KeyRouter.split(stored).second, model))
        }
        return out
    }

    suspend fun reply(messages: List<ChatMessage>, team: Boolean, web: Boolean): Pair<String, String> = withContext(Dispatchers.IO) {
        val all = resolved()
        val chat = all.filter { !it.prov.isSearch }
        require(chat.isNotEmpty()) { "Settings में कम से कम एक AI key डालो और Save & Verify दबाओ." }
        val system = Prompts.system(Workspace.treeText(app), java.time.LocalDate.now().toString())
        var msgs = messages.takeLast(24)
        var webNote = ""
        var contextWasTrimmed = messages.size > 24
        if (web) {
            val searchers = all.filter { it.prov.isSearch }
            val last = msgs.lastOrNull()
            if (searchers.isEmpty()) webNote = " • web: no search key"
            else if (last != null && last.role == "user") {
                try {
                    val q = makeQuery(last.text, chat)
                    val found = WebSearch.searchAny(searchers, q)
                    val block = "\n\n[WEB SEARCH via ${found.second} • query: \"$q\" • ${java.time.LocalDate.now()}]\n${found.first}\n[END WEB]\nUse these results for current facts. Cite the URLs you rely on. If they do not answer the question, say so."
                    msgs = msgs.dropLast(1) + last.copy(text = last.text + block)
                    webNote = " • web: ${found.second}"
                } catch (e: Exception) {
                    webNote = " • web failed: " + (e.message ?: "Search failed without a provider message.").take(500)
                }
            }
        }
        val bounded = boundContext(system, msgs)
        msgs = bounded.second
        contextWasTrimmed = contextWasTrimmed || bounded.third
        val boundedSystem = bounded.first
        if (!team) {
            var err = ""
            for (a in chat) {
                try {
                    return@withContext request(a, boundedSystem, msgs) to (a.prov.title + webNote + if (contextWasTrimmed) " • context trimmed (older content removed)" else "")
                } catch (e: Exception) {
                    err += "\n• ${a.prov.title}: ${e.message}"
                }
            }
            error("सभी providers fail:$err")
        }
        // Bug-Hunt Team: one drafter, then up to 3 reviewers (a single key reviews its own draft).
        var draft = ""
        var drafter = -1
        val used = ArrayList<String>()
        for ((i, a) in chat.withIndex()) {
            try {
                draft = request(a, boundedSystem + Prompts.DRAFT, msgs)
                if (draft.isNotBlank()) { used.add(a.prov.title); drafter = i; break }
            } catch (_: Exception) { }
        }
        if (draft.isBlank() || drafter < 0) error("Team draft failed on every provider.")
        val reviewers = chat.filterIndexed { i, _ -> i != drafter }.ifEmpty { listOf(chat[drafter]) }
        for (a in reviewers.take(3)) {
            try {
                val rm = msgs.takeLast(23) + ChatMessage(role = "user", text = Prompts.review(draft))
                val improved = request(a, boundedSystem + Prompts.REVIEW, rm)
                if (better(draft, improved)) draft = improved
                used.add(a.prov.title)
            } catch (_: Exception) { }
        }
        draft to ("Bug-Hunt Team: " + used.joinToString(" → ") + webNote + if (contextWasTrimmed) " • context trimmed (older content removed)" else "")
    }

    /** 48k-character total request budget, including system instructions; keeps newest turns and attachments. */
    private fun boundContext(system: String, input: List<ChatMessage>): Triple<String, List<ChatMessage>, Boolean> {
        val totalBudget = 48_000
        val systemBudget = 12_000
        val systemMarker = "\n[System instructions shortened to fit context budget.]"
        val safeSystem = if (system.length > systemBudget) system.take(systemBudget - systemMarker.length) + systemMarker else system
        var remaining = totalBudget - safeSystem.length
        val out = ArrayList<ChatMessage>()
        var trimmed = safeSystem.length != system.length
        for (m in input.asReversed()) {
            if (remaining <= 0) { trimmed = true; break }
            if (m.text.length <= remaining) {
                out.add(m); remaining -= m.text.length
            } else {
                val keep = remaining
                val marker = "[Earlier part of this message was trimmed to fit context.]\n"
                if (keep > marker.length) out.add(m.copy(text = marker + m.text.takeLast(keep - marker.length)))
                trimmed = true
                break
            }
        }
        out.reverse()
        return Triple(safeSystem, out, trimmed)
    }

    private fun blocks(s: String): Int = (s.split("```").size - 1) / 2

    /** Accept a reviewer's rewrite only if it did not shrink or lose code blocks. */
    private fun better(old: String, new: String): Boolean =
        new.isNotBlank() && new.length >= old.length * 6 / 10 && blocks(new) >= blocks(old)

    private fun makeQuery(userText: String, chat: List<Active>): String {
        val raw = userText.substringBefore("\n\n[Attached file:").trim().take(500)
        if (raw.length <= 90) return raw
        val ask = listOf(ChatMessage(role = "user", text = "Write ONE concise web search query (max 12 words, output only the query) for:\n$raw"))
        for (a in chat.take(2)) {
            try {
                val q = request(a, "You output only a web search query.", ask, true).trim().lines().first().trim('"', ' ').take(120)
                if (q.isNotBlank()) return q
            } catch (_: Exception) { }
        }
        return raw.take(120)
    }

    private fun normalize(list: List<ChatMessage>): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        for (m in list) {
            if (m.text.isBlank()) continue
            if (out.isEmpty() && m.role != "user") continue
            val last = out.lastOrNull()
            if (last != null && last.role == m.role) out[out.size - 1] = last.copy(text = last.text + "\n\n" + m.text) else out.add(m)
        }
        return out
    }

    private fun request(a: Active, system: String, input: List<ChatMessage>, fast: Boolean = false): String {
        val requestSystem = if (a.prov.id == "deepseek") system + Prompts.DEEPSEEK else system
        val bounded = boundContext(requestSystem, input)
        val msgs = normalize(bounded.second)
        val sys = bounded.first
        require(!a.prov.isSearch) { "${a.prov.title} is a search provider and cannot generate chat replies." }
        require(a.model.isNotBlank()) { "${a.prov.title}: model unknown. Open Settings → Model (optional) and type one." }
        require(a.model.length <= 200 && a.model.none { it.isWhitespace() || it.isISOControl() }) { "${a.prov.title}: invalid model ID. Remove spaces/control characters and check the provider's exact model ID." }
        val compatible = when (a.prov.id) {
            "anthropic" -> a.model.startsWith("claude-", true)
            "gemini" -> a.model.startsWith("gemini-", true)
            "deepseek" -> a.model.startsWith("deepseek-", true)
            "xai" -> a.model.startsWith("grok-", true)
            "mistral" -> a.model.startsWith("mistral-", true)
            else -> true
        }
        require(compatible) { "${a.prov.title}: model ID '${a.model}' does not match this provider. Check the provider's model list or change the Model override." }
        if (a.prov.id == "airouter") {
            require(a.model.matches(Regex("^[A-Za-z0-9][A-Za-z0-9._-]*/[A-Za-z0-9][A-Za-z0-9._:/-]*$"))) {
                "AIRouter: model ID must be the exact provider/model slug from AIRouter's model catalog, for example anthropic/claude-sonnet-4.5."
            }
        }
        require(a.prov.base.startsWith("https://")) { "${a.prov.title}: provider endpoint must use HTTPS." }
        return when (a.prov.proto) {
            Proto.ANTHROPIC -> anthropic(a, sys, msgs)
            Proto.GEMINI -> gemini(a, sys, msgs)
            else -> openAi(a, sys, msgs, fast)
        }
    }

    /** POST with automatic retry that drops a parameter the model rejects (temperature, thinking, ...). */
    private fun post(url: String, headers: Map<String, String>, body: JSONObject, who: String): JSONObject {
        for (attempt in 0..3) {
            val rb = Request.Builder().url(url)
            headers.forEach { (k, v) -> rb.header(k, v) }
            rb.post(body.toString().toRequestBody(jsonType))
            var retry = false
            var ok: JSONObject? = null
            http.newCall(rb.build()).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (r.isSuccessful) {
                    ok = JSONObject(text)
                } else {
                    val bad = listOf("temperature", "thinking", "reasoning_effort", "max_tokens").firstOrNull { r.code == 400 && text.contains(it) && body.has(it) }
                    if (bad != null) { body.remove(bad); retry = true } else error("$who HTTP ${r.code}: ${text.take(300)}")
                }
            }
            val done = ok
            if (done != null) return done
            if (!retry) break
        }
        error("$who: request failed")
    }

    private fun openAi(a: Active, system: String, msgs: List<ChatMessage>, fast: Boolean): String {
        val arr = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        msgs.forEach { arr.put(JSONObject().put("role", it.role).put("content", it.text)) }
        val body = JSONObject().put("model", a.model).put("messages", arr)
        if (a.prov.id == "deepseek") {
            // DeepSeek V4: thinking mode ignores temperature; use it for real work, disable it for tiny helper calls.
            if (fast) {
                body.put("thinking", JSONObject().put("type", "disabled")).put("temperature", 0.0)
            } else {
                body.put("thinking", JSONObject().put("type", "enabled")).put("reasoning_effort", "high")
            }
            body.put("max_tokens", 32000)
        } else {
            body.put("temperature", 0.2)
        }
        val res = post(a.prov.base + "/chat/completions", mapOf("Authorization" to "Bearer ${a.key}"), body, a.prov.title)
        val text = res.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.str("content").orEmpty()
        if (text.isBlank()) error("${a.prov.title}: empty reply")
        return text
    }

    private fun anthropic(a: Active, system: String, msgs: List<ChatMessage>): String {
        val arr = JSONArray()
        msgs.forEach { arr.put(JSONObject().put("role", it.role).put("content", it.text)) }
        val body = JSONObject().put("model", a.model).put("max_tokens", 8192).put("system", system).put("messages", arr).put("temperature", 0.2)
        val res = post(a.prov.base + "/messages", mapOf("x-api-key" to a.key, "anthropic-version" to "2023-06-01"), body, a.prov.title)
        val c = res.optJSONArray("content") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until c.length()) {
            val b = c.optJSONObject(i) ?: continue
            if (b.str("type") == "text") sb.append(b.str("text"))
        }
        if (sb.isBlank()) error("${a.prov.title}: empty reply")
        return sb.toString()
    }

    private fun gemini(a: Active, system: String, msgs: List<ChatMessage>): String {
        val contents = JSONArray()
        msgs.forEach {
            contents.put(JSONObject().put("role", if (it.role == "assistant") "model" else "user").put("parts", JSONArray().put(JSONObject().put("text", it.text))))
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.2))
        val res = post("${a.prov.base}/models/${a.model}:generateContent", mapOf("x-goog-api-key" to a.key), body, a.prov.title)
        val cand = res.optJSONArray("candidates")?.optJSONObject(0)
            ?: error("${a.prov.title}: no answer (" + (res.optJSONObject("promptFeedback")?.str("blockReason") ?: "unknown") + ")")
        val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.optJSONObject(i)?.str("text").orEmpty())
        if (sb.isBlank()) error("${a.prov.title}: empty reply (" + cand.str("finishReason") + ")")
        return sb.toString()
    }
}
