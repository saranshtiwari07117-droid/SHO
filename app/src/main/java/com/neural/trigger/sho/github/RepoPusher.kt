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
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Pushes many files as ONE commit through GitHub's Git Data API (blobs → tree → commit → ref).
 * Compares git blob hashes first, so unchanged files are never uploaded. Never deletes remote files.
 */
class RepoPusher(private val ctx: Context) {
    private val sec = SecurePrefs(ctx)
    private val cfg = ctx.getSharedPreferences("sho_ai", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build()
    private val json = "application/json".toMediaType()
    companion object { const val MAX_TOTAL_PUSH_BYTES = 50L * 1024L * 1024L }

    class Item(val path: String, val repoPath: String, val read: () -> ByteArray?, val sha: String, val size: Long, val changed: Boolean)
    class Plan(val repo: String, val branch: String, val baseCommit: String?, val items: List<Item>, val blocked: List<String>, val skipped: List<String>) {
        val changed: List<Item> get() = items.filter { it.changed }
    }

    private fun api(method: String, path: String, body: JSONObject? = null): Pair<Int, JSONObject?> {
        val token = KeyClean.token(sec.get("github_token"))
        require(token.isNotBlank()) { "GitHub token missing (Settings → GitHub)" }
        val rb = Request.Builder().url("https://api.github.com$path")
            .header("Authorization", "Bearer $token").header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", "System-Optimization-SHO")
        val rbody = body?.toString()?.toRequestBody(json)
        when (method) {
            "POST" -> rb.post(rbody ?: "{}".toRequestBody(json))
            "PATCH" -> rb.patch(rbody ?: "{}".toRequestBody(json))
            "PUT" -> rb.put(rbody ?: "{}".toRequestBody(json))
            else -> rb.get()
        }
        val res = http.newCall(rb.build()).execute().use { r ->
            val t = r.body?.string().orEmpty()
            val j = try { if (t.trim().startsWith("{")) JSONObject(t) else null } catch (_: Exception) { null }
            r.code to j
        }
        return res
    }

    private fun fail(step: String, code: Int, j: JSONObject?): Nothing {
        val m = j?.optString("message").orEmpty()
        val hint = when (code) {
            401 -> "token invalid or expired"
            403 -> "token lacks permission (needs Contents: Read and write; also Workflows: Read and write if pushing .github/workflows) or rate-limited"
            404 -> "repo or branch not found, or the token has no access to this repo"
            409 -> "conflict or empty repository"
            422 -> "validation failed (path, branch or permission)"
            else -> ""
        }
        error("GitHub $step HTTP $code: $m $hint".trim())
    }

    private fun gitSha(b: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update("blob ${b.size}\u0000".toByteArray())
        md.update(b)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Compares the given files with the remote branch. Nothing is uploaded here. */
    suspend fun plan(branch: String, prefix: String, srcs: List<Workspace.Src>): Plan = withContext(Dispatchers.IO) {
        val repo = cfg.getString("github_repo", "")?.trim().orEmpty()
        require(repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "owner/repository missing" }
        require(branch.matches(Regex("[A-Za-z0-9._/-]{1,120}")) && !branch.contains("..")) { "Invalid branch name" }
        val pre = prefix.trim().trim('/')
        require(pre.split('/').none { it == ".." }) { "Invalid repo folder" }

        val remote = HashMap<String, String>()
        var base: String? = null
        val ref = api("GET", "/repos/$repo/git/ref/heads/$branch")
        if (ref.first == 200) {
            base = ref.second?.optJSONObject("object")?.optString("sha")
            val cm = api("GET", "/repos/$repo/git/commits/$base")
            if (cm.first != 200) fail("read commit", cm.first, cm.second)
            val treeSha = cm.second?.optJSONObject("tree")?.optString("sha")
            val tr = api("GET", "/repos/$repo/git/trees/$treeSha?recursive=1")
            if (tr.first != 200) fail("read recursive tree", tr.first, tr.second)
            val treeResponse = tr.second ?: error("GitHub returned an unreadable recursive tree response; cannot safely compare remote files.")
            if (!treeResponse.has("truncated")) error("GitHub omitted the recursive-tree truncation flag. Push cancelled because completeness cannot be confirmed.")
            if (treeResponse.optBoolean("truncated", true)) {
                error("GitHub returned a truncated repository tree. Push cancelled because the remote file list is incomplete; reduce repository size or retry after GitHub indexing completes.")
            }
            val arr = treeResponse.optJSONArray("tree") ?: error("GitHub returned no tree array; cannot safely compare remote files.")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("type") == "blob") remote[o.optString("path")] = o.optString("sha")
            }
        } else if (ref.first != 404 && ref.first != 409) fail("read branch", ref.first, ref.second)

        val items = ArrayList<Item>()
        val blocked = ArrayList<String>()
        val skipped = ArrayList<String>()
        for (s in srcs) {
            val rp = if (pre.isEmpty()) s.path else pre + "/" + s.path
            if (Workspace.isSecretName(s.path)) { blocked.add(s.path + " (secret-type file)"); continue }
            if (s.size > Workspace.MAX_FILE) { skipped.add(s.path + " (over 10 MB)"); continue }
            val b = s.read()
            if (b == null) { skipped.add(s.path + " (unreadable)"); continue }
            if (Workspace.looksSecret(b)) { blocked.add(s.path + " (contains a key/token-like string)"); continue }
            val sha = gitSha(b)
            items.add(Item(s.path, rp, s.read, sha, b.size.toLong(), remote[rp] != sha))
        }
        val changedBytes = items.filter { it.changed }.sumOf { it.size }
        require(changedBytes <= MAX_TOTAL_PUSH_BYTES) { "Push is ${changedBytes / (1024 * 1024)} MB; total push limit is 50 MB. Reduce the selected folder/files and retry." }
        Plan(repo, branch, base, items, blocked, skipped)
    }

    /** Uploads only the changed files and creates one commit. */
    suspend fun push(p: Plan, message: String, progress: (String) -> Unit): String = withContext(Dispatchers.IO) {
        val todo = p.changed
        require(todo.isNotEmpty()) { "Nothing to push: everything already matches GitHub." }
        require(todo.size <= 250) { "${todo.size} changed files is too many for one commit (limit 250). Use a smaller folder." }
        val plannedTotal = todo.sumOf { it.size }
        require(plannedTotal <= MAX_TOTAL_PUSH_BYTES) { "Push exceeds the 50 MB total limit (${plannedTotal / (1024 * 1024)} MB). Use a smaller folder." }
        // Validate every planned file before creating any Git blobs; fail closed on any changed/unreadable bytes.
        for (item in todo) {
            val current = item.read() ?: error("Cannot re-read ${item.path}; push cancelled before upload.")
            require(current.size.toLong() == item.size && gitSha(current) == item.sha) { "${item.path} changed after planning. Re-run Plan before pushing." }
            Workspace.validateUpload(item.path, current)
        }
        var parent: String? = p.baseCommit
        if (parent == null) {
            progress("Branch not found, preparing…")
            val info = api("GET", "/repos/${p.repo}")
            if (info.first != 200) fail("read repo", info.first, info.second)
            val def = info.second?.optString("default_branch").orEmpty().ifBlank { "main" }
            val dr = api("GET", "/repos/${p.repo}/git/ref/heads/$def")
            if (dr.first == 200) {
                val sha = dr.second?.optJSONObject("object")?.optString("sha").orEmpty()
                if (def != p.branch) {
                    val cr = api("POST", "/repos/${p.repo}/git/refs", JSONObject().put("ref", "refs/heads/${p.branch}").put("sha", sha))
                    if (cr.first != 201) fail("create branch", cr.first, cr.second)
                }
                parent = sha
            } else {
                // Empty repository: the Contents API can create the first commit.
                val init = api("PUT", "/repos/${p.repo}/contents/.gitkeep", JSONObject().put("message", "Initialize repository").put("content", "").put("branch", p.branch))
                if (init.first != 200 && init.first != 201) fail("initialize repo", init.first, init.second)
                val r2 = api("GET", "/repos/${p.repo}/git/ref/heads/${p.branch}")
                if (r2.first != 200) fail("read new branch", r2.first, r2.second)
                parent = r2.second?.optJSONObject("object")?.optString("sha")
            }
        }
        val parentSha = parent ?: error("Could not determine the parent commit.")
        val cm = api("GET", "/repos/${p.repo}/git/commits/$parentSha")
        if (cm.first != 200) fail("read commit", cm.first, cm.second)
        val baseTree = cm.second?.optJSONObject("tree")?.optString("sha").orEmpty()

        val tree = JSONArray()
        for ((i, item) in todo.withIndex()) {
            progress("Uploading ${i + 1}/${todo.size}: ${item.path}")
            val bytes = item.read() ?: error("Cannot re-read ${item.path}; upload cancelled.")
            require(bytes.size.toLong() == item.size && gitSha(bytes) == item.sha) { "${item.path} changed after planning. Upload cancelled; re-run Plan." }
            Workspace.validateUpload(item.path, bytes)
            val br = api("POST", "/repos/${p.repo}/git/blobs", JSONObject().put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("encoding", "base64"))
            if (br.first != 201) fail("upload ${item.path}", br.first, br.second)
            val mode = if (item.path.endsWith(".sh") || item.path == "gradlew") "100755" else "100644"
            tree.put(JSONObject().put("path", item.repoPath).put("mode", mode).put("type", "blob").put("sha", br.second?.optString("sha").orEmpty()))
        }
        progress("Creating commit…")
        val tr = api("POST", "/repos/${p.repo}/git/trees", JSONObject().put("base_tree", baseTree).put("tree", tree))
        if (tr.first != 201) fail("create tree", tr.first, tr.second)
        val mr = api("POST", "/repos/${p.repo}/git/commits", JSONObject().put("message", message.take(200)).put("tree", tr.second?.optString("sha").orEmpty()).put("parents", JSONArray().put(parentSha)))
        if (mr.first != 201) fail("create commit", mr.first, mr.second)
        val newSha = mr.second?.optString("sha").orEmpty()
        val ur = api("PATCH", "/repos/${p.repo}/git/refs/heads/${p.branch}", JSONObject().put("sha", newSha))
        if (ur.first != 200) fail("update branch", ur.first, ur.second)
        "Pushed ${todo.size} file(s) to ${p.repo}@${p.branch} • commit ${newSha.take(7)}"
    }
}

/** Cleans a pasted GitHub token (spaces, quotes, "Bearer "). */
object KeyClean {
    fun token(raw: String): String {
        var k = raw.trim().replace(Regex("\\s+"), "").trim('"', '\'', '`')
        if (k.startsWith("Bearer", ignoreCase = true) && k.length > 12) k = k.substring(6)
        return k
    }
}
