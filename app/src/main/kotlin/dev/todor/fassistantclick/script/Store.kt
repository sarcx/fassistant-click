package dev.todor.fassistantclick.script

import android.content.Context
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import dev.todor.fassistantclick.TAG
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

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
            ?.mapNotNull { file -> parse(file) { fromJson(context, it) } }
            ?.sortedBy { it.createdAt }
            .orEmpty()

    fun find(context: Context, id: String?): Script? {
        if (id == null) return null
        return parse(File(directory(context), "$id.json")) { fromJson(context, it) }
    }

    fun save(context: Context, script: Script) {
        File(directory(context), "${script.id}.json").writeText(toJson(script).toString())
    }

    fun delete(context: Context, id: String) {
        File(directory(context), "$id.json").delete()
        if (loadedId(context) == id) setLoadedId(context, null)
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
            ?.mapNotNull { parse(it, ::groupFromJson) }
            ?.sortedBy { it.createdAt }
            .orEmpty()

    fun findGroup(context: Context, id: String): Group? =
        parse(File(groupDirectory(context), "$id.json"), ::groupFromJson)

    fun saveGroup(context: Context, group: Group) {
        File(groupDirectory(context), "${group.id}.json").writeText(
            JSONObject().apply {
                put("id", group.id)
                put("name", group.name)
                put("scriptIds", JSONArray(group.scriptIds))
                put("startOver", group.startOver)
                put("createdAt", group.createdAt)
            }.toString()
        )
    }

    fun deleteGroup(context: Context, id: String) {
        File(groupDirectory(context), "$id.json").delete()
    }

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

    private fun <T> parse(file: File, from: (JSONObject) -> T): T? {
        if (!file.isFile) return null
        return try {
            from(JSONObject(file.readText()))
        } catch (problem: Exception) {
            // A script we cannot parse is a script the user has lost; say so in the log rather
            // than crashing the screen that lists them.
            Log.w(TAG, "could not read ${file.name}", problem)
            null
        }
    }

    private fun toJson(script: Script) = JSONObject().apply {
        put("id", script.id)
        put("name", script.name)
        put("repeats", script.repeats)
        put("countdownMs", script.countdownMs)
        put("createdAt", script.createdAt)
        put("steps", JSONArray().apply {
            script.steps.forEach { step ->
                put(JSONObject().apply {
                    put("kind", step.kind.name)
                    put("durationMs", step.durationMs)
                    put("delayMs", step.delayMs)
                    put("fingers", step.fingers)
                    put("repetitions", step.repetitions)
                    put("randomise", step.randomise)
                    put("packageName", step.packageName)
                    put("name", step.name)
                    put("points", JSONArray().apply {
                        step.points.forEach { point ->
                            put(JSONObject().apply {
                                put("x", point.x.toDouble())
                                put("y", point.y.toDouble())
                            })
                        }
                    })
                })
            }
        })
    }

    private fun fromJson(context: Context, json: JSONObject): Script {
        val steps = json.optJSONArray("steps") ?: JSONArray()
        return Script(
            id = json.getString("id"),
            name = json.getString("name"),
            repeats = json.optInt("repeats", 1),
            countdownMs = json.optLong("countdownMs", 3_000L),
            createdAt = json.optLong("createdAt", 0L),
            steps = (0 until steps.length()).map { index ->
                val step = steps.getJSONObject(index)
                val points = step.optJSONArray("points") ?: pointsFrom0120(context, step)
                Step(
                    kind = kindOf(step.optString("kind")),
                    durationMs = step.optLong("durationMs", 60L),
                    delayMs = step.optLong("delayMs", 300L),
                    fingers = step.optInt("fingers", 2),
                    repetitions = step.optInt("repetitions", 1).coerceAtLeast(1),
                    randomise = step.optBoolean("randomise", true),
                    packageName = step.optString("packageName").ifEmpty { null },
                    name = step.optString("name"),
                    points = (0 until points.length()).map { at ->
                        val point = points.getJSONObject(at)
                        Pt(point.getDouble("x").toFloat(), point.getDouble("y").toFloat())
                    },
                )
            },
        )
    }

    /** Version 0.1.20 kept a step's points once per screen size. This picks out this phone's. */
    private fun pointsFrom0120(context: Context, step: JSONObject): JSONArray {
        val saved = step.optJSONArray("placements") ?: return JSONArray()
        val placements = (0 until saved.length()).map { saved.getJSONObject(it) }
        val size = DisplayMetrics()
        @Suppress("DEPRECATION")
        context.applicationContext.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(size)
        val sides = listOf(size.widthPixels, size.heightPixels).sorted()
        val here = placements.find { it.optString("screen") == sides.joinToString("x") }
        return (here ?: placements.firstOrNull())?.optJSONArray("points") ?: JSONArray()
    }

    private fun groupFromJson(json: JSONObject): Group {
        val ids = json.optJSONArray("scriptIds") ?: JSONArray()
        return Group(
            id = json.getString("id"),
            name = json.getString("name"),
            scriptIds = (0 until ids.length()).map { ids.getString(it) },
            startOver = json.optBoolean("startOver", true),
            createdAt = json.optLong("createdAt", 0L),
        )
    }

    /** A kind this build no longer has, such as the old pinches, becomes a tap to place again. */
    private fun kindOf(name: String) =
        Kind.entries.firstOrNull { it.name == name } ?: Kind.TAP
}
