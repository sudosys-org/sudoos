package com.sudosys.sudoos.desktop

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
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
import com.sudosys.sudoos.Brand
import com.sudosys.sudoos.LinuxService
import com.sudosys.sudoos.ServiceBinding
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Shows the Ubuntu XFCE desktop (Xvnc on localhost:5901) full screen. */
class DesktopActivity : ComponentActivity() {

    private lateinit var vnc: VncView
    private lateinit var status: TextView
    private var client: RfbClient? = null
    private var destroyed = false
    private var connectAttempts = 0
    private var modifiers = 0
    private val modButtons = mutableMapOf<Int, TextView>()

    private val binding = ServiceBinding(this) { onServiceReady(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContentView(buildLayout())
        binding.bind()
    }

    override fun onDestroy() {
        destroyed = true
        client?.stop()
        binding.unbind()
        super.onDestroy()
    }

    private fun onServiceReady(s: LinuxService) {
        val (w, h) = desktopGeometry()
        status.text = "Starting Ubuntu desktop…\nThe first start can take up to a minute."
        s.startDesktop(w, h)
        connect()
    }

    /**
     * Desktop resolution: the device's landscape aspect ratio, scaled so the long side is
     * at most 1600px; keeps XFCE readable on a phone without being blurry on tablets.
     */
    private fun desktopGeometry(): Pair<Int, Int> {
        val dm = resources.displayMetrics
        val long = max(dm.widthPixels, dm.heightPixels).toFloat()
        val short = min(dm.widthPixels, dm.heightPixels).toFloat()
        val scale = max(1f, long / 1600f)
        fun even(v: Float) = (v / scale).roundToInt() and 1.inv()
        return even(long) to even(short)
    }

    private fun connect() {
        if (destroyed) return
        connectAttempts++
        val c = RfbClient(rfbListener)
        client = c
        vnc.client = c
        c.start("127.0.0.1", 5901)
    }

    private val rfbListener = object : RfbClient.Listener {
        override fun onConnected(width: Int, height: Int, name: String) {
            vnc.onResize(width, height)
            runOnUiThread {
                status.visibility = View.GONE
                connectAttempts = 0
            }
        }

        override fun onResize(width: Int, height: Int) = vnc.onResize(width, height)

        override fun onFramebufferUpdated(x: Int, y: Int, w: Int, h: Int) = vnc.onUpdate(x, y, w, h)

        override fun onServerCutText(text: String) = runOnUiThread {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("Ubuntu", text))
        }

        override fun onDisconnected(error: Throwable?) = runOnUiThread {
            if (destroyed) return@runOnUiThread
            val desktopAlive = binding.service?.desktopRunning?.value == true
            if (desktopAlive && connectAttempts < 90) {
                status.visibility = View.VISIBLE
                vnc.postDelayed({ connect() }, 1000)
            } else {
                status.visibility = View.VISIBLE
                status.text = "The desktop stopped.\n\n" + logTail()
            }
        }
    }

    private fun logTail(): String = runCatching {
        binding.service?.desktopLog?.readLines()?.takeLast(15)?.joinToString("\n").orEmpty()
    }.getOrDefault("")

    // ---------------------------------------------------------------- layout

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(bottom = ime.bottom)
            vnc.setImeVisible(insets.isVisible(WindowInsetsCompat.Type.ime()))
            insets
        }

        val stage = FrameLayout(this)
        vnc = VncView(this).apply {
            modifierProvider = { modifiers }
            onModifiersConsumed = { post { modifiers = 0; updateModButtons() } }
        }
        stage.addView(vnc, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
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
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { action() }
        }.also { bar.addView(it) }
        fun modifier(label: String, mask: Int) {
            modButtons[mask] = button(label) {
                modifiers = modifiers xor mask
                updateModButtons()
            }
        }

        button("⌨") { toggleKeyboard() }
        button("ESC") { vnc.tap(Keysyms.ESCAPE) }
        button("TAB") { vnc.tap(Keysyms.TAB) }
        modifier("CTRL", Keysyms.MOD_CTRL)
        modifier("ALT", Keysyms.MOD_ALT)
        modifier("SUPER", Keysyms.MOD_SUPER)
        button("←") { vnc.tap(Keysyms.LEFT) }
        button("↓") { vnc.tap(Keysyms.DOWN) }
        button("↑") { vnc.tap(Keysyms.UP) }
        button("→") { vnc.tap(Keysyms.RIGHT) }
        button("DEL") { vnc.tap(Keysyms.DELETE) }
        button("PASTE") { pasteClipboard() }
        button("FIT") { vnc.resetZoom() }
        button("STOP") {
            binding.service?.stopDesktop()
            finish()
        }

        root.addView(
            HorizontalScrollView(this).apply {
                setBackgroundColor(0xFF1B1B1F.toInt())
                isHorizontalScrollBarEnabled = false
                addView(bar)
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
        )
        return root
    }

    private fun updateModButtons() {
        modButtons.forEach { (mask, view) ->
            view.setBackgroundColor(if (modifiers and mask != 0) Brand.ORANGE else Color.TRANSPARENT)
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
        vnc.requestFocus()
        @Suppress("DEPRECATION")
        imm.toggleSoftInput(InputMethodManager.SHOW_IMPLICIT, 0)
    }

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
