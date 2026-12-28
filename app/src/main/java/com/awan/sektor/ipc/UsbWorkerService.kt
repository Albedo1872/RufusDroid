package com.awan.sektor.ipc

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.awan.sektor.LocaleHelper
import com.awan.sektor.R
import com.awan.sektor.engine.NativeBridge
import com.awan.sektor.engine.PartitionScanner
import com.awan.sektor.engine.SafImageSource
import com.awan.sektor.engine.UsbFileManager
import com.awan.sektor.engine.UsbFsEntry
import com.awan.sektor.engine.UsbPartitionInfo
import com.awan.sektor.engine.VentoyConfigHubEngine
import com.awan.sektor.engine.VentoyPersistenceEngine
import com.awan.sektor.engine.VentoyThemePreset
import com.awan.sektor.provider.UsbFileProvider
import com.awan.sektor.service.FlashStateHolder
import com.awan.sektor.service.FlashStatus
import com.awan.sektor.usb.UsbDriveManager
import com.awan.sektor.usb.UsbProbeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Bound service di proses terisolasi `:usb`.
 * Menangani seluruh operasi filesystem/Ventoy singkat yang memerlukan `libsektor_native.so`
 * serta meneruskan event `FlashStateHolder` (progres, log, probe, fsRefresh) ke proses UI.
 */
class UsbWorkerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val workerMutex = Mutex()
    private val clients = CopyOnWriteArrayList<Messenger>()
    private val bootId = UUID.randomUUID().toString()

    private lateinit var driveManager: UsbDriveManager
    private lateinit var incomingMessenger: Messenger

    private val logLock = Any()
    private val logHistory = ArrayDeque<Pair<Long, String>>(500)
    private var nextLogSeq = 1L

    private val quietUsbLogger: (String) -> Unit = { msg ->
        if ("ERR" in msg || "Gagal" in msg || "Peringatan" in msg || "STALL" in msg || "turun ke mode" in msg) {
            FlashStateHolder.log(msg)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    private fun localizedContext(): Context = LocaleHelper.wrapContext(applicationContext)

    override fun onCreate() {
        super.onCreate()
        driveManager = UsbDriveManager(applicationContext)
        UsbIpcCodec.cleanupOldSpillFiles(cacheDir)

        // Seed history with any logs emitted earlier in this :usb process (e.g. from FlashService)
        val existingLogs = FlashStateHolder.logs.value
        synchronized(logLock) {
            for (line in existingLogs) {
                logHistory.addLast(nextLogSeq++ to line)
            }
        }

        incomingMessenger = Messenger(IncomingHandler())
        startStateForwarding()
    }

    override fun onBind(intent: Intent?): IBinder = incomingMessenger.binder

    override fun onDestroy() {
        clients.clear()
        scope.cancel()
        super.onDestroy()
    }

    private inner class IncomingHandler : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                UsbIpc.MSG_SUBSCRIBE -> {
                    val replyTo = msg.replyTo ?: return
                    val data = msg.data.apply { classLoader = this@UsbWorkerService.classLoader }
                    val lastBootId = data.getString(UsbIpc.KEY_BOOT_ID)
                    val lastSeq = if (lastBootId == bootId) data.getLong(UsbIpc.KEY_LAST_SEQ, 0L) else 0L
                    if (clients.none { it.binder == replyTo.binder }) {
                        clients.add(replyTo)
                    }
                    replayToClient(replyTo, lastSeq)
                }
                UsbIpc.MSG_UNSUBSCRIBE -> {
                    val replyTo = msg.replyTo ?: return
                    clients.removeAll { it.binder == replyTo.binder }
                }
                UsbIpc.MSG_CLEAR_LOGS -> {
                    synchronized(logLock) { logHistory.clear() }
                    FlashStateHolder.clearLogsLocalOnly()
                    broadcast(Message.obtain(null, UsbIpc.MSG_LOGS_CLEARED))
                }
                UsbIpc.MSG_REVOKE_PROVIDER_DEVICE -> {
                    UsbFileProvider.revokeForDevice(msg.arg1)
                }
                UsbIpc.MSG_REQUEST -> {
                    val replyTo = msg.replyTo ?: return
                    val reqId = msg.arg1
                    val data = Bundle(msg.data).apply { classLoader = this@UsbWorkerService.classLoader }
                    val op = data.getString(UsbIpc.KEY_OP).orEmpty()
                    val payloadStr = UsbIpcCodec.readPayload(data)
                    val pfd = data.getPfdCompat(UsbIpc.KEY_PFD)
                    scope.launch {
                        handleRequest(replyTo, reqId, op, payloadStr, pfd)
                    }
                }
                else -> super.handleMessage(msg)
            }
        }
    }

    private fun startStateForwarding() {
        scope.launch {
            var first = true
            FlashStateHolder.state.collect { st ->
                if (first) {
                    first = false
                    if (st.status == FlashStatus.IDLE && st.doneSummary == null && st.errorMessage == null) {
                        return@collect
                    }
                }
                broadcastFlashState(st)
            }
        }
        scope.launch {
            FlashStateHolder.logEvents.collect { line ->
                val seq = synchronized(logLock) {
                    val s = nextLogSeq++
                    logHistory.addLast(s to line)
                    while (logHistory.size > 500) logHistory.removeFirst()
                    s
                }
                val b = Bundle().apply {
                    putStringArrayList(UsbIpc.KEY_LINES, arrayListOf(line))
                    putLong(UsbIpc.KEY_LOG_SEQ, seq)
                    putString(UsbIpc.KEY_BOOT_ID, bootId)
                }
                broadcast(Message.obtain(null, UsbIpc.MSG_LOG_APPEND).apply { data = b })
            }
        }
        scope.launch {
            var prev: Map<Int, UsbProbeState> = emptyMap()
            FlashStateHolder.probeStates.collect { map ->
                for ((devId, ps) in map) {
                    if (prev[devId] != ps) {
                        val b = Bundle().apply {
                            putString(UsbIpc.KEY_JSON, UsbIpcCodec.encodeProbeState(ps))
                        }
                        broadcast(Message.obtain(null, UsbIpc.MSG_PROBE_STATE, devId, 0).apply { data = b })
                    }
                }
                prev = map
            }
        }
        scope.launch {
            var first = true
            FlashStateHolder.fsRefreshVersion.collect { ver ->
                if (first) {
                    first = false
                    if (ver == 0) return@collect
                }
                broadcast(Message.obtain(null, UsbIpc.MSG_FS_REFRESH, ver, 0))
            }
        }
    }

    private fun replayToClient(client: Messenger, lastSeq: Long) {
        // 1. Native library status & versions
        scope.launch {
            val loaded = NativeBridge.isLoaded
            val ntfsVer = if (loaded) NativeBridge.ntfs3gVersion else "unavailable"
            val e2fsVer = if (loaded) NativeBridge.e2fsprogsVersion else "unavailable"
            val err = NativeBridge.loadError
            val nb = Bundle().apply {
                putBoolean("isLoaded", loaded)
                putString("ntfs3gVersion", ntfsVer)
                putString("e2fsprogsVersion", e2fsVer)
                if (err != null) putString("loadError", err)
            }
            sendSafe(client, Message.obtain(null, UsbIpc.MSG_NATIVE_INFO).apply { data = nb })

            // 2. Current flash state (if non-idle / has result)
            val st = FlashStateHolder.state.value
            if (st.status != FlashStatus.IDLE || st.doneSummary != null || st.errorMessage != null) {
                val sb = Bundle().apply { putString(UsbIpc.KEY_JSON, UsbIpcCodec.encodeFlashState(st)) }
                sendSafe(client, Message.obtain(null, UsbIpc.MSG_FLASH_STATE).apply { data = sb })
            }

            // 3. Pending log lines
            val (lines, maxSeq) = synchronized(logLock) {
                val filtered = logHistory.filter { it.first > lastSeq }
                ArrayList(filtered.map { it.second }) to (filtered.lastOrNull()?.first ?: lastSeq)
            }
            if (lines.isNotEmpty()) {
                val lb = Bundle().apply {
                    putStringArrayList(UsbIpc.KEY_LINES, lines)
                    putLong(UsbIpc.KEY_LOG_SEQ, maxSeq)
                    putString(UsbIpc.KEY_BOOT_ID, bootId)
                }
                sendSafe(client, Message.obtain(null, UsbIpc.MSG_LOG_APPEND).apply { data = lb })
            }
        }
    }

    private fun broadcastFlashState(st: com.awan.sektor.service.FlashUiState) {
        val b = Bundle().apply { putString(UsbIpc.KEY_JSON, UsbIpcCodec.encodeFlashState(st)) }
        broadcast(Message.obtain(null, UsbIpc.MSG_FLASH_STATE).apply { data = b })
    }

    private fun broadcast(template: Message) {
        val dead = mutableListOf<Messenger>()
        for (client in clients) {
            val copy = Message.obtain().apply { copyFrom(template) }
            try {
                client.send(copy)
            } catch (_: RemoteException) {
                dead.add(client)
            } catch (_: Throwable) {
                dead.add(client)
            }
        }
        template.recycle()
        if (dead.isNotEmpty()) {
            clients.removeAll(dead.toSet())
        }
    }

    private fun sendSafe(client: Messenger, msg: Message) {
        try {
            client.send(msg)
        } catch (_: RemoteException) {
            clients.removeAll { it.binder == client.binder }
        } catch (_: Throwable) {
            clients.removeAll { it.binder == client.binder }
        }
    }

    private suspend fun handleRequest(
        replyTo: Messenger,
        reqId: Int,
        op: String,
        payloadStr: String,
        pfd: ParcelFileDescriptor?
    ) {
        try {
            val req = JSONObject(payloadStr)
            val resultJson: JSONObject = when (op) {
                UsbIpc.OP_REGISTER_OPEN_FILE -> {
                    val deviceId = req.getInt("deviceId")
                    val part = UsbIpcCodec.decodePartition(req.getJSONObject("partition"))
                    val fullPath = req.getString("filePath")
                    val displayName = req.getString("displayName")
                    val sizeBytes = req.getLong("sizeBytes")
                    val (uri, mime) = UsbFileProvider.register(
                        context = applicationContext,
                        deviceId = deviceId,
                        partition = part,
                        filePath = fullPath,
                        displayName = displayName,
                        sizeBytes = sizeBytes
                    )
                    JSONObject().apply {
                        put("uri", uri.toString())
                        put("mime", mime)
                    }
                }
                else -> workerMutex.withLock {
                    if (FlashStateHolder.state.value.isActive) {
                        throw IOException("USB operation in progress.")
                    }
                    executeUsbOp(op, req, pfd)
                }
            }
            val b = Bundle()
            UsbIpcCodec.writePayload(b, cacheDir, resultJson.toString())
            sendSafe(replyTo, Message.obtain(null, UsbIpc.MSG_RESPONSE, reqId, 1).apply { data = b })
        } catch (ce: CancellationException) {
            val b = Bundle().apply { putString(UsbIpc.KEY_ERROR, "Cancelled") }
            sendSafe(replyTo, Message.obtain(null, UsbIpc.MSG_RESPONSE, reqId, 0).apply { data = b })
            throw ce
        } catch (t: Throwable) {
            val b = Bundle().apply { putString(UsbIpc.KEY_ERROR, t.message ?: t::class.java.simpleName) }
            sendSafe(replyTo, Message.obtain(null, UsbIpc.MSG_RESPONSE, reqId, 0).apply { data = b })
        } finally {
            runCatching { pfd?.close() }
        }
    }

    private suspend fun executeUsbOp(op: String, req: JSONObject, pfd: ParcelFileDescriptor?): JSONObject {
        val lctx = localizedContext()
        val deviceId = req.getInt("deviceId")
        val usbDevice = driveManager.findDeviceById(deviceId)
            ?: throw IOException(lctx.getString(R.string.usb_none_connected))

        return driveManager.openBotDevice(usbDevice, quietUsbLogger, highSpeedMode = false).use { scsi ->
            when (op) {
                UsbIpc.OP_FS_SCAN -> {
                    val hasPending = req.optBoolean("hasPending", false)
                    val pendingLba = req.optLong("pendingLba", -1L)
                    val pendingPath = req.optString("pendingPath", "/")
                    val hasPrev = req.optBoolean("hasPrevPart", false)
                    val prevLba = req.optLong("prevPartLba", -1L)
                    val prevPath = req.optString("prevPath", "/")

                    val parts = PartitionScanner.scan(scsi)
                    val chosen: UsbPartitionInfo? =
                        (if (hasPending) parts.firstOrNull { it.startLba == pendingLba && it.isSupported } else null)
                            ?: (if (hasPrev) parts.firstOrNull { it.startLba == prevLba && it.isSupported } else null)
                            ?: parts.filter { it.isSupported }.maxByOrNull { it.sectorCount }

                    if (chosen == null) {
                        val err = if (parts.isEmpty()) {
                            lctx.getString(R.string.ma_err_no_partitions_found)
                        } else {
                            lctx.getString(R.string.ma_err_no_supported_fs)
                        }
                        JSONObject().apply {
                            put("partitions", JSONArray().apply { parts.forEach { put(UsbIpcCodec.encodePartition(it)) } })
                            put("error", err)
                        }
                    } else {
                        val desiredPath = when {
                            hasPending && pendingLba == chosen.startLba -> pendingPath
                            hasPrev && prevLba == chosen.startLba -> prevPath
                            else -> "/"
                        }
                        if (hasPending && desiredPath != "/") {
                            runCatching { UsbFileManager.createDirectory(scsi, chosen, desiredPath, FlashStateHolder::log) }
                        }
                        var targetPath = desiredPath
                        val listing = runCatching { UsbFileManager.listDirectory(scsi, chosen, desiredPath, FlashStateHolder::log) }
                            .getOrElse {
                                targetPath = "/"
                                UsbFileManager.listDirectory(scsi, chosen, "/", FlashStateHolder::log)
                            }
                        JSONObject().apply {
                            put("partitions", JSONArray().apply { parts.forEach { put(UsbIpcCodec.encodePartition(it)) } })
                            put("chosen", UsbIpcCodec.encodePartition(chosen))
                            put("targetPath", targetPath)
                            put("listing", UsbIpcCodec.encodeListing(listing))
                        }
                    }
                }

                UsbIpc.OP_FS_LIST -> {
                    val part = UsbIpcCodec.decodePartition(req.getJSONObject("partition"))
                    val path = req.getString("path")
                    val listing = UsbFileManager.listDirectory(scsi, part, path, FlashStateHolder::log)
                    JSONObject().apply { put("listing", UsbIpcCodec.encodeListing(listing)) }
                }

                UsbIpc.OP_FS_MKDIR -> {
                    val part = UsbIpcCodec.decodePartition(req.getJSONObject("partition"))
                    val dirPath = req.getString("dirPath")
                    val fullPath = req.getString("fullPath")
                    UsbFileManager.createDirectory(scsi, part, fullPath, FlashStateHolder::log)
                    FlashStateHolder.log("FS: Folder dibuat: $fullPath")
                    val listing = UsbFileManager.listDirectory(scsi, part, dirPath, FlashStateHolder::log)
                    JSONObject().apply { put("listing", UsbIpcCodec.encodeListing(listing)) }
                }

                UsbIpc.OP_FS_RENAME -> {
                    val part = UsbIpcCodec.decodePartition(req.getJSONObject("partition"))
                    val dirPath = req.getString("dirPath")
                    val oldName = req.getString("oldName")
                    val newName = req.getString("newName")
                    val oldPath = UsbFileManager.joinPath(dirPath, oldName)
                    val newPath = UsbFileManager.joinPath(dirPath, newName)
                    UsbFileManager.renamePath(scsi, part, oldPath, newPath, FlashStateHolder::log)
                    FlashStateHolder.log("FS: Diubah nama: '$oldName' -> '$newName'")
                    val listing = UsbFileManager.listDirectory(scsi, part, dirPath, FlashStateHolder::log)
                    JSONObject().apply { put("listing", UsbIpcCodec.encodeListing(listing)) }
                }

                UsbIpc.OP_FS_DELETE_MULTI -> {
                    val part = UsbIpcCodec.decodePartition(req.getJSONObject("partition"))
                    val dirPath = req.getString("dirPath")
                    val entries = decodeEntries(req.getJSONArray("entries"))
                    for (entry in entries) {
                        val fullPath = UsbFileManager.joinPath(dirPath, entry.name)
                        UsbFileManager.deletePath(scsi, part, fullPath, FlashStateHolder::log)
                    }
                    if (entries.size == 1) {
                        FlashStateHolder.log("FS: Dihapus: ${UsbFileManager.joinPath(dirPath, entries.first().name)}")
                    } else {
                        FlashStateHolder.log("FS: ${entries.size} item dihapus dari $dirPath")
                    }
                    val listing = UsbFileManager.listDirectory(scsi, part, dirPath, FlashStateHolder::log)
                    JSONObject().apply { put("listing", UsbIpcCodec.encodeListing(listing)) }
                }

                UsbIpc.OP_FS_MOVE_MULTI -> {
                    val part = UsbIpcCodec.decodePartition(req.getJSONObject("partition"))
                    val srcDirPath = req.getString("srcDirPath")
                    val destDirPath = req.getString("destDirPath")
                    val entries = decodeEntries(req.getJSONArray("entries"))
                    var errMsg: String? = null
                    var moved = 0
                    for (entry in entries) {
                        val oldPath = UsbFileManager.joinPath(srcDirPath, entry.name)
                        val newPath = UsbFileManager.joinPath(destDirPath, entry.name)
                        if (entry.isDirectory && UsbFileManager.isSameOrSubPath(oldPath, destDirPath)) {
                            errMsg = lctx.getString(R.string.ma_err_move_into_self_fmt, entry.name)
                            break
                        }
                        try {
                            UsbFileManager.renamePath(scsi, part, oldPath, newPath, FlashStateHolder::log)
                            moved++
                        } catch (e: Exception) {
                            errMsg = e.message ?: lctx.getString(R.string.ma_err_move_entry_fmt, entry.name)
                            break
                        }
                    }
                    if (moved > 0) {
                        val label = if (moved == 1) "'${entries.first().name}'" else "$moved item"
                        FlashStateHolder.log("FS: Dipindahkan $label -> $destDirPath")
                    }
                    val listing = UsbFileManager.listDirectory(scsi, part, destDirPath, FlashStateHolder::log)
                    JSONObject().apply {
                        put("listing", UsbIpcCodec.encodeListing(listing))
                        put("error", errMsg ?: JSONObject.NULL)
                    }
                }

                UsbIpc.OP_VP_SCAN -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    val res = VentoyPersistenceEngine.scan(scsi, p1, FlashStateHolder::log)
                    JSONObject().apply { put("scan", UsbIpcCodec.encodePersistenceScan(res)) }
                }

                UsbIpc.OP_VP_RELINK -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    val oldImg = if (req.isNull("oldImg")) null else req.optString("oldImg")
                    VentoyPersistenceEngine.relinkDat(
                        scsi, p1,
                        req.getString("backend"),
                        oldImg,
                        req.getString("newImg"),
                        req.getBoolean("autoSelect"),
                        FlashStateHolder::log
                    )
                    val res = VentoyPersistenceEngine.scan(scsi, p1, FlashStateHolder::log)
                    FlashStateHolder.notifyFsChanged()
                    JSONObject().apply { put("scan", UsbIpcCodec.encodePersistenceScan(res)) }
                }

                UsbIpc.OP_VP_UNLINK -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    val img = if (req.isNull("img")) null else req.optString("img")
                    VentoyPersistenceEngine.unlinkDat(scsi, p1, req.getString("backend"), img, FlashStateHolder::log)
                    val res = VentoyPersistenceEngine.scan(scsi, p1, FlashStateHolder::log)
                    FlashStateHolder.notifyFsChanged()
                    JSONObject().apply { put("scan", UsbIpcCodec.encodePersistenceScan(res)) }
                }

                UsbIpc.OP_VP_DELETE -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    VentoyPersistenceEngine.deleteDatFile(scsi, p1, req.getString("backend"), FlashStateHolder::log)
                    val res = VentoyPersistenceEngine.scan(scsi, p1, FlashStateHolder::log)
                    FlashStateHolder.notifyFsChanged()
                    JSONObject().apply { put("scan", UsbIpcCodec.encodePersistenceScan(res)) }
                }

                UsbIpc.OP_VC_SCAN -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    val res = VentoyConfigHubEngine.scan(scsi, p1, FlashStateHolder::log)
                    JSONObject().apply { put("scan", UsbIpcCodec.encodeConfigScan(res)) }
                }

                UsbIpc.OP_VC_SAVE_STRUCTURED -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val cfg = UsbIpcCodec.decodeHubConfig(req.getJSONObject("config"))
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    val saved = VentoyConfigHubEngine.saveStructuredConfig(scsi, p1, cfg, FlashStateHolder::log)
                    val size = saved.toByteArray(Charsets.UTF_8).size
                    FlashStateHolder.log("VENTOY: /ventoy/ventoy.json ($size byte) disimpan ke USB (${p1.fsLabel}).")
                    FlashStateHolder.updateState {
                        it.copy(
                            status = FlashStatus.DONE,
                            customFraction = 1f,
                            doneSummary = "/ventoy/ventoy.json · $size B",
                            message = lctx.getString(R.string.ma_msg_saved_ventoy_json),
                            errorMessage = null
                        )
                    }
                    val res = VentoyConfigHubEngine.scan(scsi, p1, FlashStateHolder::log)
                    FlashStateHolder.notifyFsChanged()
                    JSONObject().apply { put("scan", UsbIpcCodec.encodeConfigScan(res)) }
                }

                UsbIpc.OP_VC_SAVE_RAW -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val raw = req.getString("rawJson")
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    val saved = VentoyConfigHubEngine.saveRawJson(scsi, p1, raw, FlashStateHolder::log)
                    val size = saved.toByteArray(Charsets.UTF_8).size
                    FlashStateHolder.log("VENTOY: /ventoy/ventoy.json ($size byte) disimpan ke USB (${p1.fsLabel}).")
                    FlashStateHolder.updateState {
                        it.copy(
                            status = FlashStatus.DONE,
                            customFraction = 1f,
                            doneSummary = "/ventoy/ventoy.json · $size B",
                            message = lctx.getString(R.string.ma_msg_saved_ventoy_json),
                            errorMessage = null
                        )
                    }
                    val res = VentoyConfigHubEngine.scan(scsi, p1, FlashStateHolder::log)
                    FlashStateHolder.notifyFsChanged()
                    JSONObject().apply { put("scan", UsbIpcCodec.encodeConfigScan(res)) }
                }

                UsbIpc.OP_VC_INSTALL_PRESET -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val preset = VentoyThemePreset.valueOf(req.getString("preset"))
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    VentoyConfigHubEngine.installPresetTheme(scsi, p1, preset, activate = true, FlashStateHolder::log)
                    val res = VentoyConfigHubEngine.scan(scsi, p1, FlashStateHolder::log)
                    FlashStateHolder.notifyFsChanged()
                    JSONObject().apply { put("scan", UsbIpcCodec.encodeConfigScan(res)) }
                }

                UsbIpc.OP_VC_SET_WALLPAPER -> {
                    val fd = pfd ?: throw IOException("Missing wallpaper file descriptor.")
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val dirPath = req.getString("themeDirPath")
                    val txtPath = req.getString("themeTxtPath")
                    val displayName = req.getString("displayName")
                    val fallbackSize = req.optLong("sizeBytes", 0L)
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    val stream = FileInputStream(fd.fileDescriptor)
                    val channel = stream.channel
                    val size = runCatching { channel.size().takeIf { it > 0L } ?: fallbackSize }.getOrDefault(fallbackSize)
                    SafImageSource(fd, stream, channel, displayName, size).use { src ->
                        VentoyConfigHubEngine.setThemeWallpaper(
                            device = scsi,
                            partition = p1,
                            themeDirPath = dirPath,
                            themeTxtPath = txtPath,
                            imageFileName = displayName,
                            imageSource = src,
                            logger = FlashStateHolder::log
                        )
                    }
                    val res = VentoyConfigHubEngine.scan(scsi, p1, FlashStateHolder::log)
                    FlashStateHolder.notifyFsChanged()
                    JSONObject().apply { put("scan", UsbIpcCodec.encodeConfigScan(res)) }
                }

                UsbIpc.OP_VC_DELETE_THEME -> {
                    val info = UsbIpcCodec.decodeVentoyDiskInfo(req.getJSONObject("info"))
                    val p1 = VentoyPersistenceEngine.resolvePartition(scsi, info)
                    VentoyConfigHubEngine.deleteTheme(
                        scsi, p1,
                        req.getString("themeDirPath"),
                        req.getString("themeTxtPath"),
                        FlashStateHolder::log
                    )
                    val res = VentoyConfigHubEngine.scan(scsi, p1, FlashStateHolder::log)
                    FlashStateHolder.notifyFsChanged()
                    JSONObject().apply { put("scan", UsbIpcCodec.encodeConfigScan(res)) }
                }

                else -> throw IOException("Unknown IPC op: $op")
            }
        }
    }

    private fun decodeEntries(arr: JSONArray): List<UsbFsEntry> {
        val out = ArrayList<UsbFsEntry>(arr.length())
        for (i in 0 until arr.length()) out.add(UsbIpcCodec.decodeEntry(arr.getJSONObject(i)))
        return out
    }

    @Suppress("DEPRECATION")
    private fun Bundle.getPfdCompat(key: String): ParcelFileDescriptor? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelable(key, ParcelFileDescriptor::class.java)
        } else {
            getParcelable(key)
        }
}
