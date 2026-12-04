package com.neural.trigger.sho.ai

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object WebSearch {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()
    private val spaces = Regex("\\s+")

    data class Hit(val title: String, val url: String, val snippet: String)

    /** Tries each search key in box order; returns (formatted results, provider title). */
    fun searchAny(slots: List<Active>, q: String): Pair<String, String> {
        var err = ""
        for (s in slots) {
            try {
                val hits = run(s.prov, s.key, q, 5)
                if (hits.isNotEmpty()) return format(hits) to s.prov.title
                err += "\n• ${s.prov.title}: no results"
            } catch (e: Exception) {
                err += "\n• ${s.prov.title}: ${e.message}"
            }
        }
        error("search failed:$err")
    }

    fun format(h: List<Hit>): String =
        h.take(6).mapIndexed { i, x -> "${i + 1}. ${x.title}\n   ${x.url}\n   ${x.snippet}" }.joinToString("\n")

    fun run(p: Prov, key: String, q: String, n: Int): List<Hit> {
        require(p.isSearch) { "${p.title} is an AI provider, not a web-search provider." }
        require(key.isNotBlank() && q.isNotBlank()) { "${p.title}: search key and query are required." }
        val json = "application/json".toMediaType()
        val enc = URLEncoder.encode(q, "UTF-8")
        val rb = Request.Builder()
        when (p.proto) {
            Proto.TAVILY -> rb.url(p.base + "/search").header("Authorization", "Bearer $key")
                .post(JSONObject().put("query", q).put("max_results", n).put("search_depth", "basic").toString().toRequestBody(json))
            Proto.BRAVE -> rb.url("${p.base}/web/search?q=$enc&count=$n").header("X-Subscription-Token", key).header("Accept", "application/json").get()
            Proto.SERPER -> rb.url(p.base + "/search").header("X-API-KEY", key)
                .post(JSONObject().put("q", q).put("num", n).toString().toRequestBody(json))
            Proto.EXA -> rb.url(p.base + "/search").header("x-api-key", key)
                .post(JSONObject().put("query", q).put("numResults", n).put("contents", JSONObject().put("text", JSONObject().put("maxCharacters", 500))).toString().toRequestBody(json))
            Proto.JINA -> rb.url(p.base + "/search").header("Authorization", "Bearer $key").header("Accept", "application/json").header("X-Respond-With", "no-content")
                .post(JSONObject().put("q", q).put("num", n).toString().toRequestBody(json))
            Proto.SERPAPI -> rb.url("${p.base}/search.json?engine=google&q=$enc&num=$n&api_key=$key").get()
            Proto.PERPLEXITY -> rb.url(p.base + "/search").header("Authorization", "Bearer $key")
                .post(JSONObject().put("query", q).put("max_results", n).toString().toRequestBody(json))
            else -> error("${p.title} is not a search provider")
        }
        val result: List<Hit> = http.newCall(rb.build()).execute().use { r ->
            val t = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("${p.title} HTTP ${r.code}: ${t.take(240)}")
            if (t.isBlank()) error("${p.title}: server returned an empty response")
            val j = try { JSONObject(t) } catch (e: Exception) { error("${p.title}: invalid JSON response: ${e.message}") }
            val parsed = when (p.proto) {
                Proto.TAVILY -> hits(j.optJSONArray("results"), "title", "url", "content")
                Proto.BRAVE -> hits(j.optJSONObject("web")?.optJSONArray("results"), "title", "url", "description")
                Proto.SERPER -> hits(j.optJSONArray("organic"), "title", "link", "snippet")
                Proto.EXA -> hits(j.optJSONArray("results"), "title", "url", "text")
                Proto.JINA -> hits(j.optJSONArray("data"), "title", "url", "description")
                Proto.SERPAPI -> hits(j.optJSONArray("organic_results"), "title", "link", "snippet")
                else -> hits(j.optJSONArray("results"), "title", "url", "snippet")
            }
            if (parsed.isEmpty()) {
                val detail = j.optString("message").ifBlank { j.optString("error").ifBlank { "expected results array was missing or empty" } }
                error("${p.title}: $detail")
            }
            parsed
        }
        return result
    }

    private fun hits(a: JSONArray?, t: String, u: String, s: String): List<Hit> {
        if (a == null) return emptyList()
        val out = ArrayList<Hit>()
        for (i in 0 until minOf(a.length(), 8)) {
            val o = a.optJSONObject(i) ?: continue
            val url = o.str(u)
            if (url.isBlank()) continue
            out.add(Hit(o.str(t).take(160), url, o.str(s).replace(spaces, " ").take(350)))
        }
        return out
    }
}
