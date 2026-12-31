package dev.todor.fassistantclick.share

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.todor.fassistantclick.ClickService
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.TAG
import dev.todor.fassistantclick.script.Screen
import dev.todor.fassistantclick.script.Store
import dev.todor.fassistantclick.script.replaceText
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The scripts every connected phone shares. Off until a repository and its key are entered.
 *
 * Runs after each save, whenever the scripts are about to be looked at, and every few minutes
 * while the accessibility service is on.
 */
object Space {
    private const val PREFS = "space"
    private const val KEY_REPO = "repo"
    private const val KEY_KEY = "key"
    private const val AGREED_FILE = "space.json"

    /** Long enough that typing a number in the app is one change and not one per digit. */
    private const val SETTLE_MS = 3_000L
    private const val EVERY_MS = 5 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val queued = AtomicBoolean()
    private var soon: Runnable? = null
    private var regular: Runnable? = null

    /** What the last sync came to, in words. Null before the first one. */
    var status: String? = null
        private set

    /** The app screen on show, told when a sync changes a file here, and again when it ends. */
    var watcher: ((filesChanged: Boolean) -> Unit)? = null

    fun repo(context: Context): String? = prefs(context).getString(KEY_REPO, null)

    fun connected(context: Context) = repo(context) != null

    /** [done] gets a problem to show, or null once connected. */
    fun connect(context: Context, repo: String, key: String, done: (String?) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val problem = try {
                if (GitHubRepo(repo, key).isPrivate()) null else app.getString(R.string.space_public)
            } catch (failure: Exception) {
                explain(app, failure)
            }
            main.post {
                if (problem == null) {
                    File(app.filesDir, AGREED_FILE).delete()
                    prefs(app).edit().putString(KEY_REPO, repo).putString(KEY_KEY, key).apply()
                    sync(app)
                }
                done(problem)
            }
        }
    }

    /** The scripts stay on this phone and in the space. They only stop following each other. */
    fun disconnect(context: Context) {
        prefs(context).edit().clear().apply()
        status = null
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
        if (!connected(app) || !queued.compareAndSet(false, true)) return
        worker.execute {
            queued.set(false)
            // Read here and not before, so a sync that waited its turn never uses a space just left.
            val repo = repo(app) ?: return@execute
            val key = prefs(app).getString(KEY_KEY, null) ?: return@execute
            val agreed = readAgreed(app)
            val sync = Sync(
                remote = GitHubRepo(repo, key),
                local = Files(app),
                merge = Merge(Screen.of(app), Store::newId) { app.getString(R.string.space_copy_name, it) },
                agreed = agreed,
                onAgreed = { if (repo(app) == repo) writeAgreed(app, agreed) },
            )
            val outcome = try {
                sync.run()
                app.getString(R.string.space_synced, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()))
            } catch (failure: Exception) {
                Log.w(TAG, "sync failed", failure)
                app.getString(R.string.space_failed, explain(app, failure))
            }
            main.post {
                if (repo(app) == repo) status = outcome
                watcher?.invoke(false)
                ClickService.instance?.onSynced()
            }
        }
    }

    private fun explain(context: Context, failure: Exception): String = when {
        failure is GitHubRepo.Refused && failure.code == 401 -> context.getString(R.string.space_bad_key)
        failure is GitHubRepo.Refused && failure.code == 403 -> context.getString(R.string.space_no_access)
        failure is GitHubRepo.Refused && failure.code == 404 -> context.getString(R.string.space_not_found)
        failure is Sync.Stale -> context.getString(R.string.space_busy)
        failure is IOException -> context.getString(R.string.space_offline)
        else -> failure.message ?: failure.javaClass.simpleName
    }

    private fun readAgreed(context: Context): MutableMap<String, Sync.Agreed> {
        val file = File(context.filesDir, AGREED_FILE)
        if (!file.isFile) return mutableMapOf()
        return try {
            val json = JSONObject(file.readText())
            json.keys().asSequence().associateWithTo(mutableMapOf()) { path ->
                json.getJSONObject(path).let { Sync.Agreed(it.getString("version"), it.getString("text")) }
            }
        } catch (problem: Exception) {
            // Starting over is safe: with nothing agreed, no missing file counts as deleted.
            Log.w(TAG, "could not read $AGREED_FILE", problem)
            mutableMapOf()
        }
    }

    private fun writeAgreed(context: Context, agreed: Map<String, Sync.Agreed>) {
        val json = JSONObject()
        agreed.forEach { (path, on) -> json.put(path, JSONObject().put("version", on.version).put("text", on.text)) }
        File(context.filesDir, AGREED_FILE).replaceText(json.toString())
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Touches the files on the main thread only, where every edit in the app and panel happens too. */
    private class Files(private val context: Context) : Sync.Local {

        override fun files(): Map<String, String> = onMain { Store.shared(context) }

        override fun write(path: String, expected: String?, text: String?): Boolean = onMain {
            val service = ClickService.instance
            val loaded = path == Store.sharedPath(Store.loadedId(context))
            val free = !(loaded && service?.editing == true) && Store.shared(context)[path] == expected
            if (free) {
                Store.writeShared(context, path, text)
                // At once, or an edit made on the old version would undo the one that just arrived.
                if (loaded) service?.refresh()
                watcher?.invoke(true)
            }
            free
        }

        private fun <T> onMain(work: () -> T): T = FutureTask(work).also { main.post(it) }.get()
    }
}
