package com.adhook.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adhook.util.DownloadedUpdate
import com.adhook.util.ReleaseInfo
import com.adhook.util.UpdateChecker
import com.adhook.util.UpdateInstallRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 打开系统浏览器；应用页与关于页的链接行共用该入口。 */
internal fun openBrowser(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
        Toast.makeText(context, "无法调用系统浏览器打开: $url", Toast.LENGTH_SHORT).show()
    }
}

/**
 * 发现新版本弹窗：展示更新说明并处理受管下载、SHA-256 校验与系统安装入口。
 * 是否展示由外壳统一决定（启动静默检查或关于页手动检测共用同一个弹窗）。
 */
@Composable
fun UpdateAvailableDialog(
    release: ReleaseInfo,
    appVersion: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadedUpdate by remember { mutableStateOf<DownloadedUpdate?>(null) }

    AlertDialog(
        onDismissRequest = {
            if (!isDownloading) {
                downloadProgress = null
                onDismiss()
            }
        },
        icon = {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "发现新版本 ${release.tagName}",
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
                    text = "当前版本: v$appVersion  ➜  最新: ${release.tagName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
                if (release.apkSize > 0) {
                    Spacer(modifier = Modifier.height(2.dp))
                    val sizeMb = String.format(java.util.Locale.CHINA, "%.2f MB", release.apkSize / (1024.0 * 1024.0))
                    Text(
                        text = "安装包大小: $sizeMb",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "更新说明：",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = (if (release.sha256 == null) "官方API未提供SHA-256，受管下载已停用；仅可手动打开官方发布页。\n\n"
                    else "下载将核对官方SHA-256、包名/版本及当前证书元数据；系统安装器仍负责最终验签与用户确认。\n\n") +
                        release.changelog.ifBlank { "发布未提供更新说明" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )

                if (isDownloading) {
                    Spacer(modifier = Modifier.height(16.dp))
                    val progress = downloadProgress ?: 0f
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (progress >= 1f) "下载及SHA-256核对完成，正在准备系统安装入口..."
                        else "正在下载并核对新版本... ${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isDownloading && release.sha256 != null,
                onClick = {
                    isDownloading = true
                    downloadProgress = 0f
                    scope.launch {
                        try {
                            val update = downloadedUpdate?.takeIf { it.releaseTag == release.tagName }
                                ?: UpdateChecker.downloadApk(context, release) { progress ->
                                    if (isDownloading) downloadProgress = progress
                                }.getOrThrow()
                            downloadedUpdate = update
                            when (UpdateChecker.installApk(context, update).getOrThrow()) {
                                UpdateInstallRequest.INSTALLER_OPENED -> {
                                    downloadedUpdate = null
                                    downloadProgress = null
                                    Toast.makeText(context, "已打开系统安装器，请自行确认；系统仍会验签",
                                        Toast.LENGTH_LONG).show()
                                    onDismiss()
                                }
                                UpdateInstallRequest.PERMISSION_REQUIRED ->
                                    Toast.makeText(context, "请授权后返回再次准备安装，无需重新下载",
                                        Toast.LENGTH_LONG).show()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            downloadedUpdate = null
                            Toast.makeText(context, "更新下载或校验失败: ${failure.message}；可自行打开官方发布页",
                                Toast.LENGTH_LONG).show()
                        } finally {
                            isDownloading = false
                        }
                    }
                }
            ) {
                Text(
                    when {
                        isDownloading -> "下载/核对中..."
                        release.sha256 == null -> "缺少官方SHA-256"
                        downloadedUpdate != null -> "准备系统安装"
                        else -> "下载并核对更新"
                    }
                )
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    enabled = !isDownloading,
                    onClick = { openBrowser(context, release.htmlUrl) }
                ) {
                    Text("官方发布页")
                }
                if (!isDownloading) {
                    TextButton(
                        onClick = {
                            downloadProgress = null
                            onDismiss()
                        }
                    ) {
                        Text("取消")
                    }
                }
            }
        }
    )
}
