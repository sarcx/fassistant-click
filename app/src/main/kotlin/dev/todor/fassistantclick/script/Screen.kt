package dev.todor.fassistantclick.script

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.math.abs

/** A phone's screen in pixels, the same whichever way round the phone is held. */
data class Screen(val short: Int, val long: Int) {
    val key: String get() = "${short}x$long"

    /** Which of [keys] has the shape most like this one, and so the best guess at positions here. */
    fun closest(keys: Set<String>): Screen? =
        keys.mapNotNull { parse(it) }.minByOrNull { abs(it.long.toFloat() / it.short - long.toFloat() / short) }

    /** Moves [point] from [other]'s pixels to this screen's. */
    fun scaled(point: Pt, other: Screen, landscape: Boolean): Pt {
        val alongShort = short.toFloat() / other.short
        val alongLong = long.toFloat() / other.long
        return if (landscape) {
            Pt(point.x * alongLong, point.y * alongShort)
        } else {
            Pt(point.x * alongShort, point.y * alongLong)
        }
    }

    companion object {
        /** The application's own context, because an activity can be given less than the whole screen. */
        @Suppress("DEPRECATION")
        fun of(context: Context): Screen {
            val size = DisplayMetrics()
            context.applicationContext.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(size)
            return Screen(minOf(size.widthPixels, size.heightPixels), maxOf(size.widthPixels, size.heightPixels))
        }

        private fun parse(key: String): Screen? {
            val sides = key.split("x").mapNotNull { it.toIntOrNull() }.filter { it > 0 }
            return if (sides.size == 2) Screen(sides[0], sides[1]) else null
        }
    }
}
