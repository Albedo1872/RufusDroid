package com.awan.sektor.ui

import com.awan.sektor.engine.VentoyThemePreset
import com.awan.sektor.engine.VentoyPersistencePreset
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.awan.sektor.R
import com.awan.sektor.engine.PartitionScheme
import com.awan.sektor.engine.PersistencePreset
import com.awan.sektor.engine.VerifyMode
import com.awan.sektor.monetization.TokenAction

@Composable
internal fun ThemeMode.localizedLabel(): String = when (this) {
    ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
    ThemeMode.LIGHT -> stringResource(R.string.theme_light)
    ThemeMode.DARK -> stringResource(R.string.theme_dark)
}

@Composable
internal fun UiLayoutMode.localizedLabel(): String = when (this) {
    UiLayoutMode.STUDIO -> stringResource(R.string.layout_default)
    UiLayoutMode.GRID -> stringResource(R.string.layout_grid)
}

@Composable
internal fun GridTaskDestination.localizedTitle(): String = when (this) {
    GridTaskDestination.ISO_DD -> stringResource(R.string.grid_iso_title)
    GridTaskDestination.WINDOWS_ISO -> stringResource(R.string.grid_win_title)
    GridTaskDestination.VENTOY -> stringResource(R.string.grid_ventoy_title)
    GridTaskDestination.FORMAT -> stringResource(R.string.grid_format_title)
    GridTaskDestination.FILE_MANAGER -> stringResource(R.string.grid_files_title)
    GridTaskDestination.DOWNLOAD_USB -> stringResource(R.string.grid_download_title)
}

@Composable
internal fun GridTaskDestination.localizedSubtitle(): String = when (this) {
    GridTaskDestination.ISO_DD -> stringResource(R.string.grid_iso_subtitle)
    GridTaskDestination.WINDOWS_ISO -> stringResource(R.string.grid_win_subtitle)
    GridTaskDestination.VENTOY -> stringResource(R.string.grid_ventoy_subtitle)
    GridTaskDestination.FORMAT -> stringResource(R.string.grid_format_subtitle)
    GridTaskDestination.FILE_MANAGER -> stringResource(R.string.grid_files_subtitle)
    GridTaskDestination.DOWNLOAD_USB -> stringResource(R.string.grid_download_subtitle)
}

@Composable
internal fun BootSelection.localizedLabel(): String = when (this) {
    BootSelection.DISK_OR_ISO -> stringResource(R.string.boot_disk_or_iso)
    BootSelection.WINDOWS_ISO -> stringResource(R.string.boot_windows_iso)
}

@Composable
internal fun VerifyMode.localizedLabel(): String = when (this) {
    VerifyMode.NONE -> stringResource(R.string.verify_off)
    VerifyMode.FIRST_4MB -> stringResource(R.string.verify_4mb)
    VerifyMode.FULL -> stringResource(R.string.verify_full)
}

@Composable
internal fun PartitionScheme.localizedLabel(): String = when (this) {
    PartitionScheme.MBR -> stringResource(R.string.scheme_mbr)
    PartitionScheme.GPT -> stringResource(R.string.scheme_gpt)
}

@Composable
internal fun PersistencePreset.localizedDisplayName(): String = when (this) {
    PersistencePreset.UBUNTU -> stringResource(R.string.persist_preset_ubuntu_name)
    PersistencePreset.DEBIAN_KALI -> stringResource(R.string.persist_preset_debian_name)
    PersistencePreset.CASPER_RW -> stringResource(R.string.persist_preset_casper_name)
    PersistencePreset.ARCH_COW -> stringResource(R.string.persist_preset_arch_name)
    PersistencePreset.CUSTOM -> stringResource(R.string.persist_preset_custom_name)
}

@Composable
internal fun PersistencePreset.localizedDescription(): String = when (this) {
    PersistencePreset.UBUNTU -> stringResource(R.string.persist_preset_ubuntu_desc)
    PersistencePreset.DEBIAN_KALI -> stringResource(R.string.persist_preset_debian_desc)
    PersistencePreset.CASPER_RW -> stringResource(R.string.persist_preset_casper_desc)
    PersistencePreset.ARCH_COW -> stringResource(R.string.persist_preset_arch_desc)
    PersistencePreset.CUSTOM -> stringResource(R.string.persist_preset_custom_desc)
}

@Composable
internal fun localizedClusterLabel(bytes: Int, isExt4: Boolean = false): String = when (bytes) {
    0 -> stringResource(if (isExt4) R.string.cluster_auto_4k else R.string.cluster_auto_default)
    else -> "${bytes / 1024} KB"
}

internal fun TokenAction.localizedLabel(context: Context): String = context.getString(
    when (this) {
        TokenAction.FLASH -> R.string.token_action_flash
        TokenAction.WINDOWS_ISO -> R.string.token_action_windows
        TokenAction.FORMAT -> R.string.token_action_format
        TokenAction.VENTOY_INSTALL -> R.string.token_action_ventoy_install
        TokenAction.VENTOY_CLEAN -> R.string.token_action_ventoy_clean
        TokenAction.VENTOY_UPDATE -> R.string.token_action_ventoy_update
        TokenAction.DOWNLOAD_TO_USB -> R.string.token_action_download
        TokenAction.CREATE_PERSISTENCE -> R.string.token_action_persistence
        TokenAction.INSTALL_THEME -> R.string.token_action_theme
    }
)

@Composable
internal fun HelpTopic.localizedLabel(): String = when (this) {
    HelpTopic.ISO_DD -> stringResource(R.string.help_topic_iso_dd)
    HelpTopic.WINDOWS_ISO -> stringResource(R.string.help_topic_windows)
    HelpTopic.VENTOY -> stringResource(R.string.help_topic_ventoy)
    HelpTopic.FORMAT -> stringResource(R.string.help_topic_format)
    HelpTopic.FILE_MANAGER -> stringResource(R.string.help_topic_files)
    HelpTopic.BOOT_PC -> stringResource(R.string.help_topic_boot_pc)
    HelpTopic.USB_TIPS -> stringResource(R.string.help_topic_usb_tips)
}

@Composable
internal fun VentoyPersistencePreset.localizedDisplayName(): String = when (this) {
    VentoyPersistencePreset.UBUNTU -> stringResource(R.string.vp_preset_ubuntu)
    VentoyPersistencePreset.UBUNTU_LEGACY -> stringResource(R.string.vp_preset_ubuntu_legacy)
    VentoyPersistencePreset.DEBIAN_KALI -> stringResource(R.string.vp_preset_debian)
    VentoyPersistencePreset.MX_LINUX -> stringResource(R.string.vp_preset_mx)
    VentoyPersistencePreset.CUSTOM -> stringResource(R.string.vp_preset_custom)
}

@Composable
internal fun VentoyThemePreset.localizedDescription(): String = when (this) {
    VentoyThemePreset.SEKTOR_DARK -> stringResource(R.string.vt_preset_sektor_dark_desc)
    VentoyThemePreset.NORDIC_SLATE -> stringResource(R.string.vt_preset_nordic_slate_desc)
    VentoyThemePreset.TERMINAL_CLASSIC -> stringResource(R.string.vt_preset_terminal_classic_desc)
}
