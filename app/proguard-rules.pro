# Hardened R8 Obfuscation & Shrinking Rules for DriftSound Release APK/AAB

# Flatten package hierarchy and obfuscate internal classes cleanly
-repackageclasses 'o'
-allowaccessmodification

# Preserve line numbers with generic SourceFile name so crash reports retrace cleanly via mapping.txt
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable

# Strip all android.util.Log calls in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}

# Keep Retrofit & OkHttp service contracts and Moshi codegen adapters cleanly
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}
-keepclassmembers class * extends com.squareup.moshi.JsonAdapter {
    public <init>(...);
}
-keep @com.squareup.moshi.JsonClass class * { *; }
-keep class com.brgvlabs.driftsound.**JsonAdapter { *; }

# Keep persisted enum names used with valueOf() in DataStore/Room (SleepGradientTheme, SynthNoiseColor, etc.)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep enum com.brgvlabs.driftsound.** { *; }

# Keep Room Entities & DAOs needed for SQLite schema mapping
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
