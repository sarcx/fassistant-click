package dev.todor.fassistantclick

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.Typeface
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.todor.fassistantclick.gesture.Gestures
import dev.todor.fassistantclick.gesture.Runner
import dev.todor.fassistantclick.overlay.Marker
import dev.todor.fassistantclick.overlay.OVERLAY_ACCENT
import dev.todor.fassistantclick.overlay.OVERLAY_DANGER
import dev.todor.fassistantclick.overlay.OVERLAY_INK
import dev.todor.fassistantclick.overlay.OverlayDialog
import dev.todor.fassistantclick.overlay.Panel
import dev.todor.fassistantclick.overlay.StepList
import dev.todor.fassistantclick.overlay.StepSettings
import dev.todor.fassistantclick.overlay.overlayPill
import dev.todor.fassistantclick.script.Apps
import dev.todor.fassistantclick.script.Group
import dev.todor.fassistantclick.script.Kind
import dev.todor.fassistantclick.script.Pt
import dev.todor.fassistantclick.script.Script
import dev.todor.fassistantclick.script.Step
import dev.todor.fassistantclick.script.Store
import dev.todor.fassistantclick.share.Cloud
import dev.todor.fassistantclick.ui.MainActivity
import dev.todor.fassistantclick.ui.deleteQuestion
import dev.todor.fassistantclick.ui.dpf
import dev.todor.fassistantclick.ui.laidOut
import dev.todor.fassistantclick.ui.placeLine
import dev.todor.fassistantclick.ui.stepCount
import java.io.File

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

        /** Time for the markers and dialogs to leave the screen before the first gesture. */
        private const val LEAD_MS = 200L

        /** Time for the whole app to leave it, when the run was started from there. */
        private const val LEAD_FROM_APP_MS = 1_000L
    }

    val runner = Runner(this)

    private var panel: Panel? = null
    private var settings: StepSettings? = null
    private var dialog: OverlayDialog? = null
    private var stepList: StepList? = null
    private val markers = mutableListOf<Marker>()

    /** Whether [dialog] last showed the script list and not a question asked from it. */
    private var scriptsOpen = false

    /** The loaded script as edited on screen. Only [save] writes it to disk. */
    private var draft: Script? = null

    /** True while [draft] is a script started from the panel that has never been saved. */
    private var fresh = false

    /** True while the screen shows edits that [save] has not written yet. */
    var unsaved = false
        private set

    val panelVisible: Boolean get() = panel?.visible == true

    /** The panel's eye. Hidden markers are only out of sight: the steps still run. */
    var markersShown = true
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        panel = Panel(this)
        settings = StepSettings(this)
        dialog = OverlayDialog(this)
        stepList = StepList(
            context = this,
            onEdit = ::editStep,
            onMove = ::moveStep,
            onStartFrom = ::startRun,
            onStartOver = ::setStartOver,
            onOpenApp = {
                stepList?.close()
                openApp()
            },
            onClosed = ::refreshMarkers,
        )
        // The two ceilings, on this phone, once — so a puzzling refusal later has a number to
        // check it against.
        Log.i(TAG, "connected: maxStrokes=${Gestures.maxStrokes} maxDurationMs=${Gestures.maxDurationMs}")
        if (Grants.overlay(this)) showPanel()
        Cloud.syncRegularly(this)
        // Version 0.1.20 left a GitHub access token here.
        deleteSharedPreferences("space")
        File(filesDir, "space.json").delete()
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
        stepList?.update(draft())
    }

    /** While true, a sync leaves the loaded script alone and picks it up after the save. */
    val editing: Boolean get() = unsaved || settings?.showing == true

    fun onSynced() {
        if (scriptsOpen && dialog?.showing == true) showScripts()
    }

    /** Asks for the name first, filled in with the current one. A blank name keeps it. */
    private fun save() {
        val script = draft() ?: return
        val prompt = dialog ?: return
        scriptsOpen = false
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
                    val saved = latest.copy(
                        name = name.text.toString().trim().ifEmpty { latest.name },
                        // It may have been moved in the app since it was loaded.
                        space = Store.find(this, latest.id)?.space,
                    )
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

    /**
     * The panel's folder, where scripts are saved, started afresh, loaded and deleted, and groups are
     * run. Loading and starting afresh throw away unsaved edits, and so does Discard, which goes back
     * to the saved version.
     */
    fun openScripts() {
        showScripts()
        Cloud.sync(this)
    }

    /** Also redraws the list when a sync ends while it is open. */
    private fun showScripts() {
        val picker = dialog ?: return
        scriptsOpen = true
        val loadedId = if (fresh) null else Store.loadedId(this)
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dpf(4f), 0, dpf(8f))
                if (draft() != null) {
                    addView(
                        overlayPill(getString(R.string.common_save), 1f) { save() }
                            .apply { setTextColor(OVERLAY_ACCENT) }
                    )
                }
                addView(
                    overlayPill(getString(R.string.scripts_new), 1f) {
                        picker.close()
                        Store.setLoadedId(this@ClickService, null)
                        refresh()
                        say(getString(R.string.panel_scripts_started))
                    }
                )
                if (unsaved) {
                    addView(
                        overlayPill(getString(R.string.panel_scripts_discard), 1f) {
                            picker.close()
                            refresh()
                            say(getString(R.string.panel_scripts_discarded))
                        }.apply { setTextColor(OVERLAY_DANGER) }
                    )
                }
            }
        )
        if (unsaved) rows.addView(note(getString(R.string.panel_scripts_unsaved)))
        if (Cloud.signedIn(this)) rows.addView(note(Cloud.status ?: getString(R.string.cloud_syncing)))
        val scripts = Store.all(this)
        if (scripts.isEmpty()) rows.addView(note(getString(R.string.panel_scripts_empty)))
        scripts.forEach { script ->
            val name = TextView(this).apply {
                val details = listOfNotNull(stepCount(script), placeLine(script.space)).joinToString(" · ")
                text = getString(R.string.panel_scripts_row, script.name, details)
                textSize = 16f
                setTextColor(if (script.id == loadedId) OVERLAY_ACCENT else OVERLAY_INK)
                if (script.id == loadedId) setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dpf(10f), 0, dpf(10f))
                setOnClickListener {
                    picker.close()
                    Store.setLoadedId(this@ClickService, script.id)
                    refresh()
                    say(getString(R.string.panel_scripts_loaded, script.name))
                }
            }
            rows.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(
                        overlayPill("✕", 1.2f) { askToDelete(script) }.apply {
                            contentDescription = getString(R.string.common_delete)
                            setTextColor(OVERLAY_DANGER)
                        }
                    )
                }
            )
        }
        val groups = Store.allGroups(this)
        if (groups.isNotEmpty()) rows.addView(note(getString(R.string.panel_groups)))
        groups.forEach { group ->
            rows.addView(
                TextView(this).apply {
                    text = getString(R.string.panel_groups_row, group.name)
                    textSize = 16f
                    setTextColor(OVERLAY_INK)
                    setPadding(0, dpf(10f), 0, dpf(10f))
                    setOnClickListener {
                        picker.close()
                        startGroup(group)
                    }
                }
            )
        }
        picker.show(
            title = getString(R.string.panel_scripts_title),
            body = rows,
            buttons = listOf(
                picker.spacer(),
                overlayPill(getString(R.string.common_close), 1f) { picker.close() }
                    .apply { setTextColor(OVERLAY_ACCENT) },
            ),
        )
    }

    /** Returns to the script list either way, because there may be more to clear out. */
    private fun askToDelete(script: Script) {
        val prompt = dialog ?: return
        scriptsOpen = false
        prompt.show(
            title = getString(R.string.common_delete),
            body = note(deleteQuestion(script.name, script.space)),
            buttons = listOf(
                prompt.spacer(),
                overlayPill(getString(R.string.common_cancel), 1f) { showScripts() },
                overlayPill(getString(R.string.common_delete), 1f) {
                    val wasLoaded = Store.loadedId(this) == script.id
                    Store.delete(this, script.id)
                    if (wasLoaded) refresh()
                    showScripts()
                }.apply { setTextColor(OVERLAY_DANGER) },
            ),
        )
    }

    private fun note(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(OVERLAY_INK)
        alpha = 0.7f
        setPadding(0, dpf(4f), 0, dpf(8f))
    }

    private fun draft(): Script? {
        if (fresh) return draft
        val loadedId = Store.loadedId(this)
        if (draft?.id != loadedId) {
            // A step saved without its points, by an older version, gets them in the middle.
            draft = Store.find(this, loadedId)
                ?.let { script -> script.copy(steps = script.steps.map { laidOut(it) }) }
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
        stepList?.update(changed)
    }

    /** Opened from a step's marker or from the step list. */
    private fun editStep(stepIndex: Int) {
        val current = draft()?.steps?.getOrNull(stepIndex) ?: return
        settings?.show(
            number = stepIndex + 1,
            step = current,
            // A new kind can need more points than the step had. They start in the middle.
            onDone = { edited -> putStep(stepIndex, laidOut(edited)) },
            onDelete = {
                val latest = draft() ?: return@show
                changeDraft(latest.copy(steps = latest.steps.filterIndexed { at, _ -> at != stepIndex }))
            },
            onStartHere = { startRun(stepIndex) },
        )
    }

    private fun moveStep(from: Int, to: Int) {
        val script = draft() ?: return
        if (from !in script.steps.indices || to !in script.steps.indices) return
        val steps = script.steps.toMutableList()
        steps.add(to, steps.removeAt(from))
        changeDraft(script.copy(steps = steps))
    }

    /** Unticking it runs the script once, which is all a script did before it could start over. */
    private fun setStartOver(on: Boolean) {
        val script = draft() ?: return
        changeDraft(script.copy(repeats = if (on) 0 else 1), redrawMarkers = false)
    }

    /** The panel's gear: every step of the loaded script, to open and reorder. */
    fun showSteps() {
        stepList?.show(draft())
        refreshMarkers()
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

    fun toggleMarkers() {
        markersShown = !markersShown
        refreshMarkers()
        panel?.render()
    }

    private fun refreshMarkers() {
        clearMarkers()
        // A marker added while the list is open would lie on top of it and take its touches.
        if (panel?.visible != true || !markersShown || runner.busy || stepList?.showing == true) return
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
                    onTapped = { editStep(stepIndex) },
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
        step.kind == Kind.HOME -> "${stepIndex + 1}\uD83C\uDFE0\uFE0E"
        step.requiredPoints > 1 -> "${stepIndex + 1}.${pointIndex + 1}"
        else -> "${stepIndex + 1}"
    }

    private fun markerColour(step: Step, pointIndex: Int) = when {
        step.kind != Kind.SWIPE && step.kind != Kind.CURVE -> getColor(R.color.marker_tap)
        pointIndex == 0 -> getColor(R.color.marker_from)
        pointIndex == step.requiredPoints - 1 -> getColor(R.color.marker_to)
        else -> getColor(R.color.marker_control)
    }

    // ---- adding steps ----

    /**
     * The panel's editing shortcuts: append a step, in the middle of the screen if it is a tap, ready
     * to drag. With nothing loaded it starts a new script in memory, so the panel works on its own
     * from a fresh install. Nothing reaches the disk until Save.
     */
    fun addStep(kind: Kind) {
        // A new step out of sight would look like the button doing nothing.
        markersShown = true
        val script = draft() ?: Script(
            id = Store.newId(),
            name = getString(R.string.scripts_default_name, Store.all(this).size + 1),
        ).also {
            draft = it
            fresh = true
        }
        putStep(script.steps.size, laidOut(Step().withKind(kind)))
    }

    // ---- running ----

    fun startRun(fromStep: Int = 0, fromApp: Boolean = false) {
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
        // The list would cover the very screen the run is about to tap.
        stepList?.close()
        runner.start(script, fromStep, if (fromApp) LEAD_FROM_APP_MS else LEAD_MS)
    }

    /**
     * Runs the group's scripts, as saved, one after another. They become one long script, so the
     * run panel counts steps across all of them.
     */
    fun startGroup(group: Group, fromApp: Boolean = false) {
        val members = group.scriptIds.mapNotNull { Store.find(this, it) }
        if (members.isEmpty()) {
            say(getString(R.string.group_empty))
            return
        }
        members.forEach { member ->
            val problem = problemWith(member)
            if (problem != null) {
                say(getString(R.string.group_problem, member.name, problem))
                return
            }
        }
        stepList?.close()
        runner.start(
            Script(
                id = group.id,
                name = group.name,
                steps = members.flatMap { member -> List(member.repeats.coerceAtLeast(1)) { member.steps }.flatten() },
                repeats = if (group.startOver) 0 else 1,
            ),
            fromStep = 0,
            leadMs = if (fromApp) LEAD_FROM_APP_MS else LEAD_MS,
        )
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
        if (step.kind == Kind.BACK || step.kind == Kind.HOME) {
            val pressed = performGlobalAction(if (step.kind == Kind.BACK) GLOBAL_ACTION_BACK else GLOBAL_ACTION_HOME)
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
        if (runner.busy) clearMarkers() else if (markers.isEmpty()) refreshMarkers()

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
        settings?.close()
        Cloud.stopSyncingRegularly()
        dialog?.close()
        stepList?.close()
        clearMarkers()
        panel?.hide()
        Notifications.clearRunning(this)
        panel = null
        settings = null
        dialog = null
        stepList = null
        instance = null
    }
}
