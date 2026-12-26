# MUSE NEXUS R8 / ProGuard rules (Batch 6 release preparation)
# Targeted keep rules only — relies on consumer rules from Room, OkHttp, Coroutines, and Compose.

# kotlinx.serialization generated serializers & companion objects
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class id.musenexus.**$$serializer { *; }
-keepclassmembers class id.musenexus.** {
    *** Companion;
}
-keepclasseswithmembers class id.musenexus.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve enum valueOf / values used in Room mappers and JSON backup/restore
-keepclassmembers enum id.musenexus.domain.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep Room entity constructors/fields safe under full mode
-keep class id.musenexus.data.db.**Entity { *; }

# Suppress optional Conscrypt / BouncyCastle warnings from OkHttp if unused on platform TLS
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
