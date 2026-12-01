package com.adhook.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun AdCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content
            )
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content
            )
        }
    }
}

/**
 * 全局页面与分组间距规范：
 * - [PageTop] (12.dp) > [HeaderBottom] (6.dp)，确保首组标题距顶大于距自身卡片；
 * - [SectionTop] (20.dp) >> [HeaderBottom] (6.dp)，确保后续分组标题清晰归属于下方卡片；
 * - [CardGap] (10.dp) 用于同一分组内多张并列卡片之间的间距。
 */
object AdSpacing {
    val PageHorizontal = 16.dp
    val PageTop = 12.dp
    val PageBottom = 32.dp
    val SectionTop = 20.dp
    val HeaderBottom = 6.dp
    val CardGap = 10.dp

    val PageContentPadding = PaddingValues(top = PageTop, bottom = PageBottom)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    isFirst: Boolean = false,
    trailingText: String? = null,
    trailingContent: @Composable (RowScope.() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 4.dp,
                end = 4.dp,
                top = if (isFirst) 0.dp else AdSpacing.SectionTop,
                bottom = AdSpacing.HeaderBottom
            )
            .heightIn(min = 28.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailingContent != null) {
            Spacer(modifier = Modifier.width(8.dp))
            CompositionLocalProvider(LocalMinimumInteractiveComponentEnforcement provides false) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    content = trailingContent
                )
            }
        } else if (trailingText != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 分组标题右侧紧凑图标按钮：基于官方 [IconButton]，关闭 48.dp 最小占位扩张以避免撑高标题下方间距。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdHeaderIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentEnforcement provides false) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.size(28.dp),
            content = content
        )
    }
}

/**
 * Material 3 官方单选分段按钮行（SingleChoiceSegmentedButtonRow + SegmentedButton）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdSegmentedTabs(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth()
    ) {
        items.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            SegmentedButton(
                selected = selected,
                onClick = { onSelected(index) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = items.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    activeBorderColor = MaterialTheme.colorScheme.outline,
                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    inactiveBorderColor = MaterialTheme.colorScheme.outline
                ),
                label = {
                    Text(
                        text = label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}

private fun isServiceDisconnectedError(error: String?): Boolean =
    error == "SERVICE_UNAVAILABLE" || error == "SERVICE_DIED"

private fun isHardPublicationError(error: String?): Boolean =
    !error.isNullOrBlank()
        && error != "PENDING"
        && error != "REMOTE_UNSUPPORTED"
        && !isServiceDisconnectedError(error)

/**
 * 判断模块或远端发布通道是否存在需要提示用户的异常状态。
 * 供列表页在构造 LazyColumn item 前判断，避免空 item 触发 spacedBy 造成顶部间距偏移。
 */
fun hasModuleStatusWarning(
    serviceAvailable: Boolean,
    configPublication: com.adhook.config.RemotePublicationState?,
    pluginPublication: com.adhook.plugin.PluginArtifactPublisher.State? = null,
    installedPluginCount: Int = 0
): Boolean {
    val configError = configPublication?.error
    val pluginError = pluginPublication?.error
    val disconnected = !serviceAvailable
        || isServiceDisconnectedError(configError)
        || (installedPluginCount > 0 && isServiceDisconnectedError(pluginError))
    val unsupported = configError == "REMOTE_UNSUPPORTED" || pluginError == "REMOTE_UNSUPPORTED"
    val hardFailure = isHardPublicationError(configError)
        || (installedPluginCount > 0 && isHardPublicationError(pluginError))
    return disconnected || unsupported || hardFailure
}

/**
 * 模块与远端发布状态提示卡片：集中呈现 LSPosed service101 连接与配置/插件远端提交状态。
 */
@Composable
fun AdModuleStatusCard(
    serviceAvailable: Boolean,
    configPublication: com.adhook.config.RemotePublicationState?,
    pluginPublication: com.adhook.plugin.PluginArtifactPublisher.State? = null,
    installedPluginCount: Int = 0,
    compactOnlyOnWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val configError = configPublication?.error
    val pluginError = pluginPublication?.error
    val pending = configError == "PENDING" || pluginError == "PENDING"
    val disconnected = !serviceAvailable
        || isServiceDisconnectedError(configError)
        || (installedPluginCount > 0 && isServiceDisconnectedError(pluginError))
    val unsupported = configError == "REMOTE_UNSUPPORTED" || pluginError == "REMOTE_UNSUPPORTED"
    val hardFailure = isHardPublicationError(configError)
        || (installedPluginCount > 0 && isHardPublicationError(pluginError))

    if (compactOnlyOnWarning && !disconnected && !unsupported && !hardFailure) {
        return
    }

    val isDark = isSystemInDarkTheme()
    val (icon, title, detail, containerColor, contentColor) = when {
        unsupported -> StatusVisual(
            icon = Icons.Default.ErrorOutline,
            title = "框架不支持 API 101 远端通道",
            detail = "当前 Xposed/LSPosed 框架未提供 RemotePreferences (API 101)，配置与插件无法同步到目标进程。",
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.error
        )
        disconnected -> StatusVisual(
            icon = Icons.Default.ErrorOutline,
            title = "模块未激活或框架服务未连接",
            detail = "请在 LSPosed 管理器中启用 ADHook 模块并勾选目标应用作用域；若刚开启，等待片刻或重启目标应用。",
            containerColor = if (isDark) Color(0xFF3B2A14) else Color(0xFFFEF3C7),
            contentColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
        )
        hardFailure -> StatusVisual(
            icon = Icons.Default.ErrorOutline,
            title = "远端配置或插件同步异常",
            detail = buildString {
                if (!configError.isNullOrBlank() && configError != "PENDING") append("配置通道：$configError")
                if (installedPluginCount > 0 && !pluginError.isNullOrBlank() && pluginError != "PENDING") {
                    if (isNotEmpty()) append(" · ")
                    append("插件通道：$pluginError")
                }
            }.ifBlank { "远端提交未确认，请下拉刷新或检查框架存储状态。" },
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.error
        )
        pending -> StatusVisual(
            icon = Icons.Default.Sync,
            title = "正在向 LSPosed 同步配置…",
            detail = "框架服务已连接，正在提交最新规则或插件快照。",
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.primary
        )
        else -> StatusVisual(
            icon = Icons.Default.CheckCircle,
            title = "LSPosed 服务已就绪",
            detail = buildString {
                append("API 101 远端配置通道正常")
                if (installedPluginCount > 0) {
                    append(if (pluginPublication?.isConfirmed == true) " · $installedPluginCount 个插件已同步" else " · 已装载 $installedPluginCount 个插件")
                }
            },
            containerColor = if (isDark) Color(0xFF143525) else Color(0xFFDCFCE7),
            contentColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = containerColor.copy(alpha = if (isDark) 0.85f else 0.7f),
        border = BorderStroke(0.8.dp, contentColor.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = contentColor
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                    lineHeight = 17.sp
                )
            }
        }
    }
}

private data class StatusVisual(
    val icon: ImageVector,
    val title: String,
    val detail: String,
    val containerColor: Color,
    val contentColor: Color
)

/**
 * 下拉刷新容器：内容滚动到顶部后下拉触发 [onRefresh]，
 * 刷新状态由调用方持有的 [refreshing] 驱动，避免手动管理计时器。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdPullToRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val state = rememberPullToRefreshState()
    val currentRefreshing by rememberUpdatedState(refreshing)
    LaunchedEffect(refreshing) {
        if (refreshing) state.startRefresh() else state.endRefresh()
    }
    LaunchedEffect(state.isRefreshing) {
        if (!state.isRefreshing || currentRefreshing) return@LaunchedEffect
        onRefresh()
        // 由调用方的刷新状态驱动收起；即使刷新快到没有产生一次“refreshing=true”的重组，
        // 也要主动结束下拉动画，避免指示器一直转圈。
        delay(120)
        while (currentRefreshing) delay(50)
        state.endRefresh()
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .nestedScroll(state.nestedScrollConnection)
    ) {
        content()
        PullToRefreshContainer(
            state = state,
            modifier = Modifier.align(Alignment.TopCenter),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
fun AdIconBox(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    iconTint: Color = MaterialTheme.colorScheme.primary
) {
    Surface(
        modifier = modifier.size(40.dp),
        shape = CircleShape,
        color = containerColor,
        contentColor = iconTint
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * 基于 Material 3 官方 [ListItem] 与 [Switch] 的开关行，整行支持无障碍 toggleable。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    badgeText: String? = null,
    badgeContainerColor: Color? = null,
    badgeTextColor: Color? = null,
    enabled: Boolean = true
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            ),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = if (icon != null) {
            { AdIconBox(icon = icon) }
        } else null,
        headlineContent = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp
                    ),
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!badgeText.isNullOrBlank()) {
                    AdBadge(
                        text = badgeText,
                        modifier = Modifier.align(Alignment.CenterVertically),
                        containerColor = badgeContainerColor,
                        textColor = badgeTextColor
                    )
                }
            }
        },
        supportingContent = if (!subtitle.isNullOrBlank()) {
            {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else null,
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled
            )
        }
    )
}

/**
 * 基于 Material 3 官方 [Badge]（纯展示）与 [SuggestionChip]（可点击）的状态微标签。
 */
@Composable
fun AdBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    textColor: Color? = null,
    onClick: (() -> Unit)? = null
) {
    val isDark = isSystemInDarkTheme()
    val defaultBg = if (isDark) Color(0xFF143525) else Color(0xFFDCFCE7)
    val defaultText = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
    val actualBg = containerColor ?: defaultBg
    val actualText = textColor ?: defaultText

    if (onClick != null) {
        SuggestionChip(
            onClick = onClick,
            modifier = modifier,
            label = {
                Text(
                    text = text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            colors = SuggestionChipDefaults.suggestionChipColors(
                containerColor = actualBg,
                labelColor = actualText
            ),
            border = null
        )
    } else {
        Badge(
            modifier = modifier,
            containerColor = actualBg,
            contentColor = actualText
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
