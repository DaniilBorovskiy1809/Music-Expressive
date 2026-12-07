# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }

# Модели, которые сериализуются в JSON (kotlinx.serialization)
-keepclassmembers class com.expressive.music.data.model.** {
    public static ** Companion;
    public static ** serializer(...);
}

# OkHttp / Conscrypt
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**

# Kotlinx serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
