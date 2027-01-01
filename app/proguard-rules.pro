# Rules for the release build (R8). The map and routing libraries are called from native code and through
# reflection (Moshi reads the routing models), so their classes are kept as they are. They are small next to
# their native libraries, which R8 does not touch anyway.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations

-keep class org.maplibre.** { *; }
-keep class com.valhalla.** { *; }
-keep class io.github.rallista.** { *; }
-dontwarn org.maplibre.**
-dontwarn com.valhalla.**
-dontwarn io.github.rallista.**

# Moshi with Kotlin reflection needs the Kotlin metadata of the classes it reads.
-keep class kotlin.Metadata { *; }
-keep class com.squareup.moshi.** { *; }
-dontwarn com.squareup.moshi.**
-dontwarn javax.annotation.**
