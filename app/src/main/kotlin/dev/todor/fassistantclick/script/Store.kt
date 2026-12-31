package dev.todor.fassistantclick.script

import android.content.Context
import android.util.Log
import dev.todor.fassistantclick.TAG
import dev.todor.fassistantclick.share.Space
import java.io.File
import java.io.IOException

/**
 * Scripts as one JSON file each under `files/scripts/`. No database: the sibling repo keeps its
 * watchlist the same way, and the whole point of a sideloaded tool is that you can read its state
 * with `adb shell run-as`.
 */
object Store {
    private const val DIRECTORY = "scripts"
    private const val GROUP_DIRECTORY = "groups"
    private const val PREFS = "fclick"
    private const val KEY_LOADED = "loadedScriptId"

    fun all(context: Context): List<Script> =
        directory(context).listFiles { file -> file.extension == "json" }
            ?.mapNotNull { parse(it) { text -> Codec.script(text, Screen.of(context)) } }
            ?.sortedBy { it.createdAt }
            .orEmpty()

    fun find(context: Context, id: String?): Script? {
        if (id == null) return null
        return parse(File(directory(context), "$id.json")) { Codec.script(it, Screen.of(context)) }
    }

    fun save(context: Context, script: Script) {
        File(directory(context), "${script.id}.json").replaceText(Codec.encode(script, Screen.of(context)))
        Space.syncSoon(context)
    }

    fun delete(context: Context, id: String) {
        File(directory(context), "$id.json").delete()
        if (loadedId(context) == id) setLoadedId(context, null)
        Space.syncSoon(context)
    }

    /** [copyOf] makes this a duplicate: same steps and timings, new id and name. */
    fun create(context: Context, name: String, copyOf: Script? = null): Script {
        val script = Script(
            id = newId(),
            name = name,
            steps = copyOf?.steps.orEmpty(),
            repeats = copyOf?.repeats ?: 0,
            countdownMs = copyOf?.countdownMs ?: 3_000L,
        )
        save(context, script)
        return script
    }

    fun allGroups(context: Context): List<Group> =
        groupDirectory(context).listFiles { file -> file.extension == "json" }
            ?.mapNotNull { parse(it, Codec::group) }
            ?.sortedBy { it.createdAt }
            .orEmpty()

    fun findGroup(context: Context, id: String): Group? =
        parse(File(groupDirectory(context), "$id.json"), Codec::group)

    fun saveGroup(context: Context, group: Group) {
        File(groupDirectory(context), "${group.id}.json").replaceText(Codec.encode(group))
        Space.syncSoon(context)
    }

    fun deleteGroup(context: Context, id: String) {
        File(groupDirectory(context), "$id.json").delete()
        Space.syncSoon(context)
    }

    /** Every script and group as the text that is shared, by its path in the shared space. */
    fun shared(context: Context): Map<String, String> =
        all(context).associate { sharedPath(it.id) to Codec.encode(it, Screen.of(context)) } +
            allGroups(context).associate { "$GROUP_DIRECTORY/${it.id}.json" to Codec.encode(it) }

    /** Takes over a file from the shared space, or its deletion when [text] is null. */
    fun writeShared(context: Context, path: String, text: String?) {
        val file = File(context.filesDir, path)
        if (text != null) {
            file.parentFile?.mkdirs()
            file.replaceText(text)
            return
        }
        file.delete()
        if (path == sharedPath(loadedId(context))) setLoadedId(context, null)
    }

    fun sharedPath(scriptId: String?) = "$DIRECTORY/$scriptId.json"

    fun loadedId(context: Context): String? =
        prefs(context).getString(KEY_LOADED, null)

    fun setLoadedId(context: Context, id: String?) {
        prefs(context).edit().apply {
            if (id == null) remove(KEY_LOADED) else putString(KEY_LOADED, id)
        }.apply()
    }

    fun loaded(context: Context): Script? = find(context, loadedId(context))

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun directory(context: Context) =
        File(context.filesDir, DIRECTORY).apply { mkdirs() }

    private fun groupDirectory(context: Context) =
        File(context.filesDir, GROUP_DIRECTORY).apply { mkdirs() }

    fun newId() =
        System.currentTimeMillis().toString(36) + "-" + (0..0xFFFF).random().toString(16)

    private fun <T> parse(file: File, from: (String) -> T): T? {
        if (!file.isFile) return null
        return try {
            from(file.readText())
        } catch (problem: Exception) {
            // A script we cannot parse is a script the user has lost; say so in the log rather
            // than crashing the screen that lists them.
            Log.w(TAG, "could not read ${file.name}", problem)
            null
        }
    }
}

/** All or nothing. A half-written script cannot be read, and to a sync that looks like a deletion. */
internal fun File.replaceText(text: String) {
    val fresh = File("$path.new")
    fresh.writeText(text)
    if (!fresh.renameTo(this)) throw IOException("could not replace $name")
}
