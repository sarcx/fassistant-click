package dev.todor.fassistantclick.share

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Someone signed in. [refreshToken] stands in for the password from then on. */
data class Account(val uid: String, val email: String, val refreshToken: String)

/**
 * Accounts and documents in one Firebase project, over plain HTTPS. Google's own libraries would
 * bring AndroidX and Play services into an app that has neither.
 *
 * The API key only names the project. What anybody may read or write is decided by
 * `firestore.rules`.
 */
class Firebase(
    private val project: String,
    private val apiKey: String,
    private val authUrl: String = "https://identitytoolkit.googleapis.com",
    private val tokenUrl: String = "https://securetoken.googleapis.com",
    private val storeUrl: String = "https://firestore.googleapis.com",
) {
    /** [reason] is Google's own word for it, such as EMAIL_EXISTS or PERMISSION_DENIED. */
    class Refused(val code: Int, val reason: String) : Exception("$code $reason")

    fun signIn(email: String, password: String) = account("signInWithPassword", email, password)

    fun signUp(email: String, password: String) = account("signUp", email, password)

    fun sendPasswordReset(email: String) {
        val body = JSONObject().put("requestType", "PASSWORD_RESET").put("email", email)
        call("POST", "$authUrl/v1/accounts:sendOobCode?key=$apiKey", body)
    }

    private fun account(action: String, email: String, password: String): Account {
        val body = JSONObject().put("email", email).put("password", password).put("returnSecureToken", true)
        val answer = call("POST", "$authUrl/v1/accounts:$action?key=$apiKey", body)
        return Account(answer.getString("localId"), answer.getString("email"), answer.getString("refreshToken"))
    }

    fun store(account: Account) = Documents(account)

    /** The project's documents as [account] sees them. */
    inner class Documents(private val account: Account) {
        private val root = "projects/$project/databases/(default)/documents"
        private var token = ""
        private var tokenGoodUntil = 0L

        /** Null when there is no such document. */
        fun get(path: String): JSONObject? = try {
            call("GET", "$storeUrl/v1/$root/$path", token = token())
        } catch (refused: Refused) {
            if (refused.code != HttpURLConnection.HTTP_NOT_FOUND) throw refused
            null
        }

        fun list(collection: String): List<JSONObject> {
            val found = mutableListOf<JSONObject>()
            var page = ""
            do {
                val answer = call("GET", "$storeUrl/v1/$root/$collection?pageSize=300&pageToken=$page", token = token())
                val documents = answer.optJSONArray("documents") ?: JSONArray()
                (0 until documents.length()).mapTo(found) { documents.getJSONObject(it) }
                page = answer.optString("nextPageToken")
            } while (page.isNotEmpty())
            return found
        }

        /** All of [writes] or none. Returns the first one's new version. */
        fun commit(vararg writes: JSONObject): String {
            val body = JSONObject().put("writes", JSONArray(writes.toList()))
            val answer = call("POST", "$storeUrl/v1/$root:commit", body, token())
            return answer.getJSONArray("writeResults").getJSONObject(0).optString("updateTime")
        }

        fun create(path: String, vararg fields: Pair<String, String>) =
            set(path, *fields).put("currentDocument", exists(false))

        fun set(path: String, vararg fields: Pair<String, String>): JSONObject {
            val values = JSONObject()
            fields.forEach { (name, value) -> values.put(name, JSONObject().put("stringValue", value)) }
            return JSONObject().put("update", JSONObject().put("name", "$root/$path").put("fields", values))
        }

        fun replace(path: String, version: String, vararg fields: Pair<String, String>) =
            set(path, *fields).put("currentDocument", JSONObject().put("updateTime", version))

        fun delete(path: String, version: String? = null): JSONObject {
            val write = JSONObject().put("delete", "$root/$path")
            return if (version == null) write else write.put("currentDocument", JSONObject().put("updateTime", version))
        }

        /** Changes nothing but the document's time, and so its version. */
        fun touch(path: String, onlyExisting: Boolean): JSONObject {
            val now = JSONObject().put("fieldPath", "touched").put("setToServerValue", "REQUEST_TIME")
            val write = JSONObject()
                .put("update", JSONObject().put("name", "$root/$path"))
                .put("updateMask", JSONObject().put("fieldPaths", JSONArray()))
                .put("updateTransforms", JSONArray().put(now))
            return if (onlyExisting) write.put("currentDocument", exists(true)) else write
        }

        private fun exists(value: Boolean) = JSONObject().put("exists", value)

        private fun token(): String {
            if (System.currentTimeMillis() < tokenGoodUntil) return token
            val body = JSONObject().put("grant_type", "refresh_token").put("refresh_token", account.refreshToken)
            val answer = call("POST", "$tokenUrl/v1/token?key=$apiKey", body)
            token = answer.getString("id_token")
            // Renewed a little early, so it never runs out halfway through a sync.
            tokenGoodUntil = System.currentTimeMillis() + (answer.getString("expires_in").toLong() - 300) * 1_000
            return token
        }
    }

    private fun call(method: String, url: String, body: JSONObject? = null, token: String? = null): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            if (connection.responseCode in 200..299) {
                return JSONObject(connection.inputStream.use { it.reader().readText() })
            }
            val answer = connection.errorStream?.use { it.reader().readText() }.orEmpty()
            throw Refused(connection.responseCode, reason(answer))
        } finally {
            connection.disconnect()
        }
    }

    /** Accounts put the useful word in "message", documents in "status". */
    private fun reason(answer: String): String = try {
        val error = JSONObject(answer).getJSONObject("error")
        val message = error.optString("message").substringBefore(' ')
        if (message.matches(Regex("[A-Z_]+"))) message else error.optString("status")
    } catch (_: Exception) {
        ""
    }

    private companion object {
        const val TIMEOUT_MS = 20_000
    }
}

fun JSONObject.field(name: String): String =
    optJSONObject("fields")?.optJSONObject(name)?.optString("stringValue").orEmpty()
