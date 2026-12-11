# R8 rules for the release build (build.gradle.kts). The libraries bring their own; these cover what they leave out.

# A crash in the notifications log (NotificationLog) keeps its line numbers; the release's mapping file turns the
# renamed classes back.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Saved paper trades, scans, alerts and notifications store enum names and read them back with valueOf.
-keepclassmembers enum com.rohit.share_scan.** { <fields>; }

# WorkManager stores each queued job's worker class by name, so a renamed worker would never run again after an update.
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# Credential Manager finds its Google Play provider by class name (Google sign-in, AccountManager).
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
