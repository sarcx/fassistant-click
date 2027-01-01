package dev.todor.fassistantclick.script

import dev.todor.fassistantclick.R
import java.util.UUID

/**
 * Every step the app can run, and how many points on the screen each one needs.
 *
 * [fixedPoints] of 0 means the count is not fixed — [Step.fingers] decides it. A kind that does
 * not [touch] the screen, such as opening an app, needs no points at all.
 */
enum class Kind(val labelRes: Int, val fixedPoints: Int, val defaultDurationMs: Long, val touch: Boolean = true) {
    TAP(R.string.kind_tap, 1, 60L),
    SWIPE(R.string.kind_swipe, 2, 300L),
    CURVE(R.string.kind_curve, 3, 400L),
    MULTI_TAP(R.string.kind_multi_tap, 0, 60L),
    OPEN_APP(R.string.kind_open_app, 0, 0L, touch = false),
    BACK(R.string.kind_back, 0, 0L, touch = false),
    HOME(R.string.kind_home, 0, 0L, touch = false),
}

/** A point in screen pixels, which is what dispatchGesture works in. */
data class Pt(val x: Float, val y: Float)

data class Step(
    val kind: Kind = Kind.TAP,
    val points: List<Pt> = emptyList(),
    val durationMs: Long = Kind.TAP.defaultDurationMs,
    val delayMs: Long = 300L,
    val fingers: Int = 2,
    /** How many times in a row the step runs before the script moves on. */
    val repetitions: Int = 1,
    /** Nudges each touch a few pixels and varies the timing, so no two runs are identical. */
    val randomise: Boolean = true,
    /** The app an [Kind.OPEN_APP] step brings to the front. */
    val packageName: String? = null,
    /** What the person calls the step. Empty when they never named it. */
    val name: String = "",
    /** Tells the step apart from its neighbours when two phones have both changed the script. */
    val id: String = UUID.randomUUID().toString().take(8),
    /** Where the points go on each kind of screen that has placed them, by [Screen.key]. */
    val placements: Map<String, List<Pt>> = emptyMap(),
    /** The [points] worked out from another screen. While they are equal, nobody has placed them here. */
    val guess: List<Pt> = emptyList(),
) {
    val requiredPoints: Int get() = when {
        !kind.touch -> 0
        kind == Kind.MULTI_TAP -> fingers
        else -> kind.fixedPoints
    }

    /** How many fingers the phone has to put down at once for this step. */
    val strokeCount: Int get() = when {
        !kind.touch -> 0
        kind == Kind.MULTI_TAP -> fingers
        else -> 1
    }

    /**
     * Ready to run. A step that does not touch the screen keeps a point only as a handle to tap on
     * screen, so it never needs placing; an open-app step needs its app instead.
     */
    val placed: Boolean get() = when {
        kind == Kind.OPEN_APP -> packageName != null
        !kind.touch -> true
        else -> points.size == requiredPoints
    }

    /**
     * Fills in missing points around the middle of a [width] by [height] screen, for dragging into
     * place from there. A tap lands dead centre. A step that already has its points is unchanged.
     */
    fun laidOut(width: Int, height: Int): Step {
        if (!kind.touch || points.size == requiredPoints) return this
        val centreX = width / 2f
        val centreY = height / 2f
        val gap = width / 5f
        val spread = when (kind) {
            Kind.SWIPE -> listOf(Pt(centreX - gap, centreY), Pt(centreX + gap, centreY))
            Kind.CURVE -> listOf(Pt(centreX - gap, centreY), Pt(centreX, centreY - gap), Pt(centreX + gap, centreY))
            else -> List(requiredPoints) { Pt(centreX + (it - (requiredPoints - 1) / 2f) * gap / 2f, centreY) }
        }
        return copy(points = spread)
    }

    /**
     * Keeps [points] and [fingers] consistent with a newly chosen [kind], because a swipe's two
     * points are not a curve's three and a stale list would silently produce the wrong gesture.
     */
    fun withKind(newKind: Kind): Step {
        val duration = if (durationMs == kind.defaultDurationMs) newKind.defaultDurationMs else durationMs
        val kept = when (newKind) {
            kind -> points
            else -> if (newKind.touch) emptyList() else points.take(1)
        }
        // A new screen takes a moment to come up, and the next step would otherwise tap the old one.
        val delay = when (newKind) {
            Kind.OPEN_APP -> delayMs.coerceAtLeast(2_000L)
            Kind.HOME -> delayMs.coerceAtLeast(1_000L)
            else -> delayMs
        }
        return copy(
            kind = newKind,
            points = kept,
            durationMs = duration,
            delayMs = delay,
            placements = if (newKind == kind) placements else emptyMap(),
        )
    }
}

data class Script(
    val id: String,
    val name: String,
    val steps: List<Step> = emptyList(),
    /** Passes over [steps]. Zero means keep going until stopped. */
    val repeats: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** The shared space it is in, or null when it is personal. */
    val space: String? = null,
) {
    val forever: Boolean get() = repeats <= 0

    fun replacingStep(index: Int, step: Step) = copy(steps = steps.toMutableList().also { it[index] = step })
}

/**
 * Scripts run one after another as a single run. A member that starts over on its own still runs
 * only once per pass here, or the scripts after it would never get a turn.
 */
data class Group(
    val id: String,
    val name: String,
    /** In running order. The same script may appear more than once. */
    val scriptIds: List<String> = emptyList(),
    /** Goes back to the first script after the last, until stopped. */
    val startOver: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    /** The shared space it is in, or null when it is personal. */
    val space: String? = null,
)
