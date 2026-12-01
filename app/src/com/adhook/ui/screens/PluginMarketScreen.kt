package com.adhook.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.ui.components.*
import com.adhook.ui.data.*

/**
 * 市场子页：支持点击条目进入详情查看功能清单与 README，也支持直接在列表安装/更新。
 */
@Composable
fun PluginMarketTab(
    modifier: Modifier = Modifier,
    sources: List<MarketSourceUi>,
    market: MarketSnapshot,
    refreshing: Boolean,
    initialLoading: Boolean,
    busy: Boolean,
    onRefreshMarket: () -> Unit,
    onAddSource: (String, String) -> Unit,
    onOpenDetail: (MarketEntryUi) -> Unit,
    onInstall: (MarketEntryUi) -> Unit
) {
    var showAddSource by remember { mutableStateOf(false) }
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

    AdPullToRefreshBox(
        refreshing = refreshing,
        onRefresh = onRefreshMarket,
        modifier = modifier
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = AdSpacing.PageHorizontal),
            contentPadding = PaddingValues(bottom = AdSpacing.PageBottom),
            verticalArrangement = Arrangement.spacedBy(AdSpacing.CardGap)
        ) {
            if (market.errors.isNotEmpty()) {
                item {
                    AdCard {
                        Text("部分来源刷新失败", style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(4.dp))
                        market.errors.forEach { error ->
                            Text("· $error", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("已尽量展示上次成功缓存的索引；插件安装仍会重新校验签名与摘要。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (market.warnings.isNotEmpty()) {
                item {
                    AdCard {
                        Text("市场提示", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        market.warnings.forEach { warning ->
                            Text("· $warning", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            when {
                initialLoading && sources.isEmpty() && market.entries.isEmpty() -> item {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在加载市场数据…", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                sources.isEmpty() -> item {
                    AdCard {
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Text("还没有市场镜像源", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "添加插件市场索引地址后，就可以在这里浏览并安装签名插件；" +
                                    "也可以直接从本地 zip 导入。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { showAddSource = true }, enabled = !busy) {
                                Text("添加镜像源")
                            }
                        }
                    }
                }
                refreshing && market.entries.isEmpty() -> item {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在获取市场索引…", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                market.entries.isEmpty() -> item {
                    AdCard {
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Text(
                                if (market.hiddenInstalledCount > 0) "暂无可安装或可更新的插件" else "暂无可展示的插件",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (market.hiddenInstalledCount > 0) {
                                    "市场列表只展示未安装或有新版本的插件；已安装且没有可用更新的 " +
                                        "${market.hiddenInstalledCount} 个插件已隐藏。"
                                } else {
                                    "镜像源索引中没有插件条目，或索引尚未成功获取；下拉刷新重试。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> items(market.entries, key = { "entry-${it.id}" }) { entry ->
                    MarketEntryCard(
                        entry = entry,
                        busy = busy || refreshing,
                        onClick = { onOpenDetail(entry) },
                        onInstall = { onInstall(entry) }
                    )
                }
            }
            if (market.entries.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "共 ${market.entries.size} 个插件 · 点击卡片查看功能与说明",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (market.hiddenInstalledCount > 0) {
                            Text(
                                "已安装且没有可用更新的 ${market.hiddenInstalledCount} 个插件已隐藏",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketEntryCard(
    entry: MarketEntryUi,
    busy: Boolean,
    onClick: () -> Unit,
    onInstall: () -> Unit
) {
    val installed = entry.installedVersionCode != null
    AdCard(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.name,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold, fontSize = 15.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    AdBadge(
                        text = if (entry.updateAvailable && !entry.installedVersion.isNullOrBlank()) {
                            "v${entry.installedVersion} → v${entry.version}"
                        } else {
                            "v${entry.version}"
                        },
                        containerColor = if (entry.updateAvailable) null else MaterialTheme.colorScheme.primaryContainer,
                        textColor = if (entry.updateAvailable) null else MaterialTheme.colorScheme.primary
                    )
                }
                if (entry.summary.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        entry.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    buildString {
                        if (entry.author.isNotBlank()) append(entry.author)
                        if (entry.sourceName.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(entry.sourceName)
                        }
                        if (entry.targets.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append(entry.targets.joinToString("、"))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    !entry.compatible -> {
                        AdBadge(
                            text = "不兼容",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            textColor = MaterialTheme.colorScheme.error
                        )
                    }
                    else -> Button(
                        onClick = onInstall,
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 5.dp),
                        modifier = Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 32.dp)
                    ) {
                        Text(if (installed) "更新" else "安装", fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "查看详情",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
