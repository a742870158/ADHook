package com.adhook.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.config.model.Subscription
import com.adhook.ui.ImportExportHelper
import com.adhook.ui.components.*
import com.adhook.ui.data.*
import kotlinx.coroutines.launch

/**
 * Tab 0: 规则中心（整合本地拾取规则概览、远程订阅规则与内置通用联盟规则）。
 */
@Composable
fun RulesPage(
    paddingValues: PaddingValues,
    repository: ConsoleRepository,
    subscriptions: List<Subscription>,
    migrationWarnings: List<String>,
    onImportLocalRules: () -> Unit,
    onExportLocalRules: () -> Unit,
    onShowMessage: (String) -> Unit,
    onRefreshNeeded: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val localSub = remember(subscriptions) {
        subscriptions.firstOrNull { it.isLocal }
    }
    val remoteSubs = remember(subscriptions) {
        subscriptions.filter { !it.isLocal }
    }

    var showAddRemoteDialog by remember { mutableStateOf(false) }
    var inputRemoteUrl by remember { mutableStateOf("") }
    var isRemoteUpdating by remember { mutableStateOf(false) }
    var subToDelete by remember { mutableStateOf<Subscription?>(null) }

    // 1. 添加 ADHook 远程规则弹窗
    if (showAddRemoteDialog) {
        AlertDialog(
            onDismissRequest = { showAddRemoteDialog = false },
            title = { Text("添加 ADHook 远程规则") },
            text = {
                Column {
                    Text(
                        text = "输入用户分享或社区维护的规则 JSON 直链地址（如 GitHub/Gitee Raw）：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = inputRemoteUrl,
                        onValueChange = { inputRemoteUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("https://raw.githubusercontent.com/.../rules.json", fontSize = 12.sp) },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = {
                                inputRemoteUrl = ImportExportHelper.getFromClipboard(context)
                            }) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = "粘贴",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = inputRemoteUrl.isNotBlank(),
                    onClick = {
                        if (inputRemoteUrl.isNotBlank()) {
                            showAddRemoteDialog = false
                            isRemoteUpdating = true
                            coroutineScope.launch {
                                val res = repository.updateSubscription(inputRemoteUrl.trim())
                                isRemoteUpdating = false
                                if (res.isSuccess) {
                                    onShowMessage("远程规则拉取并装载成功")
                                    onRefreshNeeded()
                                    inputRemoteUrl = ""
                                } else {
                                    onShowMessage("拉取失败: ${res.exceptionOrNull()?.message ?: "未知错误"}")
                                }
                            }
                        }
                    }
                ) {
                    Text("下载并导入")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddRemoteDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    // 2. 删除 ADHook 远程订阅二次确认弹窗
    subToDelete?.let { sub ->
        AlertDialog(
            onDismissRequest = { subToDelete = null },
            title = { Text("删除规则订阅") },
            text = { Text("确定要删除「${sub.name}」吗？相关自定义规则将一并移除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        subToDelete = null
                        coroutineScope.launch {
                            val deleted = repository.deleteSubscription(sub.id)
                            onRefreshNeeded()
                            onShowMessage(if (deleted) "已删除订阅「${sub.name}」" else "删除订阅失败，请重试")
                        }
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { subToDelete = null }) {
                    Text("取消")
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(horizontal = AdSpacing.PageHorizontal),
        contentPadding = AdSpacing.PageContentPadding
    ) {
        if (migrationWarnings.isNotEmpty()) {
            item {
                AdCard(modifier = Modifier.padding(bottom = AdSpacing.SectionTop)) {
                    Text("历史规则需要确认", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(migrationWarnings.take(8).joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("请在对应应用详情页核对旧本地规则：不需要则删除，需要则保留；远程规则使用独立身份。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // 本地自定义规则概览与显式导入/导出操作
        item {
            val localAppCount = localSub?.totalAppsCount ?: 0
            val localRuleCount = localSub?.totalRulesCount ?: 0
            AdSectionHeader(
                title = "本地拾取规则",
                isFirst = true,
                trailingText = if (localRuleCount > 0) "$localAppCount 个应用 · $localRuleCount 条" else "本机录入"
            )
            AdCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AdIconBox(icon = Icons.Default.FilterCenterFocus)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (localRuleCount > 0) "已保存 $localRuleCount 条拾取规则" else "暂无本地拾取规则",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (localRuleCount > 0) {
                                "涵盖 $localAppCount 个应用；可在「应用」详情逐条编辑，或导出 JSON 备份分享。"
                            } else {
                                "在「应用」页打开目标应用悬浮拾取器即可录入，也可直接导入规则 JSON。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onImportLocalRules,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("导入规则")
                    }
                    OutlinedButton(
                        onClick = onExportLocalRules,
                        enabled = localRuleCount > 0,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("导出规则")
                    }
                }
            }
        }

        // 远程规则订阅分组
        item {
            AdSectionHeader(
                title = "ADHook 远程订阅",
                trailingContent = {
                    AdHeaderIconButton(onClick = { showAddRemoteDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "添加远程规则",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    AdHeaderIconButton(
                        enabled = !isRemoteUpdating && remoteSubs.isNotEmpty(),
                        onClick = {
                            if (!isRemoteUpdating) {
                                isRemoteUpdating = true
                                coroutineScope.launch {
                                    var successCount = 0
                                    var failureCount = 0
                                    try {
                                        for (s in remoteSubs) {
                                            if (s.updateUrl.isNotBlank()) {
                                                if (repository.updateSubscription(s.updateUrl).isSuccess) {
                                                    successCount++
                                                } else {
                                                    failureCount++
                                                }
                                            }
                                        }
                                    } finally {
                                        isRemoteUpdating = false
                                    }
                                    onRefreshNeeded()
                                    val resultText = if (failureCount == 0) {
                                        "远程规则已全部更新（成功 $successCount 个）"
                                    } else {
                                        "远程规则更新完成：成功 $successCount 个，失败 $failureCount 个"
                                    }
                                    onShowMessage(resultText)
                                }
                            }
                        }
                    ) {
                        if (isRemoteUpdating) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "刷新远程规则",
                                tint = if (remoteSubs.isNotEmpty()) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            )
        }

        if (remoteSubs.isEmpty()) {
            item {
                AdCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudQueue,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "还没有远程规则订阅",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "添加社区维护的规则 JSON 直链后，可在这里统一同步、启用或左滑删除。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(onClick = { showAddRemoteDialog = true }) {
                            Text("添加远程规则")
                        }
                    }
                }
            }
        } else {
            itemsIndexed(
                items = remoteSubs,
                key = { _, sub -> "${sub.isLocal}:${sub.id}:${sub.updateUrl}" }
            ) { index, sub ->
                Box(
                    modifier = if (index == 0) Modifier else Modifier.padding(top = AdSpacing.CardGap)
                ) {
                    SwipeToRevealContainer(
                        onDelete = { subToDelete = sub }
                    ) {
                        SubscriptionItemCard(
                            sub = sub,
                            onToggleEnabled = { enabled ->
                                coroutineScope.launch {
                                    if (!repository.setSubscriptionEnabled(sub.id, enabled)) {
                                        onShowMessage("订阅开关保存失败，请重试")
                                    }
                                    onRefreshNeeded()
                                }
                            },
                            onDeleteClick = { subToDelete = sub }
                        )
                    }
                }
            }
        }

        // 内置通用联盟规则（原「全局」Tab 合并至此）
        item {
            AdSectionHeader(
                title = "内置通用联盟断源",
                trailingText = "作用域内自动生效"
            )
            GlobalPolicyCard()
        }

        // 规则使用说明
        item {
            AdSectionHeader(title = "规则使用说明")
            RuleGuideCard()
        }
    }
}

/**
 * 规则使用说明卡片：简述拾取器规则的来源、作用、使用方式及与插件的能力边界。
 */
@Composable
private fun RuleGuideCard() {
    val leadStyle = SpanStyle(
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurface
    )
    val bodyStyle = MaterialTheme.typography.bodySmall
    val bodyColor = MaterialTheme.colorScheme.onSurfaceVariant

    AdCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = buildAnnotatedString {
                    withStyle(leadStyle) { append("• 什么是规则：") }
                    append("这里的规则指拾取器规则，除本机录入外，支持导入他人导出的 JSON 文件，也可直接通过网址添加远程订阅。")
                },
                style = bodyStyle,
                color = bodyColor,
                lineHeight = 20.sp
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(leadStyle) { append("• 规则的作用：") }
                    },
                    style = bodyStyle,
                    color = bodyColor,
                    lineHeight = 20.sp
                )
                Text(
                    text = buildAnnotatedString {
                        withStyle(leadStyle) { append("1. 自定义隐藏：") }
                        append("由你自行定义广告或干扰项，页面中不想看到的内容都可以通过拾取器隐藏。")
                    },
                    modifier = Modifier.padding(start = 12.dp),
                    style = bodyStyle,
                    color = bodyColor,
                    lineHeight = 20.sp
                )
                Text(
                    text = buildAnnotatedString {
                        withStyle(leadStyle) { append("2. 补充插件覆盖：") }
                        append("作为插件的额外补充，用于处理插件尚未涵盖的广告或界面元素。")
                    },
                    modifier = Modifier.padding(start = 12.dp),
                    style = bodyStyle,
                    color = bodyColor,
                    lineHeight = 20.sp
                )
            }
            Text(
                text = buildAnnotatedString {
                    withStyle(leadStyle) { append("• 如何使用拾取器：") }
                    append("在「应用」页进入目标应用详情并开启拾取器，再打开对应 App 即可进行拾取操作。")
                },
                style = bodyStyle,
                color = bodyColor,
                lineHeight = 20.sp
            )
            Text(
                text = buildAnnotatedString {
                    withStyle(leadStyle) { append("• 更高阶的 Hook：") }
                    append("拾取器规则侧重于界面元素隐藏；如需更深度的拦截或高阶 Hook 能力，请前往「插件」页安装并使用对应插件。")
                },
                style = bodyStyle,
                color = bodyColor,
                lineHeight = 20.sp
            )
        }
    }
}

/**
 * 订阅项卡片：基于 Material 3 [ListItem] 呈现标题、规则统计、订阅地址与操作控件。
 */
@Composable
fun SubscriptionItemCard(
    sub: Subscription,
    onToggleEnabled: (Boolean) -> Unit,
    onDeleteClick: () -> Unit
) {
    AdCard(contentPadding = PaddingValues(vertical = 4.dp)) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(
                    text = sub.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            supportingContent = {
                Column {
                    val desc = buildString {
                        if (sub.author.isNotBlank()) append("${sub.author} · ")
                        append("涵盖 ${sub.totalAppsCount} 个应用 · 共 ${sub.totalRulesCount} 条规则")
                    }
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (sub.updateUrl.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = sub.updateUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDeleteClick) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "删除订阅",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = sub.isEnabled,
                        onCheckedChange = onToggleEnabled
                    )
                }
            }
        )
    }
}
