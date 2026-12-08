# Keep kotlinx-serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.qip.sbar.**$$serializer { *; }
-keepclassmembers class com.qip.sbar.** { *** Companion; }
-keepclasseswithmembers class com.qip.sbar.** { kotlinx.serialization.KSerializer serializer(...); }
