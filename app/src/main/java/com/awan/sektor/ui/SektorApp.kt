package com.awan.sektor.ui

import com.awan.sektor.monetization.findActivity
import com.awan.sektor.ipc.NativeRuntimeStatus
import com.awan.sektor.AppLanguage
import androidx.compose.foundation.layout.heightIn
import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.Email
import android.widget.Toast
import android.os.Build
import android.content.ClipboardManager
import android.content.ClipData
import com.awan.sektor.monetization.AdNetworkStatus
import com.awan.sektor.monetization.TokenStore
import com.awan.sektor.monetization.TokenAction
import androidx.compose.material.icons.filled.Star
import android.content.ActivityNotFoundException
import com.awan.sektor.monetization.MonetizationManager
import com.awan.sektor.monetization.AdPlacement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import kotlin.math.abs
import kotlinx.coroutines.flow.map
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.derivedStateOf
import androidx.activity.compose.BackHandler
import android.content.ContextWrapper
import android.content.Context
import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.awan.sektor.BuildConfig
import com.awan.sektor.engine.ChecksumCalculator
import com.awan.sektor.engine.ChecksumResult
import com.awan.sektor.engine.FormatOperation
import com.awan.sektor.engine.FormatRequest
import com.awan.sektor.engine.Formatters
import com.awan.sektor.engine.SafImageSource
import com.awan.sektor.engine.PersistencePartitioner
import com.awan.sektor.engine.PersistenceRequest
import com.awan.sektor.engine.SelectedIsoInfo
import com.awan.sektor.engine.VentoyAssetMeta
import com.awan.sektor.engine.VentoyHubConfig
import com.awan.sektor.engine.VentoyInstalledTheme
import com.awan.sektor.engine.VentoyThemePreset
import com.awan.sektor.engine.VentoyDiskInfo
import com.awan.sektor.engine.VentoyOperation
import com.awan.sektor.engine.VentoyPersistenceRequest
import com.awan.sektor.engine.VentoyRequest
import com.awan.sektor.engine.AndroidUefiNtfsProvider
import com.awan.sektor.engine.DownloadRequest
import com.awan.sektor.engine.UsbFileManager
import com.awan.sektor.engine.UsbFsType
import com.awan.sektor.engine.UsbFsEntry
import com.awan.sektor.engine.UsbPartitionInfo
import com.awan.sektor.engine.VerifyMode
import com.awan.sektor.engine.WindowsIsoRequest
import com.awan.sektor.service.FlashStateHolder
import com.awan.sektor.service.FlashStatus
import com.awan.sektor.service.FlashUiState
import com.awan.sektor.usb.UsbDriveInfo
import com.awan.sektor.usb.UsbProbeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class PendingActionType {
    FLASH,
    WINDOWS_ISO,
    FORMAT,
    VENTOY_INSTALL,
    VENTOY_UPDATE,
    VENTOY_CLEAN
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
fun SektorScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    uiLayoutMode: UiLayoutMode = UiLayoutMode.STUDIO,
    onUiLayoutModeChange: (UiLayoutMode) -> Unit = {},
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
    onAppLanguageChange: (AppLanguage) -> Unit = {},
    drives: List<UsbDriveInfo>,
    selectedDeviceId: Int?,
    ventoyPackageMeta: VentoyAssetMeta?,
    confirmAction: PendingActionType?,
    onSelectDevice: (Int) -> Unit,
    onRefreshDrives: () -> Unit,
    onRequestPermissionForProbe: (UsbDriveInfo) -> Unit,
    onEjectDrive: (UsbDriveInfo) -> Unit,
    onRequestAction: (UsbDriveInfo, PendingActionType) -> Unit,
    onDismissConfirm: () -> Unit,
    onConfirmFlash: (UsbDriveInfo, SelectedIsoInfo, VerifyMode, Boolean, PersistenceRequest?) -> Unit,
    onConfirmWindowsIso: (UsbDriveInfo, SelectedIsoInfo, WindowsIsoRequest, Boolean) -> Unit,
    onConfirmFormat: (UsbDriveInfo, FormatRequest, Boolean) -> Unit,
    onConfirmVentoy: (UsbDriveInfo, VentoyRequest, Boolean) -> Unit,
    fsState: FileManagerUiState,
    onFsScanAndRefresh: (UsbDriveInfo) -> Unit,
    onFsSelectPartition: (UsbDriveInfo, UsbPartitionInfo) -> Unit,
    onFsNavigate: (UsbDriveInfo, UsbPartitionInfo, String) -> Unit,
    onFsCreateFolder: (UsbDriveInfo, UsbPartitionInfo, String, String) -> Unit,
    onFsRenameEntry: (UsbDriveInfo, UsbPartitionInfo, String, UsbFsEntry, String) -> Unit,
    onFsDeleteEntries: (UsbDriveInfo, UsbPartitionInfo, String, List<UsbFsEntry>) -> Unit,
    onFsImportFiles: (UsbDriveInfo, UsbPartitionInfo, String, List<Uri>, Boolean) -> Unit,
    onFsDownloadFile: (UsbDriveInfo, UsbPartitionInfo, String, DownloadRequest, Boolean) -> Unit,
    onFsOpenEntry: (UsbDriveInfo, UsbPartitionInfo, String, UsbFsEntry) -> Unit,
    onFsExportFile: (UsbDriveInfo, UsbPartitionInfo, String, UsbFsEntry, Uri, Boolean) -> Unit,
    onFsSetClipboard: (FsClipboard?) -> Unit,
    onFsPasteClipboard: (UsbDriveInfo, UsbPartitionInfo, FsClipboard, String, Boolean) -> Unit,
    onOpenVentoyFolder: (UsbDriveInfo, VentoyDiskInfo, String) -> Unit,
    ventoyConfigHubState: VentoyConfigHubUiState,
    onScanVentoyConfigHub: (UsbDriveInfo, VentoyDiskInfo) -> Unit,
    onSaveVentoyConfigHub: (UsbDriveInfo, VentoyDiskInfo, VentoyHubConfig) -> Unit,
    onSaveVentoyRawJson: (UsbDriveInfo, VentoyDiskInfo, String) -> Unit,
    onInstallVentoyThemePreset: (UsbDriveInfo, VentoyDiskInfo, VentoyThemePreset) -> Unit,
    onInstallVentoyThemeArchive: (UsbDriveInfo, VentoyDiskInfo, Uri, Boolean) -> Unit,
    onSetVentoyThemeWallpaper: (UsbDriveInfo, VentoyDiskInfo, VentoyInstalledTheme, Uri) -> Unit,
    onDeleteVentoyTheme: (UsbDriveInfo, VentoyDiskInfo, VentoyInstalledTheme) -> Unit,
    ventoyPersistState: VentoyPersistenceUiState,
    onScanVentoyPersistence: (UsbDriveInfo, VentoyDiskInfo) -> Unit,
    onCreateVentoyPersistence: (UsbDriveInfo, VentoyDiskInfo, VentoyPersistenceRequest, Boolean) -> Unit,
    onRelinkVentoyPersistence: (UsbDriveInfo, VentoyDiskInfo, String, String?, String, Boolean) -> Unit,
    onUnlinkVentoyPersistence: (UsbDriveInfo, VentoyDiskInfo, String, String?) -> Unit,
    onDeleteVentoyPersistence: (UsbDriveInfo, VentoyDiskInfo, String) -> Unit,
    onCancelOperation: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val isBusy by remember {
        FlashStateHolder.state.map { it.isActive }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = FlashStateHolder.state.value.isActive)
    val probeStates by FlashStateHolder.probeStates.collectAsStateWithLifecycle()
    val nativeRuntime by NativeRuntimeStatus.state.collectAsStateWithLifecycle()
    val tokenState by TokenStore.state.collectAsStateWithLifecycle()
    val adNetworkStatus by MonetizationManager.networkStatus.collectAsStateWithLifecycle()
    val privacyOptionsRequired by MonetizationManager.privacyOptionsRequired.collectAsStateWithLifecycle()
    val fsRefreshVersion by FlashStateHolder.fsRefreshVersion.collectAsStateWithLifecycle()
    var pendingExportEntry by remember { mutableStateOf<UsbFsEntry?>(null) }
    var showThemeMenu by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var showTokenSheet by remember { mutableStateOf(false) }
    var tokenSheetPrompt by remember { mutableStateOf<String?>(null) }
    val requireTokens: (TokenAction, () -> Unit) -> Unit = { action, proceed ->
        if (TokenStore.tryConsume(action)) {
            proceed()
        } else {
            tokenSheetPrompt = context.getString(R.string.token_needed_prompt, action.cost, action.localizedLabel(context), tokenState.balance)
            showTokenSheet = true
        }
    }
    var activeHelpTopic by remember { mutableStateOf<HelpTopic?>(null) }
    var downloadTarget by remember { mutableStateOf<Pair<UsbPartitionInfo, String>?>(null) }
    var showPersistenceWizard by remember { mutableStateOf(false) }
    var configHubInitialTab by remember { mutableStateOf<Int?>(null) }
    var pendingWallpaperTheme by remember { mutableStateOf<VentoyInstalledTheme?>(null) }
    var logExpanded by remember { mutableStateOf(false) }
    val glass = LocalSektorGlass.current

    LaunchedEffect(tokenState.isPro) {
        if (MonetizationManager.shouldShowAdSlot(tokenState.isPro)) {
            MonetizationManager.refreshNetworkStatus(context)
        }
    }

    LaunchedEffect(Unit) {
        FlashStateHolder.state
            .map { it.status == FlashStatus.ERROR }
            .distinctUntilChanged()
            .collect { isError -> if (isError) logExpanded = true }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
    val effectiveLayoutMode = uiLayoutMode
    var showExitDialog by remember { mutableStateOf(false) }
    var activeGridTask by remember { mutableStateOf<GridTaskDestination?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page -> selectedTab = page }
    }
    val switchTab: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, 3)
        selectedTab = clamped
        if (pagerState.currentPage != clamped) {
            scope.launch { pagerState.animateScrollToPage(clamped, animationSpec = SektorMotion.tabSpec) }
        }
    }
    var selectedIso by remember { mutableStateOf<SelectedIsoInfo?>(null) }
    var verifyMode by remember { mutableStateOf(VerifyMode.FIRST_4MB) }
    var highSpeed by remember { mutableStateOf(false) }
    var bootSelection by remember { mutableStateOf<BootSelection?>(null) }
    var persistenceRequest by remember { mutableStateOf(PersistenceRequest()) }
    var windowsRequest by remember { mutableStateOf(WindowsIsoRequest()) }
    val uefiNtfsAvailable = remember(context) { AndroidUefiNtfsProvider(context.assets).loadMeta() != null }
    var formatRequest by remember { mutableStateOf(FormatRequest()) }
    var ventoyRequest by remember { mutableStateOf(VentoyRequest()) }
    var pendingJsonToSave by remember { mutableStateOf<String?>(null) }

    var checksumJob by remember { mutableStateOf<Job?>(null) }
    var checksumProgress by remember { mutableStateOf<Float?>(null) }
    var checksumResult by remember { mutableStateOf<ChecksumResult?>(null) }

    val fsImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val drive = drives.firstOrNull { it.deviceId == selectedDeviceId }
        val part = fsState.selectedPartition
        if (uris.isNotEmpty() && drive != null && part != null) {
            onFsImportFiles(drive, part, fsState.currentPath, uris, highSpeed)
        }
    }

    val fsExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val entry = pendingExportEntry
        pendingExportEntry = null
        val drive = drives.firstOrNull { it.deviceId == selectedDeviceId }
        val part = fsState.selectedPartition
        if (uri != null && entry != null && drive != null && part != null) {
            onFsExportFile(drive, part, fsState.currentPath, entry, uri, highSpeed)
        }
    }

    val pickThemeArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val drive = drives.firstOrNull { it.deviceId == selectedDeviceId }
        val info = (drive?.let { probeStates[it.deviceId] } as? UsbProbeState.Ready)?.ventoyInfo
        if (uri != null && drive != null && info != null) {
            configHubInitialTab = null
            requireTokens(TokenAction.INSTALL_THEME) {
                onInstallVentoyThemeArchive(drive, info, uri, highSpeed)
            }
        }
    }

    val pickWallpaperLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val theme = pendingWallpaperTheme
        pendingWallpaperTheme = null
        val drive = drives.firstOrNull { it.deviceId == selectedDeviceId }
        val info = (drive?.let { probeStates[it.deviceId] } as? UsbProbeState.Ready)?.ventoyInfo
        if (uri != null && theme != null && drive != null && info != null) {
            onSetVentoyThemeWallpaper(drive, info, theme, uri)
        }
    }

    val createJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val payload = pendingJsonToSave
        pendingJsonToSave = null
        if (uri != null && payload != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(payload.toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("Tidak bisa membuka stream output.")
                    }
                    FlashStateHolder.log("VENTOY: ventoy.json berhasil disimpan.")
                } catch (e: Exception) {
                    FlashStateHolder.log("ERROR simpan ventoy.json: ${e.message}")
                }
            }
        }
    }

    val isoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            checksumJob?.cancel()
            checksumProgress = null
            checksumResult = null
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            scope.launch {
                try {
                    val info = withContext(Dispatchers.IO) {
                        SafImageSource.inspect(context.contentResolver, uri, includeMetadata = true)
                    }
                    selectedIso = info
                    val labelPart = info.metadata.volumeLabel?.let { ", label='$it'" } ?: ""
                    FlashStateHolder.log("ISO dipilih: ${info.displayName} (${Formatters.formatBytes(info.sizeBytes)}$labelPart)")
                } catch (e: Exception) {
                    FlashStateHolder.log("ERROR baca ISO: ${e.message}")
                }
            }
        }
    }

    val selectedDrive = drives.firstOrNull { it.deviceId == selectedDeviceId }
    val selectedProbe = selectedDrive?.let { probeStates[it.deviceId] }
    val isProbingAny = !isBusy && drives.any { probeStates[it.deviceId] is UsbProbeState.Probing }
    val isEjectingAny = !isBusy && drives.any { probeStates[it.deviceId] is UsbProbeState.Ejecting }

    val isoTooLarge = selectedIso != null &&
        selectedProbe is UsbProbeState.Ready &&
        selectedIso!!.sizeBytes > selectedProbe.capacityBytes

    val driveReadyForAction = selectedDrive != null &&
        selectedDrive.isBotSupported &&
        selectedProbe !is UsbProbeState.Probing &&
        selectedProbe !is UsbProbeState.Ejecting &&
        selectedProbe !is UsbProbeState.Ejected

    val canFlash = !isBusy && driveReadyForAction && !fsState.isLoading && bootSelection != null && selectedIso != null && !isoTooLarge

    LaunchedEffect(selectedTab, selectedDeviceId, selectedProbe, fsRefreshVersion) {
        val d = selectedDrive
        if (selectedTab == 3 && d != null && selectedProbe is UsbProbeState.Ready && !isBusy && nativeRuntime.isLoaded) {
            onFsScanAndRefresh(d)
        }
    }
    val canFormat = !isBusy && driveReadyForAction && !fsState.isLoading

    SektorBackdrop {
    BackHandler(enabled = true) {
        if (isBusy) return@BackHandler
        when {
            showExitDialog -> showExitDialog = false
            showTokenSheet -> showTokenSheet = false
            showThemeMenu -> showThemeMenu = false
            showLanguageDialog -> showLanguageDialog = false
            activeHelpTopic != null -> activeHelpTopic = null
            showLicenseDialog -> showLicenseDialog = false
            showAboutDialog -> showAboutDialog = false
            downloadTarget != null -> downloadTarget = null
            showPersistenceWizard -> showPersistenceWizard = false
            configHubInitialTab != null -> configHubInitialTab = null
            effectiveLayoutMode == UiLayoutMode.GRID && activeGridTask != null -> {
                if (activeGridTask == GridTaskDestination.FILE_MANAGER && fsState.currentPath != "/") {
                    val d = selectedDrive
                    val p = fsState.selectedPartition
                    val parent = fsState.currentPath.trimEnd('/').substringBeforeLast('/', "")
                    if (d != null && p != null) onFsNavigate(d, p, if (parent.isEmpty()) "/" else parent)
                } else {
                    activeGridTask = null
                }
            }
            effectiveLayoutMode == UiLayoutMode.STUDIO && pagerState.currentPage == 3 && fsState.currentPath != "/" -> {
                val d = selectedDrive
                val p = fsState.selectedPartition
                val parent = fsState.currentPath.trimEnd('/').substringBeforeLast('/', "")
                if (d != null && p != null) onFsNavigate(d, p, if (parent.isEmpty()) "/" else parent)
            }
            effectiveLayoutMode == UiLayoutMode.STUDIO && pagerState.currentPage > 0 -> {
                switchTab(pagerState.currentPage - 1)
            }
            else -> showExitDialog = true
        }
    }

    if (showExitDialog) {
        SektorAnimatedDialog(
            onDismissRequest = { showExitDialog = false }
        ) { dismiss ->
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 276.dp)
                    .fillMaxWidth(),
                elevated = true,
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.exit_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = dismiss,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Text(stringResource(R.string.common_cancel), fontWeight = FontWeight.SemiBold)
                        }
                        FilledTonalButton(
                            onClick = {
                                showExitDialog = false
                                var ctx: Context? = context
                                while (ctx is ContextWrapper && ctx !is Activity) {
                                    ctx = ctx.baseContext
                                }
                                (ctx as? Activity)?.finish()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Text(stringResource(R.string.exit_dialog_confirm), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    val canRenderHomeAds = !isBusy &&
        MonetizationManager.shouldShowAdSlot(tokenState.isPro) &&
        adNetworkStatus == AdNetworkStatus.OK

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        bottomBar = {
            if (canRenderHomeAds) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    SektorAdBannerSlot(
                        placement = AdPlacement.HOME_BOTTOM_BANNER,
                        networkStatus = adNetworkStatus,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SektorBrandLogo(modifier = Modifier.size(34.dp))
                        Column {
                            Text(
                                stringResource(R.string.app_name),
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                stringResource(R.string.header_subtitle),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    if (BuildConfig.IS_PLAY_DISTRIBUTION) {
                    TokenBalanceChip(
                        balance = tokenState.balance,
                        isPro = tokenState.isPro,
                        enabled = !isBusy,
                        onClick = {
                            tokenSheetPrompt = null
                            showTokenSheet = true
                        },
                        modifier = Modifier.padding(end = 2.dp)
                    )
                    }
                    Box {
                        IconButton(
                            onClick = { showThemeMenu = true },
                            modifier = Modifier.size(38.dp)
                        ) {
                            ThemeModeIcon(
                                mode = themeMode,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showThemeMenu,
                            onDismissRequest = { showThemeMenu = false },
                            modifier = Modifier.widthIn(min = 152.dp, max = 196.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                val selected = mode == themeMode
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .clickable {
                                            onThemeModeChange(mode)
                                            showThemeMenu = false
                                        }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ThemeModeIcon(
                                        mode = mode,
                                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = mode.localizedLabel(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp), color = glass.divider)
                            UiLayoutMode.entries.forEach { layout ->
                                val selected = layout == effectiveLayoutMode
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .clickable {
                                            showThemeMenu = false
                                            activeGridTask = null
                                            onUiLayoutModeChange(layout)
                                        }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = layout.localizedLabel(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp), color = glass.divider)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                                    .clickable(enabled = !isBusy) {
                                        showThemeMenu = false
                                        showLanguageDialog = true
                                    }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LanguageGlobeIcon(
                                    tint = if (isBusy) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.menu_language),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isBusy) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f) else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = appLanguage.shortCode,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isBusy) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    IconButton(
                        modifier = Modifier.size(38.dp),
                        onClick = {
                            activeHelpTopic = when {
                                selectedTab == 0 && bootSelection == BootSelection.WINDOWS_ISO -> HelpTopic.WINDOWS_ISO
                                selectedTab == 0 -> HelpTopic.ISO_DD
                                selectedTab == 1 -> HelpTopic.VENTOY
                                selectedTab == 2 -> HelpTopic.FORMAT
                                else -> HelpTopic.FILE_MANAGER
                            }
                        }
                    ) {
                        HelpCircleIcon(
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(
                        onClick = { showAboutDialog = true },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(Icons.Default.Info, contentDescription = stringResource(R.string.cd_about_sektor), modifier = Modifier.size(22.dp))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Pinned USB Drive Card
            UsbDeviceCard(
                drives = drives,
                selectedDeviceId = selectedDeviceId,
                probeStates = probeStates,
                isBusy = isBusy,
                onSelectDevice = onSelectDevice,
                onRefresh = onRefreshDrives,
                onRequestPermission = onRequestPermissionForProbe,
                onEject = onEjectDrive
            )

            if (canRenderHomeAds &&
                (effectiveLayoutMode == UiLayoutMode.STUDIO || activeGridTask == null)
            ) {
                SektorAdBannerSlot(
                    placement = AdPlacement.HOME_TOP_LARGE_BANNER,
                    networkStatus = adNetworkStatus,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (effectiveLayoutMode == UiLayoutMode.STUDIO) {
                // Floating Glass Capsule Tab Selector
                val tabTitles = listOf(
                    stringResource(R.string.tab_iso),
                    stringResource(R.string.tab_ventoy),
                    stringResource(R.string.tab_format),
                    stringResource(R.string.tab_file)
                )
                val currentTab by remember(pagerState) { derivedStateOf { pagerState.currentPage } }
                GlassSegmentedTabs(
                    titles = tabTitles,
                    selectedIndex = currentTab,
                    indicatorPositionProvider = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                    enabled = !isBusy,
                    onSelect = switchTab
                )

                val pageHeights = remember { mutableStateMapOf<Int, Int>() }
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    userScrollEnabled = !isBusy,
                    verticalAlignment = Alignment.Top,
                    pageSpacing = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            val current = pagerState.currentPage
                            val offset = pagerState.currentPageOffsetFraction
                            val hCurrent = pageHeights[current] ?: 0
                            val desiredHeight = if (hCurrent <= 0) {
                                placeable.height
                            } else {
                                val neighbor = when {
                                    offset > 0f -> (current + 1).coerceAtMost(3)
                                    offset < 0f -> (current - 1).coerceAtLeast(0)
                                    else -> current
                                }
                                val hNeighbor = pageHeights[neighbor]?.takeIf { it > 0 } ?: hCurrent
                                val frac = abs(offset).coerceIn(0f, 1f)
                                val maxH = minOf(placeable.height, constraints.maxHeight)
                                (hCurrent + (hNeighbor - hCurrent) * frac).toInt()
                                    .coerceIn(constraints.minHeight, maxH)
                            }
                            layout(placeable.width, desiredHeight) {
                                placeable.placeRelative(0, 0)
                            }
                        }
                ) { tab ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            if (size.height > 0 && pageHeights[tab] != size.height) {
                                pageHeights[tab] = size.height
                            }
                        }
                ) {

                when (tab) {
                    0 -> {
IsoDdTab(
                        bootSelection = bootSelection,
                        selectedIso = selectedIso,
                        isoTooLarge = isoTooLarge,
                        selectedProbe = selectedProbe,
                        verifyMode = verifyMode,
                        highSpeed = highSpeed,
                        persistence = persistenceRequest,
                        windowsRequest = windowsRequest,
                        uefiNtfsAvailable = uefiNtfsAvailable,
                        isBusy = isBusy,
                        canFlash = canFlash,
                        checksumProgress = checksumProgress,
                        checksumResult = checksumResult,
                        onBootSelectionChange = { bootSelection = it },
                        onPickIso = { isoPickerLauncher.launch(arrayOf("*/*")) },
                        onComputeChecksum = {
                            val iso = selectedIso ?: return@IsoDdTab
                            checksumJob?.cancel()
                            checksumResult = null
                            checksumProgress = 0f
                            checksumJob = scope.launch {
                                try {
                                    val res = withContext(Dispatchers.IO) {
                                        SafImageSource.open(context.contentResolver, iso.uri).use { src ->
                                            ChecksumCalculator.compute(src) { p ->
                                                checksumProgress = p
                                            }
                                        }
                                    }
                                    checksumResult = res
                                    checksumProgress = null
                                    FlashStateHolder.log("HASH MD5: ${res.md5}")
                                    FlashStateHolder.log("HASH SHA-256: ${res.sha256}")
                                } catch (_: CancellationException) {
                                    checksumProgress = null
                                } catch (e: Exception) {
                                    checksumProgress = null
                                    FlashStateHolder.log("ERROR hitung checksum: ${e.message}")
                                }
                            }
                        },
                        onCancelChecksum = {
                            checksumJob?.cancel()
                            checksumProgress = null
                        },
                        onVerifyModeChange = { verifyMode = it },
                        onHighSpeedChange = { highSpeed = it },
                        onPersistenceChange = { persistenceRequest = it },
                        onWindowsRequestChange = { windowsRequest = it },
                        onStartFlash = { selectedDrive?.let { onRequestAction(it, PendingActionType.FLASH) } },
                        onStartWindowsIso = { selectedDrive?.let { onRequestAction(it, PendingActionType.WINDOWS_ISO) } },
                        onCancelOperation = onCancelOperation
                        )
                    }
                    1 -> {
VentoyTab(
                        packageMeta = ventoyPackageMeta,
                        diskInfo = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo,
                        request = ventoyRequest,
                        isBusy = isBusy,
                        canRun = canFormat,
                        onRequestChange = { ventoyRequest = it },
                        onAction = { op ->
                            ventoyRequest = ventoyRequest.copy(operation = op)
                            val actionType = when (op) {
                                VentoyOperation.INSTALL -> PendingActionType.VENTOY_INSTALL
                                VentoyOperation.UPDATE -> PendingActionType.VENTOY_UPDATE
                                VentoyOperation.CLEAN -> PendingActionType.VENTOY_CLEAN
                            }
                            selectedDrive?.let { onRequestAction(it, actionType) }
                        },
                        onOpenConfigHub = { tab -> configHubInitialTab = tab },
                        onOpenVentoyFolder = { path ->
                            val d = selectedDrive
                            val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                            if (d != null && info != null) {
                                onOpenVentoyFolder(d, info, path)
                                switchTab(3)
                            }
                        },
                        onDownloadToVentoy = {
                            val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                            if (info != null) {
                                val fsLabel = info.part1Fs ?: "exFAT"
                                val fsType = when {
                                    fsLabel.equals("NTFS", true) -> UsbFsType.NTFS
                                    fsLabel.equals("ext4", true) -> UsbFsType.EXT4
                                    else -> UsbFsType.FAT_EXFAT
                                }
                                val p1 = UsbPartitionInfo(
                                    index = 1,
                                    startLba = info.part1StartLba,
                                    sectorCount = info.part1SectorCount,
                                    fsType = fsType,
                                    fsLabel = fsLabel,
                                    volumeLabel = "Ventoy",
                                    scheme = info.scheme.name
                                )
                                downloadTarget = Pair(p1, "/")
                            }
                        },
                        onOpenPersistenceWizard = {
                            val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                            if (selectedDrive != null && info != null) {
                                showPersistenceWizard = true
                            }
                        },
                        onCancelOperation = onCancelOperation
                        )
                    }
                    2 -> {
FormatTab(
                        request = formatRequest,
                        isBusy = isBusy,
                        canRun = canFormat,
                        onRequestChange = { formatRequest = it },
                        onStartFormat = { selectedDrive?.let { onRequestAction(it, PendingActionType.FORMAT) } },
                        onCancelOperation = onCancelOperation
                        )
                    }
                    else -> {
FileManagerTab(
                        hasReadyDrive = selectedDrive != null && selectedProbe is UsbProbeState.Ready && selectedDrive.hasPermission,
                        isServiceBusy = isBusy,
                        highSpeed = highSpeed,
                        onHighSpeedChange = { highSpeed = it },
                        state = fsState,
                        onScanAndRefresh = { selectedDrive?.let { onFsScanAndRefresh(it) } },
                        onSelectPartition = { part -> selectedDrive?.let { onFsSelectPartition(it, part) } },
                        onNavigate = { path ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsNavigate(d, p, path)
                        },
                        onNavigateUp = {
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsNavigate(d, p, UsbFileManager.parentPath(fsState.currentPath))
                        },
                        onCreateFolder = { name ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsCreateFolder(d, p, fsState.currentPath, name)
                        },
                        onRenameEntry = { entry, newName ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsRenameEntry(d, p, fsState.currentPath, entry, newName)
                        },
                        onDeleteEntries = { entries ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsDeleteEntries(d, p, fsState.currentPath, entries)
                        },
                        onImportFiles = { fsImportLauncher.launch(arrayOf("*/*")) },
                        onOpenDownloadDialog = {
                            fsState.selectedPartition?.takeIf { it.isSupported }?.let { part ->
                                downloadTarget = Pair(part, fsState.currentPath)
                            }
                        },
                        onOpenEntry = { entry ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsOpenEntry(d, p, fsState.currentPath, entry)
                        },
                        onExportEntry = { entry ->
                            pendingExportEntry = entry
                            fsExportLauncher.launch(entry.name)
                        },
                        onSetClipboard = onFsSetClipboard,
                        onPasteClipboard = { clip ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsPasteClipboard(d, p, clip, fsState.currentPath, highSpeed)
                        }
                        )
                    }
                }
                            }
            }
            } else {
                AnimatedContent(
                    targetState = activeGridTask,
                    transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
                    label = "gridTask"
                ) { currentTask ->
                if (currentTask == null) {
                    SektorGridLauncher(
                        enabled = !isBusy,
                        onSelectTask = { task ->
                            if (task.openDownloadDirectly) {
                                val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                                if (info != null) {
                                    val fsLabel = info.part1Fs ?: "exFAT"
                                    val fsType = when {
                                        fsLabel.equals("NTFS", true) -> UsbFsType.NTFS
                                        fsLabel.equals("ext4", true) -> UsbFsType.EXT4
                                        else -> UsbFsType.FAT_EXFAT
                                    }
                                    downloadTarget = Pair(
                                        UsbPartitionInfo(
                                            index = 1,
                                            startLba = info.part1StartLba,
                                            sectorCount = info.part1SectorCount,
                                            fsType = fsType,
                                            fsLabel = fsLabel,
                                            volumeLabel = "Ventoy",
                                            scheme = info.scheme.name
                                        ),
                                        "/"
                                    )
                                } else {
                                    activeGridTask = GridTaskDestination.FILE_MANAGER
                                    selectedTab = 3
                                }
                            } else {
                                if (task.isWindowsIso) {
                                    bootSelection = BootSelection.WINDOWS_ISO
                                } else if (task == GridTaskDestination.ISO_DD) {
                                    bootSelection = BootSelection.DISK_OR_ISO
                                }
                                selectedTab = task.tabIndex
                                activeGridTask = task
                            }
                        }
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SektorFocusedTaskHeader(
                        task = currentTask,
                        canBack = !isBusy,
                        onBack = { activeGridTask = null }
                    )
                    when (currentTask.tabIndex) {
                        0 -> {
IsoDdTab(
                        bootSelection = bootSelection,
                        selectedIso = selectedIso,
                        isoTooLarge = isoTooLarge,
                        selectedProbe = selectedProbe,
                        verifyMode = verifyMode,
                        highSpeed = highSpeed,
                        persistence = persistenceRequest,
                        windowsRequest = windowsRequest,
                        uefiNtfsAvailable = uefiNtfsAvailable,
                        isBusy = isBusy,
                        canFlash = canFlash,
                        checksumProgress = checksumProgress,
                        checksumResult = checksumResult,
                        onBootSelectionChange = { bootSelection = it },
                        onPickIso = { isoPickerLauncher.launch(arrayOf("*/*")) },
                        onComputeChecksum = {
                            val iso = selectedIso ?: return@IsoDdTab
                            checksumJob?.cancel()
                            checksumResult = null
                            checksumProgress = 0f
                            checksumJob = scope.launch {
                                try {
                                    val res = withContext(Dispatchers.IO) {
                                        SafImageSource.open(context.contentResolver, iso.uri).use { src ->
                                            ChecksumCalculator.compute(src) { p ->
                                                checksumProgress = p
                                            }
                                        }
                                    }
                                    checksumResult = res
                                    checksumProgress = null
                                    FlashStateHolder.log("HASH MD5: ${res.md5}")
                                    FlashStateHolder.log("HASH SHA-256: ${res.sha256}")
                                } catch (_: CancellationException) {
                                    checksumProgress = null
                                } catch (e: Exception) {
                                    checksumProgress = null
                                    FlashStateHolder.log("ERROR hitung checksum: ${e.message}")
                                }
                            }
                        },
                        onCancelChecksum = {
                            checksumJob?.cancel()
                            checksumProgress = null
                        },
                        onVerifyModeChange = { verifyMode = it },
                        onHighSpeedChange = { highSpeed = it },
                        onPersistenceChange = { persistenceRequest = it },
                        onWindowsRequestChange = { windowsRequest = it },
                        onStartFlash = { selectedDrive?.let { onRequestAction(it, PendingActionType.FLASH) } },
                        onStartWindowsIso = { selectedDrive?.let { onRequestAction(it, PendingActionType.WINDOWS_ISO) } },
                        onCancelOperation = onCancelOperation
                        )
                        }
                        1 -> {
VentoyTab(
                        packageMeta = ventoyPackageMeta,
                        diskInfo = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo,
                        request = ventoyRequest,
                        isBusy = isBusy,
                        canRun = canFormat,
                        onRequestChange = { ventoyRequest = it },
                        onAction = { op ->
                            ventoyRequest = ventoyRequest.copy(operation = op)
                            val actionType = when (op) {
                                VentoyOperation.INSTALL -> PendingActionType.VENTOY_INSTALL
                                VentoyOperation.UPDATE -> PendingActionType.VENTOY_UPDATE
                                VentoyOperation.CLEAN -> PendingActionType.VENTOY_CLEAN
                            }
                            selectedDrive?.let { onRequestAction(it, actionType) }
                        },
                        onOpenConfigHub = { tab -> configHubInitialTab = tab },
                        onOpenVentoyFolder = { path ->
                            val d = selectedDrive
                            val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                            if (d != null && info != null) {
                                onOpenVentoyFolder(d, info, path)
                                switchTab(3)
                            }
                        },
                        onDownloadToVentoy = {
                            val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                            if (info != null) {
                                val fsLabel = info.part1Fs ?: "exFAT"
                                val fsType = when {
                                    fsLabel.equals("NTFS", true) -> UsbFsType.NTFS
                                    fsLabel.equals("ext4", true) -> UsbFsType.EXT4
                                    else -> UsbFsType.FAT_EXFAT
                                }
                                val p1 = UsbPartitionInfo(
                                    index = 1,
                                    startLba = info.part1StartLba,
                                    sectorCount = info.part1SectorCount,
                                    fsType = fsType,
                                    fsLabel = fsLabel,
                                    volumeLabel = "Ventoy",
                                    scheme = info.scheme.name
                                )
                                downloadTarget = Pair(p1, "/")
                            }
                        },
                        onOpenPersistenceWizard = {
                            val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
                            if (selectedDrive != null && info != null) {
                                showPersistenceWizard = true
                            }
                        },
                        onCancelOperation = onCancelOperation
                        )
                        }
                        2 -> {
FormatTab(
                        request = formatRequest,
                        isBusy = isBusy,
                        canRun = canFormat,
                        onRequestChange = { formatRequest = it },
                        onStartFormat = { selectedDrive?.let { onRequestAction(it, PendingActionType.FORMAT) } },
                        onCancelOperation = onCancelOperation
                        )
                        }
                        else -> {
FileManagerTab(
                        hasReadyDrive = selectedDrive != null && selectedProbe is UsbProbeState.Ready && selectedDrive.hasPermission,
                        isServiceBusy = isBusy,
                        highSpeed = highSpeed,
                        onHighSpeedChange = { highSpeed = it },
                        state = fsState,
                        onScanAndRefresh = { selectedDrive?.let { onFsScanAndRefresh(it) } },
                        onSelectPartition = { part -> selectedDrive?.let { onFsSelectPartition(it, part) } },
                        onNavigate = { path ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsNavigate(d, p, path)
                        },
                        onNavigateUp = {
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsNavigate(d, p, UsbFileManager.parentPath(fsState.currentPath))
                        },
                        onCreateFolder = { name ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsCreateFolder(d, p, fsState.currentPath, name)
                        },
                        onRenameEntry = { entry, newName ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsRenameEntry(d, p, fsState.currentPath, entry, newName)
                        },
                        onDeleteEntries = { entries ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsDeleteEntries(d, p, fsState.currentPath, entries)
                        },
                        onImportFiles = { fsImportLauncher.launch(arrayOf("*/*")) },
                        onOpenDownloadDialog = {
                            fsState.selectedPartition?.takeIf { it.isSupported }?.let { part ->
                                downloadTarget = Pair(part, fsState.currentPath)
                            }
                        },
                        onOpenEntry = { entry ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsOpenEntry(d, p, fsState.currentPath, entry)
                        },
                        onExportEntry = { entry ->
                            pendingExportEntry = entry
                            fsExportLauncher.launch(entry.name)
                        },
                        onSetClipboard = onFsSetClipboard,
                        onPasteClipboard = { clip ->
                            val d = selectedDrive; val p = fsState.selectedPartition
                            if (d != null && p != null) onFsPasteClipboard(d, p, clip, fsState.currentPath, highSpeed)
                        }
                        )
                        }
                    }
                                    }
                }
                }
            }



            // Progress Card
            val ejectableDrive = selectedDrive?.takeIf {
                !isBusy && it.isBotSupported && it.hasPermission && selectedProbe is UsbProbeState.Ready
            }
            LiveProgressCard(
                onCancel = onCancelOperation,
                canEject = ejectableDrive != null,
                isEjected = selectedProbe is UsbProbeState.Ejected,
                onEject = ejectableDrive?.let { d -> { onEjectDrive(d) } }
            )

            // Collapsible Live Log Viewer
            LiveLogCard(expanded = logExpanded, onExpandedChange = { logExpanded = it })

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
    }

    LaunchedEffect(configHubInitialTab, fsRefreshVersion) {
        if (configHubInitialTab != null && !isBusy) {
            val d = selectedDrive
            val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
            if (d != null && info != null && nativeRuntime.isLoaded) {
                onScanVentoyConfigHub(d, info)
            }
        }
    }

    configHubInitialTab?.let { initTab ->
        val d = selectedDrive
        val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
        val canUsb = d != null && info != null && nativeRuntime.isLoaded
        VentoyConfigHubDialog(
            initialTab = initTab,
            canSaveToUsb = canUsb,
            state = ventoyConfigHubState,
            isBusy = isBusy,
            onRefresh = {
                if (d != null && info != null) onScanVentoyConfigHub(d, info)
            },
            onSaveToPhone = { json ->
                pendingJsonToSave = json
                createJsonLauncher.launch("ventoy.json")
            },
            onSaveConfigToUsb = { cfg ->
                if (d != null && info != null) onSaveVentoyConfigHub(d, info, cfg)
            },
            onSaveRawJsonToUsb = { raw ->
                if (d != null && info != null) onSaveVentoyRawJson(d, info, raw)
            },
            onInstallThemePreset = { preset ->
                if (d != null && info != null) {
                    if (TokenStore.tryConsume(TokenAction.INSTALL_THEME)) {
                        onInstallVentoyThemePreset(d, info, preset)
                    } else {
                        configHubInitialTab = null
                        tokenSheetPrompt = context.getString(R.string.token_needed_prompt, TokenAction.INSTALL_THEME.cost, TokenAction.INSTALL_THEME.localizedLabel(context), tokenState.balance)
                        showTokenSheet = true
                    }
                }
            },
            onPickThemeArchive = {
                pickThemeArchiveLauncher.launch(arrayOf("*/*"))
            },
            onPickThemeWallpaper = { theme ->
                pendingWallpaperTheme = theme
                pickWallpaperLauncher.launch(arrayOf("image/png", "image/jpeg"))
            },
            onDeleteTheme = { theme ->
                if (d != null && info != null) onDeleteVentoyTheme(d, info, theme)
            },
            onDismiss = { configHubInitialTab = null }
        )
    }

    LaunchedEffect(showPersistenceWizard, fsRefreshVersion) {
        if (showPersistenceWizard && !isBusy) {
            val d = selectedDrive
            val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
            if (d != null && info != null) {
                onScanVentoyPersistence(d, info)
            }
        }
    }

    if (showPersistenceWizard) {
        val d = selectedDrive
        val info = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo
        if (d != null && info != null) {
            VentoyPersistenceDialog(
                state = ventoyPersistState,
                isBusy = isBusy,
                onRefresh = { onScanVentoyPersistence(d, info) },
                onCreate = { req ->
                    showPersistenceWizard = false
                    requireTokens(TokenAction.CREATE_PERSISTENCE) {
                        onCreateVentoyPersistence(d, info, req, highSpeed)
                    }
                },
                onRelink = { backend, oldImg, newImg, autosel ->
                    onRelinkVentoyPersistence(d, info, backend, oldImg, newImg, autosel)
                },
                onUnlink = { backend, img ->
                    onUnlinkVentoyPersistence(d, info, backend, img)
                },
                onDelete = { backend ->
                    onDeleteVentoyPersistence(d, info, backend)
                },
                onDismiss = { showPersistenceWizard = false }
            )
        } else {
            showPersistenceWizard = false
        }
    }

    downloadTarget?.let { (part, dirPath) ->
        val drive = selectedDrive
        if (drive != null && !isBusy) {
            val targetFreeBytes = when {
                fsState.selectedPartition?.startLba == part.startLba && fsState.totalBytes > 0L -> fsState.freeBytes
                ventoyPersistState.scan?.partition?.startLba == part.startLba -> ventoyPersistState.scan?.freeBytes
                else -> null
            }
            DownloadToUsbDialog(
                partition = part,
                destDirPath = dirPath,
                freeBytes = targetFreeBytes,
                onStartDownload = { req ->
                    downloadTarget = null
                    requireTokens(TokenAction.DOWNLOAD_TO_USB) {
                        onFsDownloadFile(drive, part, dirPath, req, highSpeed)
                    }
                },
                onDismiss = { downloadTarget = null }
            )
        } else {
            downloadTarget = null
        }
    }

    activeHelpTopic?.let { topic ->
        ContextualHelpSheet(
            topic = topic,
            onSelectTopic = { activeHelpTopic = it },
            onDismiss = { activeHelpTopic = null }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            icon = { SektorBrandLogo(modifier = Modifier.size(40.dp)) },
            title = { Text(stringResource(R.string.app_name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.about_tagline),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = glass.divider)
                    Text(stringResource(R.string.about_version_fmt, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = MaterialTheme.typography.bodySmall)
                    Text("ntfs-3g: ${nativeRuntime.ntfs3gVersion}", style = MaterialTheme.typography.bodySmall)
                    Text("e2fsprogs: ${nativeRuntime.e2fsprogsVersion}", style = MaterialTheme.typography.bodySmall)
                    Text("FAT/exFAT: FatFs R0.15+", style = MaterialTheme.typography.bodySmall)
                    Text("ISO Reader: UDF 1.02 + ISO9660/Joliet", style = MaterialTheme.typography.bodySmall)
                    ventoyPackageMeta?.let {
                        Text(stringResource(R.string.about_ventoy_bundle_fmt, it.version), style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.about_third_party),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            showAboutDialog = false
                            showLicenseDialog = true
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.about_licenses_source),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (privacyOptionsRequired) {
                        TextButton(
                            onClick = {
                                showAboutDialog = false
                                context.findActivity()?.let { act ->
                                    MonetizationManager.showPrivacyOptionsForm(act)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.about_privacy_options),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            showAboutDialog = false
                            openSupportEmail(context)
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.support_and_feedback),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                showAboutDialog = false
                                val pkg = context.packageName
                                val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                try {
                                    context.startActivity(market)
                                } catch (_: ActivityNotFoundException) {
                                    runCatching { context.startActivity(web) }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.about_rate_app),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FilledTonalButton(
                            onClick = { showAboutDialog = false },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.common_close),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        )
    }

    if (showLicenseDialog) {
        val licenseError = stringResource(R.string.license_load_error)
        var licenseTab by remember { mutableIntStateOf(0) }
        val assetFile = if (licenseTab == 0) "THIRD_PARTY_LICENSES.txt" else "LICENSE_GPLV3.txt"
        val licenseText = remember(context, assetFile, licenseError) {
            runCatching {
                context.assets.open(assetFile).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrDefault(licenseError)
        }
        val licenseScroll = rememberScrollState()
        LaunchedEffect(licenseTab) { licenseScroll.scrollTo(0) }
        SektorAnimatedDialog(
            onDismissRequest = { showLicenseDialog = false }
        ) { dismiss ->
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .heightIn(max = 600.dp),
                elevated = true,
                shape = RoundedCornerShape(22.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.license_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    GlassSegmentedTabs(
                        titles = listOf(
                            stringResource(R.string.license_tab_summary),
                            stringResource(R.string.license_tab_gplv3)
                        ),
                        selectedIndex = licenseTab,
                        enabled = true,
                        onSelect = { licenseTab = it },
                        height = 34.dp
                    )
                }
                HorizontalDivider(color = glass.divider)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(licenseScroll)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = licenseText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 15.sp
                    )
                }
                HorizontalDivider(color = glass.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val url = context.getString(R.string.source_repo_url)
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.license_open_source_btn),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = dismiss,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.common_close),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    if (showTokenSheet) {
        TokenSheetDialog(
            tokenState = tokenState,
            promptMessage = tokenSheetPrompt,
            onDismiss = { showTokenSheet = false },
            onContactSupport = {
                openSupportEmail(context)
            }
        )
    }

    if (showLanguageDialog) {
        SektorAnimatedDialog(
            onDismissRequest = { showLanguageDialog = false }
        ) { dismiss ->
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .widthIn(max = 320.dp)
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
                elevated = true,
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LanguageGlobeIcon(
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.language_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider(color = glass.divider)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp, horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        val selected = lang == appLanguage
                        val label = if (lang == AppLanguage.SYSTEM) {
                            stringResource(R.string.language_follow_system)
                        } else {
                            lang.nativeName
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .then(
                                    if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                                    else Modifier
                                )
                                .clickable {
                                    showLanguageDialog = false
                                    onAppLanguageChange(lang)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Text(
                                    text = lang.shortCode,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = glass.divider)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    FilledTonalButton(
                        onClick = dismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.common_close),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    // Modal Loading Dialog while probing/ejecting USB
    if (isProbingAny || isEjectingAny) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.common_please_wait)) },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Text(stringResource(if (isEjectingAny) R.string.usb_ejecting_modal else R.string.usb_reading_modal))
                }
            },
            confirmButton = {}
        )
    }

    // Confirmation Dialog for Flash or Format
    if (confirmAction != null && selectedDrive != null) {
        val tokenCostNote: (TokenAction) -> String = { action ->
            if (!BuildConfig.IS_PLAY_DISTRIBUTION || tokenState.isPro) {
                ""
            } else if (tokenState.isEnforced) {
                context.getString(R.string.token_cost_note_fmt, action.cost, tokenState.balance)
            } else {
                context.getString(R.string.token_cost_note_preview_fmt, action.cost)
            }
        }
        val confirmWithTokens: (TokenAction, () -> Unit) -> Unit = { action, proceed ->
            if (TokenStore.tryConsume(action)) {
                proceed()
            } else {
                onDismissConfirm()
                tokenSheetPrompt = context.getString(R.string.token_needed_prompt, action.cost, action.localizedLabel(context), tokenState.balance)
                showTokenSheet = true
            }
        }
        val capacityLine = when (val probe = probeStates[selectedDrive.deviceId]) {
            is UsbProbeState.Ready -> Formatters.formatDriveCapacity(probe.capacityBytes)
            is UsbProbeState.Probing -> stringResource(R.string.usb_capacity_reading)
            else -> stringResource(R.string.usb_capacity_unread)
        }

        if (confirmAction == PendingActionType.FLASH && selectedIso != null) {
            val readyCap = (probeStates[selectedDrive.deviceId] as? UsbProbeState.Ready)?.capacityBytes ?: 0L
            val maxPersist = (readyCap - selectedIso!!.sizeBytes - PersistencePartitioner.UI_OVERHEAD_BYTES).coerceAtLeast(0L)
            val effectivePersistence = persistenceRequest.takeIf {
                it.isActive && nativeRuntime.isLoaded && maxPersist >= PersistencePartitioner.UI_MIN_PERSIST_BYTES
            }
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text(stringResource(R.string.confirm_flash_title)) },
                text = {
                    val persistLine = if (effectivePersistence != null) {
                        val pSize = if (effectivePersistence.useAllRemaining) stringResource(R.string.confirm_all_remaining) else Formatters.formatBytes(effectivePersistence.sizeBytes.coerceAtMost(maxPersist))
                        stringResource(R.string.confirm_flash_persist_line, effectivePersistence.effectiveLabel, pSize)
                    } else ""
                    Text(
                        stringResource(
                            R.string.confirm_flash_body,
                            selectedDrive.displayTitle,
                            selectedDrive.vidPid,
                            capacityLine,
                            selectedIso!!.displayName,
                            Formatters.formatBytes(selectedIso!!.sizeBytes),
                            verifyMode.localizedLabel(),
                            persistLine
                        ) + tokenCostNote(TokenAction.FLASH)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { confirmWithTokens(TokenAction.FLASH) { onConfirmFlash(selectedDrive, selectedIso!!, verifyMode, highSpeed, effectivePersistence) } },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(stringResource(R.string.confirm_flash_btn))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissConfirm) { Text(stringResource(R.string.common_cancel)) }
                }
            )
        } else if (confirmAction == PendingActionType.WINDOWS_ISO && selectedIso != null) {
            val opts = buildList {
                if (windowsRequest.bypassTpmRamSecureBoot) add("Bypass TPM/RAM/SB")
                if (windowsRequest.bypassOnlineAccount) add("BypassNRO")
                if (windowsRequest.disableBitLocker) add("No BitLocker")
                if (windowsRequest.disableDataCollection) add("No Telemetry")
                if (windowsRequest.localUsername.isNotBlank()) add(stringResource(R.string.confirm_win_user_fmt, windowsRequest.localUsername.trim()))
            }
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text(stringResource(R.string.confirm_win_title)) },
                text = {
                    val optSummary = opts.ifEmpty { listOf(stringResource(R.string.common_standard)) }.joinToString(", ")
                    Text(
                        stringResource(
                            R.string.confirm_win_body,
                            selectedDrive.displayTitle,
                            selectedDrive.vidPid,
                            capacityLine,
                            selectedIso!!.displayName,
                            windowsRequest.scheme.name,
                            windowsRequest.volumeLabel.ifBlank { "WIN_INSTALL" },
                            optSummary
                        ) + tokenCostNote(TokenAction.WINDOWS_ISO)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { confirmWithTokens(TokenAction.WINDOWS_ISO) { onConfirmWindowsIso(selectedDrive, selectedIso!!, windowsRequest, highSpeed) } },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(stringResource(R.string.confirm_win_btn))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissConfirm) { Text(stringResource(R.string.common_cancel)) }
                }
            )
        } else if (confirmAction == PendingActionType.FORMAT) {
            val detail = if (formatRequest.operation == FormatOperation.WIPE_ONLY) {
                stringResource(R.string.confirm_format_detail_wipe)
            } else {
                stringResource(
                    R.string.confirm_format_detail_quick,
                    formatRequest.scheme.name,
                    formatRequest.filesystem.label,
                    formatRequest.volumeLabel.ifBlank { stringResource(R.string.common_no_label) }
                )
            }
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text(stringResource(R.string.confirm_format_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.confirm_format_body,
                            selectedDrive.displayTitle,
                            selectedDrive.vidPid,
                            capacityLine,
                            detail
                        ) + tokenCostNote(TokenAction.FORMAT)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { confirmWithTokens(TokenAction.FORMAT) { onConfirmFormat(selectedDrive, formatRequest, highSpeed) } },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(stringResource(R.string.confirm_format_btn))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissConfirm) { Text(stringResource(R.string.common_cancel)) }
                }
            )
        } else if (confirmAction == PendingActionType.VENTOY_INSTALL) {
            val sbText = stringResource(if (ventoyRequest.secureBoot || ventoyPackageMeta?.nosbSupported == false) R.string.common_enabled else R.string.common_disabled)
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text(stringResource(R.string.confirm_ventoy_install_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.confirm_ventoy_install_body,
                            selectedDrive.displayTitle,
                            selectedDrive.vidPid,
                            capacityLine,
                            ventoyPackageMeta?.version ?: "-",
                            ventoyRequest.scheme.name,
                            ventoyRequest.filesystem.label,
                            sbText
                        ) + tokenCostNote(TokenAction.VENTOY_INSTALL)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { confirmWithTokens(TokenAction.VENTOY_INSTALL) { onConfirmVentoy(selectedDrive, ventoyRequest.copy(operation = VentoyOperation.INSTALL), highSpeed) } },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text(stringResource(R.string.confirm_ventoy_install_btn)) }
                },
                dismissButton = { TextButton(onClick = onDismissConfirm) { Text(stringResource(R.string.common_cancel)) } }
            )
        } else if (confirmAction == PendingActionType.VENTOY_UPDATE) {
            val sbText = stringResource(if (ventoyRequest.secureBoot || ventoyPackageMeta?.nosbSupported == false) R.string.common_enabled else R.string.common_disabled)
            val oldVer = (selectedProbe as? UsbProbeState.Ready)?.ventoyInfo?.version ?: "?"
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Info, contentDescription = null) },
                title = { Text(stringResource(R.string.confirm_ventoy_update_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.confirm_ventoy_update_body,
                            selectedDrive.displayTitle,
                            oldVer,
                            ventoyPackageMeta?.version ?: "-",
                            sbText
                        ) + tokenCostNote(TokenAction.VENTOY_UPDATE)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { confirmWithTokens(TokenAction.VENTOY_UPDATE) { onConfirmVentoy(selectedDrive, ventoyRequest.copy(operation = VentoyOperation.UPDATE), highSpeed) } }
                    ) { Text(stringResource(R.string.confirm_ventoy_update_btn)) }
                },
                dismissButton = { TextButton(onClick = onDismissConfirm) { Text(stringResource(R.string.common_cancel)) } }
            )
        } else if (confirmAction == PendingActionType.VENTOY_CLEAN) {
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                title = { Text(stringResource(R.string.confirm_ventoy_clean_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.confirm_ventoy_clean_body,
                            selectedDrive.displayTitle,
                            selectedDrive.vidPid,
                            capacityLine
                        ) + tokenCostNote(TokenAction.VENTOY_CLEAN)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { confirmWithTokens(TokenAction.VENTOY_CLEAN) { onConfirmVentoy(selectedDrive, ventoyRequest.copy(operation = VentoyOperation.CLEAN), highSpeed) } },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text(stringResource(R.string.confirm_ventoy_clean_btn)) }
                },
                dismissButton = { TextButton(onClick = onDismissConfirm) { Text(stringResource(R.string.common_cancel)) } }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsbDeviceCard(
    drives: List<UsbDriveInfo>,
    selectedDeviceId: Int?,
    probeStates: Map<Int, UsbProbeState>,
    isBusy: Boolean,
    onSelectDevice: (Int) -> Unit,
    onRefresh: () -> Unit,
    onRequestPermission: (UsbDriveInfo) -> Unit,
    onEject: (UsbDriveInfo) -> Unit
) {
    val glass = LocalSektorGlass.current
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.usb_card_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onRefresh, enabled = !isBusy, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.cd_refresh_usb))
                }
            }

            if (drives.isEmpty()) {
                Text(
                    stringResource(R.string.usb_none_connected),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                drives.forEach { drive ->
                    val isSelected = drive.deviceId == selectedDeviceId
                    val probe = probeStates[drive.deviceId]
                    val borderColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else glass.divider,
                        animationSpec = tween(180),
                        label = "usbBorder"
                    )
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) glass.innerSurfaceSelected else glass.innerSurface,
                        animationSpec = tween(180),
                        label = "usbBg"
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !isBusy) { onSelectDevice(drive.deviceId) },
                        shape = RoundedCornerShape(14.dp),
                        color = bgColor,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = borderColor
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = drive.displayTitle,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (drive.isBotSupported && drive.hasPermission && probe is UsbProbeState.Ready) {
                                    TextButton(
                                        onClick = { onEject(drive) },
                                        enabled = !isBusy,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text(stringResource(R.string.usb_eject), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            Text(
                                "VID:PID ${drive.vidPid} · ${drive.deviceName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            when {
                                !drive.isBotSupported -> {
                                    Text(
                                        stringResource(if (drive.isUaspDetected) R.string.usb_uasp_unsupported else R.string.usb_protocol_unsupported),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                !drive.hasPermission -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            stringResource(R.string.usb_permission_needed),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { onRequestPermission(drive) },
                                            enabled = !isBusy,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) {
                                            Text(stringResource(R.string.usb_allow), style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                probe is UsbProbeState.Probing -> {
                                    Text(
                                        stringResource(R.string.usb_reading_capacity),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                probe is UsbProbeState.Ejecting -> {
                                    Text(
                                        stringResource(R.string.usb_ejecting_drive),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                probe is UsbProbeState.Ejected -> {
                                    Text(
                                        stringResource(R.string.usb_safe_to_remove_refresh),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                probe is UsbProbeState.Ready -> {
                                    Text(
                                        stringResource(R.string.usb_capacity_sector_fmt, Formatters.formatDriveCapacity(probe.capacityBytes), probe.blockSize),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        StatusPill(
                                            text = stringResource(R.string.usb_pill_bot_ready),
                                            textColor = glass.statusSuccess,
                                            containerColor = glass.statusSuccessBg
                                        )
                                        StatusPill(
                                            text = stringResource(R.string.usb_pill_perm_granted),
                                            textColor = MaterialTheme.colorScheme.primary,
                                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        )
                                        probe.ventoyInfo?.let { vi ->
                                            StatusPill(
                                                text = vi.summaryBadge,
                                                textColor = MaterialTheme.colorScheme.tertiary,
                                                containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                                            )
                                        }
                                    }
                                }
                                probe is UsbProbeState.Error -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            stringResource(R.string.usb_probe_error),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { onRequestPermission(drive) },
                                            enabled = !isBusy,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) {
                                            Text(stringResource(R.string.common_retry), style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                else -> {
                                    Text(
                                        stringResource(R.string.usb_bot_ready_inline),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun logLineColor(line: String, glass: SektorGlassPalette): Color {
    return when {
        line.contains("ERR") || line.contains("ERROR") || line.contains("GAGAL") -> glass.logError
        line.contains("WARN") || line.contains("Peringatan") || line.contains("TIMEOUT") || line.contains("STALL") -> glass.logWarn
        line.contains("SUKSES") || line.contains("Selesai") || line.contains("berhasil") -> glass.logSuccess
        line.contains("===") -> glass.logHeader
        else -> glass.logText
    }
}

@Composable
private fun LiveProgressCard(
    onCancel: () -> Unit,
    canEject: Boolean = false,
    isEjected: Boolean = false,
    onEject: (() -> Unit)? = null
) {
    val flashState by FlashStateHolder.state.collectAsStateWithLifecycle()
    if (flashState.status == FlashStatus.IDLE && flashState.errorMessage == null) return
    ProgressCard(
        flashState = flashState,
        onCancel = onCancel,
        canEject = canEject,
        isEjected = isEjected,
        onEject = onEject
    )
}

@Composable
private fun LiveLogCard(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit
) {
    val logs by FlashStateHolder.logs.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val glass = LocalSektorGlass.current

    GlassCard(modifier = Modifier.fillMaxWidth(), subtle = !expanded) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onExpandedChange(!expanded) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        stringResource(R.string.log_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    StatusPill(
                        text = "${logs.size}",
                        textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { clipboard.setText(AnnotatedString(logs.joinToString("\n"))) },
                        enabled = logs.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(stringResource(R.string.common_copy), fontSize = 12.sp)
                    }
                    IconButton(
                        onClick = { FlashStateHolder.clearLogs() },
                        enabled = logs.isNotEmpty(),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.cd_clear_log), modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = { onExpandedChange(!expanded) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(if (expanded) R.string.cd_hide_log else R.string.cd_show_log),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (!expanded && logs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                val lastLine = logs.last()
                Text(
                    text = lastLine,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = logLineColor(lastLine, glass),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onExpandedChange(true) }
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = SektorMotion.expandSpec,
                exit = SektorMotion.shrinkSpec
            ) {
                val visibleLogs = remember(logs) {
                    if (logs.size > 200) logs.takeLast(200) else logs
                }
                val listState = rememberLazyListState()
                LaunchedEffect(visibleLogs.size, expanded) {
                    if (!expanded || visibleLogs.isEmpty()) return@LaunchedEffect
                    val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                    val total = listState.layoutInfo.totalItemsCount
                    if (total == 0 || lastVisible >= total - 3) {
                        listState.scrollToItem(visibleLogs.lastIndex)
                    }
                }
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(glass.logBg)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (visibleLogs.isEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.log_empty),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(count = visibleLogs.size, key = { it }) { idx ->
                                val line = visibleLogs[idx]
                                val isHeader = line.contains("===")
                                Text(
                                    text = line,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                    color = logLineColor(line, glass)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressCard(
    flashState: FlashUiState,
    onCancel: () -> Unit,
    canEject: Boolean = false,
    isEjected: Boolean = false,
    onEject: (() -> Unit)? = null
) {
    val glass = LocalSektorGlass.current
    val (icon, iconTint) = when (flashState.status) {
        FlashStatus.DONE -> Icons.Default.CheckCircle to glass.statusSuccess
        FlashStatus.ERROR -> Icons.Default.Warning to MaterialTheme.colorScheme.error
        FlashStatus.CANCELLED -> Icons.Default.Warning to glass.statusWarning
        else -> Icons.Default.Info to if (flashState.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    }

    val isIdle = flashState.status == FlashStatus.IDLE && flashState.errorMessage == null
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevated = flashState.isActive || flashState.status == FlashStatus.DONE || flashState.status == FlashStatus.ERROR,
        subtle = isIdle
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = if (isIdle) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (isIdle) {
                    Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                } else {
                    Arrangement.spacedBy(8.dp)
                }
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(if (isIdle) 18.dp else 20.dp))
                Text(
                    flashState.message,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isIdle) FontWeight.Medium else FontWeight.SemiBold,
                    color = if (isIdle) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isIdle) Modifier else Modifier.weight(1f)
                )
                if (flashState.isActive) {
                    TextButton(
                        onClick = onCancel,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(stringResource(R.string.common_cancel_action), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (flashState.status == FlashStatus.PREPARING || flashState.status == FlashStatus.SYNCING ||
                (flashState.status == FlashStatus.WRITING && flashState.totalBytes <= 0L)) {
                PolishedProgressBar(progress = null)
            } else if (flashState.customFraction != null || flashState.totalBytes > 0L) {
                PolishedProgressBar(
                    progress = flashState.progressFraction,
                    color = if (flashState.status == FlashStatus.DONE) glass.statusSuccess else MaterialTheme.colorScheme.primary
                )
            }

            when (flashState.status) {
                FlashStatus.DONE -> {
                    val summary = flashState.doneSummary ?: run {
                        val total = if (flashState.isoTotalBytes > 0L) flashState.isoTotalBytes else flashState.totalBytes
                        String.format(
                            Locale.US,
                            "%s · %.2f MB/s · %s",
                            Formatters.formatBytes(total),
                            flashState.averageSpeedMBps,
                            Formatters.formatEta(flashState.elapsedSeconds)
                        )
                    }
                    Text(
                        text = "100% · $summary",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (canEject && onEject != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.progress_safe_after_eject),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(
                                onClick = onEject,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(stringResource(R.string.usb_eject), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    } else if (isEjected) {
                        Text(
                            text = stringResource(R.string.progress_already_ejected),
                            style = MaterialTheme.typography.labelSmall,
                            color = glass.statusSuccess
                        )
                    }
                }
                FlashStatus.FORMATTING, FlashStatus.VENTOY -> {
                    val pct = (flashState.progressFraction * 100f).toInt()
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FlashStatus.SYNCING -> {
                    val total = if (flashState.isoTotalBytes > 0L) flashState.isoTotalBytes else flashState.totalBytes
                    if (total > 0L) {
                        Text(
                            text = "100% · ${Formatters.formatBytes(total)} · sync...",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    if (flashState.totalBytes > 0L) {
                        val pct = (flashState.progressFraction * 100f).toInt()
                        val prefix = if (flashState.status == FlashStatus.VERIFYING) stringResource(R.string.progress_verifying) + " " else ""
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s%d%% · %s / %s · %.1f MB/s · %s",
                                prefix,
                                pct,
                                Formatters.formatBytes(flashState.bytesProcessed),
                                Formatters.formatBytes(flashState.totalBytes),
                                flashState.speedMBps,
                                Formatters.formatEta(flashState.etaSeconds)
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (flashState.bytesProcessed > 0L) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s · %.1f MB/s",
                                Formatters.formatBytes(flashState.bytesProcessed),
                                flashState.speedMBps
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            flashState.errorMessage?.let { err ->
                Text(
                    err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
private fun openSupportEmail(context: Context) {
    val email = context.getString(R.string.support_email)
    val subject = context.getString(R.string.support_email_subject, BuildConfig.VERSION_NAME)
    val device = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" ")
    val body = context.getString(
        R.string.support_email_body,
        BuildConfig.VERSION_NAME,
        BuildConfig.VERSION_CODE,
        Build.VERSION.RELEASE.orEmpty().ifBlank { Build.VERSION.SDK_INT.toString() },
        Build.VERSION.SDK_INT,
        device.ifBlank { "Android" }
    )
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("email", email))
        Toast.makeText(
            context,
            context.getString(R.string.support_email_copied, email),
            Toast.LENGTH_LONG
        ).show()
    }
}
