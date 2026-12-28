package com.awan.sektor.ipc

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class NativeRuntimeInfo(
    val isLoaded: Boolean = true,
    val ntfs3gVersion: String = "2022.10.3",
    val e2fsprogsVersion: String = "1.47.1",
    val loadError: String? = null,
    val isSynced: Boolean = false
)

/**
 * Cermin status library native di proses utama.
 * Proses utama tidak pernah memuat `libsektor_native.so` secara langsung;
 * nilai ini disinkronkan dari proses pekerja terisolasi `:usb`.
 */
object NativeRuntimeStatus {
    private val _state = MutableStateFlow(NativeRuntimeInfo())
    val state: StateFlow<NativeRuntimeInfo> = _state.asStateFlow()

    val isLoaded: Boolean get() = _state.value.isLoaded
    val ntfs3gVersion: String get() = _state.value.ntfs3gVersion
    val e2fsprogsVersion: String get() = _state.value.e2fsprogsVersion
    val loadError: String? get() = _state.value.loadError

    fun update(info: NativeRuntimeInfo) {
        _state.value = info
    }
}
