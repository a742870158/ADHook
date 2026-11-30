package com.adhook.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.adhook.R
import com.adhook.plugin.PluginConstants
import com.adhook.ui.components.UpdateAvailableDialog
import com.adhook.ui.data.*
import com.adhook.ui.screens.*
import com.adhook.ui.theme.ADHookTheme
import com.adhook.util.ReleaseInfo
import com.adhook.util.UpdateChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private const val TAB_RULES = 0
private const val TAB_APPS = 1
private const val TAB_PLUGINS = 2
private const val TAB_SETTINGS = 3

class MainActivity : ComponentActivity() {
    private lateinit var viewModel: ConsoleViewModel
    private lateinit var repository: ConsoleRepository
    private lateinit var pluginViewModel: PluginViewModel
    private val pendingPluginId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        repository = ConsoleRepository(applicationContext) // Lazy; no IO in constructor.
        viewModel = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = ConsoleViewModel(repository) as T
        })[ConsoleViewModel::class.java]
        pluginViewModel = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                PluginViewModel(PluginRepository(applicationContext)) as T
        })[PluginViewModel::class.java]
        consumePluginNavigation(intent)

        setContent {
            ADHookTheme {
                val state by viewModel.state.collectAsState()
                val pluginState by pluginViewModel.state.collectAsState()
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }

                var currentTab by rememberSaveable { mutableIntStateOf(TAB_APPS) }
                var pluginSettingsOpen by rememberSaveable { mutableStateOf(false) }
                var selectedPluginId by rememberSaveable { mutableStateOf<String?>(null) }
                var selectedMarketPluginId by rememberSaveable { mutableStateOf<String?>(null) }
                var requestPluginUninstallId by remember { mutableStateOf<String?>(null) }
                var checkingUpdate by remember { mutableStateOf(false) }
                var updateRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
                var autoUpdateChecked by rememberSaveable { mutableStateOf(false) }

                val showSnackbar: (String, String?, (() -> Unit)?) -> Unit = { message, actionLabel, onAction ->
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val res = snackbarHostState.showSnackbar(
                            message = message,
                            actionLabel = actionLabel,
                            duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
                        )
                        if (res == SnackbarResult.ActionPerformed) {
                            onAction?.invoke()
                        }
                    }
                }

                // 消费从应用详情跳转来的插件详情定位请求（纯导航，不写任何配置）。
                val targetPlugin = pendingPluginId.value
                LaunchedEffect(targetPlugin) {
                    if (!targetPlugin.isNullOrBlank()) {
                        pendingPluginId.value = null
                        pluginSettingsOpen = false
                        selectedMarketPluginId = null
                        currentTab = TAB_PLUGINS
                        selectedPluginId = targetPlugin
                    }
                }

                // 监听远端配置发布状态变化，及时更新服务就绪指示。
                LaunchedEffect(repository) {
                    repository.observeRemotePublication().collect {
                        viewModel.refresh()
                    }
                }

                LaunchedEffect(state.snapshot.globalConfig.isExcludeFromRecents) {
                    applyExcludeFromRecents(this@MainActivity, state.snapshot.globalConfig.isExcludeFromRecents)
                }

                // 打开应用后静默检查一次更新；失败不打扰用户，有新版本才弹窗。
                LaunchedEffect(state.snapshot.appVersion) {
                    val currentVersion = state.snapshot.appVersion
                    if (!autoUpdateChecked && currentVersion.isNotBlank()) {
                        autoUpdateChecked = true
                        val release = try { UpdateChecker.checkUpdate(currentVersion).getOrNull() }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { null }
                        if (release != null) updateRelease = release
                    }
                }

                // 安装/卸载插件后立即刷新应用列表，无需重启底座。
                LaunchedEffect(pluginState.catalogRevision) {
                    if (pluginState.catalogRevision > 0L) viewModel.refresh()
                }

                val checkForUpdate = {
                    if (!checkingUpdate) {
                        checkingUpdate = true
                        showSnackbar("正在查询 GitHub 最新 Release…", null, null)
                        scope.launch {
                            try {
                                UpdateChecker.checkUpdate(state.snapshot.appVersion).fold(
                                    onSuccess = { release ->
                                        if (release != null) {
                                            updateRelease = release
                                        } else {
                                            showSnackbar("已是最新版本 (v${state.snapshot.appVersion})", null, null)
                                        }
                                    },
                                    onFailure = { failure ->
                                        showSnackbar("检测更新失败: ${failure.message}", null, null)
                                    }
                                )
                            } finally {
                                checkingUpdate = false
                            }
                        }
                    }
                }

                MainScreen(
                    repository = repository,
                    state = state,
                    snackbarHostState = snackbarHostState,
                    onShowSnackbar = showSnackbar,
                    onRefresh = viewModel::refresh,
                    onPullRefresh = viewModel::refreshFromPull,
                    onSdkToggle = viewModel::setSdkEnabled,
                    onDismissError = viewModel::dismissError,
                    onDismissNotice = viewModel::dismissNotice,
                    currentTab = currentTab,
                    onTabSelected = { currentTab = it },
                    pluginViewModel = pluginViewModel,
                    pluginState = pluginState,
                    pluginSettingsOpen = pluginSettingsOpen,
                    selectedPluginId = selectedPluginId,
                    onSelectPlugin = { selectedPluginId = it },
                    selectedMarketPluginId = selectedMarketPluginId,
                    onSelectMarketPlugin = { selectedMarketPluginId = it },
                    requestPluginUninstallId = requestPluginUninstallId,
                    onRequestPluginUninstall = { requestPluginUninstallId = it },
                    onOpenPluginSettings = { pluginSettingsOpen = true },
                    onClosePluginSettings = { pluginSettingsOpen = false },
                    checkingUpdate = checkingUpdate,
                    onCheckUpdate = checkForUpdate,
                    onOpenAppDetail = { pkg ->
                        startActivity(Intent(this, AppDetailActivity::class.java).putExtra("package_name", pkg))
                    }
                )

                updateRelease?.let { release ->
                    UpdateAvailableDialog(
                        release = release,
                        appVersion = state.snapshot.appVersion,
                        onDismiss = { updateRelease = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumePluginNavigation(intent)
    }

    private fun consumePluginNavigation(intent: Intent?) {
        val raw = try { intent?.getStringExtra("open_plugin_id") } catch (_: RuntimeException) { null }
        intent?.removeExtra("open_plugin_id")
        if (PluginConstants.isValidPluginId(raw)) {
            pendingPluginId.value = raw
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
        if (::pluginViewModel.isInitialized) pluginViewModel.refreshAll()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    repository: ConsoleRepository,
    state: ConsoleUiState,
    snackbarHostState: SnackbarHostState,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    onRefresh: () -> Unit,
    onPullRefresh: () -> Unit,
    onSdkToggle: (String, Boolean) -> Unit,
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit,
    currentTab: Int,
    onTabSelected: (Int) -> Unit,
    pluginViewModel: PluginViewModel,
    pluginState: PluginUiState,
    pluginSettingsOpen: Boolean,
    selectedPluginId: String?,
    onSelectPlugin: (String?) -> Unit,
    selectedMarketPluginId: String?,
    onSelectMarketPlugin: (String?) -> Unit,
    requestPluginUninstallId: String?,
    onRequestPluginUninstall: (String?) -> Unit,
    onOpenPluginSettings: () -> Unit,
    onClosePluginSettings: () -> Unit,
    checkingUpdate: Boolean,
    onCheckUpdate: () -> Unit,
    onOpenAppDetail: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var search by rememberSaveable { mutableStateOf("") }
    var appFilter by rememberSaveable { mutableIntStateOf(0) }
    val snapshot = state.snapshot
    val installedPackages = remember(snapshot.apps) { snapshot.apps.map { it.pkg }.toSet() }

    LaunchedEffect(state.error) {
        state.error?.let { onShowSnackbar(it, null, null); onDismissError() }
    }
    LaunchedEffect(state.notice) {
        state.notice?.let { onShowSnackbar(it, null, null); onDismissNotice() }
    }
    LaunchedEffect(snapshot.warning) {
        snapshot.warning?.let { onShowSnackbar(it, null, null) }
    }

    val rulesImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                onShowSnackbar(repository.importRules(uri), null, null)
                onRefresh()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { onShowSnackbar(error.message ?: "导入失败", null, null) }
        }
    }
    // 本地插件导入由顶部操作区统一入口；插件包是否允许未签名仍由仓库层的开发者模式二次校验。
    val pluginImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pluginViewModel.previewLocal(uri, allowUnsigned = true)
    }
    val launchPluginImport = {
        pluginImportLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
    }
    val exportLocalRules: () -> Unit = {
        scope.launch {
            val path = repository.exportLocalRules()
            onShowSnackbar(path?.let { "已导出本地规则至: $it" } ?: "导出失败", null, null)
        }
    }
    val importLocalRules: () -> Unit = {
        rulesImportLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
    }

    val inPluginSubPage = currentTab == TAB_PLUGINS
        && (pluginSettingsOpen || selectedPluginId != null || selectedMarketPluginId != null)
    val selectedPluginDetail = pluginState.detail?.takeIf { it.plugin.id == selectedPluginId }
    val selectedMarketEntry = selectedMarketPluginId?.let { id ->
        pluginState.market.entries.firstOrNull { it.id == id }
            ?: pluginState.marketDetail?.entry?.takeIf { it.id == id }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (inPluginSubPage) {
                        IconButton(onClick = {
                            when {
                                pluginSettingsOpen -> onClosePluginSettings()
                                selectedPluginId != null -> {
                                    onSelectPlugin(null)
                                    pluginViewModel.closeDetail()
                                }
                                selectedMarketPluginId != null -> {
                                    onSelectMarketPlugin(null)
                                    pluginViewModel.closeMarketDetail()
                                }
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
                title = {
                    when {
                        currentTab == TAB_PLUGINS && pluginSettingsOpen -> Column {
                            Text(
                                "插件设置",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                "开发者选项与市场镜像源",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        currentTab == TAB_PLUGINS && selectedPluginId != null -> Column {
                            Text(
                                "插件详情",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            selectedPluginDetail?.let {
                                Text(
                                    it.plugin.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        currentTab == TAB_PLUGINS && selectedMarketPluginId != null -> Column {
                            Text(
                                "市场插件详情",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            selectedMarketEntry?.let {
                                Text(
                                    it.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        else -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painterResource(R.drawable.app_logo),
                                "ADHook",
                                Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "ADHook",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                            )
                        }
                    }
                },
                actions = {
                    when (currentTab) {
                        TAB_RULES -> {
                            if (state.loading) HeaderLoadingSpinner()
                            IconButton(onClick = exportLocalRules) {
                                Icon(Icons.Default.FileUpload, "导出本地规则")
                            }
                            IconButton(onClick = importLocalRules) {
                                Icon(Icons.Default.FileDownload, "导入本地规则")
                            }
                        }
                        TAB_APPS -> if (state.loading) HeaderLoadingSpinner()
                        TAB_PLUGINS -> {
                            if (pluginState.loading || pluginState.busy || pluginState.marketDetailLoading) {
                                HeaderLoadingSpinner()
                            }
                            when {
                                pluginSettingsOpen || selectedMarketPluginId != null -> Unit
                                selectedPluginId != null -> {
                                    IconButton(
                                        onClick = { onRequestPluginUninstall(selectedPluginId) },
                                        enabled = !pluginState.busy
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "卸载插件",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                else -> {
                                    IconButton(onClick = launchPluginImport, enabled = !pluginState.busy) {
                                        Icon(Icons.Default.FileDownload, "导入本地插件")
                                    }
                                    IconButton(onClick = onOpenPluginSettings) {
                                        Icon(Icons.Default.Tune, "插件设置")
                                    }
                                }
                            }
                        }
                        else -> if (state.loading) HeaderLoadingSpinner()
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                listOf("规则", "应用", "插件", "设置").forEachIndexed { index, label ->
                    val icon = when (index) {
                        TAB_RULES -> if (currentTab == index) Icons.Default.Dns else Icons.Outlined.Dns
                        TAB_APPS -> if (currentTab == index) Icons.Default.Apps else Icons.Outlined.Apps
                        TAB_PLUGINS -> if (currentTab == index) Icons.Default.Extension else Icons.Outlined.Extension
                        else -> if (currentTab == index) Icons.Default.Settings else Icons.Outlined.Settings
                    }
                    NavigationBarItem(
                        selected = currentTab == index,
                        onClick = {
                            if (index != currentTab) {
                                onClosePluginSettings()
                            } else if (index == TAB_PLUGINS && inPluginSubPage) {
                                onClosePluginSettings()
                                onSelectPlugin(null)
                                onSelectMarketPlugin(null)
                                pluginViewModel.closeDetail()
                                pluginViewModel.closeMarketDetail()
                            }
                            onTabSelected(index)
                        },
                        icon = { Icon(icon, label) },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        when (currentTab) {
            TAB_RULES -> RulesPage(
                paddingValues = padding,
                repository = repository,
                subscriptions = snapshot.subscriptions,
                migrationWarnings = snapshot.migrationWarnings,
                onImportLocalRules = importLocalRules,
                onExportLocalRules = exportLocalRules,
                onShowMessage = { msg -> onShowSnackbar(msg, null, null) },
                onRefreshNeeded = onRefresh
            )
            TAB_APPS -> AppRulesPage(
                paddingValues = padding,
                allApps = snapshot.apps,
                loading = state.loading,
                searchQuery = search,
                onSearchQueryChange = { search = it },
                onClearSearch = { search = "" },
                onClearFocus = { focus.clearFocus() },
                selectedFilter = appFilter,
                onFilterSelected = { appFilter = it },
                onOpenAppDetail = { pkg, _ -> onOpenAppDetail(pkg) },
                repository = repository,
                pluginCount = snapshot.pluginCount,
                serviceAvailable = snapshot.serviceAvailable,
                remotePublication = snapshot.remotePublication,
                refreshing = state.refreshing,
                onRefresh = onPullRefresh
            )
            TAB_PLUGINS -> PluginsPage(
                paddingValues = padding,
                viewModel = pluginViewModel,
                state = pluginState,
                showSettings = pluginSettingsOpen,
                selectedPluginId = selectedPluginId,
                onSelectPlugin = onSelectPlugin,
                selectedMarketPluginId = selectedMarketPluginId,
                onSelectMarketPlugin = onSelectMarketPlugin,
                requestUninstallPluginId = requestPluginUninstallId,
                onClearUninstallRequest = { onRequestPluginUninstall(null) },
                onCloseSettings = onClosePluginSettings,
                onImport = launchPluginImport,
                installedPackages = installedPackages,
                onOpenAppDetail = onOpenAppDetail,
                onShowMessage = onShowSnackbar
            )
            TAB_SETTINGS -> SettingsPage(
                paddingValues = padding,
                repository = repository,
                appVersion = snapshot.appVersion,
                globalConfig = snapshot.globalConfig,
                serviceAvailable = snapshot.serviceAvailable || pluginState.publicationState?.serviceAvailable == true,
                remotePublication = snapshot.remotePublication,
                pluginPublication = pluginState.publicationState,
                installedPluginCount = pluginState.installed.size,
                onSdkToggle = onSdkToggle,
                onCheckUpdate = onCheckUpdate,
                checkingUpdate = checkingUpdate,
                saving = state.saving,
                onShowMessage = { msg -> onShowSnackbar(msg, null, null) },
                onDataRestored = onRefresh
            )
        }
    }
}

/** 顶部标题行右侧的加载指示：固定占位，避免页面顶部出现进度条导致布局抖动。 */
@Composable
private fun HeaderLoadingSpinner() {
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
}
