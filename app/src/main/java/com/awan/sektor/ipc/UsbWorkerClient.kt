package com.awan.sektor.ipc

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.awan.sektor.engine.SafImageSource
import com.awan.sektor.engine.UsbDirListing
import com.awan.sektor.engine.UsbFsEntry
import com.awan.sektor.engine.UsbPartitionInfo
import com.awan.sektor.engine.VentoyConfigScanResult
import com.awan.sektor.engine.VentoyDiskInfo
import com.awan.sektor.engine.VentoyHubConfig
import com.awan.sektor.engine.VentoyPersistenceScanResult
import com.awan.sektor.engine.VentoyThemePreset
import com.awan.sektor.service.FlashStateHolder
import com.awan.sektor.service.FlashStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class FsScanIpcResult(
    val partitions: List<UsbPartitionInfo>,
    val chosen: UsbPartitionInfo? = null,
    val targetPath: String = "/",
    val listing: UsbDirListing? = null,
    val error: String? = null
)

data class FsMoveIpcResult(
    val listing: UsbDirListing,
    val error: String?
)

/**
 * Klien IPC di proses utama untuk berkomunikasi dengan [UsbWorkerService] (`:usb`).
 */
class UsbWorkerClient(context: Context) {

    private val appContext = context.applicationContext
    private val seqGen = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private val connLock = Any()

    @Volatile
    private var isBound = false
    @Volatile
    private var serviceMessenger: Messenger? = null
    @Volatile
    private var connectionDeferred = CompletableDeferred<Messenger>()
    @Volatile
    private var lastBootId: String? = null
    @Volatile
    private var lastLogSeq: Long = 0L
    @Volatile
    private var lastFsRefreshVer: Int = 0

    private val replyMessenger = Messenger(ReplyHandler())

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val messenger = Messenger(service ?: return)
            synchronized(connLock) {
                serviceMessenger = messenger
                if (!connectionDeferred.isCompleted) {
                    connectionDeferred.complete(messenger)
                }
            }
            sendSubscribe(messenger)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleDisconnect("USB worker disconnected.")
        }

        override fun onBindingDied(name: ComponentName?) {
            handleDisconnect("USB worker process ended unexpectedly.")
            synchronized(connLock) {
                if (isBound) {
                    runCatching { appContext.unbindService(this) }
                    isBound = false
                }
            }
            bind()
        }
    }

    private inner class ReplyHandler : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            val data = msg.data.apply { classLoader = appContext.classLoader }
            when (msg.what) {
                UsbIpc.MSG_RESPONSE -> {
                    val def = pending.remove(msg.arg1) ?: return
                    if (msg.arg2 == 1) {
                        runCatching { JSONObject(UsbIpcCodec.readPayload(data)) }
                            .onSuccess { def.complete(it) }
                            .onFailure { def.completeExceptionally(it) }
                    } else {
                        def.completeExceptionally(IOException(data.getString(UsbIpc.KEY_ERROR) ?: "USB worker error"))
                    }
                }
                UsbIpc.MSG_NATIVE_INFO -> {
                    NativeRuntimeStatus.update(
                        NativeRuntimeInfo(
                            isLoaded = data.getBoolean("isLoaded", true),
                            ntfs3gVersion = data.getString("ntfs3gVersion") ?: "unknown",
                            e2fsprogsVersion = data.getString("e2fsprogsVersion") ?: "unknown",
                            loadError = data.getString("loadError"),
                            isSynced = true
                        )
                    )
                }
                UsbIpc.MSG_FLASH_STATE -> {
                    val raw = data.getString(UsbIpc.KEY_JSON) ?: return
                    runCatching { UsbIpcCodec.decodeFlashState(raw) }.onSuccess { st ->
                        FlashStateHolder.updateState { st }
                    }
                }
                UsbIpc.MSG_LOG_APPEND -> {
                    val boot = data.getString(UsbIpc.KEY_BOOT_ID)
                    val seq = data.getLong(UsbIpc.KEY_LOG_SEQ, 0L)
                    val lines = data.getStringArrayList(UsbIpc.KEY_LINES) ?: return
                    if (boot != null && boot == lastBootId && seq <= lastLogSeq) return
                    lastBootId = boot
                    lastLogSeq = seq
                    for (line in lines) {
                        FlashStateHolder.appendFormattedLog(line)
                    }
                }
                UsbIpc.MSG_PROBE_STATE -> {
                    val raw = data.getString(UsbIpc.KEY_JSON) ?: return
                    runCatching { UsbIpcCodec.decodeProbeState(raw) }.onSuccess { ps ->
                        FlashStateHolder.setProbeState(msg.arg1, ps)
                    }
                }
                UsbIpc.MSG_FS_REFRESH -> {
                    val ver = msg.arg1
                    if (ver != lastFsRefreshVer) {
                        lastFsRefreshVer = ver
                        FlashStateHolder.notifyFsChanged()
                    }
                }
                UsbIpc.MSG_LOGS_CLEARED -> {
                    FlashStateHolder.clearLogsLocalOnly()
                }
                else -> super.handleMessage(msg)
            }
        }
    }

    fun bind() {
        synchronized(connLock) {
            if (isBound) return
            val intent = Intent(appContext, UsbWorkerService::class.java)
            isBound = runCatching {
                appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
        }
    }

    fun unbind() {
        synchronized(connLock) {
            serviceMessenger?.let { m ->
                runCatching {
                    m.send(Message.obtain(null, UsbIpc.MSG_UNSUBSCRIBE).apply { replyTo = replyMessenger })
                }
            }
            if (isBound) {
                runCatching { appContext.unbindService(serviceConnection) }
                isBound = false
            }
            serviceMessenger = null
            if (connectionDeferred.isCompleted) {
                connectionDeferred = CompletableDeferred()
            }
        }
    }

    fun clearLogs() {
        val m = serviceMessenger ?: return
        runCatching { m.send(Message.obtain(null, UsbIpc.MSG_CLEAR_LOGS)) }
    }

    fun revokeProviderForDevice(deviceId: Int) {
        val m = serviceMessenger ?: return
        runCatching { m.send(Message.obtain(null, UsbIpc.MSG_REVOKE_PROVIDER_DEVICE, deviceId, 0)) }
    }

    private fun sendSubscribe(messenger: Messenger) {
        val b = Bundle().apply {
            lastBootId?.let { putString(UsbIpc.KEY_BOOT_ID, it) }
            putLong(UsbIpc.KEY_LAST_SEQ, lastLogSeq)
        }
        runCatching {
            messenger.send(Message.obtain(null, UsbIpc.MSG_SUBSCRIBE).apply {
                replyTo = replyMessenger
                data = b
            })
        }
    }

    private fun handleDisconnect(reason: String) {
        synchronized(connLock) {
            serviceMessenger = null
            if (connectionDeferred.isCompleted) {
                connectionDeferred = CompletableDeferred()
            }
        }
        lastBootId = null
        lastLogSeq = 0L
        val err = IOException(reason)
        pending.entries.toList().forEach { (k, def) ->
            pending.remove(k)
            def.completeExceptionally(err)
        }
        if (FlashStateHolder.state.value.isActive) {
            FlashStateHolder.updateState {
                it.copy(
                    status = FlashStatus.ERROR,
                    customFraction = null,
                    speedMBps = 0.0,
                    etaSeconds = 0L,
                    errorMessage = reason
                )
            }
        }
    }

    private suspend fun request(op: String, body: JSONObject, pfd: ParcelFileDescriptor? = null): JSONObject {
        bind()
        val messenger = serviceMessenger ?: withTimeout(10_000L) { connectionDeferred.await() }
        val reqId = seqGen.getAndIncrement()
        val deferred = CompletableDeferred<JSONObject>()
        pending[reqId] = deferred
        try {
            val bundle = Bundle().apply {
                putString(UsbIpc.KEY_OP, op)
                UsbIpcCodec.writePayload(this, appContext.cacheDir, body.toString())
                if (pfd != null) putParcelable(UsbIpc.KEY_PFD, pfd)
            }
            val msg = Message.obtain(null, UsbIpc.MSG_REQUEST, reqId, 0).apply {
                replyTo = replyMessenger
                data = bundle
            }
            try {
                messenger.send(msg)
            } catch (e: RemoteException) {
                pending.remove(reqId)
                handleDisconnect(e.message ?: "USB worker IPC failed.")
                throw IOException(e.message ?: "USB worker IPC failed.", e)
            }
        } finally {
            runCatching { pfd?.close() }
        }
        return deferred.await()
    }

    suspend fun fsScan(
        deviceId: Int,
        pendingTarget: Pair<Long, String>?,
        prevPartLba: Long?,
        prevPath: String
    ): FsScanIpcResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("hasPending", pendingTarget != null)
            if (pendingTarget != null) {
                put("pendingLba", pendingTarget.first)
                put("pendingPath", pendingTarget.second)
            }
            put("hasPrevPart", prevPartLba != null)
            if (prevPartLba != null) put("prevPartLba", prevPartLba)
            put("prevPath", prevPath)
        }
        val res = request(UsbIpc.OP_FS_SCAN, body)
        val pArr = res.optJSONArray("partitions") ?: JSONArray()
        val parts = ArrayList<UsbPartitionInfo>(pArr.length())
        for (i in 0 until pArr.length()) parts.add(UsbIpcCodec.decodePartition(pArr.getJSONObject(i)))
        val chosen = res.optJSONObject("chosen")?.let { UsbIpcCodec.decodePartition(it) }
        val listing = res.optJSONObject("listing")?.let { UsbIpcCodec.decodeListing(it) }
        val err = if (!res.has("error") || res.isNull("error")) null else res.optString("error")
        return FsScanIpcResult(parts, chosen, res.optString("targetPath", "/"), listing, err)
    }

    suspend fun fsList(deviceId: Int, part: UsbPartitionInfo, path: String): UsbDirListing {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("partition", UsbIpcCodec.encodePartition(part))
            put("path", path)
        }
        return UsbIpcCodec.decodeListing(request(UsbIpc.OP_FS_LIST, body).getJSONObject("listing"))
    }

    suspend fun fsMkdir(deviceId: Int, part: UsbPartitionInfo, dirPath: String, fullPath: String): UsbDirListing {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("partition", UsbIpcCodec.encodePartition(part))
            put("dirPath", dirPath)
            put("fullPath", fullPath)
        }
        return UsbIpcCodec.decodeListing(request(UsbIpc.OP_FS_MKDIR, body).getJSONObject("listing"))
    }

    suspend fun fsRename(
        deviceId: Int,
        part: UsbPartitionInfo,
        dirPath: String,
        oldName: String,
        newName: String
    ): UsbDirListing {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("partition", UsbIpcCodec.encodePartition(part))
            put("dirPath", dirPath)
            put("oldName", oldName)
            put("newName", newName)
        }
        return UsbIpcCodec.decodeListing(request(UsbIpc.OP_FS_RENAME, body).getJSONObject("listing"))
    }

    suspend fun fsDeleteMultiple(
        deviceId: Int,
        part: UsbPartitionInfo,
        dirPath: String,
        entries: List<UsbFsEntry>
    ): UsbDirListing {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("partition", UsbIpcCodec.encodePartition(part))
            put("dirPath", dirPath)
            put("entries", JSONArray().apply { entries.forEach { put(UsbIpcCodec.encodeEntry(it)) } })
        }
        return UsbIpcCodec.decodeListing(request(UsbIpc.OP_FS_DELETE_MULTI, body).getJSONObject("listing"))
    }

    suspend fun fsMoveEntries(
        deviceId: Int,
        part: UsbPartitionInfo,
        srcDirPath: String,
        entries: List<UsbFsEntry>,
        destDirPath: String
    ): FsMoveIpcResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("partition", UsbIpcCodec.encodePartition(part))
            put("srcDirPath", srcDirPath)
            put("destDirPath", destDirPath)
            put("entries", JSONArray().apply { entries.forEach { put(UsbIpcCodec.encodeEntry(it)) } })
        }
        val res = request(UsbIpc.OP_FS_MOVE_MULTI, body)
        val err = if (!res.has("error") || res.isNull("error")) null else res.optString("error")
        return FsMoveIpcResult(UsbIpcCodec.decodeListing(res.getJSONObject("listing")), err)
    }

    suspend fun registerOpenFile(
        deviceId: Int,
        part: UsbPartitionInfo,
        filePath: String,
        displayName: String,
        sizeBytes: Long
    ): Pair<Uri, String> {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("partition", UsbIpcCodec.encodePartition(part))
            put("filePath", filePath)
            put("displayName", displayName)
            put("sizeBytes", sizeBytes)
        }
        val res = request(UsbIpc.OP_REGISTER_OPEN_FILE, body)
        return Uri.parse(res.getString("uri")) to res.getString("mime")
    }

    suspend fun scanVentoyPersistence(deviceId: Int, info: VentoyDiskInfo): VentoyPersistenceScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
        }
        return UsbIpcCodec.decodePersistenceScan(request(UsbIpc.OP_VP_SCAN, body).getJSONObject("scan"))
    }

    suspend fun relinkVentoyPersistence(
        deviceId: Int,
        info: VentoyDiskInfo,
        backend: String,
        oldImg: String?,
        newImg: String,
        autoSelect: Boolean
    ): VentoyPersistenceScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
            put("backend", backend)
            put("oldImg", oldImg ?: JSONObject.NULL)
            put("newImg", newImg)
            put("autoSelect", autoSelect)
        }
        return UsbIpcCodec.decodePersistenceScan(request(UsbIpc.OP_VP_RELINK, body).getJSONObject("scan"))
    }

    suspend fun unlinkVentoyPersistence(
        deviceId: Int,
        info: VentoyDiskInfo,
        backend: String,
        img: String?
    ): VentoyPersistenceScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
            put("backend", backend)
            put("img", img ?: JSONObject.NULL)
        }
        return UsbIpcCodec.decodePersistenceScan(request(UsbIpc.OP_VP_UNLINK, body).getJSONObject("scan"))
    }

    suspend fun deleteVentoyPersistence(
        deviceId: Int,
        info: VentoyDiskInfo,
        backend: String
    ): VentoyPersistenceScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
            put("backend", backend)
        }
        return UsbIpcCodec.decodePersistenceScan(request(UsbIpc.OP_VP_DELETE, body).getJSONObject("scan"))
    }

    suspend fun scanVentoyConfigHub(deviceId: Int, info: VentoyDiskInfo): VentoyConfigScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
        }
        return UsbIpcCodec.decodeConfigScan(request(UsbIpc.OP_VC_SCAN, body).getJSONObject("scan"))
    }

    suspend fun saveVentoyConfigHub(
        deviceId: Int,
        info: VentoyDiskInfo,
        cfg: VentoyHubConfig
    ): VentoyConfigScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
            put("config", UsbIpcCodec.encodeHubConfig(cfg))
        }
        return UsbIpcCodec.decodeConfigScan(request(UsbIpc.OP_VC_SAVE_STRUCTURED, body).getJSONObject("scan"))
    }

    suspend fun saveVentoyRawJson(
        deviceId: Int,
        info: VentoyDiskInfo,
        rawJson: String
    ): VentoyConfigScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
            put("rawJson", rawJson)
        }
        return UsbIpcCodec.decodeConfigScan(request(UsbIpc.OP_VC_SAVE_RAW, body).getJSONObject("scan"))
    }

    suspend fun installVentoyThemePreset(
        deviceId: Int,
        info: VentoyDiskInfo,
        preset: VentoyThemePreset
    ): VentoyConfigScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
            put("preset", preset.name)
        }
        return UsbIpcCodec.decodeConfigScan(request(UsbIpc.OP_VC_INSTALL_PRESET, body).getJSONObject("scan"))
    }

    suspend fun setVentoyThemeWallpaper(
        deviceId: Int,
        info: VentoyDiskInfo,
        themeDirPath: String,
        themeTxtPath: String,
        uri: Uri
    ): VentoyConfigScanResult {
        val inspected = SafImageSource.inspect(appContext.contentResolver, uri, includeMetadata = false)
        val pfd = appContext.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Failed to open wallpaper file descriptor.")
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
            put("themeDirPath", themeDirPath)
            put("themeTxtPath", themeTxtPath)
            put("displayName", inspected.displayName)
            put("sizeBytes", inspected.sizeBytes)
        }
        return UsbIpcCodec.decodeConfigScan(request(UsbIpc.OP_VC_SET_WALLPAPER, body, pfd).getJSONObject("scan"))
    }

    suspend fun deleteVentoyTheme(
        deviceId: Int,
        info: VentoyDiskInfo,
        themeDirPath: String,
        themeTxtPath: String
    ): VentoyConfigScanResult {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("info", UsbIpcCodec.encodeVentoyDiskInfo(info))
            put("themeDirPath", themeDirPath)
            put("themeTxtPath", themeTxtPath)
        }
        return UsbIpcCodec.decodeConfigScan(request(UsbIpc.OP_VC_DELETE_THEME, body).getJSONObject("scan"))
    }
}
