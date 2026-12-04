# termux terminal-emulator: JNI entry points are looked up by name from libtermux.so
-keep class com.termux.terminal.JNI { *; }
-keepclassmembers class com.termux.terminal.** { native <methods>; }
# Ctrl+Shift+C copies the terminal selection through this package-private method (reflection)
-keepclassmembers class com.termux.view.TerminalView { *** getTextSelectionCursorController(); }
-keep class com.termux.view.textselection.TextSelectionCursorController { public *; }
