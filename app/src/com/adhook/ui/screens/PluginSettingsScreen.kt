package com.adhook.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adhook.ui.components.*
import com.adhook.ui.data.*

/**
 * 插件设置子页：开发者模式与市场镜像源。顶部返回与标题由外壳官方 TopAppBar 承载。
 */
@Composable
fun PluginSettingsScreen(
    modifier: Modifier = Modifier,
    developerMode: Boolean,
    adbInstallEnabled: Boolean,
    busy: Boolean,
    refreshing: Boolean,
    sources: List<MarketSourceUi>,
    onSetDeveloperMode: (Boolean) -> Unit,
    onSetAdbInstallEnabled: (Boolean) -> Unit,
    onAddSource: (String, String) -> Unit,
    onRemoveSource: (Long) -> Unit,
    onSetSourceEnabled: (Long, Boolean) -> Unit,
    onRefreshSource: (Long) -> Unit
) {
    var showAddSource by remember { mutableStateOf(false) }
    var sourceToDelete by remember { mutableStateOf<MarketSourceUi?>(null) }

    if (showAddSource) {
        AddSourceDialog(
            busy = busy,
            onDismiss = { showAddSource = false },
            onConfirm = { url, name ->
                showAddSource = false
                onAddSource(url, name)
            }
        )
    }
    sourceToDelete?.let { source ->
        AlertDialog(
            onDismissRequest = { sourceToDelete = null },
            title = { Text("删除市场镜像源") },
            text = {
                Text("确定删除「${source.name}」吗？已安装插件与规则不受影响，该来源的本地缓存索引会一并清除。")
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        sourceToDelete = null
                        onRemoveSource(source.id)
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { sourceToDelete = null }) { Text("取消") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = AdSpacing.PageHorizontal),
        contentPadding = AdSpacing.PageContentPadding
    ) {
        item {
            AdSectionHeader(title = "开发者选项", isFirst = true)
            AdCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                AdSwitchRow(
                    title = "开发者模式",
                    subtitle = "允许导入本地未签名插件，并解锁本地调试选项；市场安装始终要求签名。",
                    checked = developerMode,
                    onCheckedChange = onSetDeveloperMode,
                    enabled = !busy
                )
                if (developerMode) {
                    Text(
                        "已开启：未签名插件无法验证发布者身份，仅用于本地测试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    )
                    AdSwitchRow(
                        title = "允许 ADB 推包安装",
                        subtitle = "仅允许通过 ADB 更新已安装且同一签名的插件（支持同版本号覆盖）；首次安装仍须手动导入。",
                        checked = adbInstallEnabled,
                        onCheckedChange = onSetAdbInstallEnabled,
                        enabled = !busy
                    )
                    if (adbInstallEnabled) {
                        Text(
                            "已开启：仅接受 ADB Shell / Root 调用，拒绝未安装插件、未签名包及不同签名更新。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                        )
                    }
                }
            }
        }

        item {
            AdSectionHeader(
                title = "市场镜像源",
                trailingContent = {
                    if (sources.isNotEmpty()) {
                        Text(
                            "${sources.count { it.enabled }}/${sources.size} 启用",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AdHeaderIconButton(onClick = { showAddSource = true }, enabled = !busy) {
                        Icon(
                            Icons.Default.Add,
                            "添加镜像源",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        }
        if (sources.isEmpty()) {
            item {
                AdCard {
                    Text("尚未添加市场镜像源", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "添加 http/https 索引地址后即可在市场页浏览并安装插件；不联网时也可以直接导入本地 zip。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { showAddSource = true }, enabled = !busy) {
                        Text("添加镜像源")
                    }
                }
            }
        } else {
            itemsIndexed(sources, key = { _, source -> "source-${source.id}" }) { index, source ->
                MarketSourceCard(
                    source = source,
                    busy = busy,
                    refreshing = refreshing,
                    modifier = if (index == 0) Modifier else Modifier.padding(top = AdSpacing.CardGap),
                    onToggle = { onSetSourceEnabled(source.id, it) },
                    onRefresh = { onRefreshSource(source.id) },
                    onDelete = { sourceToDelete = source }
                )
            }
        }
    }
}

@Composable
private fun MarketSourceCard(
    source: MarketSourceUi,
    busy: Boolean,
    refreshing: Boolean,
    onToggle: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    AdCard(modifier = modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AdIconBox(icon = Icons.Default.Storefront)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    source.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    source.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(checked = source.enabled, onCheckedChange = onToggle, enabled = !busy)
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    source.lastUpdated > 0L -> "更新于 ${formatPluginTimestamp(source.lastUpdated)}"
                    source.enabled -> "尚未刷新索引"
                    else -> "已停用"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onRefresh,
                enabled = !refreshing && !busy
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "刷新来源",
                    tint = if (!refreshing && !busy) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                )
            }
            IconButton(
                onClick = onDelete,
                enabled = !busy
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "删除来源",
                    tint = if (!busy) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                )
            }
        }
        if (source.lastError.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "最近错误：${source.lastError}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
