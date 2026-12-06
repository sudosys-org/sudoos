package org.sudosys.sudoos.desktop

import android.view.KeyEvent

/** Android key events / code points -> X11 keysyms. */
object Keysyms {
    const val BACKSPACE = 0xff08
    const val TAB = 0xff09
    const val RETURN = 0xff0d
    const val PAUSE = 0xff13
    const val SCROLL_LOCK = 0xff14
    const val SYS_REQ = 0xff15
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
    const val PRINT = 0xff61
    const val INSERT = 0xff63
    const val MENU = 0xff67
    const val KP_ENTER = 0xff8d
    const val KP_MULTIPLY = 0xffaa
    const val KP_ADD = 0xffab
    const val KP_SUBTRACT = 0xffad
    const val KP_DECIMAL = 0xffae
    const val KP_DIVIDE = 0xffaf
    const val KP_0 = 0xffb0
    const val F1 = 0xffbe
    const val SHIFT_L = 0xffe1
    const val SHIFT_R = 0xffe2
    const val CONTROL_L = 0xffe3
    const val CONTROL_R = 0xffe4
    const val ALT_L = 0xffe9
    const val ALT_R = 0xffea
    const val SUPER_L = 0xffeb
    const val SUPER_R = 0xffec

    const val MOD_CTRL = 1
    const val MOD_ALT = 2
    const val MOD_SUPER = 4
    const val MOD_SHIFT = 8

    fun modifierKeysyms(mask: Int): List<Int> = buildList {
        if (mask and MOD_CTRL != 0) add(CONTROL_L)
        if (mask and MOD_ALT != 0) add(ALT_L)
        if (mask and MOD_SUPER != 0) add(SUPER_L)
        if (mask and MOD_SHIFT != 0) add(SHIFT_L)
    }

    fun isModifier(sym: Int) = sym in SHIFT_L..SUPER_R

    fun fromCodePoint(cp: Int): Int = when {
        cp in 0x20..0x7e || cp in 0xa0..0xff -> cp
        else -> 0x01000000 or cp
    }

    /** Keys whose state Android already applies to the characters it reports; X must not toggle them too. */
    fun isLockKey(keyCode: Int) =
        keyCode == KeyEvent.KEYCODE_CAPS_LOCK || keyCode == KeyEvent.KEYCODE_NUM_LOCK

    fun fromKeyEvent(e: KeyEvent): Int? = when (e.keyCode) {
        KeyEvent.KEYCODE_ENTER -> RETURN
        KeyEvent.KEYCODE_NUMPAD_ENTER -> KP_ENTER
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
        KeyEvent.KEYCODE_INSERT -> INSERT
        KeyEvent.KEYCODE_SYSRQ -> PRINT
        KeyEvent.KEYCODE_BREAK -> PAUSE
        KeyEvent.KEYCODE_SCROLL_LOCK -> SCROLL_LOCK
        KeyEvent.KEYCODE_MENU -> MENU
        KeyEvent.KEYCODE_SHIFT_LEFT -> SHIFT_L
        KeyEvent.KEYCODE_SHIFT_RIGHT -> SHIFT_R
        KeyEvent.KEYCODE_CTRL_LEFT -> CONTROL_L
        KeyEvent.KEYCODE_CTRL_RIGHT -> CONTROL_R
        KeyEvent.KEYCODE_ALT_LEFT -> ALT_L
        KeyEvent.KEYCODE_ALT_RIGHT -> ALT_R
        KeyEvent.KEYCODE_META_LEFT -> SUPER_L
        KeyEvent.KEYCODE_META_RIGHT -> SUPER_R
        KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> KP_MULTIPLY
        KeyEvent.KEYCODE_NUMPAD_ADD -> KP_ADD
        KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> KP_SUBTRACT
        KeyEvent.KEYCODE_NUMPAD_DIVIDE -> KP_DIVIDE
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> F1 + (e.keyCode - KeyEvent.KEYCODE_F1)
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9,
        KeyEvent.KEYCODE_NUMPAD_DOT -> {
            if (e.isNumLockOn) {
                if (e.keyCode == KeyEvent.KEYCODE_NUMPAD_DOT) KP_DECIMAL
                else KP_0 + (e.keyCode - KeyEvent.KEYCODE_NUMPAD_0)
            } else when (e.keyCode) { // numpad navigation keys
                KeyEvent.KEYCODE_NUMPAD_0 -> INSERT
                KeyEvent.KEYCODE_NUMPAD_1 -> END
                KeyEvent.KEYCODE_NUMPAD_2 -> DOWN
                KeyEvent.KEYCODE_NUMPAD_3 -> PAGE_DOWN
                KeyEvent.KEYCODE_NUMPAD_4 -> LEFT
                KeyEvent.KEYCODE_NUMPAD_6 -> RIGHT
                KeyEvent.KEYCODE_NUMPAD_7 -> HOME
                KeyEvent.KEYCODE_NUMPAD_8 -> UP
                KeyEvent.KEYCODE_NUMPAD_9 -> PAGE_UP
                KeyEvent.KEYCODE_NUMPAD_DOT -> DELETE
                else -> null
            }
        }
        else -> {
            // Character keys: Android applies Shift/CapsLock; Ctrl/Alt/Super reach X as separate keys.
            val cp = e.getUnicodeChar(e.metaState and (KeyEvent.META_SHIFT_MASK or KeyEvent.META_CAPS_LOCK_ON))
            if (cp > 0 && cp and KeyCharacterMapCombining == 0) fromCodePoint(cp) else null
        }
    }

    private const val KeyCharacterMapCombining = 0x80000000.toInt() // KeyCharacterMap.COMBINING_ACCENT
}
