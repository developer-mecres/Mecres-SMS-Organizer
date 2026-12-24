# Keep kotlinx.serialization metadata for rule packs and extraction schema.
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class com.mecres.**$$serializer { *; }
-keepclassmembers class com.mecres.** { *** Companion; }

# Sentry refers to an Android class that is newer than the compile SDK.
-dontwarn android.app.AnrWarningResult
