# ProGuard rules for MesaDigital Pro

# General Android rules
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes SourceFile,LineNumberTable
-keepattributes InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Kotlin
-dontwarn kotlin.**
-keep class kotlin.Metadata { *; }

# kotlinx.serialization (official R8 rules)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.menupro.mesadigital.**$$serializer { *; }
-keepclassmembers class com.menupro.mesadigital.** {
    *** Companion;
}
-keepclasseswithmembers class com.menupro.mesadigital.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

# Hilt
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Ktor & OkHttp
-keep class io.ktor.** { *; }
-keep class kotlinx.coroutines.** { *; }
-dontwarn io.ktor.**
-dontwarn kotlinx.atomicfu.**
-dontwarn org.slf4j.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Gson
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# Keep app DTOs, network models, and locale state for serialization
-keep class com.menupro.mesadigital.data.** { *; }
-keep class com.menupro.mesadigital.domain.model.** { *; }
-keep class com.menupro.mesadigital.network.** { *; }
-keep class com.menupro.mesadigital.ui.i18n.** { *; }

# Timber
-dontwarn org.jetbrains.annotations.**

# Compose
-dontwarn androidx.compose.**

# Keep BuildConfig
-keep class com.menupro.mesadigital.BuildConfig { *; }
