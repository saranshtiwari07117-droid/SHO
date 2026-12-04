package com.neural.trigger.sho.github

import android.content.Context
import android.util.Base64
import com.neural.trigger.sho.data.SecurePrefs
import com.neural.trigger.sho.files.Workspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Explicit one-file upload helper; requires a future user-confirmed UI action. */
class GitHubUploader(ctx: Context) {
    private val sec=SecurePrefs(ctx); private val cfg=ctx.getSharedPreferences("sho_ai",0); private val http=OkHttpClient.Builder().connectTimeout(20,java.util.concurrent.TimeUnit.SECONDS).readTimeout(45,java.util.concurrent.TimeUnit.SECONDS).callTimeout(60,java.util.concurrent.TimeUnit.SECONDS).build()
    suspend fun upload(path:String, bytes:ByteArray, message:String, branch:String="main"):String=withContext(Dispatchers.IO) {
        val repo=cfg.getString("github_repo","")?.trim().orEmpty(); val token=sec.get("github_token")
        require(repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "owner/repository missing" }
        require(token.isNotBlank()) { "GitHub token missing" }
        val cleanPath=path.trim().trimStart('/')
        require(cleanPath.isNotBlank() && cleanPath.split('/').none { it.isBlank() || it=="." || it==".." }) { "Invalid repository file path" }
        Workspace.validateUpload(cleanPath, bytes)
        require(branch.matches(Regex("[A-Za-z0-9._/-]{1,120}")) && !branch.contains("..")) { "Invalid branch name" }
        val encodedPath=cleanPath.split('/').joinToString("/") { java.net.URLEncoder.encode(it,"UTF-8").replace("+","%20") }
        val url="https://api.github.com/repos/$repo/contents/$encodedPath"
        var sha:String?=null
        val get=Request.Builder().url(url).header("Authorization","Bearer $token").header("Accept","application/vnd.github+json").header("X-GitHub-Api-Version","2022-11-28").header("User-Agent","System-Optimization-SHO").build()
        http.newCall(get).execute().use { r -> if(r.isSuccessful) sha=JSONObject(r.body?.string().orEmpty()).optString("sha").takeIf{it.isNotBlank()} else if(r.code!=404) error("GitHub read HTTP ${r.code}") }
        Workspace.validateUpload(cleanPath, bytes)
        val json=JSONObject().put("message",message.take(200)).put("content",Base64.encodeToString(bytes,Base64.NO_WRAP)).put("branch",branch); if(sha!=null) json.put("sha",sha)
        val req=Request.Builder().url(url).header("Authorization","Bearer $token").header("Accept","application/vnd.github+json").header("X-GitHub-Api-Version","2022-11-28").header("User-Agent","System-Optimization-SHO")
            .put(json.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r -> if(!r.isSuccessful) error("GitHub upload HTTP ${r.code}"); "Uploaded $cleanPath to $branch" }
    }
}
