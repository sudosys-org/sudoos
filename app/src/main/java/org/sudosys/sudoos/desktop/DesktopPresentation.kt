package org.sudosys.sudoos.desktop

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display
import android.view.WindowManager

/** Full-screen Linux desktop on an external monitor, at the monitor's own resolution. */
class DesktopPresentation(
    outer: Context,
    display: Display,
    input: RemoteInput,
) : Presentation(outer, display) {

    val vnc = VncView(context, input)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(vnc)
    }
}
