# Vosk loads libvosk through JNA, which resolves classes and fields by name at runtime.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# The bundled SQLite driver and sqlite-vec extension are reached from native code.
-keep class androidx.sqlite.driver.bundled.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
