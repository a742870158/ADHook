package com.adhook.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.config.model.CustomRule

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SwipeToRevealRuleItem(
    rule: CustomRule,
    onCheckedChange: (Boolean) -> Unit,
    onDelete: () -> Unit,
    hitCount: Int = 0,
    onClick: (() -> Unit)? = null
) {
    SwipeToRevealContainer(
        onDelete = onDelete,
        shape = RoundedCornerShape(20.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            shadowElevation = 0.5.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.name?.takeIf { it.isNotBlank() } ?: "自定义规则",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AdBadge(
                            text = when (rule.type) {
                                CustomRule.TYPE_TEXT -> "文本匹配"
                                CustomRule.TYPE_CLASS_NAME -> "类名匹配"
                                else -> "资源 ID"
                            },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            textColor = MaterialTheme.colorScheme.primary
                        )
                        if (hitCount > 0) {
                            AdBadge(
                                text = "已拦截 $hitCount",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                textColor = MaterialTheme.colorScheme.secondary
                            )
                        }
                        if (rule.parentDepth != 0) {
                            AdBadge(
                                text = if (rule.parentDepth == CustomRule.PARENT_DEPTH_AUTO_ITEM) "整行条目" else "+${rule.parentDepth}层",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                textColor = MaterialTheme.colorScheme.secondary
                            )
                        }
                        if (rule.maxTextLength > 0 && CustomRule.TYPE_TEXT == rule.type) {
                            AdBadge(
                                text = "≤${rule.maxTextLength}字",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                textColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!rule.activityFilter.isNullOrBlank()) {
                            AdBadge(
                                text = "限定 ${rule.activityFilter.substringAfterLast('.')}",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                textColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = rule.targetValue ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Switch(
                    checked = rule.isEnabled,
                    onCheckedChange = onCheckedChange
                )
            }
        }
    }
}
