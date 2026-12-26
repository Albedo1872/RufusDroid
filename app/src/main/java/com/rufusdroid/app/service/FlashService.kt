package com.rufusdroid.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rufusdroid.app.MainActivity
import com.rufusdroid.app.engine.DdFlasher
import com.rufusdroid.app.engine.FlashPhase
import com.rufusdroid.app.engine.Formatters
import com.rufusdroid.app.engine.SafImageSource
import com.rufusdroid.app.usb.UsbDriveManager
import com.rufusdroid.app.usb.UsbProbeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

class FlashService : Service() {

    companion object {
        private const val CHANNEL_ID = "rufusdroid_flash_channel"
        private const val NOTIFICATION_ID = 1001
        private const val VERIFY_BYTES_4MB = 4L * 1024L * 1024L
        private const val WAKE_LOCK_TIMEOUT_MS = 2L * 60L * 60L * 1000L

        const val ACTION_START = "com.rufusdroid.app.action.START_FLASH"
        const val ACTION_CANCEL = "com.rufusdroid.app.action.CANCEL_FLASH"
        const val EXTRA_DEVICE_ID = "extra_device_id"
        const val EXTRA_ISO_URI = "extra_iso_uri"
        const val EXTRA_VERIFY = "extra_verify"

        fun start(context: Context, deviceId: Int, isoUri: Uri, verify: Boolean) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_START
                data = isoUri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_ISO_URI, isoUri.toString())
                putExtra(EXTRA_VERIFY, verify)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var flashJob: Job? = null
    private lateinit var notificationManager: NotificationManager
    private lateinit var driveManager: UsbDriveManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        driveManager = UsbDriveManager(this)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (flashJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses flashing sudah berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val uriStr = intent.getStringExtra(EXTRA_ISO_URI)
                val verify = intent.getBooleanExtra(EXTRA_VERIFY, true)
                if (deviceId == -1 || uriStr.isNullOrBlank()) {
                    FlashStateHolder.log("SERVICE: Parameter flash tidak lengkap.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithNotification("Menyiapkan drive USB...", 0, indeterminate = true)
                beginFlashing(deviceId, Uri.parse(uriStr), verify)
            }
            ACTION_CANCEL -> {
                FlashStateHolder.log("SERVICE: Permintaan pembatalan diterima.")
                flashJob?.cancel(CancellationException("Dibatalkan oleh pengguna"))
            }
        }
        return START_NOT_STICKY
    }

    private fun beginFlashing(deviceId: Int, isoUri: Uri, verify: Boolean) {
        val powerManager = getSystemService(PowerManager::class.java)
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RufusDroid::FlashWakeLock")
        wakeLock.setReferenceCounted(false)

        flashJob = serviceScope.launch {
            var lastNotifNs = System.nanoTime() - 500_000_000L
            var sourceSizeBytes = 0L
            var writeStartNs = 0L
            var writeEndNs = 0L

            try {
                wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
                FlashStateHolder.log("=== MULAI SESI FLASH ===")
                FlashStateHolder.updateState {
                    FlashUiState(status = FlashStatus.PREPARING, message = "Membuka file ISO dan inisialisasi USB...")
                }

                val usbDevice = driveManager.findDeviceById(deviceId)
                    ?: throw IOException("Perangkat USB tidak lagi terhubung.")

                SafImageSource.open(contentResolver, isoUri).use { source ->
                    sourceSizeBytes = source.sizeBytes
                    FlashStateHolder.log("ISO: '${source.displayName}' (${Formatters.formatBytes(sourceSizeBytes)})")
                    FlashStateHolder.updateState {
                        it.copy(isoTotalBytes = sourceSizeBytes)
                    }

                    driveManager.openBotDevice(usbDevice, FlashStateHolder::log).use { botDevice ->
                        // Cache confirmed drive capacity so the UI card stays accurate.
                        FlashStateHolder.setProbeState(
                            deviceId,
                            UsbProbeState.Ready(
                                vendor = botDevice.vendor,
                                product = botDevice.product,
                                blockSize = botDevice.blockSize,
                                blockCount = botDevice.blockCount,
                                capacityBytes = botDevice.capacityBytes
                            )
                        )

                        val flasher = DdFlasher(logger = FlashStateHolder::log)
                        writeStartNs = System.nanoTime()

                        flasher.flash(
                            source = source,
                            device = botDevice,
                            verifyFirstBytes = if (verify) VERIFY_BYTES_4MB else 0L
                        ) { progress ->
                            val nowNs = System.nanoTime()
                            if (progress.phase == FlashPhase.SYNCING && writeEndNs == 0L) {
                                writeEndNs = nowNs
                            }

                            val status = when (progress.phase) {
                                FlashPhase.WRITING -> FlashStatus.WRITING
                                FlashPhase.SYNCING -> FlashStatus.SYNCING
                                FlashPhase.VERIFYING -> FlashStatus.VERIFYING
                            }
                            val msg = when (progress.phase) {
                                FlashPhase.WRITING -> "Menulis ke USB..."
                                FlashPhase.SYNCING -> "Menyinkronkan cache (SYNCHRONIZE CACHE)..."
                                FlashPhase.VERIFYING -> "Memverifikasi 4 MB pertama..."
                            }
                            FlashStateHolder.updateState {
                                it.copy(
                                    status = status,
                                    bytesProcessed = progress.bytesProcessed,
                                    totalBytes = progress.totalBytes,
                                    isoTotalBytes = sourceSizeBytes,
                                    speedMBps = progress.speedMBps,
                                    etaSeconds = progress.etaSeconds,
                                    message = msg,
                                    errorMessage = null
                                )
                            }

                            if (nowNs - lastNotifNs >= 500_000_000L || progress.phase == FlashPhase.SYNCING) {
                                val pct = if (progress.totalBytes > 0) {
                                    ((progress.bytesProcessed * 100) / progress.totalBytes).toInt().coerceIn(0, 100)
                                } else 0
                                val notifText = if (progress.phase == FlashPhase.SYNCING) {
                                    "Menyimpan cache ke drive USB..."
                                } else {
                                    String.format(
                                        Locale.US,
                                        "%s %d%% (%.1f MB/s)",
                                        if (progress.phase == FlashPhase.VERIFYING) "Verifikasi" else "Menulis",
                                        pct,
                                        progress.speedMBps
                                    )
                                }
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    buildNotification(notifText, pct, indeterminate = progress.phase == FlashPhase.SYNCING)
                                )
                                lastNotifNs = nowNs
                            }
                        }
                    }
                }

                val endNs = if (writeEndNs > 0L) writeEndNs else System.nanoTime()
                val elapsedSecDouble = maxOf(0.001, (endNs - writeStartNs) / 1_000_000_000.0)
                val elapsedSec = maxOf(1L, elapsedSecDouble.toLong())
                val avgMBps = if (sourceSizeBytes > 0L) {
                    (sourceSizeBytes / (1024.0 * 1024.0)) / elapsedSecDouble
                } else 0.0

                FlashStateHolder.updateState {
                    it.copy(
                        status = FlashStatus.DONE,
                        bytesProcessed = sourceSizeBytes,
                        totalBytes = sourceSizeBytes,
                        isoTotalBytes = sourceSizeBytes,
                        speedMBps = avgMBps,
                        averageSpeedMBps = avgMBps,
                        etaSeconds = 0L,
                        elapsedSeconds = elapsedSec,
                        message = "Selesai! Flashdisk/SD card aman dicabut.",
                        errorMessage = null
                    )
                }
                FlashStateHolder.log(
                    String.format(
                        Locale.US,
                        "=== FLASH SUKSES (%s, rata-rata %.2f MB/s, %s) ===",
                        Formatters.formatBytes(sourceSizeBytes),
                        avgMBps,
                        Formatters.formatEta(elapsedSec)
                    )
                )
                notificationManager.notify(
                    NOTIFICATION_ID + 1,
                    buildNotification("Flash selesai! Aman untuk mencabut drive USB.", 100, indeterminate = false, ongoing = false)
                )
            } catch (ce: CancellationException) {
                FlashStateHolder.log("STATUS: Dibatalkan oleh pengguna.")
                FlashStateHolder.updateState {
                    it.copy(
                        status = FlashStatus.CANCELLED,
                        speedMBps = 0.0,
                        etaSeconds = 0L,
                        message = "Dibatalkan. Data di drive USB mungkin tidak lengkap."
                    )
                }
            } catch (e: Throwable) {
                val errMsg = e.message ?: e::class.java.simpleName
                FlashStateHolder.log("ERROR: $errMsg")
                FlashStateHolder.updateState {
                    it.copy(
                        status = FlashStatus.ERROR,
                        speedMBps = 0.0,
                        etaSeconds = 0L,
                        message = "Terjadi kesalahan saat flashing.",
                        errorMessage = errMsg
                    )
                }
                notificationManager.notify(
                    NOTIFICATION_ID + 1,
                    buildNotification("Flash gagal: $errMsg", 0, indeterminate = false, ongoing = false)
                )
            } finally {
                if (wakeLock.isHeld) {
                    wakeLock.release()
                }
                ServiceCompat.stopForeground(this@FlashService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun startForegroundWithNotification(text: String, progress: Int, indeterminate: Boolean) {
        val notification = buildNotification(text, progress, indeterminate)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun buildNotification(
        text: String,
        progress: Int,
        indeterminate: Boolean,
        ongoing: Boolean = true
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, pendingFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("RufusDroid")
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .apply {
                if (ongoing) {
                    setProgress(100, progress, indeterminate)
                } else {
                    setAutoCancel(true)
                }
            }
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Proses Flashing USB",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Menampilkan progres penulisan image ISO ke drive USB OTG."
        }
        notificationManager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
