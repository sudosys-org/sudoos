package com.sudosys.sudoos.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.sudosys.sudoos.Brand
import com.sudosys.sudoos.LinuxService
import com.sudosys.sudoos.ServiceBinding
import com.sudosys.sudoos.linux.LinuxEnv
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

/**
 * Full-screen Ubuntu terminal. Sessions live in [LinuxService]; this activity only shows them.
 * Start with [EXTRA_RUN] to open a new session that runs a command first (e.g. the desktop installer).
 */
class TerminalActivity : ComponentActivity() {

    private lateinit var terminalView: TerminalView
    private lateinit var tabs: LinearLayout
    private val binding = ServiceBinding(this) { onServiceReady(it) }
    private val service: LinuxService? get() = binding.service

    private var fontSizePx = 0
    private var ctrlSticky = false
    private var altSticky = false
    private lateinit var ctrlButton: TextView
    private lateinit var altButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fontSizePx = getPreferences(MODE_PRIVATE).getInt("font_px", dp(13f).toInt())
        setContentView(buildLayout())
        binding.bind()
    }

    override fun onDestroy() {
        service?.uiClient = null
        binding.unbind()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        service?.let { handleRunExtra(it) }
    }

    private fun onServiceReady(s: LinuxService) {
        s.uiClient = sessionClient
        if (!handleRunExtra(s)) {
            val session = s.sessions.lastOrNull() ?: s.createSession()
            show(session)
        }
    }

    /** @return true if a session was created for EXTRA_RUN. */
    private fun handleRunExtra(s: LinuxService): Boolean {
        val run = intent.getStringExtra(EXTRA_RUN) ?: return false
        intent.removeExtra(EXTRA_RUN)
        show(s.createSession(LinuxEnv(this).shellRunning(run)))
        return true
    }

    private fun show(session: TerminalSession) {
        terminalView.attachSession(session)
        terminalView.setTextSize(fontSizePx)
        terminalView.requestFocus()
        refreshTabs()
    }

    // ---------------------------------------------------------------- layout

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            WindowInsetsCompat.CONSUMED
        }

        tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(
            HorizontalScrollView(this).apply {
                setBackgroundColor(0xFF1B1B1F.toInt())
                isHorizontalScrollBarEnabled = false
                addView(tabs)
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
        )

        terminalView = TerminalView(this, null).apply {
            setTerminalViewClient(viewClient)
            isFocusable = true
            isFocusableInTouchMode = true
            setTextSize(fontSizePx) // creates the renderer; must precede setTypeface
            setTypeface(Typeface.MONOSPACE)
            keepScreenOn = true
        }
        root.addView(terminalView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(buildExtraKeys(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return root
    }

    private fun refreshTabs() {
        val s = service ?: return
        tabs.removeAllViews()
        s.sessions.forEachIndexed { i, session ->
            val selected = session === terminalView.currentSession
            tabs.addView(chip("${i + 1}", selected) {
                show(session)
            }.apply {
                setOnLongClickListener {
                    s.removeSession(session)
                    afterSessionRemoved()
                    true
                }
            })
        }
        tabs.addView(chip("+", false) { show(s.createSession()) })
        tabs.addView(chip("A−", false) { changeFont(-1) })
        tabs.addView(chip("A+", false) { changeFont(+1) })
    }

    private fun chip(text: String, selected: Boolean, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setBackgroundColor(if (selected) Brand.ORANGE else Color.TRANSPARENT)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        minWidth = dp(44f).toInt()
        setPadding(dp(12f).toInt(), dp(8f).toInt(), dp(12f).toInt(), dp(8f).toInt())
        setOnClickListener { onClick() }
    }

    private fun buildExtraKeys(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun key(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            textSize = 15f
            typeface = Typeface.MONOSPACE
            setPadding(dp(14f).toInt(), dp(10f).toInt(), dp(14f).toInt(), dp(10f).toInt())
            setOnClickListener { action() }
        }.also { row.addView(it) }

        key("ESC") { sendKey(KeyEvent.KEYCODE_ESCAPE) }
        ctrlButton = key("CTRL") { ctrlSticky = !ctrlSticky; updateSticky() }
        altButton = key("ALT") { altSticky = !altSticky; updateSticky() }
        key("TAB") { sendKey(KeyEvent.KEYCODE_TAB) }
        key("←") { sendKey(KeyEvent.KEYCODE_DPAD_LEFT) }
        key("↓") { sendKey(KeyEvent.KEYCODE_DPAD_DOWN) }
        key("↑") { sendKey(KeyEvent.KEYCODE_DPAD_UP) }
        key("→") { sendKey(KeyEvent.KEYCODE_DPAD_RIGHT) }
        for (c in listOf("-", "/", "|", "~", "&", "*")) key(c) { sendChar(c.codePointAt(0)) }
        key("HOME") { sendKey(KeyEvent.KEYCODE_MOVE_HOME) }
        key("END") { sendKey(KeyEvent.KEYCODE_MOVE_END) }
        key("PGUP") { sendKey(KeyEvent.KEYCODE_PAGE_UP) }
        key("PGDN") { sendKey(KeyEvent.KEYCODE_PAGE_DOWN) }
        key("⌨") { toggleKeyboard() }

        return HorizontalScrollView(this).apply {
            setBackgroundColor(0xFF1B1B1F.toInt())
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun updateSticky() {
        ctrlButton.setBackgroundColor(if (ctrlSticky) Brand.ORANGE else Color.TRANSPARENT)
        altButton.setBackgroundColor(if (altSticky) Brand.ORANGE else Color.TRANSPARENT)
    }

    private fun consumeSticky() {
        if (ctrlSticky || altSticky) {
            terminalView.post { ctrlSticky = false; altSticky = false; updateSticky() }
        }
    }

    private fun sendKey(keyCode: Int) {
        var meta = 0
        if (ctrlSticky) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (altSticky) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        terminalView.onKeyDown(keyCode, KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        consumeSticky()
    }

    private fun sendChar(codePoint: Int) {
        terminalView.inputCodePoint(codePoint, ctrlSticky, altSticky)
        consumeSticky()
    }

    private fun toggleKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        terminalView.requestFocus()
        @Suppress("DEPRECATION")
        imm.toggleSoftInput(InputMethodManager.SHOW_IMPLICIT, 0)
    }

    private fun changeFont(delta: Int) {
        fontSizePx = (fontSizePx + delta * dp(1f).toInt()).coerceIn(dp(7f).toInt(), dp(32f).toInt())
        getPreferences(MODE_PRIVATE).edit().putInt("font_px", fontSizePx).apply()
        terminalView.setTextSize(fontSizePx)
    }

    private fun afterSessionRemoved() {
        val s = service ?: return
        val next = s.sessions.lastOrNull()
        if (next == null) finish() else show(next)
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    // ---------------------------------------------------------------- callbacks

    private val sessionClient = object : TerminalSessionClient {
        override fun onTextChanged(s: TerminalSession) {
            if (s === terminalView.currentSession) terminalView.onScreenUpdated()
        }
        override fun onTitleChanged(s: TerminalSession) = Unit
        override fun onSessionFinished(s: TerminalSession) {
            service?.removeSession(s)
            if (s === terminalView.currentSession) afterSessionRemoved() else refreshTabs()
        }
        override fun onCopyTextToClipboard(s: TerminalSession, text: String?) {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("terminal", text ?: ""))
        }
        override fun onPasteTextFromClipboard(s: TerminalSession?) {
            val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
            val text = clip?.getItemAt(0)?.coerceToText(this@TerminalActivity)?.toString() ?: return
            terminalView.mEmulator?.paste(text)
        }
        override fun onBell(s: TerminalSession) = Unit
        override fun onColorsChanged(s: TerminalSession) {
            if (s === terminalView.currentSession) terminalView.invalidate()
        }
        override fun onTerminalCursorStateChange(state: Boolean) {
            terminalView.setTerminalCursorBlinkerState(state, true)
        }
        override fun getTerminalCursorStyle(): Int? = null
        override fun logError(tag: String?, message: String?) = Unit
        override fun logWarn(tag: String?, message: String?) = Unit
        override fun logInfo(tag: String?, message: String?) = Unit
        override fun logDebug(tag: String?, message: String?) = Unit
        override fun logVerbose(tag: String?, message: String?) = Unit
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
        override fun logStackTrace(tag: String?, e: Exception?) = Unit
    }

    private val viewClient = object : TerminalViewClient {
        override fun onScale(scale: Float): Float {
            if (scale < 0.9f || scale > 1.1f) {
                changeFont(if (scale > 1f) 1 else -1)
                return 1.0f
            }
            return scale
        }
        override fun onSingleTapUp(e: MotionEvent?) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            terminalView.requestFocus()
            imm.showSoftInput(terminalView, 0)
        }
        override fun shouldBackButtonBeMappedToEscape() = false
        override fun shouldEnforceCharBasedInput() = true
        override fun shouldUseCtrlSpaceWorkaround() = false
        override fun isTerminalViewSelected() = true
        override fun copyModeChanged(copyMode: Boolean) = Unit
        override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean {
            consumeSticky()
            return false
        }
        override fun onKeyUp(keyCode: Int, e: KeyEvent?) = false
        override fun onLongPress(event: MotionEvent?) = false
        override fun readControlKey() = ctrlSticky
        override fun readAltKey() = altSticky
        override fun readShiftKey() = false
        override fun readFnKey() = false
        override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
            consumeSticky()
            return false
        }
        override fun onEmulatorSet() {
            terminalView.setTerminalCursorBlinkerRate(0)
        }
        override fun logError(tag: String?, message: String?) = Unit
        override fun logWarn(tag: String?, message: String?) = Unit
        override fun logInfo(tag: String?, message: String?) = Unit
        override fun logDebug(tag: String?, message: String?) = Unit
        override fun logVerbose(tag: String?, message: String?) = Unit
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
        override fun logStackTrace(tag: String?, e: Exception?) = Unit
    }

    companion object {
        const val EXTRA_RUN = "run"
    }
}
