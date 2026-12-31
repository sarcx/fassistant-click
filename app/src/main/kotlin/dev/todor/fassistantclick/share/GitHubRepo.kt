package dev.todor.fassistantclick.share

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** The shared space as files in a GitHub repository, [name] being "owner/repository". */
internal class GitHubRepo(private val name: String, private val key: String) : Sync.Remote {

    class Refused(val code: Int) : Exception("HTTP $code")

    fun isPrivate(): Boolean = JSONObject(call("GET", "")).getBoolean("private")

    override fun list(): Map<String, String> {
        val tree = try {
            JSONObject(call("GET", "/git/trees/HEAD?recursive=1"))
        } catch (refused: Refused) {
            // How GitHub answers for a repository that has no files yet.
            if (refused.code == HttpURLConnection.HTTP_CONFLICT) return emptyMap()
            throw refused
        }
        // Acting on half a list would look like the other half had been deleted.
        check(!tree.optBoolean("truncated")) { "too many files" }
        val entries = tree.getJSONArray("tree")
        return (0 until entries.length()).map { entries.getJSONObject(it) }
            .filter { it.getString("type") == "blob" }
            .associate { it.getString("path") to it.getString("sha") }
    }

    override fun read(version: String): String =
        call("GET", "/git/blobs/$version", accept = "application/vnd.github.raw+json")

    override fun write(path: String, text: String, replacing: String?): String {
        val body = JSONObject()
            .put("message", "Update $path")
            .put("content", Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP))
        if (replacing != null) body.put("sha", replacing)
        return JSONObject(change("PUT", path, body)).getJSONObject("content").getString("sha")
    }

    override fun delete(path: String, version: String) {
        change("DELETE", path, JSONObject().put("message", "Delete $path").put("sha", version))
    }

    private fun change(method: String, path: String, body: JSONObject): String = try {
        call(method, "/contents/$path", body.toString())
    } catch (refused: Refused) {
        // 409 and 422 are a version that is no longer current, 404 a file deleted in the meantime.
        val stale = refused.code == 409 || refused.code == 422 || (refused.code == 404 && method == "DELETE")
        throw if (stale) Sync.Stale() else refused
    }

    private fun call(
        method: String,
        path: String,
        body: String? = null,
        accept: String = "application/vnd.github+json",
    ): String {
        val connection = URL("https://api.github.com/repos/$name$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Accept", accept)
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            if (connection.responseCode !in 200..299) throw Refused(connection.responseCode)
            return connection.inputStream.use { it.reader().readText() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000
    }
}
