package dev.todor.fassistantclick.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.script.Apps
import dev.todor.fassistantclick.script.Kind
import dev.todor.fassistantclick.script.Script
import dev.todor.fassistantclick.script.Step
import dev.todor.fassistantclick.ui.dpf

/**
 * Every step of the panel's script in order, opened from the panel's gear. Tapping a step opens
 * its settings on top of the list; dragging its handle moves it, and ▶ runs the script from it.
 * A tick at the top makes the script start over each time it reaches its end.
 *
 * The list stays open while a step is edited, and [update] redraws it after every change, so it
 * always shows the script as it is on screen.
 */
internal class StepList(
    private val context: Context,
    private val onEdit: (Int) -> Unit,
    private val onMove: (from: Int, to: Int) -> Unit,
    private val onStartFrom: (Int) -> Unit,
    private val onStartOver: (Boolean) -> Unit,
    private val onOpenApp: () -> Unit,
    onClosed: () -> Unit,
) {
    private val dialog = OverlayDialog(context, onClosed)
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun show(script: Script?) {
        fill(script)
        // The rows are kept between openings, and still belong to the last card that held them.
        (rows.parent as? ViewGroup)?.removeView(rows)
        dialog.show(
            title = script?.name ?: context.getString(R.string.step_list_title),
            body = rows,
            buttons = listOf(
                context.overlayPill(context.getString(R.string.step_list_open_app), 1f) { onOpenApp() },
                dialog.spacer(),
                context.overlayPill(context.getString(R.string.common_close), 1f) { close() }
                    .apply { setTextColor(OVERLAY_ACCENT) },
            ),
        )
    }

    fun update(script: Script?) {
        if (dialog.showing) fill(script)
    }

    val showing: Boolean get() = dialog.showing

    fun close() = dialog.close()

    private fun fill(script: Script?) {
        rows.removeAllViews()
        if (script != null) {
            rows.addView(
                CheckBox(context).apply {
                    text = context.getString(R.string.step_list_start_over)
                    setTextColor(OVERLAY_INK)
                    textSize = 15f
                    buttonTintList = ColorStateList.valueOf(OVERLAY_ACCENT)
                    isChecked = script.forever
                    setOnCheckedChangeListener { _, checked -> onStartOver(checked) }
                }
            )
        }
        val steps = script?.steps.orEmpty()
        val stepRows = mutableListOf<View>()
        if (steps.isEmpty()) {
            rows.addView(
                TextView(context).apply {
                    text = context.getString(R.string.step_list_empty)
                    setTextColor(OVERLAY_INK)
                    alpha = 0.7f
                    setPadding(0, context.dpf(8f), 0, context.dpf(8f))
                }
            )
            return
        }
        steps.forEachIndexed { index, step ->
            rows.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, context.dpf(4f), 0, context.dpf(4f))
                    addView(
                        LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            isClickable = true
                            setOnClickListener { onEdit(index) }
                            setPadding(0, context.dpf(6f), 0, context.dpf(6f))
                            addView(
                                TextView(context).apply {
                                    text = context.getString(
                                        R.string.editor_step_line,
                                        index + 1,
                                        step.name.ifEmpty { describe(step) },
                                    )
                                    setTextColor(OVERLAY_INK)
                                    textSize = 16f
                                }
                            )
                            addView(
                                TextView(context).apply {
                                    text = if (step.name.isEmpty()) {
                                        context.getString(R.string.step_list_wait, step.delayMs)
                                    } else {
                                        context.getString(R.string.step_list_kind_wait, describe(step), step.delayMs)
                                    }
                                    setTextColor(OVERLAY_INK)
                                    alpha = 0.6f
                                    textSize = 12f
                                }
                            )
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    addView(
                        context.overlayPill("\u25B6\uFE0E", 1.2f) { onStartFrom(index) }.apply {
                            contentDescription = context.getString(R.string.step_list_start_here)
                            setTextColor(OVERLAY_ACCENT)
                        }
                    )
                    addView(
                        TextView(context).apply {
                            text = "\u2630"
                            textSize = 20f
                            setTextColor(OVERLAY_INK)
                            alpha = 0.7f
                            gravity = Gravity.CENTER
                            contentDescription = context.getString(R.string.step_list_drag)
                            minimumWidth = context.dpf(44f)
                            minimumHeight = context.dpf(44f)
                            attachDragging(this, index, stepRows)
                        }
                    )
                }.also { stepRows += it }
            )
        }
    }

    private fun describe(step: Step): String {
        val kind = context.getString(step.kind.labelRes)
        val app = step.packageName
        return if (step.kind == Kind.OPEN_APP && app != null) "$kind: ${Apps.label(context, app)}" else kind
    }

    /**
     * Moves the row with the finger. The rows it passes slide out of its way, so the gap shows where
     * it will land, and letting go moves the step there. Held near the top or bottom of a list too
     * long for the screen, it scrolls the list.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragging(handle: View, from: Int, stepRows: List<View>) {
        var downY = 0f
        var fingerY = 0f
        var downScroll = 0
        var target = from

        fun scroller() = generateSequence(handle.parent) { it.parent }.filterIsInstance<ScrollView>().first()

        fun follow() {
            val row = stepRows[from]
            row.translationY = (fingerY - downY + scroller().scrollY - downScroll).coerceIn(
                (stepRows.first().top - row.top).toFloat(),
                (stepRows.last().top - row.top).toFloat(),
            )
            val middle = row.top + row.height / 2f + row.translationY
            target = stepRows.indexOfFirst { middle < it.bottom }
            stepRows.forEachIndexed { at, other ->
                if (at == from) return@forEachIndexed
                other.translationY = when {
                    at in (from + 1)..target -> -row.height.toFloat()
                    at in target until from -> row.height.toFloat()
                    else -> 0f
                }
            }
        }

        val scrollAtEdge = object : Runnable {
            override fun run() {
                val scroller = scroller()
                val top = IntArray(2).also { scroller.getLocationOnScreen(it) }[1]
                val edge = context.dpf(64f)
                val direction = when {
                    fingerY < top + edge -> -1
                    fingerY > top + scroller.height - edge -> 1
                    else -> 0
                }
                if (direction != 0) {
                    scroller.scrollBy(0, direction * context.dpf(6f))
                    follow()
                }
                handle.postOnAnimation(this)
            }
        }

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // The dialog scrolls, and would otherwise take the drag for itself.
                    handle.parent.requestDisallowInterceptTouchEvent(true)
                    downY = event.rawY
                    fingerY = downY
                    downScroll = scroller().scrollY
                    target = from
                    stepRows[from].translationZ = context.dpf(6f).toFloat()
                }

                MotionEvent.ACTION_MOVE -> {
                    // Started by a move, so that resting a finger on a handle near the edge does nothing.
                    handle.removeCallbacks(scrollAtEdge)
                    handle.postOnAnimation(scrollAtEdge)
                    fingerY = event.rawY
                    follow()
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handle.removeCallbacks(scrollAtEdge)
                    stepRows.forEach {
                        it.translationY = 0f
                        it.translationZ = 0f
                    }
                    // Posted, because the move replaces these rows. Removing the one being touched makes
                    // Android cancel its touch, which would come back here in the middle of the change.
                    if (event.actionMasked == MotionEvent.ACTION_UP && target != from) {
                        rows.post { onMove(from, target) }
                    }
                }
            }
            true
        }
    }
}
