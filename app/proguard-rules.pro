# R8 / ProGuard Keep Rules for LearnHub Release Build

# Preserve line numbers and source file attributes for crash reporting / stack traces
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Dontwarn for JVM-only classes referenced by Ktor / Kotlin libraries
-dontwarn java.lang.management.**
-dontwarn io.ktor.**
-dontwarn io.github.jan_tennert.supabase.**

# Kotlin Serialization & DTO Data Models
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
    @kotlinx.serialization.SerialName <fields>;
}
-keepclassmembers class * {
    *** Companion;
}
-keepclassmembers class **$serializer {
    *** INSTANCE;
}
-keep interface kotlinx.serialization.KSerializer

# LearnHub Data Models, DTOs & Room Entities
-keep class com.example.learnhub.data.** { *; }
-keep class com.example.learnhub.lms.** { *; }
-keep class com.example.learnhub.auth.** { *; }
-keep class com.example.learnhub.files.** { *; }
-keep class com.example.learnhub.phase3contract.** { *; }

# Supabase SDK
-keep class io.github.jan_tennert.supabase.** { *; }

# Ktor HTTP Client
-keep class io.ktor.** { *; }

# Android Room Persistence
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**
-keepclassmembers class * {
    @androidx.room.Dao *;
    @androidx.room.Entity *;
}

# AndroidX Media3 / ExoPlayer
-keep class androidx.media3.** { *; }

# WorkManager
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
