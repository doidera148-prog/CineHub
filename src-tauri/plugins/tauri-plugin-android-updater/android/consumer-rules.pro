# WorkManager creates its Room database through reflection. Keep the generated
# implementation's binary name and public no-argument constructor under R8.
-keep class androidx.work.impl.WorkDatabase_Impl {
    public <init>();
}

# WorkManager persists the Worker class name and instantiates it reflectively.
-keep class com.cinehub.updater.AndroidUpdateNotificationWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
