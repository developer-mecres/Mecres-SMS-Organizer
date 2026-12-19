# Keep kotlinx.serialization metadata for rule packs and extraction schema.
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class com.mecres.**$$serializer { *; }
-keepclassmembers class com.mecres.** { *** Companion; }
