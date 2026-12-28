package com.awan.sektor.ui

import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.awan.sektor.engine.DownloadRequest
import com.awan.sektor.engine.Formatters
import com.awan.sektor.engine.HttpStreamDownloader
import com.awan.sektor.engine.UsbPartitionInfo

private data class InterceptedDownload(
    val url: String,
    val suggestedName: String,
    val contentLength: Long,
    val userAgent: String,
    val cookie: String,
    val referer: String
)

@Suppress("DEPRECATION")
@Composable
fun DownloadToUsbDialog(
    partition: UsbPartitionInfo,
    destDirPath: String,
    freeBytes: Long? = null,
    onStartDownload: (DownloadRequest) -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalSektorGlass.current
    val isFat32 = partition.fsLabel.contains("FAT32", ignoreCase = true) || partition.fsLabel.equals("FAT", ignoreCase = true)
    val fat32MaxBytes = 4_294_967_295L
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    var modeTab by remember { mutableIntStateOf(0) } // 0 = URL & Katalog, 1 = Browser
    var directUrl by remember { mutableStateOf("") }
    var customFileName by remember { mutableStateOf("") }
    var browserStartUrl by remember { mutableStateOf("https://ubuntu.com/download/desktop") }
    var intercepted by remember { mutableStateOf<InterceptedDownload?>(null) }
    var interceptedName by remember { mutableStateOf("") }

    SektorAnimatedDialog(
        onDismissRequest = onDismiss,
        fullScreen = true,
        dismissOnClickOutside = false
    ) { dismiss ->
        SektorBackdrop {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.dl_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append("${partition.displayTitle} · $destDirPath")
                                if (freeBytes != null) append(" · " + stringResource(R.string.dl_free_fmt, Formatters.formatBytes(freeBytes)))
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = dismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close))
                    }
                }

                // Mode Switcher
                GlassSegmentedTabs(
                    titles = listOf(stringResource(R.string.dl_tab_url_list), stringResource(R.string.dl_tab_browser)),
                    selectedIndex = modeTab,
                    enabled = true,
                    onSelect = { modeTab = it }
                )

                AnimatedContent(
                    targetState = modeTab,
                    transitionSpec = { SektorMotion.subTabTransition(targetState > initialState) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "downloadModeTab"
                ) { tab ->
                if (tab == 0) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Direct URL Input Card
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (isFat32) {
                                    Text(
                                        text = stringResource(R.string.dl_fat32_limit_warn),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = glass.statusWarning
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.dl_direct_link),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )

                                val trimmedUrl = directUrl.trim()
                                val urlValid = HttpStreamDownloader.isValidHttpUrl(trimmedUrl)

                                OutlinedTextField(
                                    value = directUrl,
                                    onValueChange = { directUrl = it },
                                    label = { Text(stringResource(R.string.dl_url_label)) },
                                    placeholder = { Text("https://example.com/distro.iso") },
                                    singleLine = true,
                                    isError = trimmedUrl.isNotEmpty() && !urlValid,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Next
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                OutlinedTextField(
                                    value = customFileName,
                                    onValueChange = {
                                        customFileName = it.replace("/", "").replace("\\", "").take(200)
                                    },
                                    label = { Text(stringResource(R.string.dl_filename_optional)) },
                                    placeholder = { Text(stringResource(R.string.common_auto)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let {
                                                directUrl = it
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text(stringResource(R.string.common_paste), fontSize = 13.sp)
                                    }
                                    Button(
                                        onClick = {
                                            keyboard?.hide()
                                            onStartDownload(
                                                DownloadRequest(
                                                    url = trimmedUrl,
                                                    suggestedFileName = customFileName.trim()
                                                )
                                            )
                                        },
                                        enabled = urlValid,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text(stringResource(R.string.dl_btn_download_usb), maxLines = 1, fontSize = 13.sp)
                                    }
                                }
                            }
                        }

                        // Official ISO Catalog Card
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.dl_official_sites),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = stringResource(R.string.dl_official_sites_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))

                                HttpStreamDownloader.OFFICIAL_CATALOG.forEachIndexed { idx, item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                browserStartUrl = item.url
                                                modeTab = 1
                                            }
                                            .padding(vertical = 8.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        val (pillBg, pillFg) = when (item.category) {
                                            "Windows" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                                            "Linux" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                                            else -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                                        }
                                        StatusPill(
                                            text = item.category,
                                            textColor = pillFg,
                                            containerColor = pillBg
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = item.description,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = stringResource(R.string.common_open),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    if (idx < HttpStreamDownloader.OFFICIAL_CATALOG.lastIndex) {
                                        HorizontalDivider(color = glass.divider, thickness = 0.5.dp)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    MiniDownloadBrowser(
                        initialUrl = browserStartUrl,
                        modifier = Modifier.fillMaxSize(),
                        onDownloadIntercepted = { dl ->
                            intercepted = dl
                            interceptedName = dl.suggestedName
                        }
                    )
                }
                }
            }
        }
    }

    intercepted?.let { dl ->
        AlertDialog(
            onDismissRequest = { intercepted = null },
            title = { Text(stringResource(R.string.dl_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.dl_confirm_dest_fmt, partition.displayTitle, destDirPath),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val exceedsFat32 = isFat32 && dl.contentLength > fat32MaxBytes
                    val exceedsFree = freeBytes != null && dl.contentLength > freeBytes
                    if (dl.contentLength > 0L) {
                        Text(
                            text = stringResource(R.string.common_size_fmt, Formatters.formatBytes(dl.contentLength)),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (exceedsFat32) {
                        Text(
                            text = stringResource(R.string.dl_exceeds_fat32),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (exceedsFree) {
                        Text(
                            text = stringResource(R.string.dl_exceeds_free),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    OutlinedTextField(
                        value = interceptedName,
                        onValueChange = {
                            interceptedName = it.replace("/", "").replace("\\", "").take(200)
                        },
                        label = { Text(stringResource(R.string.dl_filename_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = dl.url,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            confirmButton = {
                val blocked = dl.contentLength > 0L && (
                    (isFat32 && dl.contentLength > fat32MaxBytes) ||
                    (freeBytes != null && dl.contentLength > freeBytes)
                )
                Button(
                    enabled = !blocked,
                    onClick = {
                        val finalName = interceptedName.trim().ifEmpty { dl.suggestedName }
                        intercepted = null
                        onStartDownload(
                            DownloadRequest(
                                url = dl.url,
                                suggestedFileName = finalName,
                                userAgent = dl.userAgent,
                                cookie = dl.cookie,
                                referer = dl.referer
                            )
                        )
                    }
                ) { Text(stringResource(R.string.dl_btn_download_usb)) }
            },
            dismissButton = {
                TextButton(onClick = { intercepted = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MiniDownloadBrowser(
    initialUrl: String,
    modifier: Modifier = Modifier,
    onDownloadIntercepted: (InterceptedDownload) -> Unit
) {
    val glass = LocalSektorGlass.current
    val keyboard = LocalSoftwareKeyboardController.current

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var addressText by remember { mutableStateOf(initialUrl) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    fun navigateTo(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        addressText = normalized
        webViewRef?.loadUrl(normalized)
        keyboard?.hide()
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Browser Toolbar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = glass.innerSurface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, glass.divider)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { webViewRef?.goBack() },
                    enabled = canGoBack,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.cd_browser_back))
                }
                IconButton(
                    onClick = { webViewRef?.goForward() },
                    enabled = canGoForward,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.cd_browser_forward))
                }
                OutlinedTextField(
                    value = addressText,
                    onValueChange = { addressText = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { navigateTo(addressText) }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (isLoading) webViewRef?.stopLoading() else webViewRef?.reload()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        if (isLoading) Icons.Default.Close else Icons.Default.Refresh,
                        contentDescription = stringResource(if (isLoading) R.string.cd_browser_stop else R.string.cd_reload),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (isLoading) {
            PolishedProgressBar(
                progress = if (loadProgress in 1..99) loadProgress / 100f else null,
                height = 3.dp
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            userAgentString = HttpStreamDownloader.DEFAULT_USER_AGENT
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString() ?: return false
                                return !(u.startsWith("http://", true) || u.startsWith("https://", true))
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                                if (!url.isNullOrBlank()) addressText = url
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                if (!url.isNullOrBlank()) addressText = url
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                                isLoading = newProgress < 100
                            }
                        }
                        setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
                            if (url.isNullOrBlank() || !HttpStreamDownloader.isValidHttpUrl(url)) return@setDownloadListener
                            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull() ?: ""
                            val guessed = HttpStreamDownloader.resolveFileName(
                                contentDisposition = contentDisposition,
                                finalUrl = url,
                                contentType = mimetype
                            )
                            onDownloadIntercepted(
                                InterceptedDownload(
                                    url = url,
                                    suggestedName = guessed,
                                    contentLength = contentLength,
                                    userAgent = userAgent ?: HttpStreamDownloader.DEFAULT_USER_AGENT,
                                    cookie = cookie,
                                    referer = this.url ?: ""
                                )
                            )
                        }
                        tag = initialUrl
                        loadUrl(initialUrl)
                        webViewRef = this
                    }
                },
                update = { view ->
                    if (view.tag != initialUrl) {
                        view.tag = initialUrl
                        if (view.url != initialUrl) {
                            view.loadUrl(initialUrl)
                        }
                    }
                }
            )
        }
    }
}
