# Roblox Booster Ultra - R8 / ProGuard rules
# Compose and Kotlin metadata rules ship with AGP; keep rules minimal and documented.

# Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlin coroutines internals used via reflection-free paths (defensive).
-dontwarn kotlinx.coroutines.**
-dontwarn org.jetbrains.annotations.**

# The app uses no reflection, no WebView, no JNI of its own.
