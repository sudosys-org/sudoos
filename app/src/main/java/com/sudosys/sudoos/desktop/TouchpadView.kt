package com.sudosys.sudoos.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.sudosys.sudoos.Brand
import kotlin.math.hypot
import kotlin.math.min

/**
 * The phone as a laptop-style touchpad while the desktop is on a monitor.
 *  - move one finger: move the pointer (with acceleration)
 *  - tap: left click · two-finger tap: right click · three-finger tap: middle click
 *  - two-finger drag: scroll (vertical and horizontal)
 *  - long press, then move: drag (button held until you lift)
 *  - bottom strip: left / middle / right buttons you can hold while moving with another finger
 * A physical mouse plugged into the phone is captured and drives the pointer too.
 */
class TouchpadView(context: Context, private val input: RemoteInput) : View(context) {

    var onCaptureChanged: (Boolean) -> Unit = {}

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val buttonStrip get() = min(72 * density, height * 0.22f)

    private val padPaint = Paint().apply { color = 0xFF202024.toInt() }
    private val linePaint = Paint().apply { color = 0xFF3A3A40.toInt(); strokeWidth = density }
    private val pressedPaint = Paint().apply { color = Brand.ORANGE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9A9AA2.toInt(); textSize = 14 * density; textAlign = Paint.Align.CENTER
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Color.BLACK)
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        val strip = buttonStrip
        canvas.drawRect(0f, 0f, width.toFloat(), height - strip, padPaint)
        canvas.drawText("Touchpad", width / 2f, (height - strip) / 2f, textPaint)
        val third = width / 3f
        val labels = listOf("Left", "Middle", "Right")
        val masks = listOf(RemoteInput.BUTTON_LEFT, RemoteInput.BUTTON_MIDDLE, RemoteInput.BUTTON_RIGHT)
        for (i in 0..2) {
            val r = RectF(i * third, height - strip, (i + 1) * third, height.toFloat())
            if (input.buttons and masks[i] != 0) canvas.drawRect(r, pressedPaint)
            canvas.drawText(labels[i], r.centerX(), r.centerY() + textPaint.textSize / 3, textPaint)
        }
        canvas.drawLine(0f, height - strip, width.toFloat(), height - strip, linePaint)
        canvas.drawLine(third, height - strip, third, height.toFloat(), linePaint)
        canvas.drawLine(2 * third, height - strip, 2 * third, height.toFloat(), linePaint)
    }

    // ------------------------------------------------------------------ touch

    private enum class Gesture { NONE, TAP, MOVE, HOLD_DRAG, MULTI_TAP, SCROLL }
    private var gesture = Gesture.NONE
    private var padPointer = -1
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var maxFingers = 0
    private var lastFx = 0f
    private var lastFy = 0f

    /** pointerId -> button held on the bottom strip. */
    private val stripButtons = HashMap<Int, Int>()

    private val holdToDrag = Runnable {
        if (gesture == Gesture.TAP) {
            gesture = Gesture.HOLD_DRAG
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            input.press(RemoteInput.BUTTON_LEFT)
            invalidate()
        }
    }

    private fun stripButtonAt(x: Float, y: Float): Int? {
        if (y < height - buttonStrip) return null
        return when ((x / (width / 3f)).toInt().coerceIn(0, 2)) {
            0 -> RemoteInput.BUTTON_LEFT
            1 -> RemoteInput.BUTTON_MIDDLE
            else -> RemoteInput.BUTTON_RIGHT
        }
    }

    /** Pad fingers only (not ones resting on the button strip). */
    private fun padFingers(e: MotionEvent): List<Int> =
        (0 until e.pointerCount).filter { !stripButtons.containsKey(e.getPointerId(it)) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) return true
        val idx = e.actionIndex
        val id = e.getPointerId(idx)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val button = stripButtonAt(e.getX(idx), e.getY(idx))
                if (button != null) {
                    stripButtons[id] = button
                    input.press(button)
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    invalidate()
                    return true
                }
                val fingers = padFingers(e)
                if (fingers.size == 1) {
                    padPointer = id
                    lastX = e.getX(idx); lastY = e.getY(idx)
                    downX = lastX; downY = lastY
                    downTime = e.eventTime
                    maxFingers = 1
                    gesture = Gesture.TAP
                    postDelayed(holdToDrag, longPressMs)
                } else {
                    removeCallbacks(holdToDrag)
                    maxFingers = maxOf(maxFingers, fingers.size)
                    if (gesture == Gesture.TAP || gesture == Gesture.MULTI_TAP) gesture = Gesture.MULTI_TAP
                    lastFx = avg(e, fingers) { e.getX(it) }
                    lastFy = avg(e, fingers) { e.getY(it) }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val fingers = padFingers(e)
                if (fingers.size >= 2) {
                    val fx = avg(e, fingers) { e.getX(it) }
                    val fy = avg(e, fingers) { e.getY(it) }
                    if (gesture == Gesture.MULTI_TAP && hypot(fx - lastFx, fy - lastFy) > slop) gesture = Gesture.SCROLL
                    if (gesture == Gesture.SCROLL) {
                        val notch = 18 * density
                        input.scroll((fy - lastFy) / notch, -(fx - lastFx) / notch)
                        lastFx = fx; lastFy = fy
                    }
                } else if (padPointer >= 0) {
                    val pi = e.findPointerIndex(padPointer)
                    if (pi < 0) return true
                    val x = e.getX(pi); val y = e.getY(pi)
                    if (gesture == Gesture.TAP && hypot(x - downX, y - downY) > slop) {
                        removeCallbacks(holdToDrag)
                        gesture = Gesture.MOVE
                    }
                    if (gesture == Gesture.MOVE || gesture == Gesture.HOLD_DRAG) {
                        val dx = x - lastX; val dy = y - lastY
                        val speed = hypot(dx, dy) / density
                        val accel = (1f + speed * 0.08f).coerceAtMost(3.5f)
                        val base = basePointerSpeed()
                        input.moveBy(dx * base * accel, dy * base * accel)
                    }
                    lastX = x; lastY = y
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                stripButtons.remove(id)?.let { button ->
                    input.release(button)
                    invalidate()
                    return true
                }
                removeCallbacks(holdToDrag)
                val last = e.actionMasked != MotionEvent.ACTION_POINTER_UP || padFingers(e).size <= 1
                if (id == padPointer) padPointer = -1
                if (last && e.actionMasked != MotionEvent.ACTION_CANCEL) {
                    val quick = e.eventTime - downTime < 300
                    when (gesture) {
                        Gesture.TAP -> if (quick) input.click(RemoteInput.BUTTON_LEFT)
                        Gesture.MULTI_TAP -> if (quick) input.click(
                            if (maxFingers >= 3) RemoteInput.BUTTON_MIDDLE else RemoteInput.BUTTON_RIGHT,
                        )
                        Gesture.HOLD_DRAG -> input.release(RemoteInput.BUTTON_LEFT)
                        else -> Unit
                    }
                    if (e.actionMasked == MotionEvent.ACTION_UP) gesture = Gesture.NONE
                    invalidate()
                }
                if (e.actionMasked == MotionEvent.ACTION_CANCEL) {
                    if (gesture == Gesture.HOLD_DRAG) input.release(RemoteInput.BUTTON_LEFT)
                    gesture = Gesture.NONE
                }
            }
        }
        return true
    }

    /** Remote pixels per phone pixel: crossing ~1.2 pad widths spans the remote screen. */
    private fun basePointerSpeed(): Float {
        val c = input.client ?: return 1f
        return (c.width / (width * 1.2f)).coerceIn(0.6f, 4f)
    }

    private inline fun avg(e: MotionEvent, idx: List<Int>, v: (Int) -> Float): Float =
        idx.map(v).sum() / idx.size

    // ------------------------------------------------------------------ physical mouse

    fun setMouseCaptured(captured: Boolean) {
        if (captured) { requestFocus(); requestPointerCapture() } else releasePointerCapture()
    }

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        onCaptureChanged(hasCapture)
    }

    override fun onCapturedPointerEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_SCROLL) {
            input.scroll(e.getAxisValue(MotionEvent.AXIS_VSCROLL), e.getAxisValue(MotionEvent.AXIS_HSCROLL))
            return true
        }
        for (h in 0 until e.historySize) input.moveBy(e.getHistoricalX(h), e.getHistoricalY(h))
        input.moveBy(e.x, e.y)
        input.setButtons(input.mouseButtons(e.buttonState))
        return true
    }

    // ------------------------------------------------------------------ keyboard

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection =
        input.createInputConnection(this, outAttrs)

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        if (input.isPhysicalKeyboard(event) && input.hardwareKey(event)) return true
        return super.onKeyPreIme(keyCode, event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (input.isMouseBack(event)) return true
        if (keyCode == KeyEvent.KEYCODE_BACK) return super.onKeyDown(keyCode, event)
        return input.hardwareKey(event) || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (input.isMouseBack(event)) return true
        if (keyCode == KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        return input.hardwareKey(event) || super.onKeyUp(keyCode, event)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) input.releaseAllKeys()
    }
}
