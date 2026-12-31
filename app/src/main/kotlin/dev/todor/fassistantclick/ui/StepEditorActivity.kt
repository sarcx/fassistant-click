package dev.todor.fassistantclick.ui

import android.app.AlertDialog
import android.os.Bundle
import android.widget.CheckBox
import dev.todor.fassistantclick.ClickService
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.gesture.Gestures
import dev.todor.fassistantclick.script.Apps
import dev.todor.fassistantclick.script.Kind
import dev.todor.fassistantclick.script.Step
import dev.todor.fassistantclick.script.Store

class StepEditorActivity : ScriptScreen() {

    companion object {
        const val EXTRA_SCRIPT_ID = "scriptId"
        const val EXTRA_STEP_ID = "stepId"
    }

    private var scriptId = ""
    private var stepId = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        scriptId = intent.getStringExtra(EXTRA_SCRIPT_ID).orEmpty()
        stepId = intent.getStringExtra(EXTRA_STEP_ID).orEmpty()
    }

    override fun render() {
        val steps = Store.find(this, scriptId)?.steps.orEmpty()
        val step = steps.find { it.id == stepId }
        if (step == null) {
            finish()
            return
        }
        title = getString(R.string.step_title, steps.indexOf(step) + 1)

        val content = verticalLayout()

        content.addView(
            spinnerField(
                getString(R.string.step_kind),
                Kind.entries.map { getString(it.labelRes) },
                Kind.entries.indexOf(step.kind),
            ) { picked ->
                update { laidOut(it.withKind(Kind.entries[picked])) }
                render()
            }
        )

        if (step.kind == Kind.OPEN_APP) {
            content.addView(heading(getString(R.string.step_settings_app)))
            content.addView(
                body(step.packageName?.let { Apps.label(this, it) } ?: getString(R.string.editor_step_no_app))
            )
            content.addView(button(getString(R.string.step_choose_app)) { chooseApp() })
        } else if (step.kind.touch) {
            content.addView(
                numberField(
                    getString(
                        if (step.kind == Kind.TAP || step.kind == Kind.MULTI_TAP) {
                            R.string.step_duration_tap
                        } else {
                            R.string.step_duration
                        }
                    ),
                    step.durationMs,
                ) { value -> update { it.copy(durationMs = value) } }
            )
        }

        content.addView(
            numberField(getString(R.string.step_delay), step.delayMs) { value ->
                update { it.copy(delayMs = value) }
            }
        )

        content.addView(
            numberField(getString(R.string.step_settings_repetitions_hint), step.repetitions.toLong()) { value ->
                update { it.copy(repetitions = value.toInt().coerceAtLeast(1)) }
            }
        )

        content.addView(
            CheckBox(this).apply {
                text = getString(R.string.step_settings_randomise)
                isChecked = step.randomise
                setOnCheckedChangeListener { _, checked -> update { it.copy(randomise = checked) } }
            }
        )
        content.addView(caption(getString(R.string.step_settings_randomise_hint)))

        if (step.kind == Kind.MULTI_TAP) {
            content.addView(
                numberField(getString(R.string.step_fingers), step.fingers.toLong()) { value ->
                    update { it.copy(fingers = value.toInt().coerceIn(2, Gestures.maxStrokes)) }
                }
            )
        }

        if (step.kind.touch) {
            content.addView(heading(getString(R.string.step_points)))
            content.addView(body(getString(R.string.step_points_hint)))
            content.addView(
                caption(
                    if (step.placed) {
                        getString(
                            R.string.editor_step_placed,
                            step.points.joinToString { "(${it.x.toInt()}, ${it.y.toInt()})" },
                        )
                    } else {
                        getString(R.string.editor_step_unplaced)
                    }
                )
            )
        }

        content.addView(spacer(20))
        content.addView(button(getString(R.string.step_delete)) { deleteStep() })

        setContentView(scrolling(content))
    }

    /**
     * Reads the step back from disk before changing it, because every field reports on each
     * keystroke and a captured copy would undo whatever was typed in the field before it.
     */
    private fun update(transform: (Step) -> Step) {
        val script = Store.find(this, scriptId) ?: return
        val steps = script.steps.map { if (it.id == stepId) transform(it) else it }
        Store.save(this, script.copy(steps = steps))
        if (Store.loadedId(this) == scriptId) ClickService.instance?.refresh()
    }

    private fun chooseApp() {
        val apps = Apps.launchable(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.step_choose_app)
            .setItems(apps.map { it.label }.toTypedArray()) { _, picked ->
                update { it.copy(packageName = apps[picked].packageName) }
                render()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun deleteStep() {
        val script = Store.find(this, scriptId) ?: return
        Store.save(this, script.copy(steps = script.steps.filter { it.id != stepId }))
        if (Store.loadedId(this) == scriptId) ClickService.instance?.refresh()
        finish()
    }
}
