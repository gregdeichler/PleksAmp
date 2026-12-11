# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.amptv.plex.data.plex.**$$serializer { *; }
-keepclassmembers class com.amptv.plex.data.plex.** {
    *** Companion;
}
-keepclasseswithmembers class com.amptv.plex.data.plex.** {
    kotlinx.serialization.KSerializer serializer(...);
}
