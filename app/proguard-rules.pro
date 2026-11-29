# kotlinx.serialization ships its own consumer rules; these keep our model serializers explicit.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.apexdash.** {
    *** Companion;
}
-keepclasseswithmembers class com.apexdash.** {
    kotlinx.serialization.KSerializer serializer(...);
}
