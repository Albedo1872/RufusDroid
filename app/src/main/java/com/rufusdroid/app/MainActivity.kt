package com.rufusdroid.app

import android.Manifest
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.rufusdroid.app.engine.AndroidVentoyAssetProvider
import com.rufusdroid.app.engine.Formatters
import com.rufusdroid.app.engine.VentoyAssetMeta
import com.rufusdroid.app.service.FlashService
import com.rufusdroid.app.service.FlashStateHolder
import com.rufusdroid.app.ui.PendingActionType
import com.rufusdroid.app.ui.RufusDroidScreen
import com.rufusdroid.app.usb.UsbDriveInfo
import com.rufusdroid.app.usb.UsbDriveManager
import com.rufusdroid.app.usb.UsbProbeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MainActivity : ComponentActivity() {

    private lateinit var driveManager: UsbDriveManager
    private var ventoyMetaState by mutableStateOf<VentoyAssetMeta?>(null)
    private var drivesState by mutableStateOf<List<UsbDriveInfo>>(emptyList())
    private var selectedDeviceIdState by mutableStateOf<Int?>(null)
    private var pendingActionAfterPermission: Pair<Int, PendingActionType>? = null
    private var confirmActionState by mutableStateOf<PendingActionType?>(null)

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
            val darkTheme = isSystemInDarkTheme()
            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }

            val colors = if (darkTheme) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                RufusDroidScreen(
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
                            FlashService.startFlash(this@MainActivity, drive.deviceId, iso.uri, verifyMode, highSpeed, persistence)
                        }
                    },
                    onConfirmWindowsIso = { drive, iso, request, highSpeed ->
                        confirmActionState = null
                        lifecycleScope.launch {
                            activeProbeJobs[drive.deviceId]?.let { job -> if (job.isActive) job.join() }
                            FlashService.startWindowsIso(this@MainActivity, drive.deviceId, iso.uri, request, highSpeed)
                        }
                    },
                    onConfirmFormat = { drive, request, highSpeed ->
                        confirmActionState = null
                        lifecycleScope.launch {
                            activeProbeJobs[drive.deviceId]?.let { job -> if (job.isActive) job.join() }
                            FlashService.startFormat(this@MainActivity, drive.deviceId, request, highSpeed)
                        }
                    },
                    onConfirmVentoy = { drive, request, highSpeed ->
                        confirmActionState = null
                        lifecycleScope.launch {
                            activeProbeJobs[drive.deviceId]?.let { job -> if (job.isActive) job.join() }
                            FlashService.startVentoy(this@MainActivity, drive.deviceId, request, highSpeed)
                        }
                    },
                    onCancelOperation = { FlashService.cancel(this) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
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
                    FlashStateHolder.setProbeState(drive.deviceId, UsbProbeState.Error(e.message ?: "Gagal eject"))
                }
            }
        }
    }
}
