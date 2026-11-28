package com.adhook.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.adhook.R
import com.adhook.ui.components.UpdateAvailableDialog
import com.adhook.ui.data.*
import com.adhook.ui.screens.*
import com.adhook.ui.theme.ADHookTheme
import com.adhook.util.ReleaseInfo
import com.adhook.util.UpdateChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var viewModel: ConsoleViewModel
    private lateinit var repository: ConsoleRepository
    private lateinit var pluginViewModel: PluginViewModel
    private val currentTab = mutableIntStateOf(2)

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
        setContent {
            ADHookTheme {
                val state by viewModel.state.collectAsState()
                val pluginState by pluginViewModel.state.collectAsState()
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                var pluginSettingsOpen by remember { mutableStateOf(false) }
                var pluginDetailOpen by remember { mutableStateOf(false) }
                var checkingUpdate by remember { mutableStateOf(false) }
                var updateRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
                var autoUpdateChecked by rememberSaveable { mutableStateOf(false) }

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
                        Toast.makeText(context, "正在查询 GitHub 最新 Release...", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            try {
                                UpdateChecker.checkUpdate(state.snapshot.appVersion).fold(
                                    onSuccess = { release ->
                                        if (release != null) {
                                            updateRelease = release
                                        } else {
                                            Toast.makeText(context, "已是最新版本 (v${state.snapshot.appVersion})",
                                                Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onFailure = { failure ->
                                        Toast.makeText(context, "检测更新失败: ${failure.message}",
                                            Toast.LENGTH_LONG).show()
                                    }
                                )
                            } finally {
                                checkingUpdate = false
                            }
                        }
                    }
                }

                MainScreen(repository, state, viewModel::refresh, viewModel::refreshFromPull, viewModel::setSdkEnabled,
                    viewModel::dismissError, viewModel::dismissNotice, currentTab.intValue,
                    { currentTab.intValue = it }, pluginViewModel, pluginState,
                    pluginSettingsOpen, pluginDetailOpen,
                    { pluginDetailOpen = it }, { pluginSettingsOpen = true },
                    { pluginSettingsOpen = false }, checkingUpdate, checkForUpdate) { pkg, _ ->
                    startActivity(Intent(this, AppDetailActivity::class.java).putExtra("package_name", pkg))
                }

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

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
        if (::pluginViewModel.isInitialized) pluginViewModel.refreshAll()
    }
}

private const val PLUGIN_TAB = 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    repository: ConsoleRepository,
    state: ConsoleUiState,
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
    pluginDetailOpen: Boolean,
    onPluginDetailVisibilityChanged: (Boolean) -> Unit,
    onOpenPluginSettings: () -> Unit,
    onClosePluginSettings: () -> Unit,
    checkingUpdate: Boolean,
    onCheckUpdate: () -> Unit,
    onOpenAppDetail: (String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var search by remember { mutableStateOf("") }
    val snapshot = state.snapshot
    val filtered = remember(search, snapshot.apps) {
        snapshot.apps.filter { search.isBlank() || it.appName.contains(search, true) || it.pkg.contains(search, true) }
    }
    LaunchedEffect(state.error) {
        state.error?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); onDismissError() }
    }
    LaunchedEffect(state.notice) {
        state.notice?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); onDismissNotice() }
    }
    LaunchedEffect(snapshot.warning) { snapshot.warning?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

    val rulesImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                Toast.makeText(context, repository.importRules(uri), Toast.LENGTH_LONG).show()
                onRefresh()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { Toast.makeText(context, error.message ?: "导入失败", Toast.LENGTH_LONG).show() }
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
            Toast.makeText(context, path?.let { "已导出本地规则至:\n$it" } ?: "导出失败", Toast.LENGTH_LONG).show()
        }
    }
    val importLocalRules: () -> Unit = {
        rulesImportLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.app_logo), "ADHook", Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(10.dp))
                    Text("ADHook", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp))
                }
            }, actions = {
                when (currentTab) {
                    1 -> {
                        if (state.loading) HeaderLoadingSpinner()
                        IconButton(onClick = exportLocalRules) {
                            Icon(Icons.Default.FileUpload, "导出本地规则")
                        }
                        IconButton(onClick = importLocalRules) {
                            Icon(Icons.Default.FileDownload, "导入本地规则")
                        }
                    }
                    2 -> if (state.loading) HeaderLoadingSpinner()
                    PLUGIN_TAB -> {
                        if (pluginState.loading || pluginState.busy) HeaderLoadingSpinner()
                        if (!pluginSettingsOpen && !pluginDetailOpen) {
                            IconButton(onClick = launchPluginImport, enabled = !pluginState.busy) {
                                Icon(Icons.Default.FileDownload, "导入本地插件")
                            }
                            IconButton(onClick = onOpenPluginSettings) {
                                Icon(Icons.Default.Settings, "插件设置")
                            }
                        }
                    }
                    else -> if (state.loading) HeaderLoadingSpinner()
                }
            }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                listOf("全局", "规则", "应用", "插件", "关于").forEachIndexed { index, label ->
                    val icon = when (index) {
                        0 -> if (currentTab == index) Icons.Default.Security else Icons.Outlined.Security
                        1 -> if (currentTab == index) Icons.Default.Dns else Icons.Outlined.Dns
                        2 -> if (currentTab == index) Icons.Default.Apps else Icons.Outlined.Apps
                        3 -> if (currentTab == index) Icons.Default.Extension else Icons.Outlined.Extension
                        else -> if (currentTab == index) Icons.Default.Info else Icons.Outlined.Info
                    }
                    NavigationBarItem(currentTab == index, {
                        if (index != currentTab) onClosePluginSettings()
                        onTabSelected(index)
                    }, { Icon(icon, label) }, label = { Text(label, fontSize = 12.sp) })
                }
            }
        }, containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        when (currentTab) {
            0 -> GlobalRulesPage(padding)
            1 -> RulesPage(padding, repository, snapshot.subscriptions, snapshot.migrationWarnings, onRefresh)
            2 -> AppRulesPage(padding, filtered, search, { search = it },
                { search = "" }, { focus.clearFocus() }, onOpenAppDetail, repository, snapshot.pluginCount,
                refreshing = state.refreshing, onRefresh = onPullRefresh)
            3 -> PluginsPage(padding, pluginViewModel, pluginState, pluginSettingsOpen,
                onPluginDetailVisibilityChanged, onClosePluginSettings,
                onImport = launchPluginImport)
            4 -> AboutPage(padding, repository, snapshot.appVersion,
                snapshot.globalConfig, onSdkToggle, onCheckUpdate, checkingUpdate,
                state.saving, onDataRestored = onRefresh)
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
