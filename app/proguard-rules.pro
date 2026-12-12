# Room entities and WorkManager workers are kept by their own consumer rules.
-keep class com.sila.universal.sync.SyncWorker { *; }
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# Tink (used by security-crypto)
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
