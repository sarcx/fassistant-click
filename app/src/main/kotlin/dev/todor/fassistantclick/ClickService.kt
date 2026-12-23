package dev.todor.fassistantclick

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Rect
import android.text.InputType
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.EditText
import android.widget.Toast
import dev.todor.fassistantclick.gesture.Gestures
import dev.todor.fassistantclick.gesture.Runner
import dev.todor.fassistantclick.overlay.Capture
import dev.todor.fassistantclick.overlay.Marker
import dev.todor.fassistantclick.overlay.OVERLAY_ACCENT
import dev.todor.fassistantclick.overlay.OVERLAY_INK
import dev.todor.fassistantclick.overlay.OverlayDialog
import dev.todor.fassistantclick.overlay.Panel
import dev.todor.fassistantclick.overlay.StepSettings
import dev.todor.fassistantclick.overlay.overlayPill
import dev.todor.fassistantclick.script.Apps
import dev.todor.fassistantclick.script.Kind
import dev.todor.fassistantclick.script.Pt
import dev.todor.fassistantclick.script.Script
import dev.todor.fassistantclick.script.Step
import dev.todor.fassistantclick.script.Store
import dev.todor.fassistantclick.ui.MainActivity
import dev.todor.fassistantclick.ui.dpf

const val TAG = "fclick"

/**
 * The only component that can send a touch, and therefore the one that owns everything touching
 * the screen: the panel, the markers, the point-placing overlay and the run itself.
 *
 * There is no second service behind it. An accessibility service is already bound by the system
 * and long-lived, so a foreground service would add a notification requirement and buy nothing.
 */
class ClickService : AccessibilityService(), Runner.Host {

    companion object {
        @Volatile
        var instance: ClickService? = null
            private set
    }

    val runner = Runner(this)

    private var panel: Panel? = null
    private var capture: Capture? = null
    private var settings: StepSettings? = null
    private var namePrompt: OverlayDialog? = null
    private val markers = mutableListOf<Marker>()

    /** The loaded script as edited on screen. Only [save] writes it to disk. */
    private var draft: Script? = null

    /** True while [draft] is a script started from the panel that has never been saved. */
    private var fresh = false

    /** True while the screen shows edits that [save] has not written yet. */
    var unsaved = false
        private set

    val panelVisible: Boolean get() = panel?.visible == true

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        panel = Panel(this)
        capture = Capture(this)
        settings = StepSettings(this)
        namePrompt = OverlayDialog(this)
        // The two ceilings, on this phone, once — so a puzzling refusal later has a number to
        // check it against.
        Log.i(TAG, "connected: maxStrokes=${Gestures.maxStrokes} maxDurationMs=${Gestures.maxDurationMs}")
        if (Grants.overlay(this)) showPanel()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    /** Nothing is read from the screen, so there is nothing to do here. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        stopRun()
    }

    // ---- panel and markers ----

    fun showPanel() {
        if (!Grants.overlay(this)) {
            say(getString(R.string.main_panel_blocked))
            return
        }
        panel?.show()
        refreshMarkers()
    }

    fun hidePanel() {
        panel?.hide()
        clearMarkers()
    }

    /**
     * Called after the loaded script changed somewhere else. Drops edits that were not saved yet,
     * because the version on disk is now the newer one.
     */
    fun refresh() {
        draft = null
        fresh = false
        unsaved = false
        refreshMarkers()
        panel?.render()
    }

    /** Asks for the name first, filled in with the current one. A blank name keeps it. */
    fun save() {
        val script = draft()
        if (script == null) {
            say(getString(R.string.run_no_script))
            return
        }
        val prompt = namePrompt ?: return
        val name = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
            setText(script.name)
            setSelectAllOnFocus(true)
            setTextColor(OVERLAY_INK)
            backgroundTintList = ColorStateList.valueOf(OVERLAY_ACCENT)
        }
        prompt.show(
            title = getString(R.string.panel_save_title),
            body = name,
            buttons = listOf(
                prompt.spacer(),
                overlayPill(getString(R.string.common_cancel), 1f) { prompt.close() },
                overlayPill(getString(R.string.common_save), 1f) {
                    prompt.close()
                    val latest = draft() ?: return@overlayPill
                    val saved = latest.copy(name = name.text.toString().trim().ifEmpty { latest.name })
                    Store.save(this, saved)
                    Store.setLoadedId(this, saved.id)
                    draft = saved
                    fresh = false
                    unsaved = false
                    panel?.render()
                    say(getString(R.string.panel_saved, saved.name))
                }.apply { setTextColor(OVERLAY_ACCENT) },
            ),
        )
        name.requestFocus()
    }

    private fun draft(): Script? {
        if (fresh) return draft
        val loadedId = Store.loadedId(this)
        if (draft?.id != loadedId) {
            draft = Store.find(this, loadedId)
            unsaved = false
        }
        return draft
    }

    /** A dragged marker is already where it belongs, so a move skips rebuilding the markers. */
    private fun changeDraft(changed: Script, redrawMarkers: Boolean = true) {
        draft = changed
        unsaved = true
        if (redrawMarkers) refreshMarkers()
        panel?.render()
    }

    /** Replaces the step at [index], or appends it when [index] is one past the end. */
    private fun putStep(index: Int, step: Step) {
        val script = draft() ?: return
        changeDraft(
            if (index in script.steps.indices) {
                script.replacingStep(index, step)
            } else {
                script.copy(steps = script.steps + step)
            }
        )
    }

    /** Called after a size or opacity change, which needs the panel's views rebuilt. */
    fun refreshLook() {
        panel?.refreshLook()
        refreshMarkers()
        panel?.render()
    }

    private fun refreshMarkers() {
        clearMarkers()
        if (panel?.visible != true) return
        val script = draft() ?: return
        val windows = getSystemService(WindowManager::class.java)

        script.steps.forEachIndexed { stepIndex, step ->
            // A step that does not touch the screen always gets its rectangle, so there is
            // something to tap to edit it. One never given a spot starts near the middle,
            // staggered by its number.
            val shown = if (!step.kind.touch && step.points.isEmpty()) {
                listOf(defaultHandle(stepIndex))
            } else {
                step.points
            }
            shown.forEachIndexed { pointIndex, point ->
                val marker = Marker(
                    context = this,
                    windows = windows,
                    label = markerLabel(stepIndex, pointIndex, step),
                    colour = markerColour(step, pointIndex),
                    start = point,
                    // Set up front rather than after the window is added: a marker that is
                    // touchable for even one frame of a run can swallow its own gesture.
                    touchable = !runner.busy,
                    rectangle = !step.kind.touch,
                    onMoved = move@{ moved ->
                        val current = draft() ?: return@move
                        val currentStep = current.steps.getOrNull(stepIndex) ?: return@move
                        val points = when {
                            !currentStep.kind.touch -> listOf(moved)
                            pointIndex in currentStep.points.indices ->
                                currentStep.points.toMutableList().also { it[pointIndex] = moved }
                            else -> return@move
                        }
                        changeDraft(
                            current.replacingStep(stepIndex, currentStep.copy(points = points)),
                            redrawMarkers = false,
                        )
                    },
                    // A new kind can need a different number of points. Those are placed before the
                    // change lands, so cancelling the placing leaves the step exactly as it was.
                    onTapped = tap@{
                        val current = draft()?.steps?.getOrNull(stepIndex) ?: return@tap
                        settings?.show(
                            number = stepIndex + 1,
                            step = current,
                            onDone = { edited ->
                                if (edited.placed) {
                                    putStep(stepIndex, edited)
                                } else {
                                    placePoints(edited.requiredPoints) { points ->
                                        putStep(stepIndex, edited.copy(points = points))
                                    }
                                }
                            },
                            onDelete = {
                                val latest = draft() ?: return@show
                                changeDraft(latest.copy(steps = latest.steps.filterIndexed { at, _ -> at != stepIndex }))
                            },
                        )
                    },
                )
                marker.show()
                markers += marker
            }
        }
    }

    private fun defaultHandle(stepIndex: Int): Pt {
        val screen = resources.displayMetrics
        return Pt(screen.widthPixels / 2f, screen.heightPixels / 3f + dpf(40f) * (stepIndex % 8))
    }

    private fun clearMarkers() {
        markers.forEach { it.hide() }
        markers.clear()
    }

    private fun markerLabel(stepIndex: Int, pointIndex: Int, step: Step) = when {
        step.kind == Kind.OPEN_APP -> "${stepIndex + 1}\u2197"
        step.kind == Kind.BACK -> "${stepIndex + 1}\u21A9"
        step.requiredPoints > 1 -> "${stepIndex + 1}.${pointIndex + 1}"
        else -> "${stepIndex + 1}"
    }

    private fun markerColour(step: Step, pointIndex: Int) = when {
        step.kind != Kind.SWIPE && step.kind != Kind.CURVE -> getColor(R.color.marker_tap)
        pointIndex == 0 -> getColor(R.color.marker_from)
        pointIndex == step.requiredPoints - 1 -> getColor(R.color.marker_to)
        else -> getColor(R.color.marker_control)
    }

    // ---- placing points ----

    /**
     * The panel's one editing shortcut: append a tap and go straight to placing it. With nothing
     * loaded it starts a new script in memory, so the panel works on its own from a fresh
     * install. Nothing reaches the disk until Save.
     */
    fun addTapStep() {
        val script = draftOrNew()
        val tap = Step(kind = Kind.TAP)
        placePoints(tap.requiredPoints) { points -> putStep(script.steps.size, tap.copy(points = points)) }
    }

    /** Appends a step that presses Android's Back button. It needs no placing. */
    fun addBackStep() {
        putStep(draftOrNew().steps.size, Step(kind = Kind.BACK))
    }

    private fun draftOrNew(): Script = draft() ?: Script(
        id = Store.newId(),
        name = getString(R.string.scripts_default_name, Store.all(this).size + 1),
    ).also {
        draft = it
        fresh = true
    }

    /**
     * Placing from the app's own step editor. That editor has no Save button, so this one writes
     * straight to disk instead of into the draft.
     */
    fun placeStepPoints(scriptId: String, stepIndex: Int) {
        val step = Store.find(this, scriptId)?.steps?.getOrNull(stepIndex) ?: return
        placePoints(step.requiredPoints) { points ->
            val script = Store.find(this, scriptId) ?: return@placePoints
            val current = script.steps.getOrNull(stepIndex) ?: return@placePoints
            Store.save(this, script.replacingStep(stepIndex, current.copy(points = points)))
            if (scriptId == Store.loadedId(this)) refresh()
        }
    }

    private fun placePoints(count: Int, onPlaced: (List<Pt>) -> Unit) {
        if (!Grants.overlay(this)) {
            say(getString(R.string.step_place_blocked))
            return
        }
        val started = capture?.collect(count) { points ->
            if (points != null) {
                onPlaced(points)
                say(resources.getQuantityString(R.plurals.capture_saved, points.size, points.size))
            }
        } ?: false
        if (!started) say(getString(R.string.capture_busy))
    }

    // ---- running ----

    fun toggleRun() {
        if (runner.busy) stopRun() else startRun()
    }

    fun startRun() {
        val script = draft()
        if (script == null) {
            say(getString(R.string.run_no_script))
            return
        }
        val problem = problemWith(script)
        if (problem != null) {
            say(problem)
            return
        }
        runner.start(script)
    }

    fun stopRun() {
        val wasBusy = runner.busy
        runner.stop()
        if (wasBusy) say(getString(R.string.run_stopped))
    }

    fun togglePause() {
        when (runner.state) {
            Runner.State.PAUSED -> runner.resume()
            Runner.State.RUNNING -> {
                runner.pause()
                say(getString(R.string.run_pause_pending))
            }
            Runner.State.COUNTDOWN -> runner.pause()
            Runner.State.IDLE -> Unit
        }
    }

    /**
     * Everything that would make the run silently do nothing, checked before it starts. A point
     * under the panel is the one worth spelling out: the panel has to stay touchable so Stop
     * works, so it would eat that gesture and the run would look fine from the outside.
     */
    private fun problemWith(script: Script): String? {
        if (script.steps.isEmpty()) return getString(R.string.run_no_steps)
        val panelRect = panel?.bounds() ?: Rect()

        script.steps.forEachIndexed { index, step ->
            val number = index + 1
            if (!step.kind.touch) {
                if (!step.placed) return getString(R.string.run_no_app, number)
                return@forEachIndexed
            }
            if (!step.placed) return getString(R.string.run_no_points, number)
            if (step.strokeCount > Gestures.maxStrokes) {
                return getString(
                    R.string.run_too_many_strokes,
                    number,
                    step.strokeCount,
                    Gestures.maxStrokes,
                )
            }
            if (step.points.any { panelRect.contains(it.x.toInt(), it.y.toInt()) }) {
                return getString(R.string.run_under_panel, number)
            }
        }
        return null
    }

    override fun dispatch(step: Step, onDone: (Boolean) -> Unit): Boolean {
        if (step.kind == Kind.BACK) {
            val pressed = performGlobalAction(GLOBAL_ACTION_BACK)
            if (pressed) onDone(true)
            return pressed
        }
        if (step.kind == Kind.OPEN_APP) {
            val opened = step.packageName?.let { Apps.open(this, it) } == true
            if (opened) onDone(true)
            return opened
        }
        val gesture = Gestures.build(step, dpf(6f).toFloat()) ?: return false
        return dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(description: GestureDescription?) = onDone(true)
                override fun onCancelled(description: GestureDescription?) = onDone(false)
            },
            null,
        )
    }

    override fun onRunnerChanged() {
        panel?.render()
        markers.forEach { it.setTouchable(!runner.busy) }

        val running = runner.script
        if (runner.busy && running != null) {
            Notifications.showRunning(this, running.name)
        } else {
            Notifications.clearRunning(this)
        }
    }

    override fun onRunnerRejected(stepNumber: Int) {
        val step = runner.script?.steps?.getOrNull(stepNumber - 1)
        say(getString(if (step?.kind == Kind.OPEN_APP) R.string.run_app_failed else R.string.run_rejected, stepNumber))
    }

    override fun onRunnerFinished() {
        say(getString(R.string.run_finished))
    }

    // ---- odds and ends ----

    fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }

    private fun say(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun teardown() {
        runner.stop()
        capture?.cancel()
        settings?.close()
        namePrompt?.close()
        clearMarkers()
        panel?.hide()
        Notifications.clearRunning(this)
        panel = null
        capture = null
        settings = null
        namePrompt = null
        instance = null
    }
}
