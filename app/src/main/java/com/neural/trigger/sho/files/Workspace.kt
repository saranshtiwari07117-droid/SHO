package com.neural.trigger.sho.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

/**
 * "Project folder": one folder the user picks once through Android's folder picker (no broad storage
 * permission). The app can list/read its files, save AI-generated files into it, and push it to GitHub.
 */
object Workspace {
    private const val PREF = "sho_workspace"
    const val MAX_FILE = 10L * 1024 * 1024
    private val SKIP_DIRS = setOf(".git", "build", ".gradle", "node_modules", "__pycache__", ".venv", "venv", ".idea", ".cxx", "dist")
    private val SKIP_EXT = setOf("apk", "aab", "so", "o", "class", "pyc", "dex")
    private val TEXT_EXT = setOf("kt", "kts", "java", "py", "txt", "md", "xml", "json", "html", "css", "js", "ts", "sh", "gradle", "yaml", "yml", "toml", "properties", "csv", "ini", "cfg", "conf", "lock", "diff", "patch", "env.example", "gitignore", "sql", "c", "h", "cpp", "go", "rs", "php", "rb")

    class Entry(val path: String, val file: DocumentFile, val size: Long)
    class Src(val path: String, val size: Long, val read: () -> ByteArray?)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun treeUri(ctx: Context): Uri? = prefs(ctx).getString("tree", null)?.let { Uri.parse(it) }

    fun setTree(ctx: Context, uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        prefs(ctx).edit().putString("tree", uri.toString()).apply()
        invalidate()
    }

    fun root(ctx: Context): DocumentFile? {
        val u = treeUri(ctx) ?: return null
        val r = try { DocumentFile.fromTreeUri(ctx, u) } catch (_: Exception) { null } ?: return null
        return if (r.exists() && r.canRead()) r else null
    }

    fun name(ctx: Context): String = root(ctx)?.name.orEmpty()

    fun isText(path: String): Boolean {
        val n = path.substringAfterLast('/').lowercase()
        val ext = n.substringAfterLast('.', "")
        return ext in TEXT_EXT || n in setOf(".env", ".env.example", ".gitignore", ".gitattributes", ".gitmodules", ".dockerignore", ".editorconfig", ".npmrc", ".yarnrc", ".nvmrc", ".prettierrc", ".eslintrc", ".babelrc", ".mailmap", "dockerfile", "makefile", "license", "gradlew", "procfile", "justfile", "gemfile", "rakefile", "cmakelists.txt") ||
            n.startsWith(".env.") || n.startsWith("readme") || n.startsWith("license.") || n.startsWith("dockerfile.")
    }

    fun walk(root: DocumentFile, maxFiles: Int): List<Entry> {
        val out = ArrayList<Entry>()
        fun rec(dir: DocumentFile, prefix: String) {
            for (f in dir.listFiles()) {
                if (out.size >= maxFiles) return
                val n = f.name ?: continue
                if (f.isDirectory) {
                    if (n !in SKIP_DIRS) rec(f, "$prefix$n/")
                } else {
                    val ext = n.substringAfterLast('.', "").lowercase()
                    if (ext !in SKIP_EXT) out.add(Entry(prefix + n, f, f.length()))
                }
            }
        }
        rec(root, "")
        return out
    }

    fun readBytes(ctx: Context, f: DocumentFile, cap: Long): ByteArray? {
        if (cap < 0L) return null
        val knownLength = runCatching { f.length() }.getOrDefault(-1L)
        if (knownLength > cap) return null
        return try {
            val input = ctx.contentResolver.openInputStream(f.uri) ?: return null
            input.use { stream ->
                val initialCapacity = if (knownLength >= 0L && knownLength <= Int.MAX_VALUE.toLong()) minOf(knownLength.toInt(), 8192) else 8192
                val out = java.io.ByteArrayOutputStream(initialCapacity)
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (n == 0) continue
                    total += n
                    if (total > cap) return null
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: Exception) { null }
    }

    /** Files of the project folder as lazy sources (bytes are read only when needed). */
    fun sources(ctx: Context, max: Int): List<Src> {
        val r = root(ctx) ?: return emptyList()
        return walk(r, max).map { e -> Src(e.path, e.size) { readBytes(ctx, e.file, MAX_FILE) } }
    }

    fun readText(s: Src, cap: Int): String {
        require(isText(s.path)) { "Not a text/code file: ${s.path}" }
        val b = s.read() ?: error("Cannot read ${s.path} (missing or over 10 MB)")
        val t = String(b, Charsets.UTF_8)
        return if (t.length > cap) t.take(cap) + "\n\n[SHO note: truncated to $cap characters]" else t
    }

    /** Writes (creates or overwrites) a file at a relative path, creating folders as needed. */
    fun write(ctx: Context, rel: String, data: ByteArray) {
        val root = root(ctx) ?: error("Project folder not set. Settings → Project folder.")
        val parts = rel.trim().trimStart('/').split('/').filter { it.isNotBlank() }
        require(parts.isNotEmpty() && parts.none { it == "." || it == ".." }) { "Bad path: $rel" }
        var dir = root
        for (d in parts.dropLast(1)) {
            val existing = dir.findFile(d)
            dir = if (existing != null && existing.isDirectory) existing else (dir.createDirectory(d) ?: error("Cannot create folder $d"))
        }
        val name = parts.last()
        var f = dir.findFile(name)
        if (f != null && f.isDirectory) error("$name is a folder")
        if (f == null) f = dir.createFile("application/octet-stream", name) ?: error("Cannot create $name")
        val out = ctx.contentResolver.openOutputStream(f.uri, "wt") ?: error("Cannot write $name")
        out.use { it.write(data) }
    }

    // ---- project tree shown to the AI (cached 60 s) ----
    @Volatile private var cacheKey = ""
    @Volatile private var cacheText = ""
    @Volatile private var cacheAt = 0L
    fun invalidate() { cacheAt = 0L }
    fun treeText(ctx: Context): String {
        val key = treeUri(ctx)?.toString() ?: return ""
        if (key == cacheKey && System.currentTimeMillis() - cacheAt < 60_000L) return cacheText
        val r = root(ctx) ?: return ""
        val t = try { walk(r, 150).joinToString("\n") { it.path } } catch (_: Exception) { "" }
        cacheKey = key; cacheText = t; cacheAt = System.currentTimeMillis()
        return t
    }

    // ---- secret guard: these never go to GitHub ----
    private val secretNames = Regex("""(^|/)(\.env(\..*)?|local\.properties|id_rsa.*|.*\.(jks|keystore|pem|p12|pfx|key))$""", RegexOption.IGNORE_CASE)
    private val secretContent = Regex("""ghp_[A-Za-z0-9]{30,512}|github_pat_[A-Za-z0-9_]{30,512}|sk-ant-[A-Za-z0-9_-]{20,512}|AIza[0-9A-Za-z_-]{35,512}|gsk_[A-Za-z0-9]{30,512}|sk-or-[A-Za-z0-9_-]{20,512}|sk-[A-Za-z0-9]{32,512}|xai-[A-Za-z0-9]{30,512}|tvly-[A-Za-z0-9_-]{20,512}|sk-proj-[A-Za-z0-9_-]{20,512}|-----BEGIN [A-Z ]*PRIVATE KEY-----""")
    const val SECRET_SCAN_CHUNK = 64 * 1024
    private const val SECRET_SCAN_OVERLAP = 1024
    fun isSecretName(path: String): Boolean = secretNames.containsMatchIn(path)

    /** Scans the entire supported file in bounded chunks; overlap catches tokens crossing boundaries. */
    fun looksSecret(b: ByteArray): Boolean {
        if (b.size.toLong() > MAX_FILE) return true // fail closed: caller must not upload unchecked content
        var offset = 0
        var carry = ByteArray(0)
        while (offset < b.size) {
            val count = minOf(SECRET_SCAN_CHUNK, b.size - offset)
            val chunk = ByteArray(carry.size + count)
            if (carry.isNotEmpty()) System.arraycopy(carry, 0, chunk, 0, carry.size)
            System.arraycopy(b, offset, chunk, carry.size, count)
            if (secretContent.containsMatchIn(String(chunk, Charsets.ISO_8859_1))) return true
            val keep = minOf(SECRET_SCAN_OVERLAP, chunk.size)
            carry = chunk.copyOfRange(chunk.size - keep, chunk.size)
            offset += count
        }
        return false
    }

    fun validateUpload(path: String, bytes: ByteArray) {
        require(path.isNotBlank()) { "File path is empty" }
        require(bytes.size.toLong() <= MAX_FILE) { "File exceeds 10 MB per-file limit" }
        require(!isSecretName(path)) { "Blocked secret-type file: $path" }
        require(!looksSecret(bytes)) { "Blocked: secret/token-like content detected or file could not be fully scanned: $path" }
    }
}

/** Extracts "### FILE: path" + fenced code blocks from an AI answer. */
object CodeBlocks {
    class F(val path: String, val content: String)
    private val header = Regex("""^#{1,6}\s*FILE:\s*(.+?)\s*$""", RegexOption.IGNORE_CASE)

    private fun safe(p: String): String? {
        val c = p.trim().trim('`', '*', '"', '\'').removePrefix("./").trimStart('/')
        if (c.isBlank() || c.length > 200 || c.contains("..") || c.contains(':') || c.contains('\\')) return null
        return c
    }

    fun extract(answer: String): List<F> {
        val out = ArrayList<F>()
        val lines = answer.lines()
        var i = 0
        var pending: String? = null
        var gap = 0
        while (i < lines.size) {
            val l = lines[i]
            val t = l.trim()
            val m = header.find(t)
            if (m != null) { pending = safe(m.groupValues[1]); gap = 0; i++; continue }
            if (t.startsWith("```")) {
                val fence = t.takeWhile { it == '`' }
                val body = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith(fence)) { body.append(lines[i]).append('\n'); i++ }
                i++
                val p = pending
                if (p != null) out.add(F(p, body.toString()))
                pending = null
                continue
            }
            if (t.isNotEmpty()) { gap++; if (gap > 2) pending = null }
            i++
        }
        return out
    }
}
