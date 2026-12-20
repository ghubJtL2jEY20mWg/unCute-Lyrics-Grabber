# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.

# Room entities and database
-keep class com.example.data.local.** { *; }
-dontwarn androidx.room.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# NotificationListenerService
-keep class com.example.service.LyricsNotificationListenerService { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
