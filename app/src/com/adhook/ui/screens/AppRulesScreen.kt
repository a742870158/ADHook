package com.adhook.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.config.RemotePublicationState
import com.adhook.ui.components.*
import com.adhook.ui.data.*

private const val FILTER_ALL = 0
private const val FILTER_PLUGIN = 1
private const val FILTER_CUSTOM = 2
private const val FILTER_INSPECTOR = 3

/**
 * Tab 1: 应用页面（官方 OutlinedTextField 搜索 + FilterChip 快捷过滤 + 下拉刷新）
 */
@Composable
fun AppRulesPage(
    paddingValues: PaddingValues,
    allApps: List<AppHookItemState>,
    loading: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onClearFocus: () -> Unit,
    selectedFilter: Int,
    onFilterSelected: (Int) -> Unit,
    onOpenAppDetail: (String, String) -> Unit,
    repository: ConsoleRepository,
    pluginCount: Int = 0,
    serviceAvailable: Boolean = true,
    remotePublication: RemotePublicationState? = null,
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {}
) {
    val pluginAppsCount = remember(allApps) { allApps.count { it.pluginId != null } }
    val customAppsCount = remember(allApps) { allApps.count { it.customCount > 0 } }
    val inspectorAppsCount = remember(allApps) { allApps.count { it.isInspectorOn } }

    val appList = remember(allApps, searchQuery, selectedFilter) {
        allApps.filter { app ->
            val matchesFilter = when (selectedFilter) {
                FILTER_PLUGIN -> app.pluginId != null
                FILTER_CUSTOM -> app.customCount > 0
                FILTER_INSPECTOR -> app.isInspectorOn
                else -> true
            }
            val matchesQuery = searchQuery.isBlank()
                || app.appName.contains(searchQuery, ignoreCase = true)
                || app.pkg.contains(searchQuery, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val showStatusWarning = !loading && hasModuleStatusWarning(
        serviceAvailable = serviceAvailable,
        configPublication = remotePublication,
        installedPluginCount = pluginCount
    )

    AdPullToRefreshBox(
        refreshing = refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.padding(paddingValues)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = AdSpacing.PageHorizontal),
            contentPadding = AdSpacing.PageContentPadding
        ) {
            if (showStatusWarning) {
                item {
                    AdModuleStatusCard(
                        serviceAvailable = serviceAvailable,
                        configPublication = remotePublication,
                        installedPluginCount = pluginCount,
                        compactOnlyOnWarning = true,
                        modifier = Modifier.padding(bottom = AdSpacing.SectionTop)
                    )
                }
            }

            item {
                AdSectionHeader(
                    title = "本机应用",
                    isFirst = true,
                    trailingText = "插件 $pluginCount · 共 ${allApps.size} 个应用"
                )

                // Material 3 官方 OutlinedTextField 搜索框
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "搜索应用名称或包名…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "搜索"
                        )
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = onClearSearch) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "清空搜索"
                                )
                            }
                        }
                    } else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onClearFocus() })
                )

                Spacer(modifier = Modifier.height(2.dp))

                // Material 3 官方 FilterChip 快捷分类过滤栏（芯片内置上下各 8.dp 触控热区）
                val filterOptions = listOf(
                    FILTER_ALL to "全部 (${allApps.size})",
                    FILTER_PLUGIN to "插件适配 ($pluginAppsCount)",
                    FILTER_CUSTOM to "有规则 ($customAppsCount)",
                    FILTER_INSPECTOR to "拾取开启 ($inspectorAppsCount)"
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(filterOptions, key = { it.first }) { (filterKey, label) ->
                        val selected = selectedFilter == filterKey
                        FilterChip(
                            selected = selected,
                            onClick = { onFilterSelected(if (selected && filterKey != FILTER_ALL) FILTER_ALL else filterKey) },
                            label = { Text(label, fontSize = 12.5.sp) },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Done,
                                        contentDescription = null,
                                        modifier = Modifier.size(FilterChipDefaults.IconSize)
                                    )
                                }
                            } else null
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
            }

            when {
                loading && allApps.isEmpty() -> {
                    item {
                        AdCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 20.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "正在扫描本机可托管应用…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                appList.isEmpty() -> {
                    val hasFilterOrSearch = searchQuery.isNotBlank() || selectedFilter != FILTER_ALL
                    item {
                        AdCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Apps,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (hasFilterOrSearch) "没有匹配的应用" else "暂未发现可托管的应用",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (hasFilterOrSearch) {
                                        "换个关键词或切换筛选标签试试。"
                                    } else {
                                        "可下拉刷新重新扫描本机已安装应用。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (hasFilterOrSearch) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    TextButton(onClick = {
                                        onClearSearch()
                                        onFilterSelected(FILTER_ALL)
                                    }) {
                                        Text("重置搜索与筛选")
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    itemsIndexed(appList, key = { _, it -> it.pkg }) { index, appItem ->
                        AppListItemCard(
                            item = appItem,
                            repository = repository,
                            modifier = if (index == 0) Modifier else Modifier.padding(top = AdSpacing.CardGap),
                            onClick = {
                                onOpenAppDetail(appItem.pkg, appItem.appName)
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * 应用项卡片
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppListItemCard(
    item: AppHookItemState,
    repository: ConsoleRepository,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var iconBitmap by remember(item.pkg) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(item.pkg) { iconBitmap = repository.loadIcon(item.pkg) }

    AdCard(modifier = modifier, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap!!,
                    contentDescription = item.appName,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Android,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.appName,
                        modifier = Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.pluginId != null) {
                        AdBadge(
                            text = "v${item.pluginVersion.orEmpty()}",
                            modifier = Modifier.align(Alignment.CenterVertically),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            textColor = MaterialTheme.colorScheme.primary
                        )
                        AdBadge(
                            text = "${item.enabledNative}/${item.totalNative}",
                            modifier = Modifier.align(Alignment.CenterVertically),
                            containerColor = if (item.enabledNative > 0) null else MaterialTheme.colorScheme.surfaceVariant,
                            textColor = if (item.enabledNative > 0) null else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.customCount > 0) {
                        AdBadge(
                            text = "拾取 ${item.customCount}",
                            modifier = Modifier.align(Alignment.CenterVertically),
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            textColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.isInspectorOn) {
                        AdBadge(
                            text = "拾取开启",
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))

                val subtitle = if (item.pluginId != null) {
                    "插件「${item.pluginName ?: item.pluginId}」"
                } else {
                    "通用联盟断源托管"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
