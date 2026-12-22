package dev.todor.fassistantclick.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.Rect
import android.graphics.Typeface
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
import dev.todor.fassistantclick.ui.dpf
import kotlin.math.abs

private const val GRIP = "⠷"
private const val ICON_TAP = "＋"
private const val ICON_START = "▶︎"
private const val ICON_STOP = "■︎"
private const val ICON_PAUSE = "⏸︎"
private const val ICON_RESUME = "▶︎"
private const val ICON_BACK = "↩︎"
private const val ICON_SAVE = "✓"
private const val ICON_APP = "⚙︎"
private const val ICON_HIDE = "✕"

/**
 * The floating control panel: a narrow vertical strip of icon buttons with a grip at the top to
 * drag it by. Never takes input focus, so the app underneath keeps its keyboard and its selection
 * while the panel sits on top of it.
 *
 * It stays touchable during a run, because Stop has to be reachable — which is exactly why the
 * service refuses to start a run whose points sit under it.
 */
internal class Panel(private val service: ClickService) {

    private val windows = service.getSystemService(WindowManager::class.java)
    private val params = overlayParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        touchable = true,
    )

    private var root: LinearLayout? = null
    private var startStop: TextView? = null
    private var pauseResume: TextView? = null
    private var save: TextView? = null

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
        root = null
        startStop = null
        pauseResume = null
        save = null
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

        startStop?.apply {
            text = if (busy) ICON_STOP else ICON_START
            contentDescription = service.getString(if (busy) R.string.panel_stop else R.string.panel_start)
            setTextColor(if (busy) OVERLAY_DANGER else OVERLAY_ACCENT)
        }

        pauseResume?.apply {
            visibility = if (busy) View.VISIBLE else View.GONE
            val paused = runner.state == Runner.State.PAUSED
            text = if (paused) ICON_RESUME else ICON_PAUSE
            contentDescription = service.getString(if (paused) R.string.panel_resume else R.string.panel_pause)
        }

        save?.setTextColor(if (service.unsaved) OVERLAY_ACCENT else OVERLAY_INK)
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

        return LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = service.overlayGround(scale)
            setPadding(pad, pad, pad, pad)
            alpha = Prefs.panelOpacity(service) / 100f
            addView(grip)
            addView(iconButton(ICON_TAP, R.string.panel_add_tap, scale) { service.addTapStep() })
            addView(
                iconButton(ICON_START, R.string.panel_start, scale) { service.toggleRun() }
                    .also { startStop = it }
            )
            addView(
                iconButton(ICON_PAUSE, R.string.panel_pause, scale) { service.togglePause() }
                    .also { pauseResume = it }
            )
            addView(iconButton(ICON_BACK, R.string.panel_back, scale) {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            })
            addView(iconButton(ICON_SAVE, R.string.panel_save, scale) { service.save() }.also { save = it })
            addView(iconButton(ICON_APP, R.string.panel_app, scale) { service.openApp() })
            addView(iconButton(ICON_HIDE, R.string.panel_hide, scale) { service.hidePanel() })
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
