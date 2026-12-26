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
import com.rufusdroid.app.engine.DiskFormatter
import com.rufusdroid.app.engine.FlashPhase
import com.rufusdroid.app.engine.FormatOperation
import com.rufusdroid.app.engine.FormatRequest
import com.rufusdroid.app.engine.Formatters
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.PersistencePreset
import com.rufusdroid.app.engine.PersistenceRequest
import com.rufusdroid.app.engine.SafImageSource
import com.rufusdroid.app.engine.TargetFilesystem
import com.rufusdroid.app.engine.AndroidVentoyAssetProvider
import com.rufusdroid.app.engine.VentoyDetector
import com.rufusdroid.app.engine.VentoyInstaller
import com.rufusdroid.app.engine.VentoyOperation
import com.rufusdroid.app.engine.VentoyRequest
import com.rufusdroid.app.engine.AndroidUefiNtfsProvider
import com.rufusdroid.app.engine.VerifyMode
import com.rufusdroid.app.engine.WindowsIsoFlasher
import com.rufusdroid.app.engine.WindowsIsoPhase
import com.rufusdroid.app.engine.WindowsIsoRequest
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
        private const val WAKE_LOCK_TIMEOUT_MS = 2L * 60L * 60L * 1000L

        const val ACTION_START = "com.rufusdroid.app.action.START_FLASH"
        const val ACTION_FORMAT = "com.rufusdroid.app.action.START_FORMAT"
        const val ACTION_VENTOY = "com.rufusdroid.app.action.START_VENTOY"
        const val ACTION_WINDOWS_ISO = "com.rufusdroid.app.action.START_WINDOWS_ISO"
        const val ACTION_CANCEL = "com.rufusdroid.app.action.CANCEL_FLASH"

        const val EXTRA_DEVICE_ID = "extra_device_id"
        const val EXTRA_ISO_URI = "extra_iso_uri"
        const val EXTRA_VERIFY_MODE = "extra_verify_mode"
        const val EXTRA_HIGH_SPEED = "extra_high_speed"
        const val EXTRA_PERSIST_ENABLED = "extra_persist_enabled"
        const val EXTRA_PERSIST_SIZE = "extra_persist_size"
        const val EXTRA_PERSIST_ALL = "extra_persist_all"
        const val EXTRA_PERSIST_PRESET = "extra_persist_preset"
        const val EXTRA_PERSIST_LABEL = "extra_persist_label"

        const val EXTRA_FORMAT_OP = "extra_format_op"
        const val EXTRA_FORMAT_SCHEME = "extra_format_scheme"
        const val EXTRA_FORMAT_FS = "extra_format_fs"
        const val EXTRA_FORMAT_CLUSTER = "extra_format_cluster"
        const val EXTRA_FORMAT_ALIGN4K = "extra_format_align4k"
        const val EXTRA_FORMAT_LABEL = "extra_format_label"

        const val EXTRA_VENTOY_OP = "extra_ventoy_op"
        const val EXTRA_VENTOY_SB = "extra_ventoy_sb"
        const val EXTRA_WIN_BYPASS_TPM = "extra_win_bypass_tpm"
        const val EXTRA_WIN_BYPASS_NRO = "extra_win_bypass_nro"
        const val EXTRA_WIN_NO_BITLOCKER = "extra_win_no_bitlocker"
        const val EXTRA_WIN_NO_TELEMETRY = "extra_win_no_telemetry"
        const val EXTRA_WIN_LOCAL_USER = "extra_win_local_user"

        fun startFlash(
            context: Context,
            deviceId: Int,
            isoUri: Uri,
            verifyMode: VerifyMode,
            highSpeed: Boolean,
            persistence: PersistenceRequest? = null
        ) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_START
                data = isoUri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_ISO_URI, isoUri.toString())
                putExtra(EXTRA_VERIFY_MODE, verifyMode.name)
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
                if (persistence != null && persistence.isActive) {
                    putExtra(EXTRA_PERSIST_ENABLED, true)
                    putExtra(EXTRA_PERSIST_SIZE, persistence.sizeBytes)
                    putExtra(EXTRA_PERSIST_ALL, persistence.useAllRemaining)
                    putExtra(EXTRA_PERSIST_PRESET, persistence.preset.name)
                    putExtra(EXTRA_PERSIST_LABEL, persistence.customLabel)
                }
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startFormat(context: Context, deviceId: Int, request: FormatRequest, highSpeed: Boolean) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_FORMAT
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_FORMAT_OP, request.operation.name)
                putExtra(EXTRA_FORMAT_SCHEME, request.scheme.name)
                putExtra(EXTRA_FORMAT_FS, request.filesystem.name)
                putExtra(EXTRA_FORMAT_CLUSTER, request.clusterSizeBytes)
                putExtra(EXTRA_FORMAT_ALIGN4K, request.align4k)
                putExtra(EXTRA_FORMAT_LABEL, request.volumeLabel)
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startVentoy(context: Context, deviceId: Int, request: VentoyRequest, highSpeed: Boolean) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_VENTOY
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_VENTOY_OP, request.operation.name)
                putExtra(EXTRA_FORMAT_SCHEME, request.scheme.name)
                putExtra(EXTRA_FORMAT_FS, request.filesystem.name)
                putExtra(EXTRA_FORMAT_CLUSTER, request.clusterSizeBytes)
                putExtra(EXTRA_VENTOY_SB, request.secureBoot)
                putExtra(EXTRA_FORMAT_ALIGN4K, request.align4k)
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startWindowsIso(
            context: Context,
            deviceId: Int,
            isoUri: Uri,
            request: WindowsIsoRequest,
            highSpeed: Boolean
        ) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_WINDOWS_ISO
                data = isoUri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_ISO_URI, isoUri.toString())
                putExtra(EXTRA_FORMAT_SCHEME, request.scheme.name)
                putExtra(EXTRA_FORMAT_LABEL, request.volumeLabel)
                putExtra(EXTRA_FORMAT_CLUSTER, request.clusterSizeBytes)
                putExtra(EXTRA_WIN_BYPASS_TPM, request.bypassTpmRamSecureBoot)
                putExtra(EXTRA_WIN_BYPASS_NRO, request.bypassOnlineAccount)
                putExtra(EXTRA_WIN_NO_BITLOCKER, request.disableBitLocker)
                putExtra(EXTRA_WIN_NO_TELEMETRY, request.disableDataCollection)
                putExtra(EXTRA_WIN_LOCAL_USER, request.localUsername)
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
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
    private var activeJob: Job? = null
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
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val uriStr = intent.getStringExtra(EXTRA_ISO_URI)
                val verifyMode = intent.getStringExtra(EXTRA_VERIFY_MODE)
                    ?.let { runCatching { VerifyMode.valueOf(it) }.getOrNull() }
                    ?: VerifyMode.FIRST_4MB
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                if (deviceId == -1 || uriStr.isNullOrBlank()) {
                    FlashStateHolder.log("SERVICE: Parameter flash tidak lengkap.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val persistence = if (intent.getBooleanExtra(EXTRA_PERSIST_ENABLED, false)) {
                    val preset = intent.getStringExtra(EXTRA_PERSIST_PRESET)
                        ?.let { runCatching { PersistencePreset.valueOf(it) }.getOrNull() }
                        ?: PersistencePreset.UBUNTU
                    PersistenceRequest(
                        enabled = true,
                        sizeBytes = intent.getLongExtra(EXTRA_PERSIST_SIZE, 0L),
                        useAllRemaining = intent.getBooleanExtra(EXTRA_PERSIST_ALL, false),
                        preset = preset,
                        customLabel = intent.getStringExtra(EXTRA_PERSIST_LABEL) ?: preset.defaultLabel
                    )
                } else null
                startForegroundWithNotification("Menyiapkan drive USB...", 0, indeterminate = true)
                beginFlashing(deviceId, Uri.parse(uriStr), verifyMode, highSpeed, persistence)
            }
            ACTION_FORMAT -> {
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                if (deviceId == -1) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val op = intent.getStringExtra(EXTRA_FORMAT_OP)
                    ?.let { runCatching { FormatOperation.valueOf(it) }.getOrNull() }
                    ?: FormatOperation.QUICK_FORMAT
                val scheme = intent.getStringExtra(EXTRA_FORMAT_SCHEME)
                    ?.let { runCatching { PartitionScheme.valueOf(it) }.getOrNull() }
                    ?: PartitionScheme.MBR
                val fs = intent.getStringExtra(EXTRA_FORMAT_FS)
                    ?.let { runCatching { TargetFilesystem.valueOf(it) }.getOrNull() }
                    ?: TargetFilesystem.EXFAT
                val cluster = intent.getIntExtra(EXTRA_FORMAT_CLUSTER, 0)
                val align4k = intent.getBooleanExtra(EXTRA_FORMAT_ALIGN4K, true)
                val label = intent.getStringExtra(EXTRA_FORMAT_LABEL) ?: ""
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                val req = FormatRequest(op, scheme, fs, cluster, align4k, label)
                startForegroundWithNotification("Menyiapkan format USB...", 0, indeterminate = true)
                beginFormatting(deviceId, req, highSpeed)
            }
            ACTION_VENTOY -> {
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                if (deviceId == -1) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val op = intent.getStringExtra(EXTRA_VENTOY_OP)
                    ?.let { runCatching { VentoyOperation.valueOf(it) }.getOrNull() }
                    ?: VentoyOperation.INSTALL
                val scheme = intent.getStringExtra(EXTRA_FORMAT_SCHEME)
                    ?.let { runCatching { PartitionScheme.valueOf(it) }.getOrNull() }
                    ?: PartitionScheme.MBR
                val targetFs = intent.getStringExtra(EXTRA_FORMAT_FS)
                    ?.let { runCatching { TargetFilesystem.valueOf(it) }.getOrNull() }
                    ?: TargetFilesystem.EXFAT
                val cluster = intent.getIntExtra(EXTRA_FORMAT_CLUSTER, 0)
                val sb = intent.getBooleanExtra(EXTRA_VENTOY_SB, true)
                val align4k = intent.getBooleanExtra(EXTRA_FORMAT_ALIGN4K, true)
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                val req = VentoyRequest(op, scheme, targetFs, cluster, sb, align4k)
                startForegroundWithNotification("Menyiapkan Ventoy (${op.label})...", 0, indeterminate = true)
                beginVentoy(deviceId, req, highSpeed)
            }
            ACTION_WINDOWS_ISO -> {
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val uriStr = intent.getStringExtra(EXTRA_ISO_URI)
                if (deviceId == -1 || uriStr.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val scheme = intent.getStringExtra(EXTRA_FORMAT_SCHEME)
                    ?.let { runCatching { PartitionScheme.valueOf(it) }.getOrNull() }
                    ?: PartitionScheme.GPT
                val req = WindowsIsoRequest(
                    scheme = scheme,
                    volumeLabel = intent.getStringExtra(EXTRA_FORMAT_LABEL) ?: "WIN_INSTALL",
                    clusterSizeBytes = intent.getIntExtra(EXTRA_FORMAT_CLUSTER, 0),
                    bypassTpmRamSecureBoot = intent.getBooleanExtra(EXTRA_WIN_BYPASS_TPM, true),
                    bypassOnlineAccount = intent.getBooleanExtra(EXTRA_WIN_BYPASS_NRO, true),
                    disableBitLocker = intent.getBooleanExtra(EXTRA_WIN_NO_BITLOCKER, true),
                    disableDataCollection = intent.getBooleanExtra(EXTRA_WIN_NO_TELEMETRY, false),
                    localUsername = intent.getStringExtra(EXTRA_WIN_LOCAL_USER) ?: ""
                )
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                startForegroundWithNotification("Menyiapkan USB Windows...", 0, indeterminate = true)
                beginWindowsIso(deviceId, Uri.parse(uriStr), req, highSpeed)
            }
            ACTION_CANCEL -> {
                FlashStateHolder.log("SERVICE: Permintaan pembatalan diterima.")
                activeJob?.cancel(CancellationException("Dibatalkan oleh pengguna"))
            }
        }
        return START_NOT_STICKY
    }

    private fun beginFlashing(deviceId: Int, isoUri: Uri, verifyMode: VerifyMode, highSpeed: Boolean, persistence: PersistenceRequest?) {
        runWithWakeLock {
            var lastNotifNs = System.nanoTime() - 500_000_000L
            var sourceSizeBytes = 0L
            var writeStartNs = 0L
            var writeEndNs = 0L

            FlashStateHolder.log("=== MULAI SESI FLASH (verify=${verifyMode.label}, highSpeed=$highSpeed) ===")
            FlashStateHolder.updateState {
                FlashUiState(status = FlashStatus.PREPARING, message = "Membuka file ISO dan inisialisasi USB...")
            }

            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            SafImageSource.open(contentResolver, isoUri).use { source ->
                sourceSizeBytes = source.sizeBytes
                FlashStateHolder.log("ISO: '${source.displayName}' (${Formatters.formatBytes(sourceSizeBytes)})")
                FlashStateHolder.updateState { it.copy(isoTotalBytes = sourceSizeBytes) }

                driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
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

                    val flasher = DdFlasher(
                        chunkSizeBytes = botDevice.recommendedChunkBytes,
                        logger = FlashStateHolder::log
                    )
                    writeStartNs = System.nanoTime()

                    flasher.flash(
                        source = source,
                        device = botDevice,
                        verifyFirstBytes = verifyMode.maxBytes,
                        persistence = persistence
                    ) { progress ->
                        val nowNs = System.nanoTime()
                        if (progress.phase == FlashPhase.SYNCING && writeEndNs == 0L) {
                            writeEndNs = nowNs
                        }

                        val status = when (progress.phase) {
                            FlashPhase.WRITING -> FlashStatus.WRITING
                            FlashPhase.SYNCING -> FlashStatus.SYNCING
                            FlashPhase.VERIFYING -> FlashStatus.VERIFYING
                            FlashPhase.PERSISTENCE -> FlashStatus.FORMATTING
                        }
                        val msg = when (progress.phase) {
                            FlashPhase.WRITING -> "Menulis ke USB..."
                            FlashPhase.SYNCING -> "Menyinkronkan cache..."
                            FlashPhase.VERIFYING -> if (verifyMode == VerifyMode.FULL) {
                                "Memverifikasi seluruh image..."
                            } else {
                                "Memverifikasi 4 MB pertama..."
                            }
                            FlashPhase.PERSISTENCE -> "Membuat partisi persisten ext4..."
                        }
                        FlashStateHolder.updateState {
                            it.copy(
                                status = status,
                                bytesProcessed = progress.bytesProcessed,
                                totalBytes = progress.totalBytes,
                                isoTotalBytes = sourceSizeBytes,
                                customFraction = if (progress.phase == FlashPhase.PERSISTENCE) (progress.bytesProcessed / 100f).coerceIn(0f, 1f) else null,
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
                            } else if (progress.phase == FlashPhase.PERSISTENCE) {
                                "Membuat partisi persisten ext4... $pct%"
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

            val summary = String.format(
                Locale.US,
                "%s · %.2f MB/s · %s",
                Formatters.formatBytes(sourceSizeBytes),
                avgMBps,
                Formatters.formatEta(elapsedSec)
            )
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    bytesProcessed = sourceSizeBytes,
                    totalBytes = sourceSizeBytes,
                    isoTotalBytes = sourceSizeBytes,
                    customFraction = 1f,
                    speedMBps = avgMBps,
                    averageSpeedMBps = avgMBps,
                    etaSeconds = 0L,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = "Selesai! Flashdisk/SD card aman dicabut.",
                    errorMessage = null
                )
            }
            FlashStateHolder.log("=== FLASH SUKSES ($summary) ===")
            notificationManager.notify(
                NOTIFICATION_ID + 1,
                buildNotification("Flash selesai! ($summary)", 100, indeterminate = false, ongoing = false)
            )
        }
    }

    private fun beginFormatting(deviceId: Int, request: FormatRequest, highSpeed: Boolean) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var lastNotifNs = startNs - 400_000_000L
            FlashStateHolder.log(
                "=== MULAI ${request.operation.name} (${request.scheme.name}, ${request.filesystem.name}, " +
                    "cluster=${if (request.clusterSizeBytes == 0) "auto" else "${request.clusterSizeBytes / 1024}KB"}, " +
                    "align4k=${request.align4k}) ==="
            )
            FlashStateHolder.updateState {
                FlashUiState(status = FlashStatus.PREPARING, message = "Menyiapkan drive USB...")
            }

            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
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

                DiskFormatter.execute(
                    device = botDevice,
                    request = request,
                    logger = FlashStateHolder::log
                ) { fraction, msg ->
                    FlashStateHolder.updateState {
                        it.copy(
                            status = FlashStatus.FORMATTING,
                            customFraction = fraction,
                            bytesProcessed = 0L,
                            totalBytes = 0L,
                            message = msg,
                            errorMessage = null
                        )
                    }
                    val now = System.nanoTime()
                    if (now - lastNotifNs >= 400_000_000L || fraction >= 1f) {
                        val pct = (fraction * 100f).toInt().coerceIn(0, 100)
                        notificationManager.notify(
                            NOTIFICATION_ID,
                            buildNotification("$msg ($pct%)", pct, indeterminate = false)
                        )
                        lastNotifNs = now
                    }
                }
            }

            val elapsedSec = maxOf(1L, ((System.nanoTime() - startNs) / 1_000_000_000L))
            val summary = if (request.operation == FormatOperation.WIPE_ONLY) {
                "Wipe 1 MB selesai · ${Formatters.formatEta(elapsedSec)}"
            } else {
                "${request.scheme.name} · ${request.filesystem.label} · ${Formatters.formatEta(elapsedSec)}"
            }
            val doneMsg = if (request.operation == FormatOperation.WIPE_ONLY) {
                "Tabel partisi berhasil dihapus!"
            } else {
                "Format selesai! Cabut & colok ulang agar terbaca OS."
            }
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    customFraction = 1f,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = doneMsg,
                    errorMessage = null
                )
            }
            FlashStateHolder.log("=== OPERASI FORMAT SUKSES ($summary) ===")
            notificationManager.notify(
                NOTIFICATION_ID + 1,
                buildNotification("$doneMsg ($summary)", 100, indeterminate = false, ongoing = false)
            )
        }
    }

    private fun beginVentoy(deviceId: Int, request: VentoyRequest, highSpeed: Boolean) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var lastNotifNs = startNs - 400_000_000L
            FlashStateHolder.log("=== MULAI VENTOY ${request.operation.name} ===")
            FlashStateHolder.updateState {
                FlashUiState(status = FlashStatus.PREPARING, message = "Menyiapkan drive USB...")
            }

            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            val assetProvider = AndroidVentoyAssetProvider(assets)
            val meta = assetProvider.loadMeta()

            driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
                val onProg: (Float, String) -> Unit = { fraction, msg ->
                    FlashStateHolder.updateState {
                        it.copy(
                            status = FlashStatus.VENTOY,
                            customFraction = fraction,
                            bytesProcessed = 0L,
                            totalBytes = 0L,
                            message = msg,
                            errorMessage = null
                        )
                    }
                    val now = System.nanoTime()
                    if (now - lastNotifNs >= 400_000_000L || fraction >= 1f) {
                        val pct = (fraction * 100f).toInt().coerceIn(0, 100)
                        notificationManager.notify(
                            NOTIFICATION_ID,
                            buildNotification("$msg ($pct%)", pct, indeterminate = false)
                        )
                        lastNotifNs = now
                    }
                }

                when (request.operation) {
                    VentoyOperation.INSTALL -> VentoyInstaller.install(botDevice, assetProvider, request, FlashStateHolder::log, onProg)
                    VentoyOperation.UPDATE -> VentoyInstaller.update(botDevice, assetProvider, request.secureBoot, FlashStateHolder::log, onProg)
                    VentoyOperation.CLEAN -> VentoyInstaller.clean(botDevice, FlashStateHolder::log, onProg)
                }

                val updatedVentoy = runCatching { VentoyDetector.detect(botDevice, meta) }.getOrNull()
                FlashStateHolder.setProbeState(
                    deviceId,
                    UsbProbeState.Ready(
                        vendor = botDevice.vendor,
                        product = botDevice.product,
                        blockSize = botDevice.blockSize,
                        blockCount = botDevice.blockCount,
                        capacityBytes = botDevice.capacityBytes,
                        ventoyInfo = updatedVentoy
                    )
                )
            }

            val elapsedSec = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000_000L)
            val verLabel = meta?.version?.let { "v$it" } ?: ""
            val (summary, doneMsg) = when (request.operation) {
                VentoyOperation.INSTALL -> Pair(
                    "Ventoy $verLabel · ${request.scheme.name} · ${request.filesystem.label} · ${Formatters.formatEta(elapsedSec)}",
                    "Ventoy terinstal! Cabut & colok ulang untuk menyalin ISO."
                )
                VentoyOperation.UPDATE -> Pair(
                    "Diperbarui ke $verLabel · ${Formatters.formatEta(elapsedSec)}",
                    "Ventoy diperbarui! File ISO tetap aman."
                )
                VentoyOperation.CLEAN -> Pair(
                    "Ventoy dibersihkan · ${Formatters.formatEta(elapsedSec)}",
                    "Ventoy dihapus. Format drive di tab Format agar terbaca lagi."
                )
            }
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    customFraction = 1f,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = doneMsg,
                    errorMessage = null
                )
            }
            FlashStateHolder.log("=== VENTOY ${request.operation.name} SUKSES ($summary) ===")
            notificationManager.notify(
                NOTIFICATION_ID + 1,
                buildNotification("$doneMsg ($summary)", 100, indeterminate = false, ongoing = false)
            )
        }
    }

    private fun beginWindowsIso(
        deviceId: Int,
        isoUri: Uri,
        request: WindowsIsoRequest,
        highSpeed: Boolean
    ) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var extractStartNs = 0L
            var lastNotifNs = startNs - 400_000_000L
            var extractedTotal = 0L
            FlashStateHolder.log("=== MULAI BUAT USB WINDOWS (${request.scheme.name}, NTFS + UEFI:NTFS) ===")
            FlashStateHolder.updateState {
                FlashUiState(status = FlashStatus.PREPARING, message = "Membuka ISO Windows & inisialisasi USB...")
            }

            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            val assetProvider = AndroidUefiNtfsProvider(assets)
            SafImageSource.open(contentResolver, isoUri).use { source ->
                extractedTotal = source.sizeBytes
                FlashStateHolder.log("ISO: '${source.displayName}' (${Formatters.formatBytes(source.sizeBytes)})")
                driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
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
                    WindowsIsoFlasher.flash(
                        source = source,
                        device = botDevice,
                        assetProvider = assetProvider,
                        request = request,
                        logger = FlashStateHolder::log
                    ) { p ->
                        val now = System.nanoTime()
                        if (p.phase == WindowsIsoPhase.EXTRACTING && p.bytesDone > 0L && extractStartNs == 0L) {
                            extractStartNs = now
                        }
                        if (p.totalBytes > 0L) extractedTotal = p.totalBytes
                        val status = when (p.phase) {
                            WindowsIsoPhase.PARTITIONING, WindowsIsoPhase.WRITING_UEFI, WindowsIsoPhase.FORMATTING_NTFS -> FlashStatus.FORMATTING
                            WindowsIsoPhase.EXTRACTING -> if (p.totalBytes > 0L) FlashStatus.WRITING else FlashStatus.FORMATTING
                            WindowsIsoPhase.SYNCING -> FlashStatus.SYNCING
                        }
                        val speedMBps = if (extractStartNs > 0L && p.bytesDone > 0L) {
                            val dt = maxOf(0.001, (now - extractStartNs) / 1_000_000_000.0)
                            (p.bytesDone / (1024.0 * 1024.0)) / dt
                        } else 0.0
                        val etaSec = if (speedMBps > 0.01 && p.totalBytes > p.bytesDone) {
                            ((p.totalBytes - p.bytesDone) / (speedMBps * 1024.0 * 1024.0)).toLong()
                        } else 0L

                        FlashStateHolder.updateState {
                            it.copy(
                                status = status,
                                customFraction = if (status == FlashStatus.WRITING) null else p.fraction,
                                bytesProcessed = if (status == FlashStatus.WRITING) p.bytesDone else 0L,
                                totalBytes = if (status == FlashStatus.WRITING) p.totalBytes else 0L,
                                isoTotalBytes = source.sizeBytes,
                                speedMBps = speedMBps,
                                etaSeconds = etaSec,
                                message = p.message,
                                errorMessage = null
                            )
                        }
                        if (now - lastNotifNs >= 500_000_000L || p.phase == WindowsIsoPhase.SYNCING) {
                            val pct = (p.fraction * 100f).toInt().coerceIn(0, 100)
                            notificationManager.notify(
                                NOTIFICATION_ID,
                                buildNotification("${p.message} ($pct%)", pct, indeterminate = p.phase == WindowsIsoPhase.SYNCING)
                            )
                            lastNotifNs = now
                        }
                    }
                }
            }

            val elapsedSec = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000_000L)
            val summary = "${request.scheme.name} · NTFS + UEFI:NTFS · ${Formatters.formatBytes(extractedTotal)} · ${Formatters.formatEta(elapsedSec)}"
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    customFraction = 1f,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = "USB Windows selesai! Siap boot via UEFI.",
                    errorMessage = null
                )
            }
            FlashStateHolder.log("=== USB WINDOWS SUKSES ($summary) ===")
            notificationManager.notify(
                NOTIFICATION_ID + 1,
                buildNotification("USB Windows selesai! ($summary)", 100, indeterminate = false, ongoing = false)
            )
        }
    }

    private fun runWithWakeLock(block: suspend () -> Unit) {
        val powerManager = getSystemService(PowerManager::class.java)
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RufusDroid::FlashWakeLock")
        wakeLock.setReferenceCounted(false)

        activeJob = serviceScope.launch {
            try {
                wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
                block()
            } catch (_: CancellationException) {
                FlashStateHolder.log("STATUS: Dibatalkan oleh pengguna.")
                FlashStateHolder.updateState {
                    it.copy(
                        status = FlashStatus.CANCELLED,
                        customFraction = null,
                        speedMBps = 0.0,
                        etaSeconds = 0L,
                        message = "Dibatalkan. Data di drive USB mungkin tidak lengkap."
                    )
                }
            } catch (e: Throwable) {
                val errMsg = e.message ?: e::class.java.simpleName
                FlashStateHolder.log("ERROR (${e::class.java.simpleName}): $errMsg")
                FlashStateHolder.updateState {
                    it.copy(
                        status = FlashStatus.ERROR,
                        customFraction = null,
                        speedMBps = 0.0,
                        etaSeconds = 0L,
                        message = "Terjadi kesalahan saat memproses USB.",
                        errorMessage = errMsg
                    )
                }
                notificationManager.notify(
                    NOTIFICATION_ID + 1,
                    buildNotification("Gagal: $errMsg", 0, indeterminate = false, ongoing = false)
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
            description = "Menampilkan progres penulisan dan format drive USB OTG."
        }
        notificationManager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
