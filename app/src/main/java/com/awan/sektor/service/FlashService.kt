package com.awan.sektor.service

import com.awan.sektor.R
import com.awan.sektor.LocaleHelper
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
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
import com.awan.sektor.MainActivity
import com.awan.sektor.engine.DdFlasher
import com.awan.sektor.engine.DiskFormatter
import com.awan.sektor.engine.FlashPhase
import com.awan.sektor.engine.FormatOperation
import com.awan.sektor.engine.FormatRequest
import com.awan.sektor.engine.Formatters
import com.awan.sektor.engine.PartitionScanner
import com.awan.sektor.engine.PartitionScheme
import com.awan.sektor.engine.PersistencePreset
import com.awan.sektor.engine.PersistenceRequest
import com.awan.sektor.engine.SafImageSource
import com.awan.sektor.engine.TargetFilesystem
import com.awan.sektor.engine.AndroidVentoyAssetProvider
import com.awan.sektor.engine.VentoyDetector
import com.awan.sektor.engine.VentoyInstaller
import com.awan.sektor.engine.VentoyOperation
import com.awan.sektor.engine.VentoyConfigHubEngine
import com.awan.sektor.engine.VentoyPersistPhase
import com.awan.sektor.engine.VentoyPersistenceEngine
import com.awan.sektor.engine.VentoyPersistenceRequest
import com.awan.sektor.engine.VentoyRequest
import com.awan.sektor.engine.AndroidUefiNtfsProvider
import com.awan.sektor.engine.DownloadRequest
import com.awan.sektor.engine.HttpStreamDownloader
import com.awan.sektor.engine.UsbFileManager
import com.awan.sektor.engine.UsbFsEntry
import com.awan.sektor.engine.UsbFsType
import com.awan.sektor.engine.UsbPartitionInfo
import com.awan.sektor.engine.VerifyMode
import com.awan.sektor.engine.WindowsIsoFlasher
import com.awan.sektor.engine.WindowsIsoPhase
import com.awan.sektor.engine.WindowsIsoRequest
import com.awan.sektor.usb.UsbDriveManager
import com.awan.sektor.usb.UsbProbeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

class FlashService : Service() {

    companion object {
        private const val CHANNEL_ID = "sektor_flash_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TIMEOUT_MS = 4L * 60L * 60L * 1000L

        const val ACTION_START = "com.awan.sektor.action.START_FLASH"
        const val ACTION_FORMAT = "com.awan.sektor.action.START_FORMAT"
        const val ACTION_VENTOY = "com.awan.sektor.action.START_VENTOY"
        const val ACTION_WINDOWS_ISO = "com.awan.sektor.action.START_WINDOWS_ISO"
        const val ACTION_FS_IMPORT = "com.awan.sektor.action.FS_IMPORT"
        const val ACTION_FS_EXPORT = "com.awan.sektor.action.FS_EXPORT"
        const val ACTION_FS_DOWNLOAD = "com.awan.sektor.action.FS_DOWNLOAD"
        const val ACTION_FS_COPY_INTERNAL = "com.awan.sektor.action.FS_COPY_INTERNAL"
        const val ACTION_VENTOY_CREATE_PERSIST = "com.awan.sektor.action.VENTOY_CREATE_PERSIST"
        const val ACTION_VENTOY_INSTALL_THEME = "com.awan.sektor.action.VENTOY_INSTALL_THEME"
        const val ACTION_CANCEL = "com.awan.sektor.action.CANCEL_FLASH"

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
        const val EXTRA_FS_TYPE = "extra_fs_type"
        const val EXTRA_FS_LABEL = "extra_fs_label"
        const val EXTRA_FS_START_LBA = "extra_fs_start_lba"
        const val EXTRA_FS_SECTOR_COUNT = "extra_fs_sector_count"
        const val EXTRA_FS_PATH = "extra_fs_path"
        const val EXTRA_FS_URI = "extra_fs_uri"
        const val EXTRA_FS_URI_LIST = "extra_fs_uri_list"
        const val EXTRA_FS_TOTAL_BYTES = "extra_fs_total_bytes"
        const val EXTRA_DL_URL = "extra_dl_url"
        const val EXTRA_DL_FILENAME = "extra_dl_filename"
        const val EXTRA_DL_USER_AGENT = "extra_dl_user_agent"
        const val EXTRA_DL_COOKIE = "extra_dl_cookie"
        const val EXTRA_DL_REFERER = "extra_dl_referer"
        const val EXTRA_FS_SRC_DIR = "extra_fs_src_dir"
        const val EXTRA_FS_SRC_NAMES = "extra_fs_src_names"
        const val EXTRA_FS_SRC_IS_DIRS = "extra_fs_src_is_dirs"
        const val EXTRA_FS_SRC_SIZES = "extra_fs_src_sizes"
        const val EXTRA_FS_DEST_DIR = "extra_fs_dest_dir"
        const val EXTRA_VP_FILE_NAME = "extra_vp_file_name"
        const val EXTRA_VP_SIZE_BYTES = "extra_vp_size_bytes"
        const val EXTRA_VP_LABEL = "extra_vp_label"
        const val EXTRA_VP_CONF = "extra_vp_conf"
        const val EXTRA_VP_IMAGE_PATH = "extra_vp_image_path"
        const val EXTRA_VP_OVERWRITE = "extra_vp_overwrite"
        const val EXTRA_VP_AUTOSEL = "extra_vp_autosel"
        const val EXTRA_VT_ACTIVATE = "extra_vt_activate"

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

        fun startFsImport(
            context: Context,
            deviceId: Int,
            partition: UsbPartitionInfo,
            destDirPath: String,
            sourceUri: Uri,
            highSpeed: Boolean
        ) = startFsImportMultiple(context, deviceId, partition, destDirPath, listOf(sourceUri), highSpeed)

        fun startFsImportMultiple(
            context: Context,
            deviceId: Int,
            partition: UsbPartitionInfo,
            destDirPath: String,
            sourceUris: List<Uri>,
            highSpeed: Boolean
        ) {
            if (sourceUris.isEmpty()) return
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_FS_IMPORT
                data = sourceUris.first()
                // Attach all URIs via ClipData so Android grants FLAG_GRANT_READ_URI_PERMISSION to every item.
                val clip = ClipData.newRawUri("files", sourceUris.first())
                for (i in 1 until sourceUris.size) {
                    clip.addItem(ClipData.Item(sourceUris[i]))
                }
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_FS_TYPE, partition.fsType.code)
                putExtra(EXTRA_FS_LABEL, partition.fsLabel)
                putExtra(EXTRA_FS_START_LBA, partition.startLba)
                putExtra(EXTRA_FS_SECTOR_COUNT, partition.sectorCount)
                putExtra(EXTRA_FS_PATH, destDirPath)
                putExtra(EXTRA_FS_URI, sourceUris.first().toString())
                putStringArrayListExtra(EXTRA_FS_URI_LIST, ArrayList(sourceUris.map { it.toString() }))
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startFsExport(
            context: Context,
            deviceId: Int,
            partition: UsbPartitionInfo,
            srcFilePath: String,
            expectedBytes: Long,
            destUri: Uri,
            highSpeed: Boolean
        ) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_FS_EXPORT
                data = destUri
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_FS_TYPE, partition.fsType.code)
                putExtra(EXTRA_FS_LABEL, partition.fsLabel)
                putExtra(EXTRA_FS_START_LBA, partition.startLba)
                putExtra(EXTRA_FS_SECTOR_COUNT, partition.sectorCount)
                putExtra(EXTRA_FS_PATH, srcFilePath)
                putExtra(EXTRA_FS_TOTAL_BYTES, expectedBytes)
                putExtra(EXTRA_FS_URI, destUri.toString())
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startFsDownload(
            context: Context,
            deviceId: Int,
            partition: UsbPartitionInfo,
            destDirPath: String,
            request: DownloadRequest,
            highSpeed: Boolean
        ) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_FS_DOWNLOAD
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_FS_TYPE, partition.fsType.code)
                putExtra(EXTRA_FS_LABEL, partition.fsLabel)
                putExtra(EXTRA_FS_START_LBA, partition.startLba)
                putExtra(EXTRA_FS_SECTOR_COUNT, partition.sectorCount)
                putExtra(EXTRA_FS_PATH, destDirPath)
                putExtra(EXTRA_DL_URL, request.url)
                putExtra(EXTRA_DL_FILENAME, request.suggestedFileName)
                putExtra(EXTRA_DL_USER_AGENT, request.userAgent)
                putExtra(EXTRA_DL_COOKIE, request.cookie)
                putExtra(EXTRA_DL_REFERER, request.referer)
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startFsCopyInternal(
            context: Context,
            deviceId: Int,
            partition: UsbPartitionInfo,
            srcDirPath: String,
            entries: List<UsbFsEntry>,
            destDirPath: String,
            highSpeed: Boolean
        ) {
            if (entries.isEmpty()) return
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_FS_COPY_INTERNAL
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_FS_TYPE, partition.fsType.code)
                putExtra(EXTRA_FS_LABEL, partition.fsLabel)
                putExtra(EXTRA_FS_START_LBA, partition.startLba)
                putExtra(EXTRA_FS_SECTOR_COUNT, partition.sectorCount)
                putExtra(EXTRA_FS_SRC_DIR, srcDirPath)
                putStringArrayListExtra(EXTRA_FS_SRC_NAMES, ArrayList(entries.map { it.name }))
                putExtra(EXTRA_FS_SRC_IS_DIRS, BooleanArray(entries.size) { entries[it].isDirectory })
                putExtra(EXTRA_FS_SRC_SIZES, LongArray(entries.size) { entries[it].sizeBytes })
                putExtra(EXTRA_FS_DEST_DIR, destDirPath)
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startVentoyCreatePersistence(
            context: Context,
            deviceId: Int,
            partition: UsbPartitionInfo,
            request: VentoyPersistenceRequest,
            highSpeed: Boolean
        ) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_VENTOY_CREATE_PERSIST
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_FS_TYPE, partition.fsType.code)
                putExtra(EXTRA_FS_LABEL, partition.fsLabel)
                putExtra(EXTRA_FS_START_LBA, partition.startLba)
                putExtra(EXTRA_FS_SECTOR_COUNT, partition.sectorCount)
                putExtra(EXTRA_VP_FILE_NAME, request.fileName)
                putExtra(EXTRA_VP_SIZE_BYTES, request.sizeBytes)
                putExtra(EXTRA_VP_LABEL, request.volumeLabel)
                putExtra(EXTRA_VP_CONF, request.createPersistenceConf)
                putExtra(EXTRA_VP_IMAGE_PATH, request.imagePath ?: "")
                putExtra(EXTRA_VP_OVERWRITE, request.overwriteExisting)
                putExtra(EXTRA_VP_AUTOSEL, request.autoSelect)
                putExtra(EXTRA_HIGH_SPEED, highSpeed)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startVentoyInstallTheme(
            context: Context,
            deviceId: Int,
            partition: UsbPartitionInfo,
            archiveUri: Uri,
            activate: Boolean,
            highSpeed: Boolean
        ) {
            val intent = Intent(context, FlashService::class.java).apply {
                action = ACTION_VENTOY_INSTALL_THEME
                data = archiveUri
                clipData = ClipData.newRawUri("theme", archiveUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_FS_TYPE, partition.fsType.code)
                putExtra(EXTRA_FS_LABEL, partition.fsLabel)
                putExtra(EXTRA_FS_START_LBA, partition.startLba)
                putExtra(EXTRA_FS_SECTOR_COUNT, partition.sectorCount)
                putExtra(EXTRA_FS_URI, archiveUri.toString())
                putExtra(EXTRA_VT_ACTIVATE, activate)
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

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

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
                startForegroundWithNotification(getString(R.string.fs_prep_usb), 0, indeterminate = true)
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
                startForegroundWithNotification(getString(R.string.fs_prep_format), 0, indeterminate = true)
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
                startForegroundWithNotification(getString(R.string.fs_prep_ventoy_fmt, op.localizedLabel()), 0, indeterminate = true)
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
                startForegroundWithNotification(getString(R.string.fs_prep_windows), 0, indeterminate = true)
                beginWindowsIso(deviceId, Uri.parse(uriStr), req, highSpeed)
            }
            ACTION_FS_IMPORT, ACTION_FS_EXPORT -> {
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val uriStr = intent.getStringExtra(EXTRA_FS_URI)
                val fsPath = intent.getStringExtra(EXTRA_FS_PATH) ?: "/"
                val fsType = UsbFsType.fromCode(intent.getIntExtra(EXTRA_FS_TYPE, 0))
                val fsLabel = intent.getStringExtra(EXTRA_FS_LABEL) ?: fsType.label
                val startLba = intent.getLongExtra(EXTRA_FS_START_LBA, -1L)
                val sectorCount = intent.getLongExtra(EXTRA_FS_SECTOR_COUNT, 0L)
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                if (deviceId == -1 || uriStr.isNullOrBlank() || startLba < 0L || sectorCount <= 0L) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val part = UsbPartitionInfo(1, startLba, sectorCount, fsType, fsLabel)
                if (intent.action == ACTION_FS_IMPORT) {
                    val uriList = intent.getStringArrayListExtra(EXTRA_FS_URI_LIST)
                        ?.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
                        ?.takeIf { it.isNotEmpty() }
                        ?: listOf(Uri.parse(uriStr))
                    val notifTitle = if (uriList.size > 1) getString(R.string.fs_prep_copy_multi_fmt, uriList.size) else getString(R.string.fs_prep_copy_single)
                    startForegroundWithNotification(notifTitle, 0, indeterminate = true)
                    beginFsImportMultiple(deviceId, part, fsPath, uriList, highSpeed)
                } else {
                    val expectedBytes = intent.getLongExtra(EXTRA_FS_TOTAL_BYTES, 0L)
                    startForegroundWithNotification(getString(R.string.fs_prep_export), 0, indeterminate = true)
                    beginFsExport(deviceId, part, fsPath, expectedBytes, Uri.parse(uriStr), highSpeed)
                }
            }
            ACTION_FS_DOWNLOAD -> {
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val url = intent.getStringExtra(EXTRA_DL_URL)
                val fsPath = intent.getStringExtra(EXTRA_FS_PATH) ?: "/"
                val fsType = UsbFsType.fromCode(intent.getIntExtra(EXTRA_FS_TYPE, 0))
                val fsLabel = intent.getStringExtra(EXTRA_FS_LABEL) ?: fsType.label
                val startLba = intent.getLongExtra(EXTRA_FS_START_LBA, -1L)
                val sectorCount = intent.getLongExtra(EXTRA_FS_SECTOR_COUNT, 0L)
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                if (deviceId == -1 || url.isNullOrBlank() || startLba < 0L || sectorCount <= 0L) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val part = UsbPartitionInfo(1, startLba, sectorCount, fsType, fsLabel)
                val req = DownloadRequest(
                    url = url,
                    suggestedFileName = intent.getStringExtra(EXTRA_DL_FILENAME) ?: "",
                    userAgent = intent.getStringExtra(EXTRA_DL_USER_AGENT) ?: "",
                    cookie = intent.getStringExtra(EXTRA_DL_COOKIE) ?: "",
                    referer = intent.getStringExtra(EXTRA_DL_REFERER) ?: ""
                )
                startForegroundWithNotification(getString(R.string.fs_prep_download), 0, indeterminate = true)
                beginFsDownload(deviceId, part, fsPath, req, highSpeed)
            }
            ACTION_FS_COPY_INTERNAL -> {
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val fsType = UsbFsType.fromCode(intent.getIntExtra(EXTRA_FS_TYPE, 0))
                val fsLabel = intent.getStringExtra(EXTRA_FS_LABEL) ?: fsType.label
                val startLba = intent.getLongExtra(EXTRA_FS_START_LBA, -1L)
                val sectorCount = intent.getLongExtra(EXTRA_FS_SECTOR_COUNT, 0L)
                val srcDir = intent.getStringExtra(EXTRA_FS_SRC_DIR) ?: "/"
                val destDir = intent.getStringExtra(EXTRA_FS_DEST_DIR) ?: "/"
                val names = intent.getStringArrayListExtra(EXTRA_FS_SRC_NAMES)
                val isDirs = intent.getBooleanArrayExtra(EXTRA_FS_SRC_IS_DIRS)
                val sizes = intent.getLongArrayExtra(EXTRA_FS_SRC_SIZES)
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                if (deviceId == -1 || startLba < 0L || sectorCount <= 0L ||
                    names.isNullOrEmpty() || isDirs == null || sizes == null ||
                    isDirs.size != names.size || sizes.size != names.size
                ) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val part = UsbPartitionInfo(1, startLba, sectorCount, fsType, fsLabel)
                startForegroundWithNotification(getString(R.string.fs_prep_copy_internal), 0, indeterminate = true)
                beginFsCopyInternal(deviceId, part, srcDir, names, isDirs, sizes, destDir, highSpeed)
            }
            ACTION_VENTOY_CREATE_PERSIST -> {
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val fsType = UsbFsType.fromCode(intent.getIntExtra(EXTRA_FS_TYPE, 0))
                val fsLabel = intent.getStringExtra(EXTRA_FS_LABEL) ?: fsType.label
                val startLba = intent.getLongExtra(EXTRA_FS_START_LBA, -1L)
                val sectorCount = intent.getLongExtra(EXTRA_FS_SECTOR_COUNT, 0L)
                val fileName = intent.getStringExtra(EXTRA_VP_FILE_NAME) ?: ""
                val sizeBytes = intent.getLongExtra(EXTRA_VP_SIZE_BYTES, 0L)
                val label = intent.getStringExtra(EXTRA_VP_LABEL) ?: "persistence"
                val createConf = intent.getBooleanExtra(EXTRA_VP_CONF, false)
                val imagePath = intent.getStringExtra(EXTRA_VP_IMAGE_PATH)?.takeIf { it.isNotBlank() }
                val overwrite = intent.getBooleanExtra(EXTRA_VP_OVERWRITE, false)
                val autoSelect = intent.getBooleanExtra(EXTRA_VP_AUTOSEL, true)
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                if (deviceId == -1 || startLba < 0L || sectorCount <= 0L || fileName.isBlank() || sizeBytes <= 0L) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val fallbackPart = UsbPartitionInfo(1, startLba, sectorCount, fsType, fsLabel)
                val req = VentoyPersistenceRequest(
                    fileName = fileName,
                    sizeBytes = sizeBytes,
                    volumeLabel = label,
                    createPersistenceConf = createConf,
                    imagePath = imagePath,
                    overwriteExisting = overwrite,
                    autoSelect = autoSelect
                )
                startForegroundWithNotification(getString(R.string.fs_prep_persist), 0, indeterminate = true)
                beginVentoyCreatePersistence(deviceId, fallbackPart, req, highSpeed)
            }
            ACTION_VENTOY_INSTALL_THEME -> {
                if (activeJob?.isActive == true) {
                    FlashStateHolder.log("SERVICE: Proses USB lain masih berjalan.")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val fsType = UsbFsType.fromCode(intent.getIntExtra(EXTRA_FS_TYPE, 0))
                val fsLabel = intent.getStringExtra(EXTRA_FS_LABEL) ?: fsType.label
                val startLba = intent.getLongExtra(EXTRA_FS_START_LBA, -1L)
                val sectorCount = intent.getLongExtra(EXTRA_FS_SECTOR_COUNT, 0L)
                val uriStr = intent.getStringExtra(EXTRA_FS_URI)
                val activate = intent.getBooleanExtra(EXTRA_VT_ACTIVATE, true)
                val highSpeed = intent.getBooleanExtra(EXTRA_HIGH_SPEED, false)
                if (deviceId == -1 || startLba < 0L || sectorCount <= 0L || uriStr.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val fallbackPart = UsbPartitionInfo(1, startLba, sectorCount, fsType, fsLabel)
                startForegroundWithNotification(getString(R.string.fs_prep_theme), 0, indeterminate = true)
                beginVentoyInstallTheme(deviceId, fallbackPart, Uri.parse(uriStr), activate, highSpeed)
            }
            ACTION_CANCEL -> {
                FlashStateHolder.log("SERVICE: Permintaan pembatalan diterima.")
                val job = activeJob
                if (job?.isActive == true) {
                    job.cancel(CancellationException("Dibatalkan oleh pengguna"))
                } else {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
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
                FlashUiState(status = FlashStatus.PREPARING, message = getString(R.string.fs_msg_open_iso))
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
                            FlashPhase.WRITING -> getString(R.string.fs_msg_writing_usb)
                            FlashPhase.SYNCING -> getString(R.string.fs_msg_syncing_cache)
                            FlashPhase.VERIFYING -> if (verifyMode == VerifyMode.FULL) {
                                getString(R.string.fs_msg_verify_full)
                            } else {
                                getString(R.string.fs_msg_verify_4mb)
                            }
                            FlashPhase.PERSISTENCE -> getString(R.string.fs_msg_persist_ext4)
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
                                getString(R.string.fs_notif_syncing)
                            } else if (progress.phase == FlashPhase.PERSISTENCE) {
                                getString(R.string.fs_notif_persist_fmt, pct)
                            } else {
                                String.format(
                                    Locale.US,
                                    "%s %d%% (%.1f MB/s)",
                                    getString(if (progress.phase == FlashPhase.VERIFYING) R.string.progress_verifying else R.string.fs_phase_writing_short),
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
                    message = getString(R.string.fs_done_flash_msg),
                    errorMessage = null
                )
            }
            FlashStateHolder.log("=== FLASH SUKSES ($summary) ===")
            FlashStateHolder.notifyFsChanged()
            notificationManager.notify(
                NOTIFICATION_ID + 1,
                buildNotification(getString(R.string.fs_done_flash_notif_fmt, summary), 100, indeterminate = false, ongoing = false)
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
                FlashUiState(status = FlashStatus.PREPARING, message = getString(R.string.fs_prep_usb))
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
                getString(R.string.fs_summary_wipe_fmt, Formatters.formatEta(elapsedSec))
            } else {
                "${request.scheme.name} · ${request.filesystem.label} · ${Formatters.formatEta(elapsedSec)}"
            }
            val doneMsg = if (request.operation == FormatOperation.WIPE_ONLY) {
                getString(R.string.fs_done_wipe_msg)
            } else {
                getString(R.string.fs_done_format_msg)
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
            FlashStateHolder.notifyFsChanged()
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
                FlashUiState(status = FlashStatus.PREPARING, message = getString(R.string.fs_prep_usb))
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
                    getString(R.string.fs_done_ventoy_install)
                )
                VentoyOperation.UPDATE -> Pair(
                    getString(R.string.fs_summary_ventoy_update_fmt, verLabel, Formatters.formatEta(elapsedSec)),
                    getString(R.string.fs_done_ventoy_update)
                )
                VentoyOperation.CLEAN -> Pair(
                    getString(R.string.fs_summary_ventoy_clean_fmt, Formatters.formatEta(elapsedSec)),
                    getString(R.string.fs_done_ventoy_clean)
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
            FlashStateHolder.notifyFsChanged()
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
                FlashUiState(status = FlashStatus.PREPARING, message = getString(R.string.fs_msg_open_win_iso))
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
                    message = getString(R.string.fs_done_windows_msg),
                    errorMessage = null
                )
            }
            FlashStateHolder.log("=== USB WINDOWS SUKSES ($summary) ===")
            FlashStateHolder.notifyFsChanged()
            notificationManager.notify(
                NOTIFICATION_ID + 1,
                buildNotification(getString(R.string.fs_done_windows_notif_fmt, summary), 100, indeterminate = false, ongoing = false)
            )
        }
    }

    private fun beginFsImportMultiple(
        deviceId: Int,
        partition: UsbPartitionInfo,
        destDirPath: String,
        sourceUris: List<Uri>,
        highSpeed: Boolean
    ) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var lastNotifNs = startNs - 400_000_000L
            FlashStateHolder.updateState {
                FlashUiState(status = FlashStatus.PREPARING, message = getString(R.string.fs_msg_prep_copy))
            }
            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            val fileInfos = sourceUris.map { uri ->
                SafImageSource.inspect(contentResolver, uri, includeMetadata = false)
            }
            val grandTotalBytes = fileInfos.sumOf { it.sizeBytes }
            val count = fileInfos.size

            if (count > 1) {
                FlashStateHolder.log("FS: Mulai menyalin $count file (${Formatters.formatBytes(grandTotalBytes)}) -> $destDirPath (${partition.fsLabel})")
            }

            var completedBytes = 0L
            driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
                val xferStart = System.nanoTime()
                fileInfos.forEachIndexed { idx, info ->
                    val fileName = info.displayName
                    val destPath = UsbFileManager.joinPath(destDirPath, fileName)
                    val prefix = if (count > 1) "(${idx + 1}/$count) " else ""
                    FlashStateHolder.log("FS: Menyalin $prefix'$fileName' (${Formatters.formatBytes(info.sizeBytes)}) -> $destPath (${partition.fsLabel})")

                    SafImageSource.open(contentResolver, info.uri).use { source ->
                        UsbFileManager.importFile(botDevice, partition, destPath, source, FlashStateHolder::log) { done ->
                            val overallDone = (completedBytes + done).coerceAtMost(grandTotalBytes)
                            val now = System.nanoTime()
                            val dt = maxOf(0.001, (now - xferStart) / 1_000_000_000.0)
                            val speed = (overallDone / (1024.0 * 1024.0)) / dt
                            val eta = if (speed > 0.01 && grandTotalBytes > overallDone) {
                                ((grandTotalBytes - overallDone) / (speed * 1024.0 * 1024.0)).toLong()
                            } else 0L
                            FlashStateHolder.updateState {
                                it.copy(
                                    status = FlashStatus.WRITING,
                                    bytesProcessed = overallDone,
                                    totalBytes = grandTotalBytes,
                                    isoTotalBytes = grandTotalBytes,
                                    customFraction = null,
                                    speedMBps = speed,
                                    etaSeconds = eta,
                                    message = getString(R.string.fs_msg_copying_fmt, prefix, fileName)
                                )
                            }
                            if (now - lastNotifNs >= 500_000_000L) {
                                val pct = if (grandTotalBytes > 0L) ((overallDone * 100L) / grandTotalBytes).toInt().coerceIn(0, 100) else 0
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    buildNotification(getString(R.string.fs_notif_copying_fmt, prefix, fileName, pct), pct, false)
                                )
                                lastNotifNs = now
                            }
                        }
                    }
                    completedBytes += info.sizeBytes
                }
            }

            val elapsedSec = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000_000L)
            val labelPart = if (count == 1) fileInfos.first().displayName else getString(R.string.fs_count_files_fmt, count)
            val summary = "$labelPart · ${Formatters.formatBytes(grandTotalBytes)} · ${Formatters.formatEta(elapsedSec)}"
            val doneMsg = if (count == 1) getString(R.string.fs_done_copy_single) else getString(R.string.fs_done_copy_multi_fmt, count)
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
            FlashStateHolder.notifyFsChanged()
            FlashStateHolder.log("FS: Selesai menyalin $labelPart ($summary)")
            notificationManager.notify(NOTIFICATION_ID + 1, buildNotification(getString(R.string.fs_notif_copy_done_fmt, labelPart), 100, false, false))
        }
    }

    private fun beginFsExport(
        deviceId: Int,
        partition: UsbPartitionInfo,
        srcFilePath: String,
        expectedBytes: Long,
        destUri: Uri,
        highSpeed: Boolean
    ) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var lastNotifNs = startNs - 400_000_000L
            val fileName = srcFilePath.substringAfterLast('/')
            FlashStateHolder.updateState {
                FlashUiState(status = FlashStatus.PREPARING, message = getString(R.string.fs_msg_prep_export))
            }
            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            FlashStateHolder.log("FS: Mengekspor '$srcFilePath' (${Formatters.formatBytes(expectedBytes)}) ke HP...")
            var exported = 0L
            val outStream = contentResolver.openOutputStream(destUri, "w")
                ?: throw IOException("Tidak dapat membuka file tujuan di penyimpanan HP.")
            outStream.use { out ->
                driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
                    val xferStart = System.nanoTime()
                    UsbFileManager.exportFile(botDevice, partition, srcFilePath, out, FlashStateHolder::log) { done ->
                        exported = done
                        val now = System.nanoTime()
                        val dt = maxOf(0.001, (now - xferStart) / 1_000_000_000.0)
                        val speed = (done / (1024.0 * 1024.0)) / dt
                        val total = maxOf(expectedBytes, done)
                        val eta = if (speed > 0.01 && total > done) ((total - done) / (speed * 1024.0 * 1024.0)).toLong() else 0L
                        FlashStateHolder.updateState {
                            it.copy(
                                status = FlashStatus.WRITING,
                                bytesProcessed = done,
                                totalBytes = total,
                                isoTotalBytes = total,
                                customFraction = null,
                                speedMBps = speed,
                                etaSeconds = eta,
                                message = getString(R.string.fs_msg_exporting_fmt, fileName)
                            )
                        }
                        if (now - lastNotifNs >= 500_000_000L) {
                            val pct = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
                            notificationManager.notify(NOTIFICATION_ID, buildNotification(getString(R.string.fs_notif_exporting_fmt, fileName, pct), pct, false))
                            lastNotifNs = now
                        }
                    }
                }
            }

            val finalBytes = maxOf(exported, expectedBytes)
            val elapsedSec = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000_000L)
            val summary = "$fileName · ${Formatters.formatBytes(finalBytes)} · ${Formatters.formatEta(elapsedSec)}"
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    customFraction = 1f,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = getString(R.string.fs_done_export_msg),
                    errorMessage = null
                )
            }
            FlashStateHolder.log("FS: Selesai mengekspor '$fileName' ($summary)")
            notificationManager.notify(NOTIFICATION_ID + 1, buildNotification(getString(R.string.fs_notif_export_done_fmt, fileName), 100, false, false))
        }
    }

    private fun beginFsDownload(
        deviceId: Int,
        partition: UsbPartitionInfo,
        destDirPath: String,
        request: DownloadRequest,
        highSpeed: Boolean
    ) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var lastNotifNs = startNs - 400_000_000L
            FlashStateHolder.updateState {
                FlashUiState(status = FlashStatus.PREPARING, message = getString(R.string.fs_msg_connecting))
            }
            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            val job = coroutineContext[Job]
            val session = HttpStreamDownloader.open(
                request = request,
                isCancelled = { job?.isActive == false },
                logger = FlashStateHolder::log
            )
            val completionHandle = job?.invokeOnCompletion { session.close() }
            var fileName = session.meta.fileName
            var totalBytes = session.meta.totalBytes
            var writtenBytes = 0L
            var resumes = 0
            try {
                if (partition.fsLabel.equals("FAT32", ignoreCase = true) && totalBytes >= 0xFFFFFFFFL) {
                    throw IOException(
                        "Ukuran file (${Formatters.formatBytes(totalBytes)}) melebihi batas 4 GB pada FAT32. " +
                            "Gunakan partisi exFAT, NTFS, atau ext4."
                    )
                }
                val destPath = UsbFileManager.joinPath(destDirPath, fileName)
                val sizeLabel = if (totalBytes >= 0L) Formatters.formatBytes(totalBytes) else "ukuran tidak diketahui"
                val rangeNote = if (session.meta.acceptRanges) " · resume didukung" else ""
                FlashStateHolder.log("DL: Mengunduh '$fileName' ($sizeLabel$rangeNote) -> $destPath (${partition.fsLabel})")

                FlashStateHolder.updateState {
                    it.copy(
                        status = FlashStatus.WRITING,
                        bytesProcessed = 0L,
                        totalBytes = if (totalBytes > 0L) totalBytes else 0L,
                        isoTotalBytes = if (totalBytes > 0L) totalBytes else 0L,
                        customFraction = null,
                        message = getString(R.string.fs_msg_downloading_fmt, fileName)
                    )
                }

                driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
                    if (totalBytes > 0L) {
                        val listing = runCatching {
                            UsbFileManager.listDirectory(botDevice, partition, destDirPath, FlashStateHolder::log)
                        }.getOrNull()
                        if (listing != null && listing.totalBytes > 0L) {
                            val existingBytes = listing.entries
                                .firstOrNull { !it.isDirectory && it.name.equals(fileName, ignoreCase = true) }
                                ?.sizeBytes ?: 0L
                            val effectiveFree = listing.freeBytes + existingBytes
                            if (totalBytes > effectiveFree) {
                                throw IOException(
                                    "Sisa ruang USB tidak cukup (${Formatters.formatBytes(effectiveFree)} tersedia, " +
                                        "butuh ${Formatters.formatBytes(totalBytes)})."
                                )
                            }
                        }
                    }
                    val xferStart = System.nanoTime()
                    writtenBytes = UsbFileManager.importStream(
                        device = botDevice,
                        partition = partition,
                        destPath = destPath,
                        readChunk = { buf, maxLen -> session.read(buf, maxLen) },
                        logger = FlashStateHolder::log
                    ) { done ->
                        val now = System.nanoTime()
                        val dt = maxOf(0.001, (now - xferStart) / 1_000_000_000.0)
                        val speed = (done / (1024.0 * 1024.0)) / dt
                        val knownTotal = if (totalBytes > 0L) totalBytes else 0L
                        val eta = if (speed > 0.01 && knownTotal > done) {
                            ((knownTotal - done) / (speed * 1024.0 * 1024.0)).toLong()
                        } else 0L
                        FlashStateHolder.updateState {
                            it.copy(
                                status = FlashStatus.WRITING,
                                bytesProcessed = done,
                                totalBytes = knownTotal,
                                isoTotalBytes = knownTotal,
                                customFraction = null,
                                speedMBps = speed,
                                etaSeconds = eta,
                                message = getString(R.string.fs_msg_downloading_fmt, fileName)
                            )
                        }
                        if (now - lastNotifNs >= 500_000_000L) {
                            if (knownTotal > 0L) {
                                val pct = ((done * 100L) / knownTotal).toInt().coerceIn(0, 100)
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    buildNotification(getString(R.string.fs_notif_downloading_pct_fmt, fileName, pct, speed), pct, false)
                                )
                            } else {
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    buildNotification(getString(R.string.fs_notif_downloading_bytes_fmt, fileName, Formatters.formatBytes(done), speed), 0, true)
                                )
                            }
                            lastNotifNs = now
                        }
                    }
                }
                resumes = session.resumeCount
            } finally {
                completionHandle?.dispose()
                session.close()
            }

            val finalBytes = if (writtenBytes > 0L) writtenBytes else maxOf(0L, totalBytes)
            val elapsedSec = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000_000L)
            val resumePart = if (resumes > 0) " · ${resumes}x resume" else ""
            val summary = "$fileName · ${Formatters.formatBytes(finalBytes)} · ${Formatters.formatEta(elapsedSec)}$resumePart"
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    customFraction = 1f,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = getString(R.string.fs_done_download_msg),
                    errorMessage = null
                )
            }
            FlashStateHolder.notifyFsChanged()
            FlashStateHolder.log("DL: Selesai mengunduh '$fileName' ($summary)")
            notificationManager.notify(NOTIFICATION_ID + 1, buildNotification(getString(R.string.fs_notif_download_done_fmt, fileName), 100, false, false))
        }
    }

    private fun beginFsCopyInternal(
        deviceId: Int,
        partition: UsbPartitionInfo,
        srcDirPath: String,
        names: List<String>,
        isDirs: BooleanArray,
        sizes: LongArray,
        destDirPath: String,
        highSpeed: Boolean
    ) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var lastNotifNs = startNs - 400_000_000L
            FlashStateHolder.updateState {
                FlashUiState(status = FlashStatus.PREPARING, message = getString(R.string.fs_msg_counting_files))
            }
            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            val dirsToCreate = mutableListOf<String>()
            val filesToCopy = mutableListOf<Triple<String, String, Long>>()
            var grandTotalBytes = 0L

            driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
                val destListing = UsbFileManager.listDirectory(botDevice, partition, destDirPath, FlashStateHolder::log)
                val destExisting = destListing.entries.mapTo(mutableListOf()) { it.name }

                suspend fun collectDir(curSrc: String, curDst: String, depth: Int) {
                    if (depth > 48) throw IOException("Kedalaman folder melebihi batas (48).")
                    dirsToCreate.add(curDst)
                    val listing = UsbFileManager.listDirectory(botDevice, partition, curSrc, FlashStateHolder::log)
                    for (child in listing.entries) {
                        val childSrc = UsbFileManager.joinPath(curSrc, child.name)
                        val childDst = UsbFileManager.joinPath(curDst, child.name)
                        if (child.isDirectory) {
                            collectDir(childSrc, childDst, depth + 1)
                        } else {
                            filesToCopy.add(Triple(childSrc, childDst, child.sizeBytes))
                            grandTotalBytes += child.sizeBytes
                        }
                    }
                }

                for (i in names.indices) {
                    val name = names[i]
                    val isDir = isDirs[i]
                    val srcPath = UsbFileManager.joinPath(srcDirPath, name)
                    if (isDir && UsbFileManager.isSameOrSubPath(srcPath, destDirPath)) {
                        throw IOException("Tidak dapat menyalin folder '$name' ke dalam dirinya sendiri.")
                    }
                    val targetName = UsbFileManager.resolveUniqueName(name, isDir, destExisting)
                    destExisting.add(targetName)
                    val dstPath = UsbFileManager.joinPath(destDirPath, targetName)
                    if (isDir) {
                        collectDir(srcPath, dstPath, 0)
                    } else {
                        val sz = sizes[i].coerceAtLeast(0L)
                        filesToCopy.add(Triple(srcPath, dstPath, sz))
                        grandTotalBytes += sz
                    }
                }

                if (destListing.totalBytes > 0L && grandTotalBytes > destListing.freeBytes) {
                    throw IOException(
                        "Ruang kosong di USB tidak cukup (butuh ${Formatters.formatBytes(grandTotalBytes)}, " +
                            "tersedia ${Formatters.formatBytes(destListing.freeBytes)})."
                    )
                }

                FlashStateHolder.log(
                    "FS: Menyalin internal ${names.size} item (${filesToCopy.size} file, ${Formatters.formatBytes(grandTotalBytes)}) -> $destDirPath (${partition.fsLabel})"
                )

                for (dir in dirsToCreate) {
                    UsbFileManager.createDirectory(botDevice, partition, dir, FlashStateHolder::log)
                }

                val totalFiles = filesToCopy.size
                var completedBytes = 0L
                val xferStart = System.nanoTime()

                filesToCopy.forEachIndexed { idx, (srcPath, dstPath, fileSize) ->
                    val fileName = dstPath.substringAfterLast('/')
                    val prefix = if (totalFiles > 1) "(${idx + 1}/$totalFiles) " else ""
                    FlashStateHolder.updateState {
                        it.copy(
                            status = FlashStatus.WRITING,
                            bytesProcessed = completedBytes,
                            totalBytes = grandTotalBytes,
                            isoTotalBytes = grandTotalBytes,
                            customFraction = if (grandTotalBytes == 0L) (idx.toFloat() / maxOf(1, totalFiles)) else null,
                            message = getString(R.string.fs_msg_copying_fmt, prefix, fileName)
                        )
                    }
                    UsbFileManager.copyFile(botDevice, partition, srcPath, dstPath, FlashStateHolder::log) { done ->
                        val overallDone = if (grandTotalBytes > 0L) (completedBytes + done).coerceAtMost(grandTotalBytes) else 0L
                        val now = System.nanoTime()
                        val dt = maxOf(0.001, (now - xferStart) / 1_000_000_000.0)
                        val speed = (overallDone / (1024.0 * 1024.0)) / dt
                        val eta = if (speed > 0.01 && grandTotalBytes > overallDone) {
                            ((grandTotalBytes - overallDone) / (speed * 1024.0 * 1024.0)).toLong()
                        } else 0L
                        FlashStateHolder.updateState {
                            it.copy(
                                status = FlashStatus.WRITING,
                                bytesProcessed = overallDone,
                                totalBytes = grandTotalBytes,
                                isoTotalBytes = grandTotalBytes,
                                customFraction = null,
                                speedMBps = speed,
                                etaSeconds = eta,
                                message = getString(R.string.fs_msg_copying_fmt, prefix, fileName)
                            )
                        }
                        if (now - lastNotifNs >= 500_000_000L) {
                            val pct = if (grandTotalBytes > 0L) ((overallDone * 100L) / grandTotalBytes).toInt().coerceIn(0, 100) else 0
                            notificationManager.notify(
                                NOTIFICATION_ID,
                                buildNotification(getString(R.string.fs_notif_copying_fmt, prefix, fileName, pct), pct, false)
                            )
                            lastNotifNs = now
                        }
                    }
                    completedBytes += fileSize
                }
            }

            val elapsedSec = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000_000L)
            val labelPart = if (names.size == 1) names.first() else getString(R.string.fm_items_count_fmt, names.size)
            val summary = "$labelPart · ${Formatters.formatBytes(grandTotalBytes)} · ${Formatters.formatEta(elapsedSec)}"
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    customFraction = 1f,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = getString(R.string.fs_done_copy_internal_fmt, destDirPath),
                    errorMessage = null
                )
            }
            FlashStateHolder.notifyFsChanged()
            FlashStateHolder.log("FS: Selesai salin internal $labelPart ($summary)")
            notificationManager.notify(NOTIFICATION_ID + 1, buildNotification(getString(R.string.fs_notif_copy_done_fmt, labelPart), 100, false, false))
        }
    }

    private fun beginVentoyCreatePersistence(
        deviceId: Int,
        fallbackPartition: UsbPartitionInfo,
        request: VentoyPersistenceRequest,
        highSpeed: Boolean
    ) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var writeStartNs = startNs
            var lastNotifNs = startNs - 400_000_000L
            val displayName = VentoyPersistenceEngine.sanitizeDatFileName(request.fileName)

            FlashStateHolder.updateState {
                FlashUiState(
                    status = FlashStatus.PREPARING,
                    message = getString(R.string.fs_msg_prep_persist_fmt, displayName, Formatters.formatBytes(request.sizeBytes))
                )
            }
            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            val createdPath = driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
                val partition = runCatching {
                    PartitionScanner.scan(botDevice).firstOrNull {
                        it.startLba == fallbackPartition.startLba && it.isSupported
                    }
                }.getOrNull() ?: fallbackPartition

                VentoyPersistenceEngine.createPersistence(
                    device = botDevice,
                    partition = partition,
                    request = request,
                    cacheDir = cacheDir,
                    logger = FlashStateHolder::log,
                    onPhase = { phase, msg ->
                        when (phase) {
                            VentoyPersistPhase.FORMATTING_EXT4 -> {
                                FlashStateHolder.updateState {
                                    it.copy(
                                        status = FlashStatus.FORMATTING,
                                        customFraction = null,
                                        speedMBps = 0.0,
                                        etaSeconds = 0L,
                                        message = msg
                                    )
                                }
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    buildNotification(msg, 0, indeterminate = true)
                                )
                            }
                            VentoyPersistPhase.WRITING_TO_USB -> {
                                writeStartNs = System.nanoTime()
                                FlashStateHolder.updateState {
                                    it.copy(
                                        status = FlashStatus.WRITING,
                                        bytesProcessed = 0L,
                                        totalBytes = request.sizeBytes,
                                        isoTotalBytes = request.sizeBytes,
                                        customFraction = null,
                                        message = msg
                                    )
                                }
                            }
                            VentoyPersistPhase.UPDATING_JSON -> {
                                FlashStateHolder.updateState {
                                    it.copy(
                                        status = FlashStatus.SYNCING,
                                        customFraction = 1f,
                                        speedMBps = 0.0,
                                        etaSeconds = 0L,
                                        message = msg
                                    )
                                }
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    buildNotification(msg, 100, indeterminate = true)
                                )
                            }
                        }
                    },
                    onWriteProgress = { done ->
                        val total = request.sizeBytes
                        val clamped = done.coerceAtMost(total)
                        val now = System.nanoTime()
                        val dt = maxOf(0.001, (now - writeStartNs) / 1_000_000_000.0)
                        val speed = (clamped / (1024.0 * 1024.0)) / dt
                        val eta = if (speed > 0.01 && total > clamped) {
                            ((total - clamped) / (speed * 1024.0 * 1024.0)).toLong()
                        } else 0L
                        FlashStateHolder.updateState {
                            it.copy(
                                status = FlashStatus.WRITING,
                                bytesProcessed = clamped,
                                totalBytes = total,
                                isoTotalBytes = total,
                                customFraction = null,
                                speedMBps = speed,
                                etaSeconds = eta,
                                message = getString(R.string.fs_msg_writing_persist_fmt, displayName)
                            )
                        }
                        if (now - lastNotifNs >= 500_000_000L) {
                            val pct = if (total > 0L) ((clamped * 100L) / total).toInt().coerceIn(0, 100) else 0
                            notificationManager.notify(
                                NOTIFICATION_ID,
                                buildNotification(getString(R.string.fs_notif_writing_fmt, displayName, pct), pct, false)
                            )
                            lastNotifNs = now
                        }
                    }
                )
            }

            val elapsedSec = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000_000L)
            val summary = "$createdPath · ${Formatters.formatBytes(request.sizeBytes)} · ${Formatters.formatEta(elapsedSec)}"
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    customFraction = 1f,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = getString(R.string.fs_done_persist_msg),
                    errorMessage = null
                )
            }
            FlashStateHolder.notifyFsChanged()
            FlashStateHolder.log("PERSIST: Selesai ($summary)")
            notificationManager.notify(NOTIFICATION_ID + 1, buildNotification(getString(R.string.fs_notif_persist_done_fmt, displayName), 100, false, false))
        }
    }

    private fun beginVentoyInstallTheme(
        deviceId: Int,
        fallbackPartition: UsbPartitionInfo,
        archiveUri: Uri,
        activate: Boolean,
        highSpeed: Boolean
    ) {
        runWithWakeLock {
            val startNs = System.nanoTime()
            var lastNotifNs = startNs - 400_000_000L
            val archiveInfo = SafImageSource.inspect(contentResolver, archiveUri, includeMetadata = false)
            val archiveName = archiveInfo.displayName.ifBlank { "theme.zip" }

            FlashStateHolder.updateState {
                FlashUiState(
                    status = FlashStatus.PREPARING,
                    message = getString(R.string.fs_msg_reading_theme_fmt, archiveName)
                )
            }
            val usbDevice = driveManager.findDeviceById(deviceId)
                ?: throw IOException("Perangkat USB tidak lagi terhubung.")

            val input = contentResolver.openInputStream(archiveUri)
                ?: throw IOException("Tidak dapat membuka file arsip tema '$archiveName'.")

            val installed = input.use { stream ->
                driveManager.openBotDevice(usbDevice, FlashStateHolder::log, highSpeedMode = highSpeed).use { botDevice ->
                    val partition = runCatching {
                        PartitionScanner.scan(botDevice).firstOrNull {
                            it.startLba == fallbackPartition.startLba && it.isSupported
                        }
                    }.getOrNull() ?: fallbackPartition

                    VentoyConfigHubEngine.installThemeArchive(
                        device = botDevice,
                        partition = partition,
                        archiveName = archiveName,
                        inputStream = stream,
                        activate = activate,
                        cacheDir = cacheDir,
                        logger = FlashStateHolder::log,
                        onStatus = { msg ->
                            FlashStateHolder.updateState {
                                it.copy(
                                    status = FlashStatus.PREPARING,
                                    customFraction = null,
                                    message = msg
                                )
                            }
                            notificationManager.notify(
                                NOTIFICATION_ID,
                                buildNotification(msg, 0, indeterminate = true)
                            )
                        },
                        onProgress = { doneBytes, totalBytes, filesDone, totalFiles, currentName ->
                            val now = System.nanoTime()
                            val dt = maxOf(0.001, (now - startNs) / 1_000_000_000.0)
                            val speed = (doneBytes / (1024.0 * 1024.0)) / dt
                            val frac = if (totalBytes > 0L) (doneBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else (filesDone.toFloat() / maxOf(1, totalFiles))
                            FlashStateHolder.updateState {
                                it.copy(
                                    status = FlashStatus.WRITING,
                                    bytesProcessed = doneBytes,
                                    totalBytes = totalBytes,
                                    isoTotalBytes = totalBytes,
                                    customFraction = frac,
                                    speedMBps = speed,
                                    etaSeconds = 0L,
                                    message = getString(R.string.fs_msg_theme_progress_fmt, filesDone, totalFiles, currentName)
                                )
                            }
                            if (now - lastNotifNs >= 500_000_000L) {
                                val pct = (frac * 100f).toInt().coerceIn(0, 100)
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    buildNotification(getString(R.string.fs_notif_theme_progress_fmt, filesDone, totalFiles, pct), pct, false)
                                )
                                lastNotifNs = now
                            }
                        }
                    )
                }
            }

            val elapsedSec = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000_000L)
            val summary = "${installed.name} · ${installed.fileCount} file · ${Formatters.formatEta(elapsedSec)}"
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.DONE,
                    customFraction = 1f,
                    elapsedSeconds = elapsedSec,
                    doneSummary = summary,
                    message = getString(R.string.fs_done_theme_msg_fmt, installed.name),
                    errorMessage = null
                )
            }
            FlashStateHolder.notifyFsChanged()
            notificationManager.notify(NOTIFICATION_ID + 1, buildNotification(getString(R.string.fs_notif_theme_done_fmt, installed.name), 100, false, false))
        }
    }

    private fun runWithWakeLock(block: suspend () -> Unit) {
        val powerManager = getSystemService(PowerManager::class.java)
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sektor::FlashWakeLock")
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
                        message = getString(R.string.fs_cancelled_msg)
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
                        message = getString(R.string.fs_error_generic_msg),
                        errorMessage = errMsg
                    )
                }
                notificationManager.notify(
                    NOTIFICATION_ID + 1,
                    buildNotification(getString(R.string.fs_notif_failed_fmt, errMsg), 0, indeterminate = false, ongoing = false, isError = true)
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
        ongoing: Boolean = true,
        isError: Boolean = false
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, pendingFlags)

        val smallIcon = when {
            ongoing -> android.R.drawable.stat_sys_download
            isError -> android.R.drawable.stat_notify_error
            else -> android.R.drawable.stat_sys_download_done
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .apply {
                if (ongoing) {
                    setProgress(100, progress, indeterminate)
                    val cancelIntent = Intent(this@FlashService, FlashService::class.java).apply {
                        action = ACTION_CANCEL
                    }
                    val cancelPendingIntent = PendingIntent.getService(this@FlashService, 1, cancelIntent, pendingFlags)
                    addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.common_cancel_action), cancelPendingIntent)
                } else {
                    setAutoCancel(true)
                }
            }
            .build()
    }

    private fun VentoyOperation.localizedLabel(): String = getString(
        when (this) {
            VentoyOperation.INSTALL -> R.string.ventoy_btn_install
            VentoyOperation.UPDATE -> R.string.ventoy_btn_update
            VentoyOperation.CLEAN -> R.string.ventoy_btn_clean
        }
    )

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
        }
        notificationManager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
