package org.sudosys.sudoos.desktop

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import org.sudosys.sudoos.Brand
import org.sudosys.sudoos.LinuxService
import org.sudosys.sudoos.ServiceBinding
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The Ubuntu XFCE desktop.
 *
 * Where it is shown:
 *  - on the phone (landscape, resolution scaled down so XFCE stays readable)
 *  - on an external monitor at the monitor's full resolution ("monitor mode"); the phone
 *    then becomes a touchpad + keyboard
 *  - as a resizable window on large screens / Samsung DeX / Android desktop mode, at full
 *    resolution
 * The Linux resolution follows the screen or window size, and UI scaling follows the screen.
 */
class DesktopActivity : ComponentActivity(), DisplayManager.DisplayListener, InputManager.InputDeviceListener {

    private val input = RemoteInput()
    private lateinit var settings: DesktopSettings
    private lateinit var displayManager: DisplayManager
    private lateinit var inputManager: InputManager
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var stage: FrameLayout
    private lateinit var phoneVnc: VncView
    private lateinit var touchpad: TouchpadView
    private lateinit var status: TextView
    private lateinit var monitorButton: TextView
    private lateinit var mouseButton: TextView

    private var presentation: DesktopPresentation? = null
    /** The view currently showing the desktop (phone or monitor). */
    @Volatile private var active: VncView? = null
    private var client: RfbClient? = null
    private var destroyed = false
    private var connectAttempts = 0
    /** The user tapped "Phone" while a monitor is connected. */
    private var preferPhone = false
    private var lastDpi = -1
    private lateinit var tvButton: TextView
    private var mouseCaptured = false
    private val modButtons = mutableMapOf<Int, TextView>()

    private val binding = ServiceBinding(this) { onServiceReady(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LinuxService.closeOnExit(this)
        settings = DesktopSettings(this)
        displayManager = getSystemService(DisplayManager::class.java)
        inputManager = getSystemService(InputManager::class.java)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (!isLargeScreen()) {
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        input.onStickyConsumed = { handler.post { input.stickyModifiers = 0; updateModButtons() } }
        input.onCtrlAlt = { handler.post { setMouseCapture(false) } }
        setContentView(buildLayout())
        updateOrientation()
        displayManager.registerDisplayListener(this, handler)
        inputManager.registerInputDeviceListener(this, handler)
        binding.bind()
    }

    override fun onDestroy() {
        destroyed = true
        displayManager.unregisterDisplayListener(this)
        inputManager.unregisterInputDeviceListener(this)
        presentation?.dismiss()
        presentation = null
        client?.stop()
        binding.unbind()
        super.onDestroy()
    }

    private fun onServiceReady(s: LinuxService) {
        updateMonitor()
        val (w, h, dpi) = desiredGeometry()
        status.text = "Starting Ubuntu desktop…\nThe first start can take up to a minute."
        s.startDesktop(w, h, dpi)
        lastDpi = dpi
        connect()
    }

    // ---------------------------------------------------------------- geometry

    /** Running in a window or on a big screen: use full resolution instead of phone downscaling. */
    private fun isLargeScreen(): Boolean =
        onExternalDisplay() || resources.configuration.smallestScreenWidthDp >= 600 || isInMultiWindowMode

    private fun onExternalDisplay(): Boolean {
        val id = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display?.displayId
        else @Suppress("DEPRECATION") windowManager.defaultDisplay.displayId
        return id != null && id != Display.DEFAULT_DISPLAY
    }

    private fun updateOrientation() {
        requestedOrientation = if (!isLargeScreen() && presentation == null) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /** Desktop resolution and DPI for wherever the desktop is shown right now. */
    private fun desiredGeometry(): Triple<Int, Int, Int> {
        val p = presentation
        if (p != null) {
            val w = p.vnc.width.takeIf { it > 0 } ?: p.display.mode.physicalWidth
            val h = p.vnc.height.takeIf { it > 0 } ?: p.display.mode.physicalHeight
            val scale = settings.scale.takeIf { it > 0 } ?: DesktopSettings.autoMonitorScale(w, h)
            return Triple(even(w), even(h), (96 * scale).roundToInt())
        }
        if (settings.tvMirror) {
            // Mirrored to a TV: a normal 16:9 desktop, letterboxed on the phone
            val scale = settings.scale.takeIf { it > 0 } ?: 1f
            return Triple(1920, 1080, (96 * scale).roundToInt())
        }
        val dm = resources.displayMetrics
        var w = phoneVnc.width.takeIf { it > 0 } ?: dm.widthPixels
        var h = phoneVnc.height.takeIf { it > 0 } ?: dm.heightPixels
        if (isLargeScreen()) {
            val scale = settings.scale.takeIf { it > 0 } ?: if (onExternalDisplay()) {
                DesktopSettings.autoMonitorScale(w, h)
            } else {
                ((dm.density * 0.75f) * 4).roundToInt() / 4f // tablets: ~75% of Android's density
            }.coerceIn(1f, 3f)
            return Triple(even(w), even(h), (96 * scale).roundToInt())
        }
        // Phone: landscape, long side at most the chosen width (default 1280 or 1600), standard 96 DPI
        if (h > w) { val t = w; w = h; h = t }
        val down = max(1f, max(w, h) / settings.phoneWidth.toFloat())
        return Triple(even(w / down), even(h / down), 96)
    }

    private fun even(v: Float) = max(320, v.roundToInt() and 1.inv())
    private fun even(v: Int) = even(v.toFloat())

    private val resizeTask = object : Runnable {
        var tries = 0
        override fun run() {
            val c = client ?: return
            if (presentation == null && phoneVnc.isImeMode) return // keyboard up: keep the size
            val (w, h, dpi) = desiredGeometry()
            if (!c.canResize) {
                if (tries++ < 15) handler.postDelayed(this, 700)
                return
            }
            tries = 0
            c.setDesktopSize(w, h)
            binding.service?.desktopGeometry = Triple(w, h, dpi)
            if (dpi != lastDpi) {
                lastDpi = dpi
                binding.service?.setDesktopDpi(dpi)
            }
        }
    }

    private fun scheduleResize() {
        handler.removeCallbacks(resizeTask)
        handler.postDelayed(resizeTask, 400)
    }

    // ---------------------------------------------------------------- connection

    private fun connect() {
        if (destroyed) return
        connectAttempts++
        val password = binding.service?.desktopOptions?.password
        val c = RfbClient(rfbListener, password)
        c.maxFps = settings.maxFps
        client = c
        input.client = c
        phoneVnc.client = c
        presentation?.vnc?.client = c
        c.start("127.0.0.1", DesktopSettings.VNC_PORT)
    }

    private val rfbListener = object : RfbClient.Listener {
        override fun onConnected(width: Int, height: Int, name: String) {
            active?.onResize(width, height)
            runOnUiThread {
                status.visibility = View.GONE
                connectAttempts = 0
                scheduleResize()
            }
        }

        override fun onResize(width: Int, height: Int) {
            active?.onResize(width, height)
        }

        override fun onFramebufferUpdated(x: Int, y: Int, w: Int, h: Int) {
            active?.onUpdate(x, y, w, h)
        }

        override fun onUpdateDone() {
            active?.postInvalidateOnAnimation()
        }

        override fun onServerCutText(text: String) = runOnUiThread {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("Ubuntu", text))
        }

        override fun onDisconnected(error: Throwable?) = runOnUiThread {
            if (destroyed) return@runOnUiThread
            val service = binding.service
            val desktopAlive = service?.desktopRunning?.value == true || service?.desktopRestarting == true
            status.visibility = View.VISIBLE
            if (desktopAlive && connectAttempts < 90) {
                handler.postDelayed({ connect() }, 1000)
            } else {
                status.text = "The desktop stopped.\n\n" + logTail()
            }
        }
    }

    private fun logTail(): String = runCatching {
        binding.service?.desktopLog?.readLines()?.takeLast(15)?.joinToString("\n").orEmpty()
    }.getOrDefault("")

    // ---------------------------------------------------------------- external monitor

    /** A connected monitor we can present on (none when we ourselves run on an external display). */
    private fun externalDisplay(): Display? {
        if (onExternalDisplay()) return null
        return displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
    }

    private fun updateMonitor() {
        val ext = externalDisplay()
        monitorButton.visibility = if (ext != null) View.VISIBLE else View.GONE
        val target = if (settings.monitorMode && !preferPhone) ext else null
        val current = presentation
        if (target == null) {
            if (current != null) {
                presentation = null
                current.dismiss()
                showOn(monitor = false)
            }
        } else if (current?.display?.displayId != target.displayId) {
            current?.dismiss()
            val p = DesktopPresentation(this, target, input)
            p.vnc.onViewSizeChanged = { _, _ -> scheduleResize() }
            p.setOnDismissListener { if (presentation === p) { presentation = null; showOn(monitor = false) } }
            try {
                p.show()
            } catch (_: WindowManager.InvalidDisplayException) {
                return
            }
            presentation = p
            showOn(monitor = true)
        }
        monitorButton.text = if (presentation != null) "PHONE" else "MONITOR"
        updateOrientation()
    }

    private fun showOn(monitor: Boolean) {
        val view = if (monitor) presentation!!.vnc else phoneVnc
        view.client = client
        active = view
        client?.let { view.onResize(it.width, it.height) }
        phoneVnc.visibility = if (monitor) View.GONE else View.VISIBLE
        touchpad.visibility = if (monitor) View.VISIBLE else View.GONE
        (if (monitor) touchpad else phoneVnc).requestFocus()
        if (mouseCaptured) setMouseCapture(false)
        if (monitor && hasExternalMouse()) handler.postDelayed({ setMouseCapture(true) }, 300)
        scheduleResize()
    }

    override fun onDisplayAdded(displayId: Int) = updateMonitor()
    override fun onDisplayRemoved(displayId: Int) = updateMonitor()
    override fun onDisplayChanged(displayId: Int) {
        if (presentation?.display?.displayId == displayId) scheduleResize()
    }

    // ---------------------------------------------------------------- mouse

    private fun hasExternalMouse(): Boolean = inputManager.inputDeviceIds.any { id ->
        val d = inputManager.getInputDevice(id) ?: return@any false
        !d.isVirtual && d.supportsSource(InputDevice.SOURCE_MOUSE) &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || d.isExternal)
    }

    override fun onInputDeviceAdded(deviceId: Int) {
        if (presentation != null && hasExternalMouse() && !mouseCaptured) setMouseCapture(true)
    }
    override fun onInputDeviceRemoved(deviceId: Int) {
        if (mouseCaptured && !hasExternalMouse()) setMouseCapture(false)
    }
    override fun onInputDeviceChanged(deviceId: Int) = Unit

    /** Locks a physical mouse to the desktop (relative movement). Ctrl+Alt releases it. */
    private fun setMouseCapture(on: Boolean) {
        if (presentation != null) touchpad.setMouseCaptured(on) else phoneVnc.setMouseCaptured(on)
    }

    private fun onCaptureChanged(captured: Boolean) {
        mouseCaptured = captured
        mouseButton.setBackgroundColor(if (captured) Brand.ORANGE else Color.TRANSPARENT)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && currentFocus == null) (if (presentation != null) touchpad else phoneVnc).requestFocus()
        if (hasFocus && presentation != null && hasExternalMouse() && !mouseCaptured) setMouseCapture(true)
    }

    // ---------------------------------------------------------------- keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (input.isMouseBack(event)) return true // right click must not close the desktop
        val focus = currentFocus
        // Keys must reach Linux even when no view has focus: otherwise Tab/arrows would move Android's
        // focus around (and focusing the desktop view pops up the on-screen keyboard).
        if (focus !is VncView && focus !is TouchpadView && event.keyCode != KeyEvent.KEYCODE_BACK &&
            (input.isPhysicalKeyboard(event) || event.source and InputDevice.SOURCE_KEYBOARD != 0)
        ) {
            if (input.hardwareKey(event)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        scheduleResize()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        updateOrientation()
        scheduleResize()
    }

    // ---------------------------------------------------------------- layout

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bars = if (isLargeScreen()) insets.getInsets(WindowInsetsCompat.Type.systemBars()) else null
            v.updatePadding(top = bars?.top ?: 0, bottom = maxOf(ime.bottom, bars?.bottom ?: 0))
            if (presentation == null) phoneVnc.setImeVisible(insets.isVisible(WindowInsetsCompat.Type.ime()))
            insets
        }

        stage = FrameLayout(this)
        phoneVnc = VncView(this, input).apply {
            onViewSizeChanged = { _, _ -> if (presentation == null) scheduleResize() }
            onCaptureChanged = ::onCaptureChanged
        }
        active = phoneVnc
        touchpad = TouchpadView(this, input).apply {
            visibility = View.GONE
            onCaptureChanged = ::onCaptureChanged
        }
        stage.addView(phoneVnc, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        stage.addView(touchpad, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            textSize = 15f
            setPadding(dp(24), dp(24), dp(24), dp(24))
            text = "Connecting…"
        }
        stage.addView(status, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(stage, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE
            textSize = 14f
            gravity = Gravity.CENTER
            isFocusable = false // keys from a hardware keyboard must never move focus here
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { action() }
        }.also { bar.addView(it) }
        fun modifier(label: String, mask: Int) {
            modButtons[mask] = button(label) {
                input.stickyModifiers = input.stickyModifiers xor mask
                updateModButtons()
            }
        }

        button("⌨") { toggleKeyboard() }
        button("ESC") { input.tap(Keysyms.ESCAPE) }
        button("TAB") { input.tap(Keysyms.TAB) }
        modifier("CTRL", Keysyms.MOD_CTRL)
        modifier("ALT", Keysyms.MOD_ALT)
        modifier("SUPER", Keysyms.MOD_SUPER)
        button("←") { input.tap(Keysyms.LEFT) }
        button("↓") { input.tap(Keysyms.DOWN) }
        button("↑") { input.tap(Keysyms.UP) }
        button("→") { input.tap(Keysyms.RIGHT) }
        button("DEL") { input.tap(Keysyms.DELETE) }
        button("PASTE") { pasteClipboard() }
        monitorButton = button("MONITOR") {
            preferPhone = presentation != null
            if (!preferPhone) settings.monitorMode = true
            updateMonitor()
        }.apply { visibility = View.GONE }
        tvButton = button("TV 16:9") {
            settings.tvMirror = !settings.tvMirror
            updateTvButton()
            scheduleResize()
        }
        updateTvButton()
        mouseButton = button("MOUSE") { setMouseCapture(!mouseCaptured) }
        button("FIT") { active?.resetZoom() }
        button("STOP") {
            binding.service?.stopDesktop()
            finish()
        }

        root.addView(
            HorizontalScrollView(this).apply {
                setBackgroundColor(0xFF1B1B1F.toInt())
                isHorizontalScrollBarEnabled = false
                isFocusable = false
                addView(bar)
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
        )
        return root
    }

    private fun updateTvButton() {
        tvButton.setBackgroundColor(if (settings.tvMirror) Brand.ORANGE else Color.TRANSPARENT)
    }

    override fun onResume() {
        super.onResume()
        // The TV mirroring / scale settings may have changed on the home screen
        if (::tvButton.isInitialized) updateTvButton()
        client?.maxFps = settings.maxFps
        if (client != null) scheduleResize()
    }

    private fun updateModButtons() {
        modButtons.forEach { (mask, view) ->
            view.setBackgroundColor(if (input.stickyModifiers and mask != 0) Brand.ORANGE else Color.TRANSPARENT)
        }
    }

    /** Puts Android's clipboard into the X clipboard (then Ctrl+V in the app). */
    private fun pasteClipboard() {
        val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip ?: return
        val text = clip.getItemAt(0)?.coerceToText(this)?.toString() ?: return
        client?.clientCutText(text)
    }

    private fun toggleKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val target = if (presentation != null) touchpad else phoneVnc
        target.requestFocus()
        @Suppress("DEPRECATION")
        imm.toggleSoftInput(InputMethodManager.SHOW_IMPLICIT, 0)
    }

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
