package com.adhook.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.plugin.PluginArtifactPublisher
import com.adhook.ui.components.*
import com.adhook.ui.data.*
import kotlinx.coroutines.delay

private const val TAB_INSTALLED = 0
private const val TAB_MARKET = 1

/**
 * 插件页：已安装 / 市场。顶部标题、返回键与卸载图标由外壳官方 TopAppBar 统一承载。
 */
@Composable
fun PluginsPage(
    paddingValues: PaddingValues,
    viewModel: PluginViewModel,
    state: PluginUiState,
    showSettings: Boolean,
    selectedPluginId: String?,
    onSelectPlugin: (String?) -> Unit,
    selectedMarketPluginId: String?,
    onSelectMarketPlugin: (String?) -> Unit,
    requestUninstallPluginId: String?,
    onClearUninstallRequest: () -> Unit,
    onCloseSettings: () -> Unit,
    onImport: () -> Unit,
    installedPackages: Set<String>,
    onOpenAppDetail: (String) -> Unit,
    onShowMessage: (String, String?, (() -> Unit)?) -> Unit
) {
    var tab by rememberSaveable { mutableIntStateOf(TAB_INSTALLED) }
    var uninstallTarget by remember { mutableStateOf<PluginInstallUi?>(null) }

    LaunchedEffect(selectedPluginId) {
        selectedPluginId?.let { viewModel.openDetail(it) }
    }
    LaunchedEffect(selectedMarketPluginId, state.market.entries) {
        val marketId = selectedMarketPluginId ?: return@LaunchedEffect
        val entry = state.market.entries.firstOrNull { it.id == marketId }
        if (entry != null) {
            viewModel.openMarketDetail(entry)
        } else if (!state.loading && !state.refreshing) {
            onSelectMarketPlugin(null)
            viewModel.closeMarketDetail()
        }
    }
    LaunchedEffect(state.installed, selectedPluginId) {
        val selected = selectedPluginId ?: return@LaunchedEffect
        if (!state.loading && state.installed.none { it.id == selected }) {
            onSelectPlugin(null)
            viewModel.closeDetail()
        }
    }
    LaunchedEffect(requestUninstallPluginId, state.installed) {
        val targetId = requestUninstallPluginId ?: return@LaunchedEffect
        onClearUninstallRequest()
        state.installed.firstOrNull { it.id == targetId }?.let { uninstallTarget = it }
    }

    LaunchedEffect(state.error) {
        state.error?.let {
            onShowMessage(it, null, null)
            viewModel.dismissError()
        }
    }
    LaunchedEffect(state.message, state.messageTargetPackage) {
        val msg = state.message ?: return@LaunchedEffect
        val targetPkg = state.messageTargetPackage
        if (targetPkg != null) {
            onShowMessage(msg, "去开启") { onOpenAppDetail(targetPkg) }
        } else {
            onShowMessage(msg, null, null)
        }
        viewModel.dismissMessage()
    }

    // The publisher usually confirms a moment after the first page load (service bind is async).
    // Retry once so users do not see a stale "no LSPosed service" error without manual refresh.
    LaunchedEffect(state.publicationState?.isConfirmed, state.installed.size) {
        val publication = state.publicationState
        if (publication != null && !publication.isConfirmed && state.installed.isNotEmpty()) {
            delay(2000)
            viewModel.refreshPublicationState()
        }
    }

    BackHandler(enabled = showSettings || selectedPluginId != null || selectedMarketPluginId != null) {
        when {
            showSettings -> onCloseSettings()
            selectedPluginId != null -> {
                onSelectPlugin(null)
                viewModel.closeDetail()
            }
            selectedMarketPluginId != null -> {
                onSelectMarketPlugin(null)
                viewModel.closeMarketDetail()
            }
        }
    }

    uninstallTarget?.let { plugin ->
        AlertDialog(
            onDismissRequest = { uninstallTarget = null },
            title = { Text("卸载插件") },
            text = {
                Text(
                    "确定卸载「${plugin.name}」吗？已保存的用户规则与订阅不会被删除；" +
                        "已运行的目标应用需强退重开才会停止加载该插件。"
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !state.busy,
                    onClick = {
                        val id = plugin.id
                        uninstallTarget = null
                        if (selectedPluginId == id) {
                            onSelectPlugin(null)
                            viewModel.closeDetail()
                        }
                        viewModel.uninstall(id)
                    }
                ) { Text("卸载", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { uninstallTarget = null }) { Text("取消") }
            }
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(paddingValues)) {
            when {
                showSettings -> PluginSettingsScreen(
                    modifier = Modifier.weight(1f),
                    developerMode = state.developerMode,
                    adbInstallEnabled = state.adbInstallEnabled,
                    busy = state.busy,
                    refreshing = state.refreshing,
                    sources = state.sources,
                    onSetDeveloperMode = viewModel::setDeveloperMode,
                    onSetAdbInstallEnabled = viewModel::setAdbInstallEnabled,
                    onAddSource = viewModel::addSource,
                    onRemoveSource = viewModel::removeSource,
                    onSetSourceEnabled = viewModel::setSourceEnabled,
                    onRefreshSource = viewModel::refreshSource
                )
                selectedPluginId != null -> PluginDetailPage(
                    modifier = Modifier.weight(1f),
                    detail = state.detail?.takeIf { it.plugin.id == selectedPluginId },
                    sources = state.sources,
                    installedPackages = installedPackages,
                    loading = state.detailLoading,
                    error = state.detailError,
                    busy = state.busy,
                    onOpenAppDetail = onOpenAppDetail,
                    onRequestUninstall = { plugin -> uninstallTarget = plugin },
                    onBack = {
                        onSelectPlugin(null)
                        viewModel.closeDetail()
                    }
                )
                selectedMarketPluginId != null -> {
                    val marketEntry = state.market.entries.firstOrNull { it.id == selectedMarketPluginId }
                        ?: state.marketDetail?.entry?.takeIf { it.id == selectedMarketPluginId }
                    MarketPluginDetailPage(
                        modifier = Modifier.weight(1f),
                        entry = marketEntry,
                        detail = state.marketDetail?.takeIf { it.entry.id == selectedMarketPluginId },
                        installedPackages = installedPackages,
                        loading = state.marketDetailLoading,
                        busy = state.busy,
                        onInstall = viewModel::installFromMarket,
                        onRetryLoadPackage = { entry -> viewModel.openMarketDetail(entry, forceReload = true) },
                        onOpenAppDetail = onOpenAppDetail,
                        onBack = {
                            onSelectMarketPlugin(null)
                            viewModel.closeMarketDetail()
                        }
                    )
                }
                else -> {
                    Spacer(Modifier.height(8.dp))
                    AdSegmentedTabs(
                        items = listOf("已安装 (${state.installed.size})", "市场"),
                        selectedIndex = tab,
                        onSelected = { tab = it },
                        modifier = Modifier.padding(horizontal = AdSpacing.PageHorizontal)
                    )
                    Spacer(Modifier.height(6.dp))
                    when (tab) {
                        TAB_INSTALLED -> InstalledPluginsTab(
                            modifier = Modifier.weight(1f),
                            installed = state.installed,
                            publicationState = state.publicationState,
                            storeWarnings = state.storeWarnings,
                            canRestoreBackup = state.canRestoreBackup,
                            busy = state.busy || state.refreshing,
                            initialLoading = state.loading,
                            onImport = onImport,
                            onOpenDetail = { onSelectPlugin(it) },
                            onRequestUninstall = { uninstallTarget = it },
                            onOpenMarket = { tab = TAB_MARKET },
                            onRestoreBackup = viewModel::restoreStoreBackup,
                            onResetStores = viewModel::resetUnhealthyStores
                        )
                        else -> PluginMarketTab(
                            modifier = Modifier.weight(1f),
                            sources = state.sources,
                            market = state.market,
                            refreshing = state.refreshing,
                            initialLoading = state.loading,
                            busy = state.busy,
                            onRefreshMarket = { viewModel.refreshMarket(force = true) },
                            onAddSource = viewModel::addSource,
                            onOpenDetail = { entry ->
                                viewModel.openMarketDetail(entry)
                                onSelectMarketPlugin(entry.id)
                            },
                            onInstall = viewModel::installFromMarket
                        )
                    }
                }
            }
        }

        state.pendingPreview?.let { preview ->
            PluginInstallConfirmDialog(
                preview = preview,
                requireTrust = state.pendingTrust,
                sourceLabel = state.pendingSourceLabel,
                busy = state.busy,
                onForgetPublisher = { pluginId ->
                    viewModel.cancelInstall()
                    viewModel.forgetPublisher(pluginId)
                },
                onConfirm = { viewModel.confirmInstall(trust = state.pendingTrust) },
                onCancel = viewModel::cancelInstall
            )
        }
    }
}

/** Source display for installed plugins: local import, a known market name, or the raw id. */
internal fun pluginSourceLabel(plugin: PluginInstallUi, sources: List<MarketSourceUi>): String = when {
    plugin.sourceId.isBlank() -> "未知来源"
    plugin.sourceId == "local" -> "本地导入"
    plugin.sourceId == "adb" -> "ADB 推包更新"
    else -> sources.firstOrNull { it.id.toString() == plugin.sourceId }?.name
        ?: "市场来源 ${plugin.sourceId}"
}

@Composable
private fun InstalledPluginsTab(
    modifier: Modifier,
    installed: List<PluginInstallUi>,
    publicationState: PluginArtifactPublisher.State?,
    storeWarnings: List<String>,
    canRestoreBackup: Boolean,
    busy: Boolean,
    initialLoading: Boolean,
    onImport: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onRequestUninstall: (PluginInstallUi) -> Unit,
    onOpenMarket: () -> Unit,
    onRestoreBackup: () -> Unit,
    onResetStores: () -> Unit
) {
    var confirmResetStores by remember { mutableStateOf(false) }
    if (confirmResetStores) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmResetStores = false },
            title = { Text("重置异常插件记录") },
            text = {
                Text(
                    "确定仅重置已损坏的插件记录文件吗？损坏原件会保留为 .corrupt 副本以便排查，" +
                        "你的应用规则、订阅与全局配置不会被清空；重置后需重新安装插件。"
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        confirmResetStores = false
                        onResetStores()
                    }
                ) { Text("确认重置", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { confirmResetStores = false }) { Text("取消") }
            }
        )
    }

    val showPluginStatusWarning = !initialLoading && installed.isNotEmpty()
        && publicationState != null
        && hasModuleStatusWarning(
            serviceAvailable = publicationState.serviceAvailable,
            configPublication = null,
            pluginPublication = publicationState,
            installedPluginCount = installed.size
        )

    // 已安装列表是本地数据，不提供下拉刷新；安装/卸载与回到前台时会自动重读。
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = AdSpacing.PageHorizontal),
        contentPadding = PaddingValues(bottom = AdSpacing.PageBottom),
        verticalArrangement = Arrangement.spacedBy(AdSpacing.CardGap)
    ) {
        if (showPluginStatusWarning) {
            item {
                AdModuleStatusCard(
                    serviceAvailable = publicationState!!.serviceAvailable,
                    configPublication = null,
                    pluginPublication = publicationState,
                    installedPluginCount = installed.size,
                    compactOnlyOnWarning = true
                )
            }
        }
        if (storeWarnings.isNotEmpty()) {
            item {
                AdCard {
                    Text("插件记录异常", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(4.dp))
                    storeWarnings.forEach { warning ->
                        Text("· $warning", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canRestoreBackup) {
                            OutlinedButton(onClick = onRestoreBackup, enabled = !busy) {
                                Text("从备份恢复")
                            }
                        }
                        TextButton(onClick = { confirmResetStores = true }, enabled = !busy) {
                            Text("重置异常记录", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        if (installed.isEmpty() && initialLoading) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("正在加载插件列表…", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (installed.isEmpty()) {
            item {
                AdCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("还没有安装插件", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "底座不含第三方深度 Hook，插件声明目标应用与功能开关；" +
                                "安装后默认启用，功能规则默认关闭，需在应用详情逐个开启。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onImport, enabled = !busy) { Text("导入本地插件") }
                            OutlinedButton(onClick = onOpenMarket, enabled = !busy) { Text("前往市场") }
                        }
                    }
                }
            }
        } else {
            items(installed, key = { "installed-${it.id}" }) { plugin ->
                InstalledPluginCard(
                    plugin = plugin,
                    onClick = { onOpenDetail(plugin.id) },
                    onUninstall = { onRequestUninstall(plugin) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledPluginCard(
    plugin: PluginInstallUi,
    onClick: () -> Unit,
    onUninstall: () -> Unit
) {
    SwipeToRevealContainer(actionLabel = "卸载", onDelete = onUninstall) {
        AdCard(onClick = onClick) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            plugin.name,
                            modifier = Modifier.align(Alignment.CenterVertically),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold, fontSize = 15.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        AdBadge(
                            text = "v${plugin.version}",
                            modifier = Modifier.align(Alignment.CenterVertically),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            textColor = MaterialTheme.colorScheme.primary
                        )
                        if (!plugin.filesPresent) {
                            AdBadge(
                                text = "需重装",
                                modifier = Modifier.align(Alignment.CenterVertically),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                textColor = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        plugin.description.ifBlank { "已安装并默认启用；功能规则需在应用详情逐项开启。" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun PluginInstallConfirmDialog(
    preview: PluginPreview,
    requireTrust: Boolean,
    sourceLabel: String,
    busy: Boolean,
    onForgetPublisher: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val manifest = preview.manifest
    val blocked = preview.blockingReason
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text(if (blocked != null) "无法安装插件" else "确认安装插件") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (blocked != null) {
                    Text(blocked, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
                    if (preview.publisherChanged) {
                        Spacer(Modifier.height(8.dp))
                        Text("本次指纹：${preview.trustFingerprint}",
                            style = MaterialTheme.typography.bodySmall)
                        val currentKeyId = manifest?.publisherKeyId
                        if (!currentKeyId.isNullOrBlank()) {
                            Text("本次 Key ID：$currentKeyId",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (preview.pinnedFingerprint.isNotBlank()) {
                            Text("已固定指纹：${preview.pinnedFingerprint}",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Text("如确认发布者已更换，可先遗忘该插件的发布者，然后重新导入或下载安装。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val pluginId = manifest?.id
                        if (!pluginId.isNullOrBlank()) {
                            TextButton(
                                enabled = !busy,
                                onClick = { onForgetPublisher(pluginId) }
                            ) { Text("遗忘该插件的发布者", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                } else {
                    Text(
                        "${manifest?.name} v${manifest?.version}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    if (!manifest?.authorName.isNullOrBlank()) {
                        Text("作者：${manifest?.authorName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("来源：$sourceLabel", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Text("目标应用", style = MaterialTheme.typography.labelMedium)
                    Text(
                        manifest?.targets?.joinToString("、") {
                            it.label.ifBlank { it.packageName }
                        } ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val features = manifest?.features.orEmpty()
                    if (features.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text("功能（${features.size} 项）", style = MaterialTheme.typography.labelMedium)
                        Text(features.take(12).joinToString("、") { it.name },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (features.size > 12) {
                            Text("…等 ${features.size} 项", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (preview.unsigned) {
                        Text("该插件未签名，无法验证发布者身份。", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    } else {
                        Text("发布者指纹（完整）", style = MaterialTheme.typography.labelMedium)
                        Text(preview.trustFingerprint, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "插件将在目标应用进程内执行代码。安装后默认启用，但功能规则默认关闭，需在应用详情逐项开启。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (requireTrust) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "首次使用该发布者：必须明确信任后才能安装。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (preview.unsigned) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "开发者模式安装未签名插件：仅限本地测试，风险自负。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (blocked == null) {
                TextButton(enabled = !busy, onClick = onConfirm) {
                    Text(
                        when {
                            requireTrust -> "信任并安装"
                            preview.unsigned -> "以开发者模式安装"
                            else -> "安装"
                        }
                    )
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onCancel) {
                Text(if (blocked != null) "关闭" else "取消")
            }
        }
    )
}
