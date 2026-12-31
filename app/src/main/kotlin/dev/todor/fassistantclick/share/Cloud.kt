package dev.todor.fassistantclick.share

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.todor.fassistantclick.BuildConfig
import dev.todor.fassistantclick.ClickService
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.TAG
import dev.todor.fassistantclick.script.Screen
import dev.todor.fassistantclick.script.Store
import dev.todor.fassistantclick.script.replaceText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The account signed in on this phone, and keeping its scripts in step with the cloud. Nothing
 * leaves the phone until somebody signs in.
 *
 * Syncs after each save, whenever the scripts are about to be looked at, and every few minutes
 * while the accessibility service is on.
 */
object Cloud {
    private const val PREFS = "cloud"
    private const val KEY_UID = "uid"
    private const val KEY_EMAIL = "email"
    private const val KEY_TOKEN = "refreshToken"
    private const val KEY_SPACES = "spaces"
    private const val STATE_FILE = "cloud.json"

    /** Long enough that typing a number in the app is one change and not one per digit. */
    private const val SETTLE_MS = 3_000L
    private const val EVERY_MS = 5 * 60_000L

    private val firebase = Firebase(BuildConfig.FIREBASE_PROJECT, BuildConfig.FIREBASE_API_KEY)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val queued = AtomicBoolean()
    private var soon: Runnable? = null
    private var regular: Runnable? = null

    /** Kept between syncs, because it holds a key that is good for an hour. Worker thread only. */
    private var files: Pair<Account, CloudFiles>? = null

    /** What the last sync came to, in words. Null before the first one. */
    var status: String? = null
        private set

    /** The app screen on show, told when a sync changes a file here, and again when it ends. */
    var watcher: ((filesChanged: Boolean) -> Unit)? = null

    /** False for a build that names no Firebase project. */
    val available: Boolean get() = BuildConfig.FIREBASE_PROJECT.isNotEmpty()

    fun email(context: Context): String? = prefs(context).getString(KEY_EMAIL, null)

    fun signedIn(context: Context) = email(context) != null

    /** As of the last sync, so they can be shown without a connection. */
    fun spaces(context: Context): List<Space> {
        val saved = JSONArray(prefs(context).getString(KEY_SPACES, null) ?: return emptyList())
        return (0 until saved.length()).map { saved.getJSONObject(it) }
            .map { Space(it.getString("id"), it.getString("name"), it.optString("code").ifEmpty { null }) }
    }

    /** [done] gets a problem to show, or null once signed in. */
    fun signIn(context: Context, email: String, password: String, newAccount: Boolean, done: (String?) -> Unit) {
        val app = context.applicationContext
        val request = { if (newAccount) firebase.signUp(email, password) else firebase.signIn(email, password) }
        inBackground(app, request) { account, problem ->
            if (account != null) {
                stateFile(app).delete()
                prefs(app).edit()
                    .putString(KEY_UID, account.uid)
                    .putString(KEY_EMAIL, account.email)
                    .putString(KEY_TOKEN, account.refreshToken)
                    .apply()
                sync(app)
            }
            done(problem)
        }
    }

    fun sendPasswordReset(context: Context, email: String, done: (String?) -> Unit) {
        inBackground(context.applicationContext, { firebase.sendPasswordReset(email) }) { _, problem -> done(problem) }
    }

    /**
     * Scripts that stay behind turn personal, for whoever signs in next. Otherwise only the ones
     * that are safely in the cloud are removed.
     */
    fun signOut(context: Context, keepScripts: Boolean) {
        val synced = readState(context).files
        val loaded = Store.loadedId(context)
        Store.shared(context).forEach { (path, text) ->
            if (keepScripts) {
                Store.writeShared(context, path.copy(place = Path.PERSONAL), text)
            } else if (synced[path]?.text == text) {
                Store.writeShared(context, path, null)
            }
        }
        stateFile(context).delete()
        prefs(context).edit().clear().apply()
        status = null
        // Only when the panel's script was removed, so that unsaved edits to a kept one survive.
        if (Store.loadedId(context) != loaded) ClickService.instance?.refresh()
    }

    /** Does [work] on the account's spaces, then syncs so that the result shows here. */
    fun <T> withSpaces(context: Context, work: (CloudFiles) -> T, done: (T?, String?) -> Unit) {
        val app = context.applicationContext
        val account = account(app) ?: return
        inBackground(app, { work(files(account)) }) { result, problem ->
            if (problem == null) sync(app)
            done(result, problem)
        }
    }

    fun syncSoon(context: Context) {
        val app = context.applicationContext
        soon?.let { main.removeCallbacks(it) }
        soon = Runnable { sync(app) }.also { main.postDelayed(it, SETTLE_MS) }
    }

    fun syncRegularly(context: Context) {
        val app = context.applicationContext
        stopSyncingRegularly()
        regular = object : Runnable {
            override fun run() {
                sync(app)
                main.postDelayed(this, EVERY_MS)
            }
        }.also { main.post(it) }
    }

    fun stopSyncingRegularly() {
        regular?.let { main.removeCallbacks(it) }
        regular = null
    }

    fun sync(context: Context) {
        val app = context.applicationContext
        if (!signedIn(app) || !queued.compareAndSet(false, true)) return
        worker.execute {
            queued.set(false)
            // Read here and not before, so a sync that waited its turn never uses an old account.
            val account = account(app) ?: return@execute
            val cloud = files(account)
            val phone = PhoneFiles(app, account)
            val outcome = try {
                val state = phone.state()
                val merge = Merge(Screen.of(app), Store::newId) { app.getString(R.string.cloud_copy_name, it) }
                Sync(cloud, phone, merge, state) { phone.remember(state) }.run()
                app.getString(R.string.cloud_synced, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()))
            } catch (failure: Exception) {
                Log.w(TAG, "sync failed", failure)
                app.getString(R.string.cloud_failed, explain(app, failure))
            }
            main.post {
                if (account(app) != account) return@post
                status = outcome
                saveSpaces(app, cloud.spaces)
                watcher?.invoke(false)
                ClickService.instance?.onSynced()
            }
        }
    }

    private fun <T> inBackground(context: Context, work: () -> T, done: (T?, String?) -> Unit) {
        worker.execute {
            var result: T? = null
            val problem = try {
                result = work()
                null
            } catch (failure: Exception) {
                Log.w(TAG, "cloud request failed", failure)
                explain(context, failure)
            }
            main.post { done(result, problem) }
        }
    }

    private fun files(account: Account): CloudFiles {
        files?.let { (owner, kept) -> if (owner == account) return kept }
        return CloudFiles(account, firebase.store(account)).also { files = account to it }
    }

    private fun account(context: Context): Account? = prefs(context).run {
        Account(
            uid = getString(KEY_UID, null) ?: return null,
            email = getString(KEY_EMAIL, null) ?: return null,
            refreshToken = getString(KEY_TOKEN, null) ?: return null,
        )
    }

    private fun saveSpaces(context: Context, spaces: List<Space>) {
        val saved = JSONArray(spaces.map { JSONObject().put("id", it.id).put("name", it.name).put("code", it.code) })
        prefs(context).edit().putString(KEY_SPACES, saved.toString()).apply()
    }

    private fun explain(context: Context, failure: Exception): String = when (failure) {
        is Firebase.Refused -> when (failure.reason) {
            "EMAIL_EXISTS" -> context.getString(R.string.cloud_email_taken)
            "INVALID_EMAIL", "MISSING_EMAIL" -> context.getString(R.string.cloud_bad_email)
            "WEAK_PASSWORD", "MISSING_PASSWORD" -> context.getString(R.string.cloud_weak_password)
            "INVALID_LOGIN_CREDENTIALS", "INVALID_PASSWORD", "EMAIL_NOT_FOUND" ->
                context.getString(R.string.cloud_bad_login)
            "TOKEN_EXPIRED", "INVALID_REFRESH_TOKEN", "USER_NOT_FOUND", "USER_DISABLED" ->
                context.getString(R.string.cloud_signed_out)
            "TOO_MANY_ATTEMPTS_TRY_LATER", "RESOURCE_EXHAUSTED" -> context.getString(R.string.cloud_too_many)
            "PERMISSION_DENIED" -> context.getString(R.string.cloud_no_access)
            else -> context.getString(R.string.cloud_refused, failure.message)
        }
        is Sync.Stale -> context.getString(R.string.cloud_busy)
        is IOException -> context.getString(R.string.cloud_offline)
        else -> failure.message ?: failure.javaClass.simpleName
    }

    private fun readState(context: Context): Sync.State {
        val file = stateFile(context)
        val state = Sync.State()
        if (!file.isFile) return state
        return try {
            val json = JSONObject(file.readText())
            val agreed = json.getJSONObject("files")
            agreed.keys().forEach { key ->
                val on = agreed.getJSONObject(key)
                val path = Path(key.substringBefore('/'), key.substringAfter('/'))
                state.files[path] = Sync.Agreed(on.getString("version"), on.getString("text"))
            }
            val stamps = json.getJSONObject("stamps")
            stamps.keys().forEach { state.stamps[it] = stamps.getString(it) }
            state
        } catch (problem: Exception) {
            // Starting over is safe: with nothing agreed, no missing file counts as deleted.
            Log.w(TAG, "could not read $STATE_FILE", problem)
            Sync.State()
        }
    }

    private fun writeState(context: Context, state: Sync.State) {
        val agreed = JSONObject()
        state.files.forEach { (path, on) ->
            agreed.put("${path.place}/${path.name}", JSONObject().put("version", on.version).put("text", on.text))
        }
        val stamps = JSONObject()
        state.stamps.forEach { (place, stamp) -> stamps.put(place, stamp) }
        stateFile(context).replaceText(JSONObject().put("files", agreed).put("stamps", stamps).toString())
    }

    private fun stateFile(context: Context) = File(context.filesDir, STATE_FILE)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * This phone's side of a sync. Touches the files on the main thread only, where every edit in
     * the app and panel happens too, and stops the sync if the account has signed out meanwhile.
     */
    private class PhoneFiles(private val context: Context, private val account: Account) : Sync.Local {

        fun state(): Sync.State = onMain { readState(context) }

        fun remember(state: Sync.State) = onMain { writeState(context, state) }

        override fun files(): Map<Path, String> = onMain { Store.shared(context) }

        override fun write(path: Path, expected: String?, text: String?) = change(path, expected, path, text)

        override fun move(from: Path, expected: String, to: Path, text: String) = change(from, expected, to, text)

        private fun change(from: Path, expected: String?, to: Path, text: String?): Boolean = onMain {
            val service = ClickService.instance
            val loaded = !to.isGroup && to.id == Store.loadedId(context)
            val free = !(loaded && service?.editing == true) && Store.shared(context)[from] == expected
            if (free) {
                Store.writeShared(context, to, text)
                // At once, or an edit made on the old version would undo the one that just arrived.
                if (loaded) service?.refresh()
                watcher?.invoke(true)
            }
            free
        }

        private fun <T> onMain(work: () -> T): T {
            val task = FutureTask {
                check(account(context) == account) { "signed out" }
                work()
            }
            main.post(task)
            return try {
                task.get()
            } catch (failure: ExecutionException) {
                throw failure.cause as? Exception ?: failure
            }
        }
    }
}
