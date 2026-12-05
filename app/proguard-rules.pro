# Zaswix Shield R8 rules.
# Manifest components (activity, service, receivers) are kept automatically by AAPT.

# Readable crash reports from release builds.
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*
-renamesourcefileattribute SourceFile

# WorkManager instantiates workers by class name stored in its database.
-keep class com.zaswix.shield.worker.QuotaCheckWorker { *; }

# Enums are persisted/restored by name (BlockNetworkMode, NetKind).
-keepclassmembers enum com.zaswix.shield.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
