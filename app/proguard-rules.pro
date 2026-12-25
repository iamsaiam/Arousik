# Enable optimization and retain debug metadata for stack traces, including Package attributes for Class.getPackage()
-keepattributes Package,*Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Retain ViewModel constructors for reflection/instantiation
-keep class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}
-keep class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(...);
}

# App Data Models (keep fields for model state preservation/serialization)
-keep class com.aroet.arousik.model.** { *; }
-keep class com.aroet.arousik.data.** { *; }
-keep class com.aroet.arousik.player.EqBandInfo { *; }

# Exported Components & Services
-keep class com.aroet.arousik.service.ArousikMusicService { *; }
-keep class com.aroet.arousik.MainActivity { *; }

# Suppress benign warnings and keep WorkManager Room Database generated implementation
-dontwarn androidx.work.**
-dontwarn androidx.room.**
-dontwarn androidx.startup.**

-keep class androidx.work.impl.WorkDatabase** { *; }
-keepclassmembers class androidx.work.impl.WorkDatabase** {
    public <init>(...);
}

# SnakeYAML (YAML parser uses package metadata & reflection during static initialization)
-keep class org.yaml.snakeyaml.** { *; }
-dontwarn org.yaml.snakeyaml.**

# ICU resolves transliteration rules and resource bundles dynamically.
-keep class com.ibm.icu.** { *; }
-dontwarn com.ibm.icu.**

# Google Mobile Ads (AdMob) & Play Services
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**

# Firebase SDKs
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# AndroidX Media3
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
