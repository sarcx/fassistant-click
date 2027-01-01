package dev.todor.fassistantclick.overlay

import android.annotation.SuppressLint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import dev.todor.fassistantclick.ClickService
import dev.todor.fassistantclick.Prefs
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.gesture.Runner
import dev.todor.fassistantclick.script.Kind
import dev.todor.fassistantclick.ui.dpf
import kotlin.math.abs

private const val GRIP = "⠷"
private const val ICON_TAP = "＋"
private const val ICON_START = "▶︎"
private const val ICON_STOP = "■︎"
private const val ICON_PAUSE = "⏸︎"
private const val ICON_RESUME = "▶︎"
private const val ICON_BACK = "↩︎"
private const val ICON_HOME = "\uD83C\uDFE0\uFE0E"
private const val ICON_STEPS = "⚙︎"
private const val ICON_SCRIPTS = "\uD83D\uDCC2\uFE0E"
private const val ICON_HIDE = "✕"
private const val ICON_EYE = "\uD83D\uDC41\uFE0E"

/** How often the run view's clock redraws. */
private const val CLOCK_TICK_MS = 100L

/**
 * The floating control panel: a narrow vertical strip of icon buttons with a grip at the top to
 * drag it by. Never takes input focus, so the app underneath keeps its keyboard and its selection
 * while the panel sits on top of it.
 *
 * It has two faces. The editing one has everything for building a script. During a run it swaps
 * to a smaller one: Stop, Pause, the step that is next and the time left until it goes out.
 *
 * It stays touchable during a run, because Stop has to be reachable — which is exactly why the
 * service refuses to start a run whose points sit under it.
 */
internal class Panel(private val service: ClickService) {

    private val windows = service.getSystemService(WindowManager::class.java)
    private val params = overlayParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private var root: LinearLayout? = null
    private var editing: View? = null
    private var running: View? = null
    private var pauseResume: TextView? = null
    private var scripts: TextView? = null
    private var eye: TextView? = null
    private var stepNumber: TextView? = null
    private var timeLeft: TextView? = null

    private val clock = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            renderClock()
            clock.postDelayed(this, CLOCK_TICK_MS)
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var originX = 0
    private var originY = 0
    private var dragged = false

    val visible: Boolean get() = root != null

    init {
        val saved = Prefs.panelPosition(service)
        params.x = saved?.x ?: service.dpf(12f)
        params.y = saved?.y ?: service.dpf(140f)
    }

    fun show() {
        if (visible) return
        val view = build()
        root = view
        windows.addView(view, params)
        render()
    }

    fun hide() {
        val view = root ?: return
        view.detachFrom(windows)
        clock.removeCallbacks(tick)
        root = null
        editing = null
        running = null
        pauseResume = null
        scripts = null
        eye = null
        stepNumber = null
        timeLeft = null
    }

    /** Rebuilds the view so a size or opacity change shows up immediately. */
    fun refreshLook() {
        if (!visible) return
        hide()
        show()
    }

    fun render() {
        val runner = service.runner
        val busy = runner.busy

        editing?.visibility = if (busy) View.GONE else View.VISIBLE
        running?.visibility = if (busy) View.VISIBLE else View.GONE

        pauseResume?.apply {
            val paused = runner.state == Runner.State.PAUSED
            text = if (paused) ICON_RESUME else ICON_PAUSE
            contentDescription = service.getString(if (paused) R.string.panel_resume else R.string.panel_pause)
        }

        // The button and not its icon, because a phone may draw the icon as an emoji with its own colours.
        (scripts?.background as? GradientDrawable)?.setColor(if (service.unsaved) OVERLAY_ACCENT else OVERLAY_PILL)
        eye?.alpha = if (service.markersShown) 1f else 0.35f

        clock.removeCallbacks(tick)
        if (busy && visible) tick.run()
    }

    /** The run view's step and countdown. Redrawn on its own clock, between runner reports. */
    private fun renderClock() {
        val runner = service.runner
        val total = runner.script?.steps?.size ?: 0
        stepNumber?.text = service.getString(R.string.panel_step_of, runner.stepIndex + 1, total)
        val left = runner.nextStepAt - SystemClock.uptimeMillis()
        timeLeft?.text = when {
            runner.state == Runner.State.PAUSED -> ICON_PAUSE
            runner.nextStepAt == 0L || left <= 0L -> service.getString(R.string.panel_now)
            else -> service.getString(R.string.panel_seconds, left / 1000f)
        }
    }

    fun bounds(): Rect {
        val view = root ?: return Rect()
        val width = if (view.width > 0) view.width else view.measuredWidth
        val height = if (view.height > 0) view.height else view.measuredHeight
        return Rect(params.x, params.y, params.x + width, params.y + height)
    }

    private fun build(): LinearLayout {
        val scale = Prefs.panelSize(service) / 100f
        val pad = service.dpf(8f * scale)

        val grip = TextView(service).apply {
            text = GRIP
            setTextColor(OVERLAY_INK)
            alpha = 0.6f
            textSize = 15f * scale
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, service.dpf(1f * scale), 0, service.dpf(6f * scale))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val editButtons = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            addView(iconButton(ICON_TAP, R.string.panel_add_tap, scale) { service.addStep(Kind.TAP) })
            addView(
                iconButton(ICON_START, R.string.panel_start, scale) { service.startRun() }
                    .apply { setTextColor(OVERLAY_ACCENT) }
            )
            addView(iconButton(ICON_BACK, R.string.panel_back, scale) { service.addStep(Kind.BACK) })
            addView(iconButton(ICON_HOME, R.string.panel_home, scale) { service.addStep(Kind.HOME) })
            addView(
                iconButton(ICON_EYE, R.string.panel_markers, scale) { service.toggleMarkers() }
                    .also { eye = it }
            )
            addView(
                iconButton(ICON_SCRIPTS, R.string.panel_scripts_title, scale) { service.openScripts() }
                    .also { scripts = it }
            )
            addView(iconButton(ICON_STEPS, R.string.panel_steps, scale) { service.showSteps() })
            addView(iconButton(ICON_HIDE, R.string.panel_hide, scale) { service.hidePanel() })
        }

        val runButtons = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            // Hidden from the start, so the measuring below sizes the editing face only.
            visibility = View.GONE
            addView(
                iconButton(ICON_STOP, R.string.panel_stop, scale) { service.stopRun() }
                    .apply { setTextColor(OVERLAY_DANGER) }
            )
            addView(
                iconButton(ICON_PAUSE, R.string.panel_pause, scale) { service.togglePause() }
                    .also { pauseResume = it }
            )
            addView(readout(15f * scale, bold = true).also { stepNumber = it })
            addView(readout(13f * scale, bold = false).also { timeLeft = it })
        }

        return LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = service.overlayGround(scale)
            setPadding(pad, pad, pad, pad)
            alpha = Prefs.panelOpacity(service) / 100f
            addView(grip)
            addView(editButtons.also { editing = it })
            addView(runButtons.also { running = it })
            attachDragging(grip)
            // So bounds() has a usable answer if Start is pressed before the first layout pass.
            measure(
                View.MeasureSpec.makeMeasureSpec(
                    service.resources.displayMetrics.widthPixels,
                    View.MeasureSpec.AT_MOST,
                ),
                View.MeasureSpec.UNSPECIFIED,
            )
        }
    }

    private fun readout(size: Float, bold: Boolean) = TextView(service).apply {
        setTextColor(OVERLAY_INK)
        textSize = size
        gravity = Gravity.CENTER
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, service.dpf(3f), 0, service.dpf(3f))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun iconButton(glyph: String, descriptionRes: Int, scale: Float, onClick: () -> Unit): TextView =
        service.overlayPill(glyph, scale, onClick).apply {
            textSize = 17f * scale
            contentDescription = service.getString(descriptionRes)
            val side = service.dpf(42f * scale)
            minimumWidth = side
            minimumHeight = side
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = service.dpf(5f * scale) }
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragging(handle: View) {
        handle.setOnTouchListener { _, event ->
            val view = root ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    originX = params.x
                    originY = params.y
                    dragged = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    params.x = originX + (event.rawX - downX).toInt()
                    params.y = originY + (event.rawY - downY).toInt()
                    if (abs(event.rawX - downX) > service.dpf(4f) ||
                        abs(event.rawY - downY) > service.dpf(4f)
                    ) {
                        dragged = true
                    }
                    windows.updateViewLayout(view, params)
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragged) Prefs.setPanelPosition(service, params.x, params.y)
                    true
                }

                else -> false
            }
        }
    }
}
