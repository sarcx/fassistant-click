package dev.todor.fassistantclick.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.todor.fassistantclick.ui.dpf

/**
 * A card over a dimmed screen, as an overlay window rather than an activity, so the app being
 * automated stays where it is underneath.
 *
 * The window is focusable, which is what lets a text field bring up the keyboard. That also makes
 * it modal, which is what we want while something is being edited. Back and a tap on the dimmed
 * part both close it, and [onClosed] is told however it happened.
 */
internal class OverlayDialog(private val context: Context, private val onClosed: () -> Unit = {}) {

    private val windows = context.getSystemService(WindowManager::class.java)
    private var root: View? = null

    /** [buttons] sit in one row under [body], pushed apart by whatever spacers they include. */
    fun show(title: String, body: View, buttons: List<View>) {
        close()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.overlayGround(1.4f)
            val pad = context.dpf(18f)
            setPadding(pad, pad, pad, context.dpf(14f))
            // Clickable so a tap inside the card does not reach the scrim and close it.
            isClickable = true
            addView(
                TextView(context).apply {
                    text = title
                    setTextColor(OVERLAY_INK)
                    textSize = 19f
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, 0, 0, context.dpf(6f))
                }
            )
            addView(body)
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, context.dpf(16f), 0, 0)
                    buttons.forEach { addView(it) }
                }
            )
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

    val showing: Boolean get() = root != null

    fun close() {
        val view = root ?: return
        view.detachFrom(windows)
        root = null
        onClosed()
    }

    /** Pushes the buttons after it to the right-hand end of the row. */
    fun spacer(): View = View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 0, 1f) }
}
