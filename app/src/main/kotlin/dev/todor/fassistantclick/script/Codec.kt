package dev.todor.fassistantclick.script

import org.json.JSONArray
import org.json.JSONObject

/**
 * Scripts and groups as text, the same on disk and in the cloud except for [onDisk]'s addition.
 *
 * Reading a text and writing it back has to give the same text, on any phone. The sync compares
 * texts to see what changed, so a difference here would look like an edit nobody made.
 */
object Codec {
    private const val SPACE = "space"

    /** Notes which [space] the text belongs to. In the cloud its place already says so. */
    fun onDisk(text: String, space: String?): String =
        if (space == null) text else JSONObject(text).put(SPACE, space).toString()

    fun encode(script: Script, screen: Screen): String = JSONObject().apply {
        put("id", script.id)
        put("name", script.name)
        put("repeats", script.repeats)
        put("countdownMs", script.countdownMs)
        put("createdAt", script.createdAt)
        put("steps", JSONArray().apply {
            script.steps.forEach { step ->
                put(JSONObject().apply {
                    put("id", step.id)
                    put("kind", step.kind.name)
                    put("durationMs", step.durationMs)
                    put("delayMs", step.delayMs)
                    put("fingers", step.fingers)
                    put("repetitions", step.repetitions)
                    put("randomise", step.randomise)
                    if (step.packageName != null) put("packageName", step.packageName)
                    put("name", step.name)
                    put("placements", placements(step, screen))
                })
            }
        })
    }.toString()

    /** A guess is left out, so it keeps following the screen it was worked out from. */
    private fun placements(step: Step, screen: Screen): JSONArray {
        val untouched = step.points.isEmpty() || step.points == step.guess
        val all = if (untouched) step.placements else step.placements + (screen.key to step.points)
        val usable = all.filterValues { if (step.kind.touch) it.size == step.requiredPoints else it.isNotEmpty() }
        return JSONArray().apply {
            usable.toSortedMap().forEach { (key, points) ->
                put(JSONObject().apply {
                    put("screen", key)
                    put("points", JSONArray().apply {
                        points.forEach { point ->
                            put(JSONObject().apply {
                                put("x", point.x.toDouble())
                                put("y", point.y.toDouble())
                            })
                        }
                    })
                })
            }
        }
    }

    fun script(text: String, screen: Screen): Script {
        val json = JSONObject(text)
        val steps = objects(json.optJSONArray("steps"))
        val placements = steps.map { step ->
            // Before scripts were shared, a step held only this phone's points.
            val own = points(step.optJSONArray("points"))
            if (own.isNotEmpty()) {
                mapOf(screen.key to own)
            } else {
                objects(step.optJSONArray("placements"))
                    .associate { it.getString("screen") to points(it.optJSONArray("points")) }
            }
        }
        return Script(
            id = json.getString("id"),
            name = json.getString("name"),
            repeats = json.optInt("repeats", 1),
            countdownMs = json.optLong("countdownMs", 3_000L),
            createdAt = json.optLong("createdAt", 0L),
            space = json.optString(SPACE).ifEmpty { null },
            steps = steps.mapIndexed { index, step ->
                val placed = placements[index]
                val guess = if (screen.key in placed) emptyList() else guess(index, placements, screen)
                Step(
                    id = step.optString("id").ifEmpty { "s$index" },
                    kind = kindOf(step.optString("kind")),
                    durationMs = step.optLong("durationMs", 60L),
                    delayMs = step.optLong("delayMs", 300L),
                    fingers = step.optInt("fingers", 2),
                    repetitions = step.optInt("repetitions", 1).coerceAtLeast(1),
                    randomise = step.optBoolean("randomise", true),
                    packageName = step.optString("packageName").ifEmpty { null },
                    name = step.optString("name"),
                    placements = placed,
                    guess = guess,
                    points = placed[screen.key] ?: guess,
                )
            },
        )
    }

    /**
     * One step's points, carried over from the most similar screen that has them. A point further
     * across than that screen is wide means the script was made with the phone on its side, which
     * is judged from every step at once so that they all turn the same way.
     */
    private fun guess(index: Int, placements: List<Map<String, List<Pt>>>, screen: Screen): List<Pt> {
        val from = screen.closest(placements[index].keys) ?: return emptyList()
        val landscape = placements.any { step -> step[from.key].orEmpty().any { it.x > from.short } }
        return placements[index].getValue(from.key).map { screen.scaled(it, from, landscape) }
    }

    fun encode(group: Group): String = JSONObject().apply {
        put("id", group.id)
        put("name", group.name)
        put("scriptIds", JSONArray(group.scriptIds))
        put("startOver", group.startOver)
        put("createdAt", group.createdAt)
    }.toString()

    fun group(text: String): Group {
        val json = JSONObject(text)
        val ids = json.optJSONArray("scriptIds") ?: JSONArray()
        return Group(
            id = json.getString("id"),
            name = json.getString("name"),
            scriptIds = (0 until ids.length()).map { ids.getString(it) },
            startOver = json.optBoolean("startOver", true),
            createdAt = json.optLong("createdAt", 0L),
            space = json.optString(SPACE).ifEmpty { null },
        )
    }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getJSONObject(it) }

    private fun points(array: JSONArray?) =
        objects(array).map { Pt(it.getDouble("x").toFloat(), it.getDouble("y").toFloat()) }

    /** A kind this build no longer has, such as the old pinches, becomes a tap to place again. */
    private fun kindOf(name: String) =
        Kind.entries.firstOrNull { it.name == name } ?: Kind.TAP
}
