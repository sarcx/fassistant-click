package dev.todor.fassistantclick.script

import dev.todor.fassistantclick.R

/**
 * Every step the app can run, and how many points on the screen each one needs.
 *
 * [fixedPoints] of 0 means the count is not fixed — [Step.fingers] decides it. [OPEN_APP] is the
 * one kind that touches nothing, so it needs no points at all.
 */
enum class Kind(val labelRes: Int, val fixedPoints: Int, val defaultDurationMs: Long) {
    TAP(R.string.kind_tap, 1, 60L),
    SWIPE(R.string.kind_swipe, 2, 300L),
    CURVE(R.string.kind_curve, 3, 400L),
    MULTI_TAP(R.string.kind_multi_tap, 0, 60L),
    OPEN_APP(R.string.kind_open_app, 0, 0L),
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
    val randomise: Boolean = false,
    /** The app an [Kind.OPEN_APP] step brings to the front. */
    val packageName: String? = null,
) {
    val requiredPoints: Int get() = when (kind) {
        Kind.OPEN_APP -> 0
        Kind.MULTI_TAP -> fingers
        else -> kind.fixedPoints
    }

    /** How many fingers the phone has to put down at once for this step. */
    val strokeCount: Int get() = when (kind) {
        Kind.OPEN_APP -> 0
        Kind.MULTI_TAP -> fingers
        else -> 1
    }

    /**
     * Ready to run. An open-app step keeps the point of the tap it was made from, but only as a
     * handle to tap on screen, so what it needs is an app.
     */
    val placed: Boolean get() = if (kind == Kind.OPEN_APP) packageName != null else points.size == requiredPoints

    /**
     * Keeps [points] and [fingers] consistent with a newly chosen [kind], because a swipe's two
     * points are not a curve's three and a stale list would silently produce the wrong gesture.
     */
    fun withKind(newKind: Kind): Step {
        val duration = if (durationMs == kind.defaultDurationMs) newKind.defaultDurationMs else durationMs
        val kept = when (newKind) {
            kind -> points
            Kind.OPEN_APP -> points.take(1)
            else -> emptyList()
        }
        // An app takes a moment to come up, and the next step would otherwise tap the old screen.
        val delay = if (newKind == Kind.OPEN_APP) delayMs.coerceAtLeast(2_000L) else delayMs
        return copy(kind = newKind, points = kept, durationMs = duration, delayMs = delay)
    }
}

data class Script(
    val id: String,
    val name: String,
    val steps: List<Step> = emptyList(),
    /** Passes over [steps]. Zero means keep going until stopped. */
    val repeats: Int = 1,
    val countdownMs: Long = 3_000L,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val forever: Boolean get() = repeats <= 0

    fun replacingStep(index: Int, step: Step) = copy(steps = steps.toMutableList().also { it[index] = step })
}
