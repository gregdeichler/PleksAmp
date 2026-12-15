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
-keep,includedescriptorclasses class com.amptv.plex.lan.**$$serializer { *; }
-keepclassmembers class com.amptv.plex.lan.** {
    *** Companion;
}
-keepclasseswithmembers class com.amptv.plex.lan.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.amptv.plex.update.**$$serializer { *; }
-keepclassmembers class com.amptv.plex.update.** {
    *** Companion;
}
-keepclasseswithmembers class com.amptv.plex.update.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.amptv.plex.scrobble.**$$serializer { *; }
-keepclassmembers class com.amptv.plex.scrobble.** {
    *** Companion;
}
-keepclasseswithmembers class com.amptv.plex.scrobble.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.amptv.plex.discovery.**$$serializer { *; }
-keepclassmembers class com.amptv.plex.discovery.** {
    *** Companion;
}
-keepclasseswithmembers class com.amptv.plex.discovery.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn androidx.media3.exoplayer.hls.**
