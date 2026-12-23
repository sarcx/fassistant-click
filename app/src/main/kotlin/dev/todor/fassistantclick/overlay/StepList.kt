package dev.todor.fassistantclick.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.script.Apps
import dev.todor.fassistantclick.script.Kind
import dev.todor.fassistantclick.script.Script
import dev.todor.fassistantclick.script.Step
import dev.todor.fassistantclick.ui.dpf

/**
 * Every step of the panel's script in order, opened from the panel's gear. Tapping a step opens
 * its settings on top of the list; the arrows move it up or down, and ▶ runs the script from it.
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
) {
    private val dialog = OverlayDialog(context)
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
                        arrow("↑", R.string.step_list_up, enabled = index > 0) { onMove(index, index - 1) }
                    )
                    addView(
                        arrow("↓", R.string.step_list_down, enabled = index < steps.size - 1) {
                            onMove(index, index + 1)
                        }
                    )
                }
            )
        }
    }

    private fun describe(step: Step): String {
        val kind = context.getString(step.kind.labelRes)
        val app = step.packageName
        return if (step.kind == Kind.OPEN_APP && app != null) "$kind: ${Apps.label(context, app)}" else kind
    }

    /** A disabled arrow keeps its place, so the arrows stay lined up from row to row. */
    private fun arrow(glyph: String, descriptionRes: Int, enabled: Boolean, onClick: () -> Unit) =
        context.overlayPill(glyph, 1.2f) { if (enabled) onClick() }.apply {
            contentDescription = context.getString(descriptionRes)
            alpha = if (enabled) 1f else 0.25f
        }
}
