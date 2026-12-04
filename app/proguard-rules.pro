# termux terminal-emulator: JNI entry points are looked up by name from libtermux.so
-keep class com.termux.terminal.JNI { *; }
-keepclassmembers class com.termux.terminal.** { native <methods>; }
