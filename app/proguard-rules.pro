# ==============================================================================
# TermuxDock Release ProGuard / R8 Rules
# ==============================================================================
# Preserves WebView JavaScript Bridge interfaces, Kotlin Coroutines, OkHttp,
# Jetpack DataStore, and clean crash stack trace metadata.

# 1. Preserve all @JavascriptInterface methods & bridge class for Android WebView
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.example.webui.GatewayJsBridge {
    public *;
}
-keep @androidx.annotation.Keep class * {
    *;
}
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# 2. Preserve Kotlin metadata & Coroutines internals
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# 3. OkHttp / Okio release safety (no optional Conscrypt/BouncyCastle warnings)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# 4. Jetpack DataStore Preferences
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# 5. Strip verbose debug logs in release builds while keeping errors & stack lines
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
