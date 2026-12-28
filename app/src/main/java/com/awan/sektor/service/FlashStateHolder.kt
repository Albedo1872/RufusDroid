package com.awan.sektor.service

import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import androidx.compose.runtime.Immutable
import com.awan.sektor.usb.UsbProbeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class FlashStatus {
    IDLE,
    PREPARING,
    WRITING,
    SYNCING,
    VERIFYING,
    FORMATTING,
    VENTOY,
    DONE,
    CANCELLED,
    ERROR
}

@Immutable
data class FlashUiState(
    val status: FlashStatus = FlashStatus.IDLE,
    val bytesProcessed: Long = 0L,
    val totalBytes: Long = 0L,
    val isoTotalBytes: Long = 0L,
    val customFraction: Float? = null,
    val speedMBps: Double = 0.0,
    val averageSpeedMBps: Double = 0.0,
    val etaSeconds: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val doneSummary: String? = null,
    val message: String = "Siap.",
    val errorMessage: String? = null
) {
    val isActive: Boolean
        get() = status == FlashStatus.PREPARING ||
            status == FlashStatus.WRITING ||
            status == FlashStatus.SYNCING ||
            status == FlashStatus.VERIFYING ||
            status == FlashStatus.FORMATTING ||
            status == FlashStatus.VENTOY

    val progressFraction: Float
        get() {
            customFraction?.let { return it.coerceIn(0f, 1f) }
            return if (totalBytes > 0L) (bytesProcessed.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
        }
}

object FlashStateHolder {
    private const val MAX_LOG_LINES = 500
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _state = MutableStateFlow(FlashUiState())
    val state: StateFlow<FlashUiState> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val _logEvents = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val logEvents: SharedFlow<String> = _logEvents.asSharedFlow()

    @Volatile
    var onClearLogs: (() -> Unit)? = null

    private val _probeStates = MutableStateFlow<Map<Int, UsbProbeState>>(emptyMap())
    val probeStates: StateFlow<Map<Int, UsbProbeState>> = _probeStates.asStateFlow()

    private val _fsRefreshVersion = MutableStateFlow(0)
    val fsRefreshVersion: StateFlow<Int> = _fsRefreshVersion.asStateFlow()

    fun updateState(transform: (FlashUiState) -> FlashUiState) {
        _state.update(transform)
    }

    fun resetToIdle() {
        _state.value = FlashUiState()
    }

    fun setProbeState(deviceId: Int, probeState: UsbProbeState) {
        _probeStates.update { it + (deviceId to probeState) }
    }

    fun retainProbeStates(activeDeviceIds: Set<Int>) {
        _probeStates.update { current -> current.filterKeys { it in activeDeviceIds } }
    }

    fun clearProbeStates() {
        _probeStates.value = emptyMap()
    }

    fun log(message: String) {
        val timestamp = synchronized(timeFormat) { timeFormat.format(Date()) }
        val line = "[$timestamp] $message"
        appendFormattedLog(line)
        _logEvents.tryEmit(line)
    }

    fun appendFormattedLog(line: String) {
        _logs.update { current ->
            val next = current + line
            if (next.size > MAX_LOG_LINES) next.takeLast(MAX_LOG_LINES) else next
        }
    }

    fun notifyFsChanged() {
        _fsRefreshVersion.update { it + 1 }
    }

    fun clearLogsLocalOnly() {
        _logs.value = emptyList()
    }

    fun clearLogs() {
        _logs.value = emptyList()
        onClearLogs?.invoke()
    }
}
