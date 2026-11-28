package com.adhook.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.R
import com.adhook.config.backup.BackupManager
import com.adhook.config.model.GlobalConfig
import com.adhook.ui.components.*
import com.adhook.ui.data.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 待恢复备份数据承载体
 */
private data class PendingRestore(
    val jsonStr: String,
    val summary: BackupManager.BackupSummary
)

/**
 * Tab 4: 关于页面
 */
@Composable
fun AboutPage(
    paddingValues: PaddingValues,
    repository: ConsoleRepository,
    appVersion: String,
    globalConfig: GlobalConfig,
    onSdkToggle: (String, Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    checkingUpdate: Boolean,
    saving: Boolean = false,
    onDataRestored: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isBackingUp by remember { mutableStateOf(false) }
    var isRestoring by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<PendingRestore?>(null) }
    var restoreWarnings by remember { mutableStateOf<List<String>>(emptyList()) }

    val restoreFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val backup = repository.readBackup(uri)
                if (backup != null) pendingRestore = PendingRestore(backup.first, backup.second)
                else Toast.makeText(context, "文件为空、无法读取或不是兼容的 ADHook 全量备份", Toast.LENGTH_LONG).show()
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(id = R.drawable.app_logo),
                        contentDescription = "ADHook Logo",
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "ADHook",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "通用广告拦截与规则中心",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            AdSectionHeader(title = "交流与开源")
            AdCard {
                AboutActionRow(
                    title = "Telegram 交流群",
                    subtitle = "t.me/ADHook (点击直接跳转)",
                    badgeText = "加入",
                    onClick = { openTelegramGroup(context) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                AboutActionRow(
                    title = "GitHub 开源仓库",
                    subtitle = "a742870158/ADHook",
                    badgeText = "访问",
                    onClick = { openBrowser(context, "https://github.com/a742870158/ADHook") }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                AboutActionRow(
                    title = "检测更新",
                    subtitle = "当前版本: v$appVersion",
                    badgeText = if (checkingUpdate) "检查中..." else "检查更新",
                    enabled = !checkingUpdate,
                    onClick = onCheckUpdate
                )
            }
        }

        item {
            AdSectionHeader(title = "应用与后台", trailingText = "Toast · 近期任务")
            AdCard {
                AdSwitchRow(
                    title = "规则触发 Toast 提示",
                    subtitle = "命中 Hook 规则时弹出系统 Toast 提示（同一应用 2 秒内冷却防刷屏）。",
                    checked = globalConfig.isRuleToastEnabled,
                    enabled = !saving,
                    onCheckedChange = { onSdkToggle("rule_toast", it) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                AdSwitchRow(
                    title = "在近期任务中隐藏",
                    subtitle = "开启后 ADHook 不在系统近期任务列表中显示，可随时关闭恢复显示。",
                    checked = globalConfig.isExcludeFromRecents,
                    enabled = !saving,
                    onCheckedChange = { onSdkToggle("exclude_from_recents", it) }
                )
            }
        }

        item {
            AdSectionHeader(title = "配置备份与恢复")
            AdCard {
                AboutActionRow(
                    title = "备份全部配置",
                    subtitle = "导出订阅、本地规则、全局与单应用设置、插件市场源与已装插件记录至 Download/ADHook",
                    badgeText = if (isBackingUp) "备份中..." else "备份",
                    enabled = !isBackingUp,
                    onClick = {
                        if (isBackingUp) return@AboutActionRow
                        isBackingUp = true
                        Toast.makeText(context, "正在导出全量配置...", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            val path = repository.exportBackup()
                            isBackingUp = false
                            if (path != null) {
                                Toast.makeText(context, "✅ 配置已备份至:\n$path", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "❌ 备份失败，请检查存储写入权限", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                AboutActionRow(
                    title = "从备份恢复",
                    subtitle = "选择 adhook_backup_*.json 恢复配置；插件二进制与发布者信任不随备份迁移",
                    badgeText = if (isRestoring) "恢复中..." else "恢复",
                    enabled = !isRestoring,
                    onClick = {
                        if (isRestoring) return@AboutActionRow
                        restoreFilePickerLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                    }
                )
            }
        }

        item {
            AdSectionHeader(title = "使用说明")
            AdCard {
                Text(
                    text = "1. 在 LSPosed 中启用 ADHook 模块，只勾选需要注入的应用作用域；敏感应用建议不勾选。\n" +
                        "2. 作用域内默认执行通用 SDK 断源与规则折叠，不需要逐个应用打开 Hook 总开关。\n" +
                        "3. 在「插件」页从市场镜像或本地 zip 安装插件：安装即默认启用，插件声明的功能规则默认关闭，需在应用详情逐个开启。\n" +
                        "4. 在「规则」页添加远程规则订阅，或从顶部 logo 行导入/导出本地规则 JSON；规则按身份同步，不覆盖逐条偏好。\n" +
                        "5. 在「应用」页搜索并进入详情，管理插件功能、拾取规则与订阅规则，也可开启拾取器录入新规则。\n" +
                        "6. 「关于」页可备份与恢复配置；插件二进制、发布者信任与宿主授权不随备份迁移，换机后需重新安装插件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 20.sp
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    // 备份恢复确认弹窗
    if (pendingRestore != null) {
        val restoreItem = pendingRestore!!
        val sum = restoreItem.summary
        val timeStr = if (sum.createdAt > 0) {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(sum.createdAt))
        } else {
            "未知"
        }
        AlertDialog(
            onDismissRequest = {
                if (!isRestoring) pendingRestore = null
            },
            icon = {
                Icon(
                    imageVector = Icons.Default.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = "确认恢复配置备份？",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "备份详情：",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "• 备份时间: $timeStr\n" +
                            "• 应用版本: v${sum.appVersion}\n" +
                            "• 托管应用: ${sum.appCount} 个\n" +
                            "• 自定义规则: ${sum.customRuleCount} 条\n" +
                            "• 规则订阅: ${sum.subscriptionCount} 个\n" +
                            "• 插件来源: ${sum.pluginSourceCount} 个\n" +
                            "• 已装插件记录: ${sum.installedPluginCount} 个",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    Spacer(modifier = Modifier.height(10.dp))
                    if (sum.warnings.isNotEmpty()) {
                        Text(
                            text = sum.warnings.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    Text(
                        text = "⚠️ 恢复操作将完全覆盖当前的全局开关、应用规则与订阅源，并合并插件来源与已装插件记录。\n" +
                            "系统会在覆盖前自动为当前数据创建快照保护。\n" +
                            "插件二进制、发布者信任与宿主授权不在备份内：换机后缺失的插件需重新安装。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val currentPending = pendingRestore ?: return@Button
                        isRestoring = true
                        scope.launch {
                            val result = repository.restoreBackup(currentPending.jsonStr)
                            isRestoring = false
                            pendingRestore = null
                            result.onSuccess { restored ->
                                restoreWarnings = restored.warnings
                                Toast.makeText(
                                    context,
                                    "✅ 配置已恢复：${restored.appCount} 个应用、${restored.customRuleCount} 条规则、" +
                                        "${restored.subscriptionCount} 个订阅" +
                                        buildString {
                                            if (restored.pluginSourceCount > 0) append("、${restored.pluginSourceCount} 个插件来源")
                                            if (restored.installedPluginCount > 0) append("、${restored.installedPluginCount} 个已装插件记录")
                                            if (restored.pendingPluginReinstall > 0) append("；${restored.pendingPluginReinstall} 个插件需重新安装")
                                        },
                                    Toast.LENGTH_LONG
                                ).show()
                                onDataRestored()
                            }.onFailure { error ->
                                Toast.makeText(context, "❌ 恢复失败: ${error.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    enabled = !isRestoring
                ) {
                    Text(if (isRestoring) "恢复中..." else "确认覆盖恢复")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRestore = null },
                    enabled = !isRestoring
                ) {
                    Text("取消")
                }
            }
        )
    }

    if (restoreWarnings.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { restoreWarnings = emptyList() },
            title = { Text("配置已恢复，请注意") },
            text = {
                Text(
                    text = restoreWarnings.joinToString("\n"),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { restoreWarnings = emptyList() }) { Text("知道了") }
            }
        )
    }
}

@Composable
fun AboutActionRow(
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (badgeText != null) {
            AdBadge(
                text = badgeText,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                textColor = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp)
        )
    }
}

private fun openTelegramGroup(context: Context) {
    val tgUrl = "https://t.me/ADHook"
    var opened = false
    try {
        val tgIntent = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=ADHook")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(tgIntent)
        opened = true
    } catch (_: Throwable) {}

    if (!opened) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(tgUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            opened = true
        } catch (_: Throwable) {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("tg_group", tgUrl))
                Toast.makeText(context, "已复制 Telegram 群链接: $tgUrl", Toast.LENGTH_LONG).show()
            } catch (_: Throwable) {
                Toast.makeText(context, "Telegram: $tgUrl", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
