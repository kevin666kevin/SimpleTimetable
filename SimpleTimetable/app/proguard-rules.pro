# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.local.simpletimetable.data.backup.**$$serializer { *; }
-keepclassmembers class com.local.simpletimetable.data.backup.** {
    *** Companion;
}
-keepclasseswithmembers class com.local.simpletimetable.data.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.local.simpletimetable.data.prefs.**$$serializer { *; }
-keepclassmembers class com.local.simpletimetable.data.prefs.** {
    *** Companion;
}
-keepclasseswithmembers class com.local.simpletimetable.data.prefs.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.local.simpletimetable.eduimport.**$$serializer { *; }
-keepclassmembers class com.local.simpletimetable.eduimport.** {
    *** Companion;
}
-keepclasseswithmembers class com.local.simpletimetable.eduimport.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room entities & database
-keep class com.local.simpletimetable.data.db.** { *; }

# Keep Glance widget classes
-keep class com.local.simpletimetable.widget.** { *; }
