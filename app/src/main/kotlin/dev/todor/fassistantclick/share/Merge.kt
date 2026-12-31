package dev.todor.fassistantclick.share

import dev.todor.fassistantclick.script.Codec
import dev.todor.fassistantclick.script.Pt
import dev.todor.fassistantclick.script.Screen
import dev.todor.fassistantclick.script.Script

/**
 * Puts together two versions of a file that both changed since the phones last agreed.
 *
 * Moving points on one phone never clashes with anything another phone did, which matters because
 * that is what everybody does right after a new script arrives. When both changed the steps
 * themselves there is no safe way to combine them, so the shared version stays and this phone's
 * becomes a script of its own. Nothing is lost, and a person picks.
 */
class Merge(
    private val screen: Screen,
    private val newId: () -> String,
    private val copyName: (String) -> String,
) {
    /** [copy] is the id and text of a second file to add, when the two could not be combined. */
    class Result(val text: String, val copy: Pair<String, String>? = null)

    /** The text as this phone would write it, or null when it cannot be read or is not file [id]. */
    fun tidy(path: String, text: String, id: String): String? = try {
        if (isGroup(path)) {
            Codec.group(text).takeIf { it.id == id }?.let { Codec.encode(it) }
        } else {
            Codec.script(text, screen).takeIf { it.id == id }?.let { Codec.encode(it, screen) }
        }
    } catch (_: Exception) {
        null
    }

    fun merge(path: String, base: String?, mine: String, theirs: String): Result {
        if (mine == theirs) return Result(theirs)
        if (isGroup(path)) {
            val group = Codec.group(mine)
            val copy = group.copy(id = newId(), name = copyName(group.name))
            return Result(theirs, copy.id to Codec.encode(copy))
        }

        val here = Codec.script(mine, screen)
        val there = Codec.script(theirs, screen)
        val before = base?.let { Codec.script(it, screen) }
        val chosen = when {
            withoutPoints(here) == withoutPoints(there) -> here
            before != null && withoutPoints(here) == withoutPoints(before) -> there
            before != null && withoutPoints(there) == withoutPoints(before) -> here
            else -> {
                val copy = here.copy(id = newId(), name = copyName(here.name))
                return Result(theirs, copy.id to Codec.encode(copy, screen))
            }
        }

        val hereById = here.steps.associate { it.id to it.placements }
        val thereById = there.steps.associate { it.id to it.placements }
        val beforeById = before?.steps.orEmpty().associate { it.id to it.placements }
        val steps = withoutPoints(chosen).steps.map { step ->
            val ours = hereById[step.id]
            val others = thereById[step.id]
            step.copy(
                placements = if (ours == null || others == null) {
                    ours ?: others.orEmpty()
                } else {
                    placements(beforeById[step.id].orEmpty(), ours, others)
                }
            )
        }
        return Result(Codec.encode(chosen.copy(steps = steps), screen))
    }

    /** Screen by screen, whichever side moved the points. This phone's when both did. */
    private fun placements(
        before: Map<String, List<Pt>>,
        ours: Map<String, List<Pt>>,
        others: Map<String, List<Pt>>,
    ): Map<String, List<Pt>> = (ours.keys + others.keys).mapNotNull { key ->
        (if (ours[key] == before[key]) others[key] else ours[key])?.let { key to it }
    }.toMap()

    private fun withoutPoints(script: Script) = script.copy(
        steps = script.steps.map { it.copy(points = emptyList(), placements = emptyMap(), guess = emptyList()) }
    )

    private fun isGroup(path: String) = path.startsWith("groups/")
}
