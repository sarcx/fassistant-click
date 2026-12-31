package dev.todor.fassistantclick.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import dev.todor.fassistantclick.Prefs
import dev.todor.fassistantclick.script.Pt
import dev.todor.fassistantclick.ui.dpf
import kotlin.math.abs

/**
 * One point of one step, as its own overlay window so it can be dragged with a finger.
 *
 * Markers exist only while no run is going. Even a window that lets touches through still
 * covers what is under it, and a button that guards against tapjacking ignores any tap it
 * receives while covered.
 */
internal class Marker(
    private val context: Context,
    private val windows: WindowManager,
    private val label: String,
    private val colour: Int,
    start: Pt,
    /** A small rectangle instead of a circle, for a step that does not touch the screen. */
    private val rectangle: Boolean,
    private val onMoved: (Pt) -> Unit,
    private val onTapped: () -> Unit,
) {
    private val size = context.dpf(44f * Prefs.markerSize(context) / 100f)
    private val width = if (rectangle) size * 3 / 2 else size
    private val height = if (rectangle) size * 3 / 4 else size
    private val slop = context.dpf(4f)
    private val view = MarkerView(context, label, colour, rectangle)
    private val params = overlayParams(width, height)

    private var attached = false
    private var downX = 0f
    private var downY = 0f
    private var originX = 0
    private var originY = 0
    private var dragged = false

    var point: Pt = start
        private set

    init {
        params.x = (start.x - width / 2f).toInt()
        params.y = (start.y - height / 2f).toInt()
        attachDragging()
    }

    fun show() {
        if (attached) return
        windows.addView(view, params)
        attached = true
    }

    fun hide() {
        if (!attached) return
        view.detachFrom(windows)
        attached = false
    }

    fun bounds() = Rect(params.x, params.y, params.x + width, params.y + height)

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragging() {
        view.setOnTouchListener { _, event ->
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
                    if (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop) dragged = true
                    if (attached) windows.updateViewLayout(view, params)
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    point = Pt(params.x + width / 2f, params.y + height / 2f)
                    when {
                        dragged -> onMoved(point)
                        event.actionMasked == MotionEvent.ACTION_UP -> onTapped()
                    }
                    true
                }

                else -> false
            }
        }
    }

    private class MarkerView(
        context: Context,
        private val label: String,
        private val colour: Int,
        private val rectangle: Boolean,
    ) : View(context) {

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = (colour and 0x00FFFFFF) or 0x55000000
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = colour
            strokeWidth = context.dpf(2f).toFloat()
        }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            // Keeps the number readable over a light screen, where the see-through fill is not enough.
            setShadowLayer(context.dpf(2f).toFloat(), 0f, 0f, Color.BLACK)
        }

        /**
         * The number fills the marker: as tall as the space allows, then shrunk until it is no
         * wider than the space either, so "12.3" fits as well as "1". Its middle is the exact
         * spot the gesture lands on, which is why there is no crosshair.
         */
        override fun onSizeChanged(newWidth: Int, newHeight: Int, oldWidth: Int, oldHeight: Int) {
            val inner = minOf(newWidth, newHeight) - 2 * ring.strokeWidth
            val roomWide = if (rectangle) newWidth * 0.8f else inner * 0.78f
            text.textSize = if (rectangle) newHeight * 0.62f else inner * 0.62f
            val wide = text.measureText(label)
            if (wide > roomWide) text.textSize *= roomWide / wide
        }

        override fun onDraw(canvas: Canvas) {
            val inset = ring.strokeWidth
            if (rectangle) {
                val corner = height / 4f
                canvas.drawRoundRect(inset, inset, width - inset, height - inset, corner, corner, fill)
                canvas.drawRoundRect(inset, inset, width - inset, height - inset, corner, corner, ring)
            } else {
                val radius = minOf(width, height) / 2f - inset
                canvas.drawCircle(width / 2f, height / 2f, radius, fill)
                canvas.drawCircle(width / 2f, height / 2f, radius, ring)
            }
            canvas.drawText(label, width / 2f, height / 2f - (text.ascent() + text.descent()) / 2f, text)
        }
    }
}
