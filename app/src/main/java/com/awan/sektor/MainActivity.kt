package com.awan.sektor

import kotlinx.coroutines.withContext
import com.awan.sektor.monetization.MonetizationBootstrap
import com.awan.sektor.ipc.UsbWorkerClient
import android.net.Uri
import com.awan.sektor.monetization.MonetizationManager
import com.awan.sektor.ui.UiLayoutMode
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import com.awan.sektor.ui.SektorTheme
import com.awan.sektor.ui.ThemeMode
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.awan.sektor.engine.AndroidVentoyAssetProvider
import com.awan.sektor.engine.Formatters
import com.awan.sektor.engine.VentoyDiskInfo
import com.awan.sektor.engine.UsbFileManager
import com.awan.sektor.engine.UsbFsEntry
import com.awan.sektor.engine.UsbPartitionInfo
import com.awan.sektor.engine.VentoyAssetMeta
import com.awan.sektor.engine.VentoyPersistenceEngine
import com.awan.sektor.service.FlashService
import com.awan.sektor.service.FlashStateHolder
import com.awan.sektor.ui.FileManagerUiState
import com.awan.sektor.ui.FsClipboardMode
import com.awan.sektor.ui.PendingActionType
import com.awan.sektor.ui.SektorScreen
import com.awan.sektor.ui.VentoyConfigHubUiState
import com.awan.sektor.ui.VentoyPersistenceUiState
import com.awan.sektor.usb.UsbDriveInfo
import com.awan.sektor.usb.UsbDriveManager
import com.awan.sektor.usb.UsbProbeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MainActivity : ComponentActivity() {

    private lateinit var driveManager: UsbDriveManager
    private lateinit var usbWorker: UsbWorkerClient
    private var ventoyMetaState by mutableStateOf<VentoyAssetMeta?>(null)
    private var drivesState by mutableStateOf<List<UsbDriveInfo>>(emptyList())
    private var selectedDeviceIdState by mutableStateOf<Int?>(null)
    private var pendingActionAfterPermission: Pair<Int, PendingActionType>? = null
    private var confirmActionState by mutableStateOf<PendingActionType?>(null)
    private var fsState by mutableStateOf(FileManagerUiState())
    private var fsJob: Job? = null
    private var fsLastDeviceId: Int? = null
    private var fsPendingTarget: Pair<Long, String>? = null // (partStartLba, dirPath)
    private var ventoyPersistState by mutableStateOf(VentoyPersistenceUiState())
    private var ventoyConfigHubState by mutableStateOf(VentoyConfigHubUiState())
    private var themeModeState by mutableStateOf(ThemeMode.SYSTEM)
    private var uiLayoutModeState by mutableStateOf(UiLayoutMode.STUDIO)
    private var appLanguageState by mutableStateOf(AppLanguage.SYSTEM)

    private val probeMutex = Mutex()
    private val activeProbeJobs = mutableMapOf<Int, Job>()

    // Guards against infinite permission re-prompt loops when a user taps Cancel/Deny.
    private val promptedDeviceIds = mutableSetOf<Int>()
    private val ejectedDeviceIds = mutableSetOf<Int>()
    private var permissionRequestInFlight = false
    private var permissionRequestedAtMs = 0L
    private var waitingForNotifPermission = false

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        waitingForNotifPermission = false
        refreshDrives(forceReprobe = false, allowAutoPrompt = true)
    }

    private val usbEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    FlashStateHolder.log("USB: Perangkat terpasang.")
                    refreshDrives(forceReprobe = false, allowAutoPrompt = true)
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    FlashStateHolder.log("USB: Perangkat dicabut.")
                    refreshDrives(forceReprobe = false, allowAutoPrompt = false)
                }
            }
        }
    }

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != UsbDriveManager.ACTION_USB_PERMISSION) return
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            permissionRequestInFlight = false
            FlashStateHolder.log("USB: Izin untuk ${device?.deviceName ?: "perangkat"} = $granted")

            val pending = pendingActionAfterPermission
            pendingActionAfterPermission = null

            refreshDrives(forceReprobe = false, allowAutoPrompt = true)

            if (granted && pending != null && device != null && pending.first == device.deviceId) {
                selectedDeviceIdState = device.deviceId
                confirmActionState = pending.second
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MonetizationBootstrap.init(applicationContext)
        MonetizationBootstrap.onActivityCreated(this)
        usbWorker = UsbWorkerClient(this).also { it.bind() }
        FlashStateHolder.onClearLogs = { usbWorker.clearLogs() }
        val prefs = getSharedPreferences("sektor_prefs", Context.MODE_PRIVATE)
        val savedTheme = prefs.getString("theme_mode", ThemeMode.SYSTEM.name)
        themeModeState = runCatching { ThemeMode.valueOf(savedTheme ?: "") }.getOrDefault(ThemeMode.SYSTEM)
        val savedLayout = prefs.getString("ui_layout_mode", UiLayoutMode.STUDIO.name)
        uiLayoutModeState = runCatching { UiLayoutMode.valueOf(savedLayout ?: "") }.getOrDefault(UiLayoutMode.STUDIO)
        appLanguageState = LocaleHelper.getSavedLanguage(this)
        driveManager = UsbDriveManager(this)
        ventoyMetaState = AndroidVentoyAssetProvider(assets).loadMeta()
        registerUsbReceivers()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            waitingForNotifPermission = true
            refreshDrives(forceReprobe = false, allowAutoPrompt = false)
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            refreshDrives(forceReprobe = false, allowAutoPrompt = true)
        }

        setContent {
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeModeState) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }

            SektorTheme(darkTheme = darkTheme) {
                SektorScreen(
                    themeMode = themeModeState,
                    onThemeModeChange = { next ->
                        themeModeState = next
                        getSharedPreferences("sektor_prefs", Context.MODE_PRIVATE)
                            .edit()
                            .putString("theme_mode", next.name)
                            .apply()
                    },
                    uiLayoutMode = uiLayoutModeState,
                    onUiLayoutModeChange = { next ->
                        uiLayoutModeState = next
                        getSharedPreferences("sektor_prefs", Context.MODE_PRIVATE)
                            .edit()
                            .putString("ui_layout_mode", next.name)
                            .commit()
                    },
                    appLanguage = appLanguageState,
                    onAppLanguageChange = { next ->
                        if (next != appLanguageState) {
                            appLanguageState = next
                            if (LocaleHelper.setLanguage(this@MainActivity, next)) {
                                recreate()
                            }
                        }
                    },
                    drives = drivesState,
                    selectedDeviceId = selectedDeviceIdState,
                    ventoyPackageMeta = ventoyMetaState,
                    confirmAction = confirmActionState,
                    onSelectDevice = { selectedDeviceIdState = it },
                    onRefreshDrives = {
                        promptedDeviceIds.clear()
                        ejectedDeviceIds.clear()
                        permissionRequestInFlight = false
                        refreshDrives(forceReprobe = true, allowAutoPrompt = true)
                    },
                    onRequestPermissionForProbe = { drive ->
                        ejectedDeviceIds.remove(drive.deviceId)
                        if (driveManager.hasPermission(drive.device)) {
                            probeDrive(drive, force = true)
                        } else {
                            promptedDeviceIds.remove(drive.deviceId)
                            pendingActionAfterPermission = null
                            requestUsbPermissionSingle(drive)
                        }
                    },
                    onEjectDrive = { drive -> ejectDrive(drive) },
                    onRequestAction = { drive, action ->
                        ejectedDeviceIds.remove(drive.deviceId)
                        if (driveManager.hasPermission(drive.device)) {
                            confirmActionState = action
                        } else {
                            promptedDeviceIds.remove(drive.deviceId)
                            pendingActionAfterPermission = Pair(drive.deviceId, action)
                            requestUsbPermissionSingle(drive)
                        }
                    },
                    onDismissConfirm = { confirmActionState = null },
                    onConfirmFlash = { drive, iso, verifyMode, highSpeed, persistence ->
                        confirmActionState = null
                        lifecycleScope.launch {
                            activeProbeJobs[drive.deviceId]?.let { job -> if (job.isActive) job.join() }
                            fsJob?.let { if (it.isActive) it.join() }
                            FlashService.startFlash(this@MainActivity, drive.deviceId, iso.uri, verifyMode, highSpeed, persistence)
                        }
                    },
                    onConfirmWindowsIso = { drive, iso, request, highSpeed ->
                        confirmActionState = null
                        lifecycleScope.launch {
                            activeProbeJobs[drive.deviceId]?.let { job -> if (job.isActive) job.join() }
                            fsJob?.let { if (it.isActive) it.join() }
                            FlashService.startWindowsIso(this@MainActivity, drive.deviceId, iso.uri, request, highSpeed)
                        }
                    },
                    onConfirmFormat = { drive, request, highSpeed ->
                        confirmActionState = null
                        lifecycleScope.launch {
                            activeProbeJobs[drive.deviceId]?.let { job -> if (job.isActive) job.join() }
                            fsJob?.let { if (it.isActive) it.join() }
                            FlashService.startFormat(this@MainActivity, drive.deviceId, request, highSpeed)
                        }
                    },
                    onConfirmVentoy = { drive, request, highSpeed ->
                        confirmActionState = null
                        lifecycleScope.launch {
                            activeProbeJobs[drive.deviceId]?.let { job -> if (job.isActive) job.join() }
                            fsJob?.let { if (it.isActive) it.join() }
                            FlashService.startVentoy(this@MainActivity, drive.deviceId, request, highSpeed)
                        }
                    },
                    fsState = fsState,
                    onFsScanAndRefresh = { drive -> runFsScan(drive) },
                    onFsSelectPartition = { drive, part -> runFsList(drive, part, "/") },
                    onFsNavigate = { drive, part, path -> runFsList(drive, part, path) },
                    onFsCreateFolder = { drive, part, dirPath, name -> runFsMkdir(drive, part, dirPath, name) },
                    onFsRenameEntry = { drive, part, dirPath, entry, newName -> runFsRename(drive, part, dirPath, entry, newName) },
                    onFsDeleteEntries = { drive, part, dirPath, entries -> runFsDeleteMultiple(drive, part, dirPath, entries) },
                    onFsImportFiles = { drive, part, dirPath, uris, highSpeed ->
                        lifecycleScope.launch {
                            fsJob?.let { if (it.isActive) it.join() }
                            FlashService.startFsImportMultiple(this@MainActivity, drive.deviceId, part, dirPath, uris, highSpeed)
                        }
                    },
                    onFsDownloadFile = { drive, part, dirPath, req, highSpeed ->
                        lifecycleScope.launch {
                            fsJob?.let { if (it.isActive) it.join() }
                            FlashService.startFsDownload(this@MainActivity, drive.deviceId, part, dirPath, req, highSpeed)
                        }
                    },
                    onFsOpenEntry = { drive, part, dirPath, entry ->
                        openUsbFileExternal(drive, part, dirPath, entry)
                    },
                    onFsExportFile = { drive, part, dirPath, entry, uri, highSpeed ->
                        lifecycleScope.launch {
                            fsJob?.let { if (it.isActive) it.join() }
                            val src = UsbFileManager.joinPath(dirPath, entry.name)
                            FlashService.startFsExport(this@MainActivity, drive.deviceId, part, src, entry.sizeBytes, uri, highSpeed)
                        }
                    },
                    onFsSetClipboard = { clip ->
                        fsState = fsState.copy(clipboard = clip, error = null)
                    },
                    onFsPasteClipboard = { drive, part, clip, destDir, highSpeed ->
                        when (clip.mode) {
                            FsClipboardMode.MOVE -> runFsMoveEntries(drive, part, clip.srcDirPath, clip.entries, destDir)
                            FsClipboardMode.COPY -> {
                                fsState = fsState.copy(clipboard = null, error = null)
                                lifecycleScope.launch {
                                    fsJob?.let { if (it.isActive) it.join() }
                                    FlashService.startFsCopyInternal(
                                        this@MainActivity,
                                        drive.deviceId,
                                        part,
                                        clip.srcDirPath,
                                        clip.entries,
                                        destDir,
                                        highSpeed
                                    )
                                }
                            }
                        }
                    },
                    onOpenVentoyFolder = { _, info, path ->
                        fsPendingTarget = Pair(info.part1StartLba, path)
                    },
                    ventoyConfigHubState = ventoyConfigHubState,
                    onScanVentoyConfigHub = { drive, info -> runScanVentoyConfigHub(drive, info) },
                    onSaveVentoyConfigHub = { drive, info, cfg ->
                        runVentoyConfigHubOp(drive, this@MainActivity.getString(R.string.ma_err_save_ventoy_json)) {
                            usbWorker.saveVentoyConfigHub(drive.deviceId, info, cfg)
                        }
                    },
                    onSaveVentoyRawJson = { drive, info, raw ->
                        runVentoyConfigHubOp(drive, this@MainActivity.getString(R.string.ma_err_save_ventoy_json)) {
                            usbWorker.saveVentoyRawJson(drive.deviceId, info, raw)
                        }
                    },
                    onInstallVentoyThemePreset = { drive, info, preset ->
                        runVentoyConfigHubOp(drive, this@MainActivity.getString(R.string.ma_err_install_theme_preset)) {
                            usbWorker.installVentoyThemePreset(drive.deviceId, info, preset)
                        }
                    },
                    onInstallVentoyThemeArchive = { drive, info, uri, highSpeed ->
                        lifecycleScope.launch {
                            fsJob?.let { if (it.isActive) it.join() }
                            val part = VentoyPersistenceEngine.buildFallbackPartition(info)
                            FlashService.startVentoyInstallTheme(this@MainActivity, drive.deviceId, part, uri, activate = true, highSpeed = highSpeed)
                        }
                    },
                    onSetVentoyThemeWallpaper = { drive, info, theme, uri ->
                        runVentoyConfigHubOp(drive, this@MainActivity.getString(R.string.ma_err_set_wallpaper)) {
                            usbWorker.setVentoyThemeWallpaper(drive.deviceId, info, theme.dirPath, theme.themeTxtPath, uri)
                        }
                    },
                    onDeleteVentoyTheme = { drive, info, theme ->
                        runVentoyConfigHubOp(drive, this@MainActivity.getString(R.string.ma_err_delete_theme_fmt, theme.name)) {
                            usbWorker.deleteVentoyTheme(drive.deviceId, info, theme.dirPath, theme.themeTxtPath)
                        }
                    },
                    ventoyPersistState = ventoyPersistState,
                    onScanVentoyPersistence = { drive, info -> runScanVentoyPersistence(drive, info) },
                    onCreateVentoyPersistence = { drive, info, req, highSpeed ->
                        lifecycleScope.launch {
                            fsJob?.let { if (it.isActive) it.join() }
                            val part = VentoyPersistenceEngine.buildFallbackPartition(info)
                            FlashService.startVentoyCreatePersistence(this@MainActivity, drive.deviceId, part, req, highSpeed)
                        }
                    },
                    onRelinkVentoyPersistence = { drive, info, backend, oldImg, newImg, autosel ->
                        runVentoyPersistenceOp(drive, this@MainActivity.getString(R.string.ma_err_relink_fmt, backend)) {
                            usbWorker.relinkVentoyPersistence(drive.deviceId, info, backend, oldImg, newImg, autosel)
                        }
                    },
                    onUnlinkVentoyPersistence = { drive, info, backend, img ->
                        runVentoyPersistenceOp(drive, this@MainActivity.getString(R.string.ma_err_unlink_fmt, backend)) {
                            usbWorker.unlinkVentoyPersistence(drive.deviceId, info, backend, img)
                        }
                    },
                    onDeleteVentoyPersistence = { drive, info, backend ->
                        runVentoyPersistenceOp(drive, this@MainActivity.getString(R.string.ma_err_delete_persist_fmt, backend)) {
                            usbWorker.deleteVentoyPersistence(drive.deviceId, info, backend)
                        }
                    },
                    onCancelOperation = { FlashService.cancel(this) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        appLanguageState = LocaleHelper.getSavedLanguage(this)
        MonetizationBootstrap.onActivityResumed(this)
        lifecycleScope.launch {
            MonetizationManager.refreshNetworkStatusIfNeeded(applicationContext)
        }
        // Recover if a ROM dismissed the USB permission dialog without firing the broadcast.
        if (permissionRequestInFlight && System.currentTimeMillis() - permissionRequestedAtMs > 800L) {
            permissionRequestInFlight = false
        }
        refreshDrives(forceReprobe = false, allowAutoPrompt = !waitingForNotifPermission)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        refreshDrives(forceReprobe = false, allowAutoPrompt = !waitingForNotifPermission)
    }

    override fun onDestroy() {
        FlashStateHolder.onClearLogs = null
        if (::usbWorker.isInitialized) usbWorker.unbind()
        activeProbeJobs.values.forEach { it.cancel() }
        activeProbeJobs.clear()
        try {
            unregisterReceiver(usbEventReceiver)
        } catch (_: Exception) {
        }
        try {
            unregisterReceiver(usbPermissionReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun registerUsbReceivers() {
        val eventFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbEventReceiver, eventFilter, ContextCompat.RECEIVER_EXPORTED)

        val permFilter = IntentFilter(UsbDriveManager.ACTION_USB_PERMISSION)
        ContextCompat.registerReceiver(this, usbPermissionReceiver, permFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun requestUsbPermissionSingle(drive: UsbDriveInfo) {
        if (permissionRequestInFlight) return
        permissionRequestInFlight = true
        permissionRequestedAtMs = System.currentTimeMillis()
        promptedDeviceIds.add(drive.deviceId)
        FlashStateHolder.log("USB: Meminta izin akses ke ${drive.displayTitle}...")
        driveManager.requestPermission(drive.device)
    }

    private fun refreshDrives(forceReprobe: Boolean, allowAutoPrompt: Boolean) {
        val found = driveManager.scanDrives()
        drivesState = found

        val activeIds = found.map { it.deviceId }.toSet()
        activeProbeJobs.keys.filter { it !in activeIds }.forEach { detachedId ->
            activeProbeJobs.remove(detachedId)?.cancel()
            if (::usbWorker.isInitialized) usbWorker.revokeProviderForDevice(detachedId)
            if (fsLastDeviceId == detachedId) {
                fsJob?.cancel()
                fsState = FileManagerUiState()
                fsLastDeviceId = null
            }
        }
        promptedDeviceIds.retainAll(activeIds)
        ejectedDeviceIds.retainAll(activeIds)

        val isBusy = FlashStateHolder.state.value.isActive
        if (forceReprobe && !isBusy) {
            activeProbeJobs.values.forEach { it.cancel() }
            activeProbeJobs.clear()
            FlashStateHolder.clearProbeStates()
        } else {
            FlashStateHolder.retainProbeStates(activeIds)
        }

        val current = selectedDeviceIdState
        if (current == null || found.none { it.deviceId == current }) {
            selectedDeviceIdState = found.firstOrNull { it.isBotSupported }?.deviceId ?: found.firstOrNull()?.deviceId
        }

        if (isBusy) return

        // Auto-probe drives that already have permission (and haven't been ejected).
        found.filter { it.isBotSupported && it.hasPermission && it.deviceId !in ejectedDeviceIds }.forEach { drive ->
            probeDrive(drive, force = forceReprobe)
        }

        // Auto-request permission for one unprompted BOT drive at a time.
        if (allowAutoPrompt && !waitingForNotifPermission && !permissionRequestInFlight) {
            val nextToPrompt = found.firstOrNull {
                it.isBotSupported && !it.hasPermission && it.deviceId !in promptedDeviceIds
            }
            if (nextToPrompt != null) {
                requestUsbPermissionSingle(nextToPrompt)
            }
        }
    }

    private fun probeDrive(drive: UsbDriveInfo, force: Boolean) {
        if (FlashStateHolder.state.value.isActive) return
        val existing = FlashStateHolder.probeStates.value[drive.deviceId]
        if (!force && (existing is UsbProbeState.Ready || existing is UsbProbeState.Probing || existing is UsbProbeState.Ejecting)) {
            return
        }
        activeProbeJobs[drive.deviceId]?.cancel()
        FlashStateHolder.setProbeState(drive.deviceId, UsbProbeState.Probing)

        activeProbeJobs[drive.deviceId] = lifecycleScope.launch(Dispatchers.IO) {
            val result = probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock null
                driveManager.probeDevice(drive.device, FlashStateHolder::log)
            } ?: return@launch

            FlashStateHolder.setProbeState(drive.deviceId, result)
            if (result is UsbProbeState.Ready) {
                val vPart = result.ventoyInfo?.let { " · ${it.summaryBadge}" } ?: ""
                FlashStateHolder.log(
                    "USB: ${drive.displayTitle} -> ${Formatters.formatDriveCapacity(result.capacityBytes)} " +
                        "(${result.blockCount} sektor x ${result.blockSize} B)$vPart"
                )
            }
        }
    }

    private fun ejectDrive(drive: UsbDriveInfo) {
        if (FlashStateHolder.state.value.isActive) return
        activeProbeJobs[drive.deviceId]?.cancel()
        FlashStateHolder.setProbeState(drive.deviceId, UsbProbeState.Ejecting)

        activeProbeJobs[drive.deviceId] = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                try {
                    driveManager.ejectDevice(drive.device, FlashStateHolder::log)
                    ejectedDeviceIds.add(drive.deviceId)
                    FlashStateHolder.setProbeState(drive.deviceId, UsbProbeState.Ejected)
                    FlashStateHolder.log("USB: ${drive.displayTitle} aman untuk dicabut.")
                } catch (e: Exception) {
                    FlashStateHolder.log("USB: Gagal eject (${e.message}).")
                    FlashStateHolder.setProbeState(drive.deviceId, UsbProbeState.Error(e.message ?: getString(R.string.ma_err_eject)))
                }
            }
        }
    }

    private fun runFsScan(drive: UsbDriveInfo) {
        if (FlashStateHolder.state.value.isActive) return
        fsJob?.cancel()
        val pending = fsPendingTarget
        fsPendingTarget = null
        val sameDrive = fsLastDeviceId == drive.deviceId
        val prevPart = if (sameDrive) fsState.selectedPartition else null
        val prevPath = if (sameDrive) fsState.currentPath else "/"
        fsLastDeviceId = drive.deviceId
        fsState = fsState.copy(isLoading = true, error = null)

        fsJob = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock
                try {
                    val res = usbWorker.fsScan(drive.deviceId, pending, prevPart?.startLba, prevPath)
                    val chosen = res.chosen
                    val listing = res.listing
                    if (chosen == null || listing == null) {
                        fsState = FileManagerUiState(
                            isLoading = false,
                            partitions = res.partitions,
                            error = res.error ?: getString(R.string.ma_err_no_partitions_found)
                        )
                    } else {
                        fsState = FileManagerUiState(
                            isLoading = false,
                            partitions = res.partitions,
                            selectedPartition = chosen,
                            currentPath = res.targetPath,
                            entries = listing.entries,
                            totalBytes = listing.totalBytes,
                            freeBytes = listing.freeBytes,
                            volumeLabel = listing.volumeLabel.ifEmpty { chosen.volumeLabel },
                            error = null,
                            clipboard = fsState.clipboard?.takeIf { sameDrive && it.partStartLba == chosen.startLba }
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: getString(R.string.ma_err_scan_usb)
                    FlashStateHolder.log("FS ERR: $msg")
                    fsState = fsState.copy(isLoading = false, error = msg)
                }
            }
        }
    }

    private fun runFsList(drive: UsbDriveInfo, part: UsbPartitionInfo, path: String) {
        if (FlashStateHolder.state.value.isActive) return
        fsJob?.cancel()
        fsState = fsState.copy(isLoading = true, selectedPartition = part, error = null)
        fsJob = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock
                try {
                    val listing = usbWorker.fsList(drive.deviceId, part, path)
                    fsState = fsState.copy(
                        isLoading = false,
                        selectedPartition = part,
                        currentPath = path,
                        entries = listing.entries,
                        totalBytes = listing.totalBytes,
                        freeBytes = listing.freeBytes,
                        volumeLabel = listing.volumeLabel.ifEmpty { part.volumeLabel },
                        error = null
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: getString(R.string.ma_err_open_folder)
                    FlashStateHolder.log("FS ERR: $msg")
                    fsState = fsState.copy(isLoading = false, error = msg)
                }
            }
        }
    }

    private fun runFsMkdir(drive: UsbDriveInfo, part: UsbPartitionInfo, dirPath: String, name: String) {
        if (FlashStateHolder.state.value.isActive) return
        fsJob?.cancel()
        fsState = fsState.copy(isLoading = true, error = null)
        val fullPath = UsbFileManager.joinPath(dirPath, name)
        fsJob = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock
                try {
                    val listing = usbWorker.fsMkdir(drive.deviceId, part, dirPath, fullPath)
                    fsState = fsState.copy(
                        isLoading = false,
                        entries = listing.entries,
                        totalBytes = listing.totalBytes,
                        freeBytes = listing.freeBytes,
                        error = null
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: getString(R.string.ma_err_create_folder)
                    FlashStateHolder.log("FS ERR: $msg")
                    fsState = fsState.copy(isLoading = false, error = msg)
                }
            }
        }
    }

    private fun runFsRename(
        drive: UsbDriveInfo,
        part: UsbPartitionInfo,
        dirPath: String,
        entry: UsbFsEntry,
        newName: String
    ) {
        if (FlashStateHolder.state.value.isActive) return
        fsJob?.cancel()
        fsState = fsState.copy(isLoading = true, error = null)
        fsJob = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock
                try {
                    val listing = usbWorker.fsRename(drive.deviceId, part, dirPath, entry.name, newName)
                    fsState = fsState.copy(
                        isLoading = false,
                        entries = listing.entries,
                        totalBytes = listing.totalBytes,
                        freeBytes = listing.freeBytes,
                        error = null
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: getString(R.string.ma_err_rename_fmt, entry.name)
                    FlashStateHolder.log("FS ERR: $msg")
                    fsState = fsState.copy(isLoading = false, error = msg)
                }
            }
        }
    }

    private fun runFsDeleteMultiple(
        drive: UsbDriveInfo,
        part: UsbPartitionInfo,
        dirPath: String,
        entries: List<UsbFsEntry>
    ) {
        if (entries.isEmpty() || FlashStateHolder.state.value.isActive) return
        fsJob?.cancel()
        fsState = fsState.copy(isLoading = true, error = null)
        fsJob = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock
                try {
                    val listing = usbWorker.fsDeleteMultiple(drive.deviceId, part, dirPath, entries)
                    fsState = fsState.copy(
                        isLoading = false,
                        entries = listing.entries,
                        totalBytes = listing.totalBytes,
                        freeBytes = listing.freeBytes,
                        error = null
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: getString(R.string.ma_err_delete_items)
                    FlashStateHolder.log("FS ERR: $msg")
                    fsState = fsState.copy(isLoading = false, error = msg)
                }
            }
        }
    }

    private fun runFsMoveEntries(
        drive: UsbDriveInfo,
        part: UsbPartitionInfo,
        srcDirPath: String,
        entries: List<UsbFsEntry>,
        destDirPath: String
    ) {
        if (entries.isEmpty() || FlashStateHolder.state.value.isActive) return
        fsJob?.cancel()
        fsState = fsState.copy(isLoading = true, error = null)
        fsJob = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock
                try {
                    val res = usbWorker.fsMoveEntries(drive.deviceId, part, srcDirPath, entries, destDirPath)
                    fsState = fsState.copy(
                        isLoading = false,
                        entries = res.listing.entries,
                        totalBytes = res.listing.totalBytes,
                        freeBytes = res.listing.freeBytes,
                        error = res.error,
                        clipboard = if (res.error == null) null else fsState.clipboard
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: getString(R.string.ma_err_move_items)
                    FlashStateHolder.log("FS ERR: $msg")
                    fsState = fsState.copy(isLoading = false, error = msg)
                }
            }
        }
    }

    private fun openUsbFileExternal(
        drive: UsbDriveInfo,
        part: UsbPartitionInfo,
        dirPath: String,
        entry: UsbFsEntry
    ) {
        if (entry.isDirectory || FlashStateHolder.state.value.isActive) return
        val fullPath = UsbFileManager.joinPath(dirPath, entry.name)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val (uri, mime) = usbWorker.registerOpenFile(
                    deviceId = drive.deviceId,
                    part = part,
                    filePath = fullPath,
                    displayName = entry.name,
                    sizeBytes = entry.sizeBytes
                )
                withContext(Dispatchers.Main) {
                    launchExternalViewer(uri, mime, entry.name)
                }
            } catch (e: Exception) {
                val msg = e.message ?: getString(R.string.ma_err_open_folder)
                FlashStateHolder.log("FS WARN: $msg")
                fsState = fsState.copy(error = msg)
            }
        }
    }

    private fun launchExternalViewer(uri: Uri, mime: String, displayName: String) {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            clipData = ClipData.newRawUri(displayName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(viewIntent, "${getString(R.string.common_open)} $displayName"))
        } catch (_: ActivityNotFoundException) {
            val msg = getString(R.string.ma_err_no_app_open_fmt, displayName, mime)
            FlashStateHolder.log("FS WARN: $msg")
            fsState = fsState.copy(error = msg)
        }
    }

    private fun runScanVentoyPersistence(drive: UsbDriveInfo, info: VentoyDiskInfo) {
        runVentoyPersistenceOp(drive, getString(R.string.ma_err_scan_ventoy_persist)) {
            usbWorker.scanVentoyPersistence(drive.deviceId, info)
        }
    }

    private fun runVentoyPersistenceOp(
        @Suppress("UNUSED_PARAMETER") drive: UsbDriveInfo,
        fallbackErr: String,
        action: suspend () -> com.awan.sektor.engine.VentoyPersistenceScanResult
    ) {
        if (FlashStateHolder.state.value.isActive) return
        fsJob?.cancel()
        ventoyPersistState = ventoyPersistState.copy(isLoading = true, error = null)
        fsJob = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock
                try {
                    val result = action()
                    ventoyPersistState = VentoyPersistenceUiState(isLoading = false, scan = result, error = null)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: fallbackErr
                    FlashStateHolder.log("PERSIST ERR: $msg")
                    ventoyPersistState = ventoyPersistState.copy(isLoading = false, error = msg)
                }
            }
        }
    }

    private fun runScanVentoyConfigHub(drive: UsbDriveInfo, info: VentoyDiskInfo) {
        runVentoyConfigHubOp(drive, getString(R.string.ma_err_scan_ventoy_config)) {
            usbWorker.scanVentoyConfigHub(drive.deviceId, info)
        }
    }

    private fun runVentoyConfigHubOp(
        @Suppress("UNUSED_PARAMETER") drive: UsbDriveInfo,
        fallbackErr: String,
        action: suspend () -> com.awan.sektor.engine.VentoyConfigScanResult
    ) {
        if (FlashStateHolder.state.value.isActive) return
        fsJob?.cancel()
        ventoyConfigHubState = ventoyConfigHubState.copy(isLoading = true, error = null)
        fsJob = lifecycleScope.launch(Dispatchers.IO) {
            probeMutex.withLock {
                if (FlashStateHolder.state.value.isActive) return@withLock
                try {
                    val result = action()
                    ventoyConfigHubState = VentoyConfigHubUiState(isLoading = false, scan = result, error = null)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: fallbackErr
                    FlashStateHolder.log("VENTOY ERR: $msg")
                    ventoyConfigHubState = ventoyConfigHubState.copy(isLoading = false, error = msg)
                }
            }
        }
    }
}
