package org.sudosys.sudoos.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Renders the remote framebuffer. Input:
 *  - touch (when [touchEnabled]): tap = left click, long press / two-finger tap = right click,
 *    drag = left drag, two-finger drag = scroll (or pan when zoomed / keyboard open), pinch = zoom
 *  - physical mouse: absolute position, all buttons, both wheels; Android's own cursor is hidden
 *    because Xvnc draws the Linux cursor into the picture
 *  - captured mouse (games / relative mode): see [setMouseCaptured]
 *  - physical keyboard, handled before the on-screen keyboard can see it
 */
class VncView(context: Context, private val input: RemoteInput) : View(context) {

    var client: RfbClient? = null

    /** False on the monitor in monitor mode: touches there are ignored, the phone is the touchpad. */
    var touchEnabled = true

    /** Reports size changes so the desktop resolution can follow the view. */
    var onViewSizeChanged: (w: Int, h: Int) -> Unit = { _, _ -> }
    var onCaptureChanged: (Boolean) -> Unit = {}

    private var bitmap: TiledFrame? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val drawMatrix = Matrix()
    private val inverse = Matrix()
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f

    /** While the soft keyboard is up: fill the width and follow the last touched point. */
    private var imeMode = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Color.BLACK)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onViewSizeChanged(w, h)
    }

    fun setImeVisible(visible: Boolean) {
        if (visible == imeMode) return
        imeMode = visible
        post {
            val bmp = bitmap ?: return@post
            if (imeMode) {
                val s = baseScale(bmp) * zoom
                val dh = bmp.height * s
                val ty = height / 2f - input.y * s
                panY = ty - (height - dh) / 2
            }
            invalidate()
        }
    }

    val isImeMode get() = imeMode

    private fun baseScale(bmp: TiledFrame): Float =
        if (imeMode) width.toFloat() / bmp.width
        else minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)

    // ------------------------------------------------------------------ framebuffer

    /** (Re)creates the picture from the client's current framebuffer. Safe from any thread. */
    fun onResize(w: Int, h: Int) {
        post {
            val c = client ?: return@post
            if (w <= 0 || h <= 0) return@post
            val frame = TiledFrame(w, h)
            synchronized(c.lock) {
                if (c.width == w && c.height == h) frame.update(c.pixels, 0, 0, w, h)
            }
            bitmap = frame
            resetZoom()
        }
    }

    /** Called from the network thread. */
    fun onUpdate(x: Int, y: Int, w: Int, h: Int) {
        val c = client ?: return
        val frame = bitmap ?: return
        synchronized(c.lock) {
            if (frame.width != c.width || frame.height != c.height) return
            if (x + w > frame.width || y + h > frame.height || w <= 0 || h <= 0) return
            frame.update(c.pixels, x, y, w, h)
        }
        // (redrawn once per whole update: see RfbClient.Listener.onUpdateDone)
    }

    fun resetZoom() {
        zoom = 1f; panX = 0f; panY = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        updateMatrix(bmp)
        // Smooth scaling only when the picture is actually scaled (1:1 stays sharp and is cheaper)
        val s = baseScale(bmp) * zoom
        paint.isFilterBitmap = abs(s - 1f) > 0.01f
        bmp.draw(canvas, drawMatrix, paint)
    }

    private fun updateMatrix(bmp: TiledFrame) {
        val s = baseScale(bmp) * zoom
        val dw = bmp.width * s
        val dh = bmp.height * s
        val minX = minOf(0f, width - dw); val maxX = maxOf(0f, (width - dw) / 2)
        val minY = minOf(0f, height - dh); val maxY = maxOf(0f, (height - dh) / 2)
        val tx = if (dw <= width) (width - dw) / 2 else (panX + (width - dw) / 2).coerceIn(minX, maxX)
        val ty = if (dh <= height) (height - dh) / 2 else (panY + (height - dh) / 2).coerceIn(minY, maxY)
        if (dw > width) panX = tx - (width - dw) / 2
        if (dh > height) panY = ty - (height - dh) / 2
        drawMatrix.setScale(s, s)
        drawMatrix.postTranslate(tx, ty)
        drawMatrix.invert(inverse)
    }

    private fun toRemote(x: Float, y: Float): Pair<Int, Int> {
        bitmap?.let { updateMatrix(it) }
        val pts = floatArrayOf(x, y)
        inverse.mapPoints(pts)
        return pts[0].toInt() to pts[1].toInt()
    }

    private fun moveTo(x: Float, y: Float) {
        val (rx, ry) = toRemote(x, y)
        input.moveTo(rx, ry)
    }

    // ------------------------------------------------------------------ touch

    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()

    private enum class Mode { NONE, PENDING, DRAG, TWO_PENDING, SCROLL, ZOOM, DONE }
    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var startSpan = 0f
    private var startZoom = 1f
    private var lastFx = 0f
    private var lastFy = 0f
    private var scrollAcc = 0f

    private val longPress = Runnable {
        if (mode == Mode.PENDING) {
            mode = Mode.DONE
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            moveTo(downX, downY)
            input.click(RemoteInput.BUTTON_RIGHT)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) return onMouse(e)
        if (!touchEnabled || client == null) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                mode = Mode.PENDING
                postDelayed(longPress, longPressMs)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(longPress)
                if (mode == Mode.DRAG) input.release(RemoteInput.BUTTON_LEFT)
                if (e.pointerCount == 2) {
                    mode = Mode.TWO_PENDING
                    startSpan = span(e)
                    startZoom = zoom
                    lastFx = focusX(e); lastFy = focusY(e)
                    scrollAcc = 0f
                }
            }
            MotionEvent.ACTION_MOVE -> when (mode) {
                Mode.PENDING -> if (hypot(e.x - downX, e.y - downY) > slop) {
                    removeCallbacks(longPress)
                    mode = Mode.DRAG
                    moveTo(downX, downY)
                    input.press(RemoteInput.BUTTON_LEFT)
                    moveTo(e.x, e.y)
                }
                Mode.DRAG -> moveTo(e.x, e.y)
                Mode.TWO_PENDING, Mode.SCROLL, Mode.ZOOM -> if (e.pointerCount >= 2) twoFinger(e)
                else -> Unit
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                when (mode) {
                    Mode.PENDING -> {
                        moveTo(e.x, e.y)
                        input.click(RemoteInput.BUTTON_LEFT)
                    }
                    Mode.DRAG -> {
                        moveTo(e.x, e.y)
                        input.release(RemoteInput.BUTTON_LEFT)
                    }
                    else -> Unit
                }
                mode = Mode.NONE
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == Mode.TWO_PENDING) { // two-finger tap
                    moveTo(lastFx, lastFy)
                    input.click(RemoteInput.BUTTON_RIGHT)
                }
                mode = Mode.DONE
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (mode == Mode.DRAG) input.release(RemoteInput.BUTTON_LEFT)
                mode = Mode.NONE
            }
        }
        return true
    }

    private fun twoFinger(e: MotionEvent) {
        val fx = focusX(e); val fy = focusY(e)
        val sp = span(e)
        if (mode == Mode.TWO_PENDING) {
            mode = when {
                abs(sp - startSpan) > slop * 3 -> Mode.ZOOM
                hypot(fx - lastFx, fy - lastFy) > slop -> Mode.SCROLL
                else -> return
            }
        }
        if (mode == Mode.ZOOM) {
            val bmp = bitmap ?: return
            val newZoom = (startZoom * sp / startSpan).coerceIn(1f, 5f)
            val newS = baseScale(bmp) * newZoom
            val pts = floatArrayOf(lastFx, lastFy)
            updateMatrix(bmp)
            inverse.mapPoints(pts) // content point under previous focus
            zoom = newZoom
            panX = fx - pts[0] * newS - (width - bmp.width * newS) / 2
            panY = fy - pts[1] * newS - (height - bmp.height * newS) / 2
            invalidate()
        } else if (imeMode || zoom > 1.01f) {
            panX += fx - lastFx
            panY += fy - lastFy
            invalidate()
        } else {
            scrollAcc += fy - lastFy
            moveTo(fx, fy)
            val step = slop * 2
            while (abs(scrollAcc) >= step) {
                input.wheel(if (scrollAcc > 0) RemoteInput.WHEEL_UP else RemoteInput.WHEEL_DOWN)
                scrollAcc -= if (scrollAcc > 0) step else -step
            }
        }
        lastFx = fx; lastFy = fy
    }

    private fun span(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
    private fun focusX(e: MotionEvent) = (e.getX(0) + e.getX(1)) / 2
    private fun focusY(e: MotionEvent) = (e.getY(0) + e.getY(1)) / 2

    // ------------------------------------------------------------------ mouse

    private fun onMouse(e: MotionEvent): Boolean {
        moveTo(e.x, e.y)
        // Some mice/trackpads (and injected events) report DOWN/MOVE/UP without a button state:
        // treat that like the primary button.
        val state = when {
            e.buttonState != 0 -> e.buttonState
            e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE ->
                MotionEvent.BUTTON_PRIMARY
            else -> 0
        }
        input.setButtons(input.mouseButtons(state))
        return true
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (!e.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return super.onGenericMotionEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_ENTER -> moveTo(e.x, e.y)
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> onMouse(e)
            MotionEvent.ACTION_SCROLL -> {
                moveTo(e.x, e.y)
                input.scroll(e.getAxisValue(MotionEvent.AXIS_VSCROLL), e.getAxisValue(MotionEvent.AXIS_HSCROLL))
            }
            else -> return super.onGenericMotionEvent(e)
        }
        return true
    }

    /** Hide Android's pointer over the desktop: the Linux cursor is drawn in the picture. */
    override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon =
        PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)

    /** Relative mouse mode: the mouse is locked to the desktop until Ctrl+Alt or the toolbar. */
    fun setMouseCaptured(captured: Boolean) {
        if (captured) {
            requestFocus()
            requestPointerCapture()
        } else {
            releasePointerCapture()
        }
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

    /** Physical keyboards go straight to Linux, before the on-screen keyboard can turn them into text. */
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
