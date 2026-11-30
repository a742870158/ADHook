package com.adhook.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adhook.ui.components.*
import com.adhook.ui.data.*
import java.util.Locale

/**
 * 已安装插件详情：功能清单、作者/来源/可跳转目标应用与插件自带的 Markdown README。
 * 顶部返回与卸载图标由外壳官方 TopAppBar 提供，卡片内也提供显式卸载与前往目标应用配置入口。
 */
@Composable
fun PluginDetailPage(
    modifier: Modifier = Modifier,
    detail: PluginDetailUi?,
    sources: List<MarketSourceUi>,
    installedPackages: Set<String>,
    loading: Boolean,
    error: String?,
    busy: Boolean,
    onOpenAppDetail: (String) -> Unit,
    onRequestUninstall: (PluginInstallUi) -> Unit,
    onBack: () -> Unit
) {
    Column(modifier.fillMaxSize()) {
        when {
            loading && detail == null -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
            error != null -> Column(
                Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(error, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onBack) { Text("返回插件列表") }
            }
            detail == null -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) { Text("插件安装记录不存在或已卸载", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> PluginDetailContent(
                detail = detail,
                sources = sources,
                installedPackages = installedPackages,
                busy = busy,
                onOpenAppDetail = onOpenAppDetail,
                onRequestUninstall = { onRequestUninstall(detail.plugin) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.PluginDetailContent(
    detail: PluginDetailUi,
    sources: List<MarketSourceUi>,
    installedPackages: Set<String>,
    busy: Boolean,
    onOpenAppDetail: (String) -> Unit,
    onRequestUninstall: () -> Unit
) {
    val plugin = detail.plugin
    val uriHandler = LocalUriHandler.current
    val sourceLabel = pluginSourceLabel(plugin, sources)
    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = AdSpacing.PageHorizontal),
        contentPadding = AdSpacing.PageContentPadding
    ) {
        item {
            AdCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AdIconBox(icon = Icons.Default.Extension)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                plugin.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            AdBadge(
                                text = "v${plugin.version}",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                textColor = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            if (detail.authorUrl.isNotBlank()) "作者 ${plugin.author} · 点击访问主页"
                            else "作者 ${plugin.author}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (detail.authorUrl.isNotBlank()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = if (detail.authorUrl.isNotBlank()) Modifier.clickable {
                                try { uriHandler.openUri(detail.authorUrl) } catch (_: Throwable) { }
                            } else Modifier
                        )
                        Text(
                            "来源 $sourceLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (plugin.description.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        plugin.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (plugin.targets.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "目标应用（点击已安装应用可前往开启功能）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        plugin.targets.forEach { target ->
                            val label = target.label.ifBlank { target.packageName }
                            val installedPkg = target.coveredPackages().firstOrNull { it in installedPackages }
                            if (installedPkg != null) {
                                AssistChip(
                                    onClick = { onOpenAppDetail(installedPkg) },
                                    label = { Text("$label · 去配置") },
                                    trailingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(AssistChipDefaults.IconSize)
                                        )
                                    }
                                )
                            } else {
                                SuggestionChip(
                                    onClick = {},
                                    enabled = false,
                                    label = { Text("$label（未安装）") }
                                )
                            }
                        }
                    }
                }
                if (plugin.publisherFingerprint.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "发布者 ${plugin.publisherFingerprint}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onRequestUninstall,
                    enabled = !busy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("卸载该插件")
                }
            }
        }

        item {
            AdSectionHeader(
                title = "声明功能",
                trailingText = if (plugin.features.isEmpty()) null else "${plugin.features.size} 项（需在应用详情开启）"
            )
        }
        if (plugin.features.isEmpty()) {
            item {
                AdCard {
                    Text(
                        "该插件未声明独立功能项；插件加载后按通用 Hook、拾取规则与订阅规则运行。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(plugin.features.size, key = { "detail-feature-${plugin.features[it].id}" }) { index ->
                val feature = plugin.features[index]
                AdCard(
                    modifier = if (index == 0) Modifier else Modifier.padding(top = AdSpacing.CardGap)
                ) {
                    Text(feature.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    if (feature.description.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            feature.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            AdSectionHeader(title = "插件说明")
        }
        item {
            AdCard {
                when {
                    detail.readmeError != null -> Text(
                        detail.readmeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    detail.readme.isBlank() -> Text(
                        "该插件未提供 Markdown README。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> MarkdownText(detail.readme, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/**
 * 市场插件详情页：在安装前展示具体声明的功能开关、目标应用、更新日志与包内 Markdown README，
 * 支持直接在详情页发起安装或更新（自动复用详情拉取时已校验缓存的 zip）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarketPluginDetailPage(
    modifier: Modifier = Modifier,
    entry: MarketEntryUi?,
    detail: MarketDetailUi?,
    installedPackages: Set<String>,
    loading: Boolean,
    busy: Boolean,
    onInstall: (MarketEntryUi) -> Unit,
    onRetryLoadPackage: (MarketEntryUi) -> Unit,
    onOpenAppDetail: (String) -> Unit,
    onBack: () -> Unit
) {
    if (entry == null) {
        Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("市场插件条目不存在或已被移除", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onBack) { Text("返回市场列表") }
            }
        }
        return
    }

    val uriHandler = LocalUriHandler.current
    val installed = entry.installedVersionCode != null
    val authorUrl = detail?.authorUrl.orEmpty()
    val description = detail?.description?.ifBlank { entry.summary } ?: entry.summary
    val sizeText = rememberFormattedSize(entry.size)
    val publishedAt = entry.release?.publishedAt ?: 0L

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = AdSpacing.PageHorizontal),
        contentPadding = AdSpacing.PageContentPadding
    ) {
        item {
            AdCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AdIconBox(icon = Icons.Default.Extension)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                entry.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            AdBadge(
                                text = "v${entry.version}",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                textColor = MaterialTheme.colorScheme.primary
                            )
                            if (entry.updateAvailable) {
                                AdBadge(text = "可更新")
                            } else if (installed) {
                                AdBadge(text = "已安装")
                            }
                            if (!entry.compatible) {
                                AdBadge(
                                    text = "不兼容",
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    textColor = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        Text(
                            if (authorUrl.isNotBlank()) "作者 ${entry.author} · 点击访问主页"
                            else "作者 ${entry.author}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (authorUrl.isNotBlank()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = if (authorUrl.isNotBlank()) Modifier.clickable {
                                try { uriHandler.openUri(authorUrl) } catch (_: Throwable) { }
                            } else Modifier
                        )
                        Text(
                            buildString {
                                append("来源 ${entry.sourceName}")
                                if (sizeText.isNotEmpty()) append(" · $sizeText")
                                if (publishedAt > 0L) {
                                    val ts = formatPluginTimestamp(publishedAt)
                                    if (ts.isNotEmpty()) append(" · 发布于 $ts")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (description.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    "目标应用",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val parsedTargets = detail?.targets.orEmpty()
                    if (parsedTargets.isNotEmpty()) {
                        parsedTargets.forEach { target ->
                            val label = target.label.ifBlank { target.packageName }
                            val installedPkg = target.coveredPackages().firstOrNull { it in installedPackages }
                            if (installed && installedPkg != null) {
                                AssistChip(
                                    onClick = { onOpenAppDetail(installedPkg) },
                                    label = { Text("$label · 去配置") },
                                    trailingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(AssistChipDefaults.IconSize)
                                        )
                                    }
                                )
                            } else {
                                SuggestionChip(
                                    onClick = {},
                                    enabled = false,
                                    label = {
                                        Text(if (installedPkg != null) "$label（本机已装）" else "$label（未安装）")
                                    }
                                )
                            }
                        }
                    } else {
                        entry.targets.forEach { pkg ->
                            val hostInstalled = pkg in installedPackages
                            if (installed && hostInstalled) {
                                AssistChip(
                                    onClick = { onOpenAppDetail(pkg) },
                                    label = { Text("$pkg · 去配置") },
                                    trailingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(AssistChipDefaults.IconSize)
                                        )
                                    }
                                )
                            } else {
                                SuggestionChip(
                                    onClick = {},
                                    enabled = false,
                                    label = { Text(if (hostInstalled) "$pkg（本机已装）" else "$pkg（未安装）") }
                                )
                            }
                        }
                    }
                }

                if (entry.publisherFingerprint.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "发布者 ${entry.publisherFingerprint}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(12.dp))
                when {
                    !entry.compatible -> {
                        Text(
                            "该版本需要更高的 ADHook 底座版本或插件 ABI 不匹配，当前不可安装。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    installed && !entry.updateAvailable -> {
                        FilledTonalButton(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("当前版本已安装 (v${entry.installedVersion ?: entry.version})")
                        }
                    }
                    else -> {
                        Button(
                            onClick = { onInstall(entry) },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (installed) {
                                    "更新插件 (v${entry.installedVersion ?: entry.installedVersionCode} → v${entry.version})"
                                } else {
                                    "安装此插件"
                                }
                            )
                        }
                    }
                }
            }
        }

        if (entry.changelog.isNotBlank()) {
            item {
                AdSectionHeader(title = "版本更新说明", trailingText = "v${entry.version}")
            }
            item {
                AdCard {
                    MarkdownText(entry.changelog, Modifier.fillMaxWidth())
                }
            }
        }

        item {
            val featureCount = detail?.features?.size ?: 0
            AdSectionHeader(
                title = "声明功能",
                trailingText = when {
                    loading && detail?.inspectedFromPackage != true -> "正在获取…"
                    detail?.packageLoadError != null -> "待重试"
                    featureCount > 0 -> "$featureCount 项（安装后需在应用详情开启）"
                    else -> null
                }
            )
        }

        when {
            loading && detail?.inspectedFromPackage != true -> {
                item {
                    AdCard {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "正在校验拉取插件包内的功能清单与 README…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            detail?.packageLoadError != null -> {
                item {
                    AdCard {
                        Text(
                            detail.packageLoadError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onRetryLoadPackage(entry) },
                            enabled = !busy && !loading
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("重试加载功能与说明")
                        }
                    }
                }
            }
            detail == null || detail.features.isEmpty() -> {
                item {
                    AdCard {
                        Text(
                            "该插件未声明独立功能开关；安装后按通用 SDK 断源、拾取规则与订阅规则运行。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            else -> {
                items(detail.features.size, key = { "market-feature-${detail.features[it].id}" }) { index ->
                    val feature = detail.features[index]
                    AdCard(
                        modifier = if (index == 0) Modifier else Modifier.padding(top = AdSpacing.CardGap)
                    ) {
                        Text(feature.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                        if (feature.description.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                feature.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            AdSectionHeader(title = "插件说明")
        }
        item {
            AdCard {
                when {
                    loading && detail?.inspectedFromPackage != true -> Text(
                        "正在读取插件 README 文档…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    detail?.packageLoadError != null -> Text(
                        "插件包暂未成功拉取，点击上方重试后即可展示完整 README。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    detail?.readmeError != null -> Text(
                        detail.readmeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    detail == null || detail.readme.isBlank() -> Text(
                        "该插件未提供 Markdown README。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> MarkdownText(detail.readme, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

private fun rememberFormattedSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    return if (bytes >= 1024L * 1024L) {
        String.format(Locale.CHINA, "%.2f MB", bytes / (1024.0 * 1024.0))
    } else {
        String.format(Locale.CHINA, "%.1f KB", bytes / 1024.0)
    }
}
