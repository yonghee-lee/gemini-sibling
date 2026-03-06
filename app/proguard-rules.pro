# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.

# Gemini Sibling - ProGuard rules for Android 7.1.1 (API 25)

# Keep application class
-keep class com.gemini.sibling.GeminiSiblingApp { *; }

# Keep all service classes
-keep class com.gemini.sibling.service.** { *; }

# Keep all receivers
-keep class com.gemini.sibling.receiver.** { *; }

# Keep all activities
-keep class com.gemini.sibling.ui.** { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}

# Keep JSON parsing
-keep class org.json.** { *; }
