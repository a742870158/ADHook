package com.adhook.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.config.model.CustomRule
import com.adhook.config.model.RuleAnchors
import com.adhook.config.subscription.SubscriptionManager
import com.adhook.ui.components.*
import com.adhook.ui.data.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    snapshot: AppDetailSnapshot,
    loading: Boolean,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenHostApp: () -> Unit,
    onOpenAppSystemSettings: () -> Unit,
    onOpenPluginDetail: (String) -> Unit,
    onInspector: (Boolean) -> Unit,
    onFeature: (String, Boolean) -> Unit,
    onRule: (String, Boolean) -> Unit,
    onUpdateRule: (String, String, String, Int, String, String, Int) -> Unit,
    onDelete: (String) -> Unit
) {
    val config = snapshot.config
    var menuExpanded by remember { mutableStateOf(false) }
    var ruleToDelete by remember { mutableStateOf<CustomRule?>(null) }
    var editingRule by remember { mutableStateOf<CustomRule?>(null) }

    ruleToDelete?.let { rule ->
        AlertDialog(
            onDismissRequest = { ruleToDelete = null },
            title = { Text("删除自定义规则") },
            text = {
                Text("确定删除「${rule.name?.takeIf { it.isNotBlank() } ?: "自定义规则"}」吗？已折叠的目标界面需重启目标应用恢复。")
            },
            confirmButton = {
                TextButton(onClick = {
                    val targetId = rule.id
                    ruleToDelete = null
                    editingRule = null
                    onDelete(targetId)
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { ruleToDelete = null }) {
                    Text("取消")
                }
            }
        )
    }

    editingRule?.let { rule ->
        CustomRuleDetailDialog(
            rule = rule,
            hitCount = snapshot.stats?.hitCounts?.get(rule.id) ?: 0,
            onDismiss = { editingRule = null },
            onSave = { name, targetValue, parentDepth, parentResId, activityFilter, maxTextLength ->
                editingRule = null
                onUpdateRule(rule.id, name, targetValue, parentDepth, parentResId, activityFilter, maxTextLength)
            },
            onRequestDelete = { ruleToDelete = rule }
        )
    }

    val showStatusWarning = !loading && hasModuleStatusWarning(
        serviceAvailable = snapshot.serviceAvailable,
        configPublication = snapshot.remotePublication,
        installedPluginCount = if (snapshot.plugin != null) 1 else 0
    )

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            snapshot.appName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            snapshot.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    if (loading) {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    }
                    IconButton(onClick = onOpenHostApp) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "打开目标应用")
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("系统应用信息（强退重开）") },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenAppSystemSettings()
                                }
                            )
                            snapshot.plugin?.let { plugin ->
                                DropdownMenuItem(
                                    text = { Text("查看插件说明") },
                                    leadingIcon = { Icon(Icons.Default.Extension, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onOpenPluginDetail(plugin.id)
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = AdSpacing.PageHorizontal),
            contentPadding = AdSpacing.PageContentPadding
        ) {
            if (showStatusWarning) {
                item {
                    AdModuleStatusCard(
                        serviceAvailable = snapshot.serviceAvailable,
                        configPublication = snapshot.remotePublication,
                        installedPluginCount = if (snapshot.plugin != null) 1 else 0,
                        compactOnlyOnWarning = true,
                        modifier = Modifier.padding(bottom = AdSpacing.CardGap)
                    )
                }
            }

            item {
                AdCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                    AdSwitchRow(
                        title = "悬浮窗元素拾取器",
                        subtitle = if (config.isInspectorEnabled) {
                            "已开启 · 打开目标应用右侧将显示拾取悬浮球"
                        } else {
                            "未开启 · 开启后可在目标界面点选广告生成屏蔽规则"
                        },
                        icon = Icons.Default.FilterCenterFocus,
                        checked = config.isInspectorEnabled,
                        onCheckedChange = onInspector
                    )
                }
            }

            if (snapshot.features.isNotEmpty()) {
                val nativeHits = snapshot.features.sumOf { snapshot.stats?.hitCounts?.get(it.id) ?: 0 }
                item {
                    AdSectionHeader(
                        title = if (snapshot.plugin != null) "插件特性方案" else "特性方案",
                        trailingContent = {
                            Text(
                                text = if (nativeHits > 0) "${snapshot.features.size} 项 · 已拦截 $nativeHits"
                                else "${snapshot.features.size} 项规则",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            snapshot.plugin?.let { plugin ->
                                AssistChip(
                                    onClick = { onOpenPluginDetail(plugin.id) },
                                    modifier = Modifier.height(28.dp),
                                    label = { Text("插件说明", fontSize = 12.sp) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Extension,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    )
                }
                item {
                    AdCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                        snapshot.features.forEachIndexed { index, feature ->
                            val enabled = com.adhook.core.FeatureGuard.configuredEnabled(
                                config, snapshot.packageName, feature.id, false
                            )
                            val hits = snapshot.stats?.hitCounts?.get(feature.id)
                            val mount = snapshot.stats?.featureStates?.get(feature.id)
                            val badge = featureBadge(enabled, hits, mount, feature.isImplemented)
                            AdSwitchRow(
                                title = feature.name ?: feature.id,
                                subtitle = feature.description,
                                checked = enabled && feature.isImplemented,
                                enabled = feature.isImplemented,
                                badgeText = badge?.text,
                                badgeContainerColor = when {
                                    badge?.error == true -> MaterialTheme.colorScheme.errorContainer
                                    badge?.active == true -> null
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                },
                                badgeTextColor = when {
                                    badge?.error == true -> MaterialTheme.colorScheme.error
                                    badge?.active == true -> null
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                onCheckedChange = { onFeature(feature.id, it) }
                            )
                            if (index < snapshot.features.lastIndex) {
                                HorizontalDivider(
                                    Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                        }
                    }
                }
            } else {
                item {
                    AdSectionHeader(
                        title = if (snapshot.plugin != null) "插件未声明功能开关" else "通用广告拦截已就绪",
                        trailingContent = snapshot.plugin?.let { plugin ->
                            {
                                AssistChip(
                                    onClick = { onOpenPluginDetail(plugin.id) },
                                    modifier = Modifier.height(28.dp),
                                    label = { Text("插件说明", fontSize = 12.sp) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Extension,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    )
                }
                item {
                    AdCard {
                        Text(
                            if (snapshot.plugin != null) {
                                "该插件未在清单中声明独立功能项；插件加载后仍按通用 SDK 断源、拾取规则与订阅规则运行。"
                            } else {
                                "LSPosed 作用域内默认执行通用 SDK 断源与折叠；拾取器规则可直接保存。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            snapshot.stats?.hitCounts?.get("sdk-block")?.let { sharedHits ->
                item {
                    AdCard(modifier = Modifier.padding(top = AdSpacing.CardGap)) {
                        Text("通用广告 SDK · 已拦截 $sharedHits", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "独立通用层的命中记录；作用域内默认执行，不计入某个专有开关。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val hitCounts = snapshot.stats?.hitCounts
            ruleGroup(
                title = "拾取生成的自定义规则",
                rules = config.pickerRules,
                hitCounts = hitCounts,
                emptyText = "暂无手动拾取规则；开启拾取器后可在目标应用录入，录入后支持点击卡片微调。",
                onRule = onRule,
                onSelectRule = { editingRule = it },
                onRequestDelete = { ruleToDelete = it }
            )
            ruleGroup(
                title = "ADHook 远程订阅规则",
                rules = config.remoteRules,
                hitCounts = hitCounts,
                emptyText = "暂无启用的远程订阅规则。",
                onRule = onRule,
                onSelectRule = { editingRule = it },
                onRequestDelete = { ruleToDelete = it }
            )
        }
    }
}

private fun LazyListScope.ruleGroup(
    title: String,
    rules: List<CustomRule>,
    hitCounts: Map<String, Int>?,
    emptyText: String,
    onRule: (String, Boolean) -> Unit,
    onSelectRule: (CustomRule) -> Unit,
    onRequestDelete: (CustomRule) -> Unit
) {
    val groupHits = rules.sumOf { hitCounts?.get(it.id) ?: 0 }
    val trailing = when {
        rules.isEmpty() -> null
        groupHits > 0 -> "${rules.size} 条规则 · 已拦截 $groupHits"
        else -> "${rules.size} 条规则"
    }
    item { AdSectionHeader(title = title, trailingText = trailing) }
    if (rules.isEmpty()) {
        item {
            AdCard {
                Text(
                    emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else {
        itemsIndexed(rules, key = { _, rule -> "$title:${rule.id}" }) { index, rule ->
            val ruleHits = hitCounts?.get(rule.id) ?: 0
            Box(modifier = if (index == 0) Modifier else Modifier.padding(top = AdSpacing.CardGap)) {
                SwipeToRevealRuleItem(
                    rule = rule,
                    onCheckedChange = { onRule(rule.id, it) },
                    onDelete = { onRequestDelete(rule) },
                    hitCount = ruleHits,
                    onClick = { onSelectRule(rule) }
                )
            }
        }
    }
}

/**
 * 自定义规则详情与编辑对话框：
 * - 本地拾取规则支持编辑名称、匹配值、折叠层级、父容器资源 ID、限定 Activity 与最大文本长度；
 * - 远程订阅规则只读展示完整匹配特征，避免破坏上游身份对账。
 */
@Composable
private fun CustomRuleDetailDialog(
    rule: CustomRule,
    hitCount: Int,
    onDismiss: () -> Unit,
    onSave: (String, String, Int, String, String, Int) -> Unit,
    onRequestDelete: () -> Unit
) {
    val editable = (rule.source == null || rule.source == CustomRule.SOURCE_PICKER)
        && rule.ruleNamespace.isEmpty()
    var name by remember(rule.id) { mutableStateOf(rule.name.orEmpty()) }
    var targetValue by remember(rule.id) { mutableStateOf(rule.targetValue.orEmpty()) }
    var depthMode by remember(rule.id) {
        mutableIntStateOf(
            when {
                rule.parentDepth == CustomRule.PARENT_DEPTH_AUTO_ITEM -> 1
                rule.parentDepth > 0 -> 2
                else -> 0
            }
        )
    }
    var customDepthText by remember(rule.id) {
        mutableStateOf(if (rule.parentDepth > 0) rule.parentDepth.toString() else "1")
    }
    var parentResId by remember(rule.id) { mutableStateOf(RuleAnchors.getParentResId(rule)) }
    var activityFilter by remember(rule.id) { mutableStateOf(rule.activityFilter.orEmpty()) }
    var maxTextLengthText by remember(rule.id) {
        mutableStateOf(if (rule.maxTextLength > 0) rule.maxTextLength.toString() else "")
    }

    val parsedDepth = when (depthMode) {
        1 -> CustomRule.PARENT_DEPTH_AUTO_ITEM
        2 -> customDepthText.toIntOrNull()?.coerceIn(1, 100)
        else -> CustomRule.PARENT_DEPTH_SELF
    }
    val parsedMaxLen = if (maxTextLengthText.isBlank()) 0 else maxTextLengthText.toIntOrNull()
    val trimmedParentResId = parentResId.trim()
    val invalidParentResId = trimmedParentResId.isNotEmpty()
        && !SubscriptionManager.PICKER_PARENT_RES_ID_PATTERN.matches(trimmedParentResId)
    val dangerousClass = rule.type == CustomRule.TYPE_CLASS_NAME
        && targetValue.trim() in SubscriptionManager.DANGEROUS_GENERIC_CLASSES
    val valid = targetValue.trim().isNotEmpty()
        && targetValue.trim().length <= 2000
        && name.trim().length <= 200
        && activityFilter.trim().length <= 512
        && !invalidParentResId
        && parsedDepth != null
        && parsedMaxLen != null && parsedMaxLen in 0..2000
        && !dangerousClass

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (editable) "编辑拾取规则" else "规则详情")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val typeName = when (rule.type) {
                    CustomRule.TYPE_TEXT -> "文本匹配 (text)"
                    CustomRule.TYPE_CLASS_NAME -> "控件类名 (class_name)"
                    else -> "资源 ID (res_id)"
                }
                Text(
                    text = buildString {
                        append("类型：$typeName")
                        append(if (editable) " · 本机拾取" else " · 远程订阅")
                        if (hitCount > 0) append(" · 已拦截 $hitCount")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                if (editable) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(200) },
                        label = { Text("规则名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = targetValue,
                        onValueChange = { targetValue = it.take(2000) },
                        label = { Text("匹配目标值") },
                        isError = targetValue.isBlank() || dangerousClass,
                        supportingText = if (dangerousClass) {
                            { Text("禁止使用通用布局容器类名，以免大面积误折叠") }
                        } else null,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "折叠目标范围",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AdSegmentedTabs(
                        items = listOf("仅自身", "整行条目", "指定层数"),
                        selectedIndex = depthMode,
                        onSelected = { depthMode = it }
                    )
                    if (depthMode == 2) {
                        OutlinedTextField(
                            value = customDepthText,
                            onValueChange = { input -> customDepthText = input.filter { it.isDigit() }.take(3) },
                            label = { Text("向上回溯父级层数 (1-100)") },
                            singleLine = true,
                            isError = parsedDepth == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = parentResId,
                        onValueChange = { parentResId = it.take(128) },
                        label = { Text("父容器资源 ID（可选）") },
                        placeholder = { Text("例如 ad_container 或 com.app:id/ad_container") },
                        singleLine = true,
                        isError = invalidParentResId,
                        supportingText = if (invalidParentResId) {
                            { Text("仅允许字母、数字及 _ . : / -，最长 128 字符") }
                        } else null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = activityFilter,
                        onValueChange = { activityFilter = it.take(512) },
                        label = { Text("限定 Activity（可选，逗号分隔）") },
                        placeholder = { Text("例如 MainActivity") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (rule.type == CustomRule.TYPE_TEXT) {
                        OutlinedTextField(
                            value = maxTextLengthText,
                            onValueChange = { input -> maxTextLengthText = input.filter { it.isDigit() }.take(4) },
                            label = { Text("最大文本长度（可选，防误伤长正文）") },
                            placeholder = { Text("留空或 0 表示不限制") },
                            singleLine = true,
                            isError = parsedMaxLen == null || parsedMaxLen > 2000,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    Text(
                        text = "名称：${rule.name.orEmpty()}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "匹配值：${rule.targetValue.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val scopeLabel = when {
                        rule.parentDepth == CustomRule.PARENT_DEPTH_AUTO_ITEM -> "整行列表条目"
                        rule.parentDepth > 0 -> "向上回溯 ${rule.parentDepth} 层"
                        else -> "仅命中控件自身"
                    }
                    Text(
                        text = "折叠范围：$scopeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "父容器资源 ID：${RuleAnchors.getParentResId(rule).ifBlank { "不限制" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!rule.activityFilter.isNullOrBlank()) {
                        Text(
                            text = "限定 Activity：${rule.activityFilter}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "远程订阅规则由上游维护，支持在列表中独立开关或移除。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                TextButton(
                    onClick = onRequestDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("删除此条规则")
                }
            }
        },
        confirmButton = {
            if (editable) {
                Button(
                    enabled = valid,
                    onClick = {
                        onSave(
                            name,
                            targetValue,
                            parsedDepth ?: 0,
                            parentResId,
                            activityFilter,
                            parsedMaxLen ?: 0
                        )
                    }
                ) {
                    Text("保存修改")
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        },
        dismissButton = if (editable) {
            {
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
            }
        } else null
    )
}
