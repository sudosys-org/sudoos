package com.sudosys.sudoos.desktop

import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/**
 * Everything the user does to the Linux desktop goes through here: pointer position and
 * buttons, physical keyboard keys, on-screen keyboard text and the toolbar's sticky modifiers.
 * Shared by the on-phone desktop view, the monitor view and the touchpad.
 */
class RemoteInput {
    var client: RfbClient? = null

    /** Sticky toolbar modifiers (Keysyms.MOD_*). */
    var stickyModifiers = 0
    var onStickyConsumed: () -> Unit = {}

    /** Called when the user presses Ctrl+Alt on a physical keyboard (releases mouse capture). */
    var onCtrlAlt: () -> Unit = {}

    // ------------------------------------------------------------------ pointer

    var x = 0; private set
    var y = 0; private set
    var buttons = 0; private set
    private var lastSecondaryPress = 0L

    fun moveTo(nx: Int, ny: Int) {
        val c = client ?: return
        x = nx.coerceIn(0, (c.width - 1).coerceAtLeast(0))
        y = ny.coerceIn(0, (c.height - 1).coerceAtLeast(0))
        c.pointer(buttons, x, y)
    }

    fun moveBy(dx: Float, dy: Float) {
        accX += dx; accY += dy
        val ix = accX.toInt(); val iy = accY.toInt()
        if (ix == 0 && iy == 0) return
        accX -= ix; accY -= iy
        moveTo(x + ix, y + iy)
    }
    private var accX = 0f
    private var accY = 0f

    fun setButtons(mask: Int) {
        if (mask and BUTTON_RIGHT != 0 && buttons and BUTTON_RIGHT == 0) lastSecondaryPress = SystemClock.uptimeMillis()
        if (mask == buttons) return
        buttons = mask
        client?.pointer(buttons, x, y)
    }

    fun press(button: Int) = setButtons(buttons or button)
    fun release(button: Int) = setButtons(buttons and button.inv())

    fun click(button: Int) {
        press(button)
        release(button)
    }

    /** One wheel notch; [button] is one of the WHEEL_* constants. */
    fun wheel(button: Int) {
        val c = client ?: return
        c.pointer(buttons or button, x, y)
        c.pointer(buttons, x, y)
    }

    private var scrollAccV = 0f
    private var scrollAccH = 0f

    /** Smooth-scroll input (mouse wheels, touchpads): accumulates fractions into notches. */
    fun scroll(vertical: Float, horizontal: Float) {
        scrollAccV += vertical
        scrollAccH += horizontal
        while (scrollAccV >= 1f) { wheel(WHEEL_UP); scrollAccV -= 1f }
        while (scrollAccV <= -1f) { wheel(WHEEL_DOWN); scrollAccV += 1f }
        while (scrollAccH >= 1f) { wheel(WHEEL_RIGHT); scrollAccH -= 1f }
        while (scrollAccH <= -1f) { wheel(WHEEL_LEFT); scrollAccH += 1f }
    }

    /** Translates Android mouse button state into RFB buttons. */
    fun mouseButtons(state: Int): Int {
        var mask = 0
        if (state and android.view.MotionEvent.BUTTON_PRIMARY != 0) mask = mask or BUTTON_LEFT
        if (state and android.view.MotionEvent.BUTTON_TERTIARY != 0) mask = mask or BUTTON_MIDDLE
        if (state and android.view.MotionEvent.BUTTON_SECONDARY != 0) mask = mask or BUTTON_RIGHT
        return mask
    }

    /**
     * Android turns a right click (and the mouse "back" button) into a BACK key. Inside the
     * desktop that must never close the screen.
     */
    fun isMouseBack(e: KeyEvent): Boolean =
        e.keyCode == KeyEvent.KEYCODE_BACK && (
            e.source and InputDevice.SOURCE_MOUSE == InputDevice.SOURCE_MOUSE ||
                SystemClock.uptimeMillis() - lastSecondaryPress < 400
            )

    // ------------------------------------------------------------------ keyboard

    /** Android keyCode -> keysym sent on key-down, so key-up releases the same keysym. */
    private val pressedKeys = HashMap<Int, Int>()

    /** True for keys from a real keyboard (not the on-screen one or navigation buttons). */
    fun isPhysicalKeyboard(e: KeyEvent): Boolean {
        val dev = e.device ?: return false
        return !dev.isVirtual && e.source and InputDevice.SOURCE_KEYBOARD == InputDevice.SOURCE_KEYBOARD &&
            e.keyCode != KeyEvent.KEYCODE_BACK
    }

    /** Sends a physical key press/release. Returns true if it was consumed. */
    fun hardwareKey(e: KeyEvent): Boolean {
        val c = client ?: return false
        if (Keysyms.isLockKey(e.keyCode)) return true
        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                val sym = Keysyms.fromKeyEvent(e) ?: return false
                if (e.repeatCount == 0) {
                    pressedKeys[e.keyCode] = sym
                    if (e.isCtrlPressed && e.isAltPressed && Keysyms.isModifier(sym)) onCtrlAlt()
                }
                val mods = if (!Keysyms.isModifier(sym)) Keysyms.modifierKeysyms(stickyModifiers) else emptyList()
                mods.forEach { c.key(it, true) }
                c.key(sym, true)
                if (mods.isNotEmpty()) {
                    mods.asReversed().forEach { c.key(it, false) }
                    onStickyConsumed()
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                val sym = pressedKeys.remove(e.keyCode) ?: Keysyms.fromKeyEvent(e) ?: return false
                c.key(sym, false)
                return true
            }
            KeyEvent.ACTION_MULTIPLE -> {
                e.characters?.let { typeText(it) }
                return true
            }
        }
        return false
    }

    /** Releases every key we think is down (e.g. when the window loses focus). */
    fun releaseAllKeys() {
        val c = client
        pressedKeys.values.forEach { c?.key(it, false) }
        pressedKeys.clear()
        if (buttons != 0) setButtons(0)
    }

    /** Press and release [sym], wrapped in any sticky modifiers. */
    fun tap(sym: Int) {
        val c = client ?: return
        val mods = Keysyms.modifierKeysyms(stickyModifiers)
        mods.forEach { c.key(it, true) }
        c.key(sym, true)
        c.key(sym, false)
        mods.asReversed().forEach { c.key(it, false) }
        if (mods.isNotEmpty()) onStickyConsumed()
    }

    fun typeText(text: String) {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            tap(if (cp == '\n'.code) Keysyms.RETURN else Keysyms.fromCodePoint(cp))
            i += Character.charCount(cp)
        }
    }

    /** On-screen keyboard connection for whichever view has focus. */
    fun createInputConnection(view: View, outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        return object : BaseInputConnection(view, false) {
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
                val sym = Keysyms.fromKeyEvent(event) ?: return true
                if (event.action == KeyEvent.ACTION_DOWN) tap(sym)
                return true
            }
        }
    }

    companion object {
        const val BUTTON_LEFT = 1
        const val BUTTON_MIDDLE = 2
        const val BUTTON_RIGHT = 4
        const val WHEEL_UP = 8
        const val WHEEL_DOWN = 16
        const val WHEEL_LEFT = 32
        const val WHEEL_RIGHT = 64
    }
}
