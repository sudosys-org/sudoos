package com.sudosys.sudoos.desktop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Renders the remote framebuffer and turns touch into mouse input:
 *  - tap: left click            - long press: right click
 *  - one-finger drag: left drag - two-finger tap: right click
 *  - two-finger drag: scroll (or pan when zoomed in / keyboard open)
 *  - pinch: zoom
 * A physical mouse/touchpad maps directly.
 */
class VncView(context: Context) : View(context) {

    var client: RfbClient? = null
    var modifierProvider: () -> Int = { 0 } // bitmask of sticky modifiers, see Keysyms
    var onModifiersConsumed: () -> Unit = {}

    private var bitmap: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val drawMatrix = Matrix()
    private val inverse = Matrix()
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f

    /** While the soft keyboard is up: fill the width and follow the last touched point. */
    private var imeMode = false
    private var lastRemoteY = 0

    fun setImeVisible(visible: Boolean) {
        if (visible == imeMode) return
        imeMode = visible
        post {
            val bmp = bitmap ?: return@post
            if (imeMode) {
                val s = baseScale(bmp) * zoom
                val dh = bmp.height * s
                val ty = height / 2f - lastRemoteY * s
                panY = ty - (height - dh) / 2
            }
            invalidate()
        }
    }

    private fun baseScale(bmp: Bitmap): Float =
        if (imeMode) width.toFloat() / bmp.width
        else minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Color.BLACK)
    }

    // ------------------------------------------------------------------ framebuffer

    fun onResize(w: Int, h: Int) { post {
        bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = client ?: return@post
        synchronized(c.lock) { bitmap?.setPixels(c.pixels, 0, c.width, 0, 0, c.width, c.height) }
        resetZoom()
    } }

    /** Called from the network thread. */
    fun onUpdate(x: Int, y: Int, w: Int, h: Int) {
        val c = client ?: return
        val bmp = bitmap ?: return
        synchronized(c.lock) {
            if (bmp.width != c.width || bmp.height != c.height) return
            if (x + w > bmp.width || y + h > bmp.height || w <= 0 || h <= 0) return
            bmp.setPixels(c.pixels, y * c.width + x, c.width, x, y, w, h)
        }
        postInvalidateOnAnimation()
    }

    fun resetZoom() {
        zoom = 1f; panX = 0f; panY = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        updateMatrix(bmp)
        canvas.drawBitmap(bmp, drawMatrix, paint)
    }

    private fun updateMatrix(bmp: Bitmap) {
        val s = baseScale(bmp) * zoom
        val dw = bmp.width * s
        val dh = bmp.height * s
        // Clamp pan so the desktop never leaves the screen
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
        lastRemoteY = pts[1].toInt()
        return pts[0].toInt() to pts[1].toInt()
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
            click(downX, downY, BUTTON_RIGHT)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) return onMouse(e)
        val c = client ?: return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                mode = Mode.PENDING
                postDelayed(longPress, longPressMs)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(longPress)
                if (mode == Mode.DRAG) {
                    val (rx, ry) = toRemote(e.getX(0), e.getY(0))
                    c.pointer(0, rx, ry)
                }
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
                    val (rx, ry) = toRemote(downX, downY)
                    c.pointer(0, rx, ry)
                    c.pointer(BUTTON_LEFT, rx, ry)
                    val (mx, my) = toRemote(e.x, e.y)
                    c.pointer(BUTTON_LEFT, mx, my)
                }
                Mode.DRAG -> {
                    val (rx, ry) = toRemote(e.x, e.y)
                    c.pointer(BUTTON_LEFT, rx, ry)
                }
                Mode.TWO_PENDING, Mode.SCROLL, Mode.ZOOM -> if (e.pointerCount >= 2) twoFinger(e, c)
                else -> Unit
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                when (mode) {
                    Mode.PENDING -> click(e.x, e.y, BUTTON_LEFT)
                    Mode.DRAG -> {
                        val (rx, ry) = toRemote(e.x, e.y)
                        c.pointer(0, rx, ry)
                    }
                    else -> Unit
                }
                mode = Mode.NONE
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == Mode.TWO_PENDING) click(lastFx, lastFy, BUTTON_RIGHT) // two-finger tap
                mode = Mode.DONE
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                mode = Mode.NONE
            }
        }
        return true
    }

    private fun twoFinger(e: MotionEvent, c: RfbClient) {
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
            val newZoom = (startZoom * sp / startSpan).coerceIn(1f, 5f)
            // keep the content under the fingers' focus point in place, and follow its movement
            val bmp = bitmap ?: return
            val newS = baseScale(bmp) * newZoom
            val pts = floatArrayOf(lastFx, lastFy)
            updateMatrix(bmp)
            inverse.mapPoints(pts) // content point under previous focus
            zoom = newZoom
            val tx = fx - pts[0] * newS
            val ty = fy - pts[1] * newS
            panX = tx - (width - bmp.width * newS) / 2
            panY = ty - (height - bmp.height * newS) / 2
            invalidate()
        } else if (imeMode || zoom > 1.01f) {
            // Desktop is bigger than the screen: two fingers move the view around
            panX += fx - lastFx
            panY += fy - lastFy
            invalidate()
        } else {
            scrollAcc += fy - lastFy
            val (rx, ry) = toRemote(fx, fy)
            val step = slop * 2
            while (abs(scrollAcc) >= step) {
                val button = if (scrollAcc > 0) BUTTON_WHEEL_UP else BUTTON_WHEEL_DOWN
                c.pointer(button, rx, ry)
                c.pointer(0, rx, ry)
                scrollAcc -= if (scrollAcc > 0) step else -step
            }
        }
        lastFx = fx; lastFy = fy
    }

    private fun click(x: Float, y: Float, button: Int) {
        val c = client ?: return
        val (rx, ry) = toRemote(x, y)
        c.pointer(0, rx, ry)
        c.pointer(button, rx, ry)
        c.pointer(0, rx, ry)
    }

    private fun onMouse(e: MotionEvent): Boolean {
        val c = client ?: return true
        val (rx, ry) = toRemote(e.x, e.y)
        var mask = 0
        if (e.buttonState and MotionEvent.BUTTON_PRIMARY != 0) mask = mask or BUTTON_LEFT
        if (e.buttonState and MotionEvent.BUTTON_TERTIARY != 0) mask = mask or BUTTON_MIDDLE
        if (e.buttonState and MotionEvent.BUTTON_SECONDARY != 0) mask = mask or BUTTON_RIGHT
        c.pointer(mask, rx, ry)
        return true
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        val c = client ?: return super.onGenericMotionEvent(e)
        if (!e.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return super.onGenericMotionEvent(e)
        val (rx, ry) = toRemote(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE -> c.pointer(0, rx, ry)
            MotionEvent.ACTION_SCROLL -> {
                val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL)
                val button = if (v > 0) BUTTON_WHEEL_UP else BUTTON_WHEEL_DOWN
                if (v != 0f) { c.pointer(button, rx, ry); c.pointer(0, rx, ry) }
            }
            else -> return super.onGenericMotionEvent(e)
        }
        return true
    }

    private fun span(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
    private fun focusX(e: MotionEvent) = (e.getX(0) + e.getX(1)) / 2
    private fun focusY(e: MotionEvent) = (e.getY(0) + e.getY(1)) / 2

    // ------------------------------------------------------------------ keyboard

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        return object : BaseInputConnection(this, false) {
            /** Text the IME is still composing; already typed remotely, so we diff against it. */
            private var composing = ""

            private fun replaceComposing(text: String) {
                val common = composing.commonPrefixWith(text).length
                repeat(composing.length - common) { tap(Keysyms.BACKSPACE) }
                typeText(text.substring(common))
                composing = text
            }

            override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
                replaceComposing(text.toString())
                composing = ""
                return true
            }

            override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
                replaceComposing(text.toString())
                return true
            }

            override fun finishComposingText(): Boolean {
                composing = ""
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(beforeLength) { tap(Keysyms.BACKSPACE) }
                repeat(afterLength) { tap(Keysyms.DELETE) }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) onKeyDown(event.keyCode, event)
                else if (event.action == KeyEvent.ACTION_UP) onKeyUp(event.keyCode, event)
                return true
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return super.onKeyDown(keyCode, event)
        val sym = Keysyms.fromKeyEvent(event) ?: return super.onKeyDown(keyCode, event)
        withModifiers { client?.key(sym, true) }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        val sym = Keysyms.fromKeyEvent(event) ?: return super.onKeyUp(keyCode, event)
        client?.key(sym, false)
        return true
    }

    fun tap(sym: Int) = withModifiers {
        client?.key(sym, true)
        client?.key(sym, false)
    }

    private fun typeText(text: String) {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            tap(if (cp == '\n'.code) Keysyms.RETURN else Keysyms.fromCodePoint(cp))
            i += Character.charCount(cp)
        }
    }

    /** Wraps a key press in the sticky modifiers chosen on the toolbar. */
    private fun withModifiers(block: () -> Unit) {
        val c = client ?: return
        val mods = Keysyms.modifierKeysyms(modifierProvider())
        mods.forEach { c.key(it, true) }
        block()
        mods.asReversed().forEach { c.key(it, false) }
        if (mods.isNotEmpty()) onModifiersConsumed()
    }

    companion object {
        const val BUTTON_LEFT = 1
        const val BUTTON_MIDDLE = 2
        const val BUTTON_RIGHT = 4
        const val BUTTON_WHEEL_UP = 8
        const val BUTTON_WHEEL_DOWN = 16
    }
}

/** Android key events / code points -> X11 keysyms. */
object Keysyms {
    const val BACKSPACE = 0xff08
    const val TAB = 0xff09
    const val RETURN = 0xff0d
    const val ESCAPE = 0xff1b
    const val DELETE = 0xffff
    const val HOME = 0xff50
    const val LEFT = 0xff51
    const val UP = 0xff52
    const val RIGHT = 0xff53
    const val DOWN = 0xff54
    const val PAGE_UP = 0xff55
    const val PAGE_DOWN = 0xff56
    const val END = 0xff57
    const val F1 = 0xffbe
    const val SHIFT_L = 0xffe1
    const val CONTROL_L = 0xffe3
    const val ALT_L = 0xffe9
    const val SUPER_L = 0xffeb

    const val MOD_CTRL = 1
    const val MOD_ALT = 2
    const val MOD_SUPER = 4

    fun modifierKeysyms(mask: Int): List<Int> = buildList {
        if (mask and MOD_CTRL != 0) add(CONTROL_L)
        if (mask and MOD_ALT != 0) add(ALT_L)
        if (mask and MOD_SUPER != 0) add(SUPER_L)
    }

    fun fromCodePoint(cp: Int): Int = when {
        cp in 0x20..0x7e || cp in 0xa0..0xff -> cp
        else -> 0x01000000 or cp
    }

    fun fromKeyEvent(e: KeyEvent): Int? = when (e.keyCode) {
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> RETURN
        KeyEvent.KEYCODE_DEL -> BACKSPACE
        KeyEvent.KEYCODE_FORWARD_DEL -> DELETE
        KeyEvent.KEYCODE_TAB -> TAB
        KeyEvent.KEYCODE_ESCAPE -> ESCAPE
        KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
        KeyEvent.KEYCODE_DPAD_UP -> UP
        KeyEvent.KEYCODE_DPAD_DOWN -> DOWN
        KeyEvent.KEYCODE_MOVE_HOME -> HOME
        KeyEvent.KEYCODE_MOVE_END -> END
        KeyEvent.KEYCODE_PAGE_UP -> PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> PAGE_DOWN
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> SHIFT_L
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> CONTROL_L
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> ALT_L
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> SUPER_L
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> F1 + (e.keyCode - KeyEvent.KEYCODE_F1)
        else -> {
            // Hardware keyboards: let X handle Ctrl/Alt via separately sent modifier keys
            val cp = e.getUnicodeChar(e.metaState and (KeyEvent.META_SHIFT_MASK or KeyEvent.META_CAPS_LOCK_ON))
            if (cp > 0) fromCodePoint(cp) else null
        }
    }
}
