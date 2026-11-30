# Vosk loads libvosk through JNA, which resolves classes and fields by name at runtime.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# JNI entry points are reached from native code by name.
-keepclasseswithmembernames class * { native <methods>; }
