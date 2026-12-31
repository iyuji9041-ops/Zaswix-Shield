# Zaswix Shield R8 rules.
# Manifest components (activity, service, receivers) are kept automatically by AAPT.

# Readable crash reports from release builds.
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*
-renamesourcefileattribute SourceFile

# WorkManager instantiates workers by class name stored in its database.
-keep class com.zaswix.shield.worker.QuotaCheckWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Room / WorkManager database implementations are instantiated reflectively via
# Class.getDeclaredConstructor().newInstance(); R8 full mode strips <init>() unless kept.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class androidx.work.impl.WorkDatabase_Impl {
    <init>();
}

# AndroidX App Startup initializers & ViewModels instantiated via reflection.
-keep class * extends androidx.startup.Initializer {
    <init>();
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
}

# Enums are persisted/restored by name (BlockNetworkMode, NetKind).
-keepclassmembers enum com.zaswix.shield.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
