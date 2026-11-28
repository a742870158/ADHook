package com.adhook.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.plugin.PluginSourceStore

/**
 * 添加市场镜像源对话框。插件设置页与市场空状态共用同一个入口，
 * 地址与名称的合法性只在这里做输入期提示，最终仍由 PluginRepository 校验。
 */
@Composable
internal fun AddSourceDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val validUrl = PluginSourceStore.isValidUrl(url.trim())
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("添加市场镜像源") },
        text = {
            Column {
                Text(
                    "输入插件市场索引 JSON 的 http/https 直链。来源添加后会立即尝试获取一次索引。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("https://example.com/adhook/market.json", fontSize = 12.sp) },
                    singleLine = true,
                    isError = url.isNotBlank() && !validUrl
                )
                if (url.isNotBlank() && !validUrl) {
                    Text("地址无效：仅支持无用户信息的 http/https 地址",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(128) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("来源名称（可选）", fontSize = 12.sp) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = validUrl && !busy,
                onClick = { onConfirm(url.trim(), name.trim()) }
            ) { Text("添加并获取索引") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    )
}
