package com.neural.trigger.sho.ai

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

const val AI_SLOTS = 6
const val SEARCH_SLOTS = 4
const val TOTAL_SLOTS = AI_SLOTS + SEARCH_SLOTS

enum class Proto { OPENAI, ANTHROPIC, GEMINI, TAVILY, BRAVE, SERPER, EXA, JINA, SERPAPI, PERPLEXITY }

data class Prov(val id: String, val title: String, val proto: Proto, val base: String, val defModel: String = "") {
    val isSearch: Boolean get() = proto.ordinal > Proto.GEMINI.ordinal
}

/** A key box that resolved to a provider, with the model to call. */
data class Active(val slot: Int, val prov: Prov, val key: String, val model: String)

class VerifyResult(val ok: Boolean, val model: String, val msg: String)

/** org.json returns the string "null" for JSON null; this returns "" instead. */
internal fun JSONObject.str(name: String): String = if (isNull(name)) "" else optString(name)

object Catalog {
    val all = listOf(
        Prov("anthropic", "Claude", Proto.ANTHROPIC, "https://api.anthropic.com/v1", "claude-sonnet-5-5"),
        Prov("openai", "OpenAI", Proto.OPENAI, "https://api.openai.com/v1", "gpt-5-mini"),
        Prov("gemini", "Gemini", Proto.GEMINI, "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash"),
        Prov("deepseek", "DeepSeek", Proto.OPENAI, "https://api.deepseek.com", "deepseek-v4-flash"),
        Prov("groq", "Groq", Proto.OPENAI, "https://api.groq.com/openai/v1", "openai/gpt-oss-120b"),
        Prov("openrouter", "OpenRouter", Proto.OPENAI, "https://openrouter.ai/api/v1", "openrouter/free"),
        Prov("airouter", "AIRouter (India)", Proto.OPENAI, "https://api.airouter.in/v1", "openai/gpt-5.2"),
        Prov("xai", "xAI Grok", Proto.OPENAI, "https://api.x.ai/v1", "grok-4"),
        Prov("mistral", "Mistral", Proto.OPENAI, "https://api.mistral.ai/v1", "mistral-large-latest"),
        Prov("together", "Together", Proto.OPENAI, "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo"),
        Prov("cerebras", "Cerebras", Proto.OPENAI, "https://api.cerebras.ai/v1", "gpt-oss-120b"),
        Prov("nvidia", "NVIDIA", Proto.OPENAI, "https://integrate.api.nvidia.com/v1", "meta/llama-3.3-70b-instruct"),
        Prov("huggingface", "HuggingFace", Proto.OPENAI, "https://router.huggingface.co/v1"),
        Prov("fireworks", "Fireworks", Proto.OPENAI, "https://api.fireworks.ai/inference/v1"),
        Prov("llama", "Meta Llama", Proto.OPENAI, "https://api.llama.com/compat/v1"),
        Prov("tavily", "Tavily", Proto.TAVILY, "https://api.tavily.com"),
        Prov("brave", "Brave Search", Proto.BRAVE, "https://api.search.brave.com/res/v1"),
        Prov("serper", "Serper", Proto.SERPER, "https://google.serper.dev"),
        Prov("exa", "Exa", Proto.EXA, "https://api.exa.ai"),
        Prov("jina", "Jina", Proto.JINA, "https://s.jina.ai"),
        Prov("serpapi", "SerpApi", Proto.SERPAPI, "https://serpapi.com"),
        Prov("perplexity", "Perplexity Search", Proto.PERPLEXITY, "https://api.perplexity.ai")
    )
    fun byId(id: String): Prov? = all.firstOrNull { it.id == id }
}

object KeyRouter {
    private val ws = Regex("\\s+")
    private val hintRe = Regex("^([a-z]+)[:=](.+)$")

    /** Removes pasted junk: spaces, newlines, quotes, "Bearer ". */
    fun clean(raw: String): String {
        var k = raw.trim().replace(ws, "").trim('"', '\'', '`')
        if (k.startsWith("Bearer", ignoreCase = true) && k.length > 12) k = k.substring(6)
        return k.trim('"', '\'', '`')
    }

    /** Optional hint "deepseek:KEY" forces a provider. Returns (providerIdOrNull, realKey). */
    fun split(stored: String): Pair<String?, String> {
        val m = hintRe.find(stored)
        if (m != null && Catalog.byId(m.groupValues[1]) != null) return m.groupValues[1] to m.groupValues[2]
        return null to stored
    }

    /** Detects only documented/known prefixes. Unknown formats return an empty list. */
    fun guess(key: String, searchBox: Boolean): List<Prov> {
        val ids: List<String> = when {
            key.startsWith("sk-ant-") -> listOf("anthropic")
            key.startsWith("gsk_") -> listOf("groq")
            key.startsWith("AIza") -> listOf("gemini")
            key.startsWith("sk-or-") -> listOf("openrouter")
            key.startsWith("sk-air-v1-") -> listOf("airouter")
            key.startsWith("xai-") -> listOf("xai")
            key.startsWith("pplx-") -> listOf("perplexity")
            key.startsWith("tvly-") -> listOf("tavily")
            key.startsWith("BSA") -> listOf("brave")
            key.startsWith("jina_") -> listOf("jina")
            key.startsWith("csk-") -> listOf("cerebras")
            key.startsWith("nvapi-") -> listOf("nvidia")
            key.startsWith("hf_") -> listOf("huggingface")
            key.startsWith("fw_") -> listOf("fireworks")
            key.startsWith("LLM|") -> listOf("llama")
            key.startsWith("sk-proj-") || key.startsWith("sk-svcacct-") -> listOf("openai")
            else -> emptyList()
        }
        return ids.mapNotNull { Catalog.byId(it) }
    }

    /**
     * Finds which provider a stored key belongs to and checks it (list-models call for AI keys,
     * one 1-result test search for search keys). Returns the provider (null if truly unknown).
     */
    fun detect(stored: String, searchBox: Boolean): Pair<Prov?, VerifyResult> {
        val sp = split(stored)
        val hint = sp.first
        val key = sp.second
        val family = if (searchBox) "search" else "chat"
        val cands = if (hint != null) listOfNotNull(Catalog.byId(hint)) else guess(key, searchBox)
        if (hint != null && cands.isEmpty()) return null to VerifyResult(false, "", "Unknown provider '$hint'. Use one of: " + Catalog.all.joinToString(", ") { it.id })
        val selected = cands.firstOrNull()
        if (selected == null) {
            val choices = Catalog.all.filter { it.isSearch == searchBox }.joinToString(", ") { it.id }
            return null to VerifyResult(false, "", "Unknown/ambiguous key format. No provider endpoint was contacted. Select a $family provider by prefixing the key, e.g. provider:YOUR_KEY. Available $family providers: $choices")
        }
        if (selected.isSearch != searchBox) {
            return null to VerifyResult(false, "", "${selected.title} is a ${if (selected.isSearch) "search" else "AI"} provider and cannot be used in a $family slot. Move it to the matching slot.")
        }
        val result = KeyCheck.verify(selected, key)
        return selected to result
    }
}

object KeyCheck {
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()

    private val bad = Regex("embed|whisper|tts|image|moderation|guard|rerank|audio|transcribe|realtime|dall-e|safeguard|imagen|veo|aqa|robotics|computer-use|search-preview|codex")
    private val prefer = mapOf(
        "anthropic" to listOf("sonnet"),
        "openai" to listOf("gpt-5-mini", "gpt-4.1-mini", "gpt-4o-mini", "gpt-5"),
        "deepseek" to listOf("deepseek-v4-flash", "deepseek-v4-pro", "deepseek-chat"),
        "groq" to listOf("openai/gpt-oss-120b", "llama-3.3-70b", "gpt-oss", "llama"),
        "gemini" to listOf("gemini-2.5-flash", "flash"),
        "xai" to listOf("grok-4", "grok"),
        "mistral" to listOf("mistral-large", "mistral-medium", "mistral-small"),
        "together" to listOf("Llama-3.3-70B", "DeepSeek", "Qwen"),
        "cerebras" to listOf("gpt-oss", "llama"),
        "nvidia" to listOf("llama-3.3-70b", "deepseek", "llama"),
        "huggingface" to listOf("deepseek", "Qwen", "Llama"),
        "fireworks" to listOf("deepseek", "llama"),
        "llama" to listOf("Maverick", "Llama-4", "Llama")
    )

    fun pickModel(id: String, ids: List<String>): String {
        val ok = ids.filter { !bad.containsMatchIn(it.lowercase()) }
        val pool = if (ok.isEmpty()) ids else ok
        for (pat in prefer[id].orEmpty()) {
            val exact = pool.firstOrNull { it == pat }
            if (exact != null) return exact
            val part = pool.firstOrNull { it.contains(pat, ignoreCase = true) }
            if (part != null) return part
        }
        return pool.firstOrNull().orEmpty()
    }

    private fun get(url: String, headers: Map<String, String>): Pair<Int, String> {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        val res = http.newCall(b.build()).execute().use { r -> r.code to r.body?.string().orEmpty() }
        return res
    }

    private fun hint(code: Int): String = when (code) {
        401, 403 -> "key invalid, expired or has no permission"
        402 -> "no credit / billing not enabled"
        404 -> "endpoint not found for this key type"
        429 -> "rate limit or quota (key may be valid)"
        else -> ""
    }

    fun verify(p: Prov, key: String): VerifyResult {
        if (key.isBlank()) return VerifyResult(false, "", "API key is empty")
        return try {
            when (p.proto) {
                Proto.OPENAI -> verifyOpenAi(p, key)
                Proto.ANTHROPIC -> verifyList(p, p.base + "/models?limit=100", mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"), "data", "id")
                Proto.GEMINI -> verifyGemini(p, key)
                else -> {
                    WebSearch.run(p, key, "test", 1)
                    VerifyResult(true, "", "OK")
                }
            }
        } catch (e: Exception) {
            VerifyResult(false, "", p.title + ": " + (e.message ?: "failed").take(160))
        }
    }

    private fun verifyOpenAi(p: Prov, key: String): VerifyResult {
        val h = mapOf("Authorization" to "Bearer $key")
        if (p.id == "openrouter") {
            var r = get(p.base + "/auth/key", h)
            if (r.first == 404) r = get(p.base + "/key", h)
            return if (r.first in 200..299) VerifyResult(true, p.defModel, "OK") else VerifyResult(false, "", "${p.title} HTTP ${r.first}: ${hint(r.first)}")
        }
        return verifyList(p, p.base + "/models", h, "data", "id")
    }

    private fun verifyList(p: Prov, url: String, headers: Map<String, String>, arrName: String, idName: String): VerifyResult {
        val r = get(url, headers)
        if (r.first !in 200..299) return VerifyResult(false, "", "${p.title} HTTP ${r.first}: ${hint(r.first)}")
        val arr = JSONObject(r.second).optJSONArray(arrName) ?: JSONArray()
        val ids = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i)?.str(idName).orEmpty()
            if (s.isNotBlank()) ids.add(s)
        }
        val model = pickModel(p.id, ids).ifBlank { p.defModel }
        if (model.isBlank()) return VerifyResult(false, "", "${p.title}: key OK but no usable model found. Set a model manually.")
        return VerifyResult(true, model, "OK")
    }

    private fun verifyGemini(p: Prov, key: String): VerifyResult {
        val r = get(p.base + "/models?pageSize=100", mapOf("x-goog-api-key" to key))
        if (r.first !in 200..299) return VerifyResult(false, "", "${p.title} HTTP ${r.first}: ${hint(r.first)}")
        val arr = JSONObject(r.second).optJSONArray("models") ?: JSONArray()
        val ids = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val methods = o.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
            val name = o.str("name").removePrefix("models/")
            if (name.startsWith("gemini") && methods.contains("generateContent")) ids.add(name)
        }
        val model = pickModel(p.id, ids).ifBlank { p.defModel }
        return VerifyResult(true, model, "OK")
    }
}
