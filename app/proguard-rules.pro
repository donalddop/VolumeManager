# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Preserve line number information for debugging stack traces.
-keepattributes SourceFile,LineNumberTable

-keepclassmembers class rikka.shizuku.Shizuku {
    static private rikka.shizuku.ShizukuRemoteProcess newProcess(java.lang.String[], java.lang.String[], java.lang.String);
}
# MixAllFocusPolicy overrides callbacks of the @SystemApi AudioPolicy.AudioPolicyFocusListener,
# which only exists as a compile-only stub (hidden-stub/), so R8 can't see the framework class.
-keep class moe.chensi.volume.audio.MixAllFocusPolicy$* { *; }
-dontwarn android.media.audiopolicy.**
-dontwarn android.media.AudioFocusInfo
