package dev.todor.fassistantclick.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.gesture.Gestures
import dev.todor.fassistantclick.script.Kind
import dev.todor.fassistantclick.script.Step
import dev.todor.fassistantclick.ui.dpf

/**
 * The settings for one step, opened by tapping one of its markers.
 *
 * A focusable overlay window rather than an activity, so the app being automated stays where it is
 * underneath. Focusable is what lets the number fields bring up the keyboard; it also makes the
 * window modal, which is what we want while a step is being edited.
 */
internal class StepSettings(private val context: Context) {

    private val windows = context.getSystemService(WindowManager::class.java)
    private var root: View? = null

    fun show(number: Int, step: Step, onDone: (Step) -> Unit, onDelete: () -> Unit) {
        close()
        var edited = step
        val fields = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun fill() {
            fields.removeAllViews()
            fields.addView(
                HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    setPadding(0, context.dpf(4f), 0, context.dpf(4f))
                    addView(
                        LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            Kind.entries.forEach { kind ->
                                addView(
                                    context.overlayPill(context.getString(kind.labelRes), 1f) {
                                        // Going back to the kind it started as gets its points back,
                                        // so a misclick here does not mean placing the step again.
                                        edited = edited.withKind(kind)
                                            .let { if (kind == step.kind) it.copy(points = step.points) else it }
                                        fill()
                                    }.apply {
                                        if (kind == edited.kind) {
                                            setTextColor(OVERLAY_ACCENT)
                                            setTypeface(typeface, Typeface.BOLD)
                                        }
                                    }
                                )
                            }
                        }
                    )
                }
            )
            fields.addView(
                numberRow(
                    R.string.step_settings_delay,
                    R.string.step_settings_delay_hint,
                    R.string.unit_ms,
                    edited.delayMs,
                ) { edited = edited.copy(delayMs = it) }
            )
            fields.addView(
                numberRow(
                    R.string.step_settings_repetitions,
                    R.string.step_settings_repetitions_hint,
                    R.string.unit_times,
                    edited.repetitions.toLong(),
                ) { edited = edited.copy(repetitions = it.toInt()) }
            )
            val tapLike = edited.kind == Kind.TAP || edited.kind == Kind.MULTI_TAP
            fields.addView(
                numberRow(
                    if (tapLike) R.string.step_settings_hold else R.string.step_settings_duration,
                    if (tapLike) R.string.step_settings_hold_hint else R.string.step_settings_duration_hint,
                    R.string.unit_ms,
                    edited.durationMs,
                ) { edited = edited.copy(durationMs = it) }
            )
            if (edited.kind == Kind.MULTI_TAP) {
                fields.addView(
                    numberRow(
                        R.string.step_fingers,
                        R.string.step_settings_fingers_hint,
                        null,
                        edited.fingers.toLong(),
                    ) { edited = edited.copy(fingers = it.toInt()) }
                )
            }
            fields.addView(
                CheckBox(context).apply {
                    text = context.getString(R.string.step_settings_randomise)
                    setTextColor(OVERLAY_INK)
                    textSize = 15f
                    buttonTintList = ColorStateList.valueOf(OVERLAY_ACCENT)
                    isChecked = edited.randomise
                    setOnCheckedChangeListener { _, checked -> edited = edited.copy(randomise = checked) }
                    setPadding(0, context.dpf(14f), 0, 0)
                }
            )
            fields.addView(hint(context.getString(R.string.step_settings_randomise_hint)))
        }
        fill()

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, context.dpf(16f), 0, 0)
            addView(
                context.overlayPill(context.getString(R.string.common_delete), 1f) {
                    close()
                    onDelete()
                }.apply { setTextColor(OVERLAY_DANGER) }
            )
            addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(context.overlayPill(context.getString(R.string.common_cancel), 1f) { close() })
            addView(
                context.overlayPill(context.getString(R.string.common_done), 1f) {
                    close()
                    onDone(
                        edited.copy(
                            repetitions = edited.repetitions.coerceAtLeast(1),
                            durationMs = edited.durationMs.coerceIn(1L, Gestures.maxDurationMs),
                            fingers = edited.fingers.coerceIn(2, Gestures.maxStrokes),
                        )
                    )
                }.apply { setTextColor(OVERLAY_ACCENT) }
            )
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.overlayGround(1.4f)
            val pad = context.dpf(18f)
            setPadding(pad, pad, pad, context.dpf(14f))
            // Clickable so a tap inside the card does not reach the scrim and close it.
            isClickable = true
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.step_settings_title, number)
                    setTextColor(OVERLAY_INK)
                    textSize = 19f
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, 0, 0, context.dpf(6f))
                }
            )
            addView(fields)
            addView(buttons)
        }

        val frame = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_UP) close()
                return true
            }
        }.apply {
            setBackgroundColor(OVERLAY_SCRIM)
            setOnClickListener { close() }
            addView(
                ScrollView(context).apply { addView(card) },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                ).apply {
                    leftMargin = context.dpf(16f)
                    rightMargin = context.dpf(16f)
                },
            )
        }

        root = frame
        windows.addView(
            frame,
            WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                overlayWindowType(),
                0,
                PixelFormat.TRANSLUCENT,
            ).apply { softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE },
        )
    }

    fun close() {
        root?.detachFrom(windows)
        root = null
    }

    /** An empty field keeps the old value rather than turning it into zero. */
    private fun numberRow(title: Int, hintRes: Int, unit: Int?, value: Long, onChange: (Long) -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dpf(12f), 0, 0)
            addView(
                TextView(context).apply {
                    text = context.getString(title)
                    setTextColor(OVERLAY_INK)
                    textSize = 15f
                }
            )
            addView(hint(context.getString(hintRes)))
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(
                        EditText(context).apply {
                            inputType = InputType.TYPE_CLASS_NUMBER
                            setText(value.toString())
                            setTextColor(OVERLAY_INK)
                            backgroundTintList = ColorStateList.valueOf(OVERLAY_ACCENT)
                            setSelectAllOnFocus(true)
                            addTextChangedListener(object : TextWatcher {
                                override fun afterTextChanged(edited: Editable?) {
                                    edited?.toString()?.toLongOrNull()?.let(onChange)
                                }

                                override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) =
                                    Unit

                                override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) =
                                    Unit
                            })
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    if (unit != null) {
                        addView(
                            TextView(context).apply {
                                text = context.getString(unit)
                                setTextColor(OVERLAY_INK)
                                alpha = 0.7f
                                setPadding(context.dpf(8f), 0, 0, 0)
                            }
                        )
                    }
                }
            )
        }

    private fun hint(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(OVERLAY_INK)
        alpha = 0.6f
        textSize = 12f
    }
}
