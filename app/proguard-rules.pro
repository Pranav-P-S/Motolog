# MotoLog ProGuard / R8 Rules
#
# AndroidX, Compose, Room, WorkManager, and Play Services all ship consumer
# rules inside their artifacts, so only project-specific gaps are listed here.
# The previous blanket keeps (-keep class androidx.compose.**, com.example.motolog.**)
# disabled essentially all shrinking and made the < 8 MB APK budget impossible.

# --- Room ---
# Keep the generated database implementation entry points.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.paging.**

# --- Entry points referenced only from AndroidManifest.xml ---
-keep class com.example.motolog.MotoLogApplication { <init>(); }
-keep class com.example.motolog.MainActivity { <init>(); }
-keep class com.example.motolog.service.MaintenanceWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
-keep class com.example.motolog.service.MotoLogAppWidgetProvider { <init>(); }
-keep class com.example.motolog.service.RapidEntryTileService { <init>(); }

# --- Reflection-sensitive metadata ---
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# --- Optional dependencies flagged by R8 but unused at runtime ---
-dontwarn com.google.android.gms.**
-dontwarn org.slf4j.**
