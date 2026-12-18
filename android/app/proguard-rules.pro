# Release shrinking rules. Hilt, Room, WorkManager, Compose and the AndroidX libraries ship their own
# consumer rules; only what reflection reaches by name is kept here.

# kotlinx.serialization: keep the generated serializers and companions of the API models and the
# app's own @Serializable classes.
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions, RuntimeVisibleAnnotations
-dontnote kotlinx.serialization.**
-keepclassmembers class **$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.fotobunker.**$$serializer { *; }

# Retrofit reads the generated client's interfaces and their annotations by reflection.
-keep interface app.fotobunker.api.generated.api.** { *; }
-keep class app.fotobunker.api.generated.model.** { *; }
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn retrofit2.KotlinExtensions
-dontwarn retrofit2.KotlinExtensions$*

# OkHttp and Okio optional platform classes that are absent on Android.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
