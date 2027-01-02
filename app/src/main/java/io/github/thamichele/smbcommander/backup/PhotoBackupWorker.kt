/*
 * PhotoBackupWorker.kt - the photo backup run, as WorkManager work
 *
 * Copies new photos (and videos, if chosen) from the chosen albums to the NAS, each one verified by SHA-256; skips
 * those deleted on purpose from the gallery. Never deletes anything on the phone.
 *
 * Version: 1.34.2
 */
package io.github.thamichele.smbcommander.backup

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.thamichele.smbcommander.NasChange
import io.github.thamichele.smbcommander.R
import io.github.thamichele.smbcommander.SmbCommanderApp
import io.github.thamichele.smbcommander.core.DeletedPhotos
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.StoppableNasFileSystem
import io.github.thamichele.smbcommander.data.SavedFolder
import io.github.thamichele.smbcommander.widget.BackupWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Calendar

/**
 * Copies new photos (and videos, if chosen) from the selected albums to the NAS. Never deletes anything on the phone.
 * Each file goes up under a temporary name and is renamed when complete; the ledger remembers what is done, so a run
 * cut short by Android or by leaving home picks up where it stopped.
 */
class PhotoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val app = context.applicationContext as SmbCommanderApp

    override suspend fun doWork(): Result = runLock.withLock { withContext(Dispatchers.IO) { backup() } }

    private suspend fun backup(): Result {
        val settings = app.backupSettings.load()
        val destination = settings.destination
        if (!settings.enabled || destination == null) return Result.success()
        if (!hasMediaPermission(applicationContext)) {
            finish(0, "Manca il permesso di leggere le foto", -1)
            return Result.success()
        }
        if (!app.repository.isConfigured) return Result.success()

        val pending = MediaScanner(applicationContext).items(settings.albums, settings.includeVideos)
            .filterNot { app.backupLedger.contains(it.key) }
        if (pending.isEmpty()) {
            finish(0, null, 0)
            return Result.success()
        }

        // a visible notification keeps long first backups alive; Android may refuse it when we start in background
        runCatching { setForeground(foregroundInfo(0, pending.size)) }

        val fs = StoppableNasFileSystem(app.repository.fs()) { isStopped }
        val deleted = try {
            checkFolder(fs, destination)
            // photos deleted from the gallery on purpose: never uploaded again, even after a reinstall. Without the
            // list they would all come back, so a list that cannot be read stops the run like a NAS that is away
            DeletedPhotos.read(fs, destination.share, destination.path)
        } catch (e: Exception) {
            // stopped by Android while reading: not an error to show
            if (isStopped) return Result.success()
            // most likely on a Wi-Fi away from home: the next hourly run tries again. Not a retry, which Android
            // would schedule again within seconds and then minutes, each time reading the whole gallery of the phone
            finish(0, "NAS non raggiungibile: ${e.reason()}", pending.size)
            return Result.success()
        }
        val uploader = PhotoUploader(applicationContext, fs, destination, settings.byMonth, deleted) { isStopped }
        return uploadAll(uploader, pending)
    }

    /**
     * uploadAll() - saves the photos one after the other
     * @param uploader saves one photo
     * @param pending the photos, not empty
     *
     * One unreadable or rejected photo must not block all the others: it is reported and tried again at the next run.
     * Only when the NAS does not answer any more there is no point in going on.
     *
     * Return: retry when the NAS went away, else success.
     */
    private suspend fun uploadAll(uploader: PhotoUploader, pending: List<MediaItem>): Result {
        var uploaded = 0
        var lastError: String? = null
        for ((i, item) in pending.withIndex()) {
            if (isStopped) break
            try {
                setProgress(workDataOf(PROGRESS_DONE to i, PROGRESS_TOTAL to pending.size))
                if (i % NOTIFICATION_EVERY == 0) runCatching { setForeground(foregroundInfo(i, pending.size)) }
                uploader.save(item)
                app.backupLedger.add(item.key)
                uploaded++
            } catch (e: Exception) {
                // stopped in the middle of this photo: the next run starts again from it
                if (isStopped) break
                if (!uploader.nasAnswers()) {
                    finish(uploaded, "Backup interrotto: ${e.reason()}", pending.size - uploaded)
                    return Result.retry()
                }
                lastError = "«${item.name}» non salvato: ${e.reason()}"
            }
        }
        finish(uploaded, lastError, pending.size - uploaded)
        return Result.success()
    }

    /* One look instead of the listing of a folder that may hold thousands of photos; list() gives the usual error. */
    private fun checkFolder(fs: NasFileSystem, folder: SavedFolder) {
        if (fs.stat(folder.share, folder.path)?.isDirectory != true) fs.list(folder.share, folder.path)
    }

    private fun Exception.reason(): String = message ?: javaClass.simpleName

    /** Remembers how the run went and shows it: status notification and home screen widget. */
    private fun finish(uploaded: Int, error: String?, pending: Int) {
        app.backupSettings.recordRun(uploaded, error, pending)
        // the gallery shows the new photos without waiting for a manual refresh
        if (uploaded > 0) app.backupSettings.load().destination?.let { app.nasChanged.tryEmit(NasChange(it.share, it.path)) }
        BackupNotifier.update(applicationContext)
        BackupWidget.updateAll(applicationContext)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0, 0)

    private fun foregroundInfo(done: Int, total: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Backup foto", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Backup foto sul NAS")
            .setContentText(if (total > 0) "$done di $total" else "Preparazione")
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val PROGRESS_DONE = "done"
        const val PROGRESS_TOTAL = "total"
        private const val CHANNEL = "backup"
        private const val NOTIFICATION_ID = 42

        /* Photos between two updates of the notification: Android limits how often one may change. */
        private const val NOTIFICATION_EVERY = 5

        /** The periodic run and a manual "run now" must never upload the same photo twice. */
        private val runLock = Mutex()

        /**
         * folderFor() - the NAS folder of a photo
         * @param base the backup folder
         * @param item the photo
         * @param byMonth sort into "2026/10" subfolders
         *
         * Return: the backup folder, or its subfolder for the month the photo was taken.
         */
        fun folderFor(base: String, item: MediaItem, byMonth: Boolean): String {
            if (!byMonth) return base
            val cal = Calendar.getInstance().apply { timeInMillis = item.taken }
            val month = "%02d".format(cal.get(Calendar.MONTH) + 1)
            return RemotePath.child(RemotePath.child(base, cal.get(Calendar.YEAR).toString()), month)
        }

        /**
         * remoteName() - the file name of a photo on the NAS
         * @param item the photo
         *
         * The name comes from whichever app saved the photo, so it must not pick a folder.
         *
         * Return: a plain file name.
         */
        fun remoteName(item: MediaItem): String =
            item.name.takeIf { RemotePath.isValidName(it) } ?: "media_${item.key.substringAfter(':').substringBefore(':')}"

        /**
         * openOriginal() - the bytes of a photo as uploaded
         * @param context to reach MediaStore
         * @param item the photo
         *
         * With the GPS position, which Android strips from the plain URI.
         *
         * Return: a stream the caller closes.
         */
        fun openOriginal(context: Context, item: MediaItem): InputStream =
            context.contentResolver.openInputStream(originalUri(context, item)) ?: throw IllegalStateException("file non leggibile")

        /**
         * sizeOf() - the length of a photo as uploaded
         * @param context to reach MediaStore
         * @param item the photo
         *
         * Return: the length of the file itself, or the one on record when the file does not tell it.
         */
        fun sizeOf(context: Context, item: MediaItem): Long {
            val length = context.contentResolver.openFileDescriptor(originalUri(context, item), "r")?.use { it.statSize } ?: 0
            return if (length > 0) length else item.size
        }

        /* Private: the address that gives the untouched file, where Android has one. */
        private fun originalUri(context: Context, item: MediaItem): Uri =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                MediaStore.setRequireOriginal(item.uri)
            } else item.uri

        /**
         * mediaPermissions() - the permissions to read the photos of the phone on this Android version
         *
         * Return: the permission names.
         */
        fun mediaPermissions(): Array<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

        /**
         * hasMediaPermission() - tells whether the app may read the photos of the phone
         * @param context any context
         *
         * Return: true when every permission of [mediaPermissions] is granted.
         */
        fun hasMediaPermission(context: Context): Boolean {
            val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            return ContextCompat.checkSelfPermission(context, needed) == PackageManager.PERMISSION_GRANTED
        }
    }
}
