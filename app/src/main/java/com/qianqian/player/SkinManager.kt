package com.qianqian.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SkinManagerDialog(
    skin: SkinPackageInfo?,
    message: String,
    onImport: () -> Unit,
    onImportConfig: () -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("千千静听 V7 皮肤", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "导入原版 V7 的 .skn 皮肤包。应用会解析 Skin.xml、窗口定义和图片资源，并保留原始皮肤文件。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (skin != null) {
                    Text("原版窗口实时布局预览", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "配套配置：${skin.settingsFile?.name ?: "未导入（可选）"}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    GlassPanel(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        padding = 6.dp
                    ) {
                        V7SkinWindowPreview(
                            skin = skin,
                            windowName = "player_window",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    skin.preview?.let { bitmap ->
                        Text("皮肤原始资源图", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "皮肤资源图：${skin.name}",
                            modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp),
                        )
                    }
                }
                if (skin != null) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(skin.name, fontWeight = FontWeight.SemiBold)
                        Text("作者：${skin.author}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("资源：${skin.resourceCount} 项 · 图片：${skin.imageResources.size} 张", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("窗口：${skin.windowNames.joinToString("、").ifBlank { "未识别" }}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("预览资源：${skin.previewEntry ?: "未找到"}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        skin.windowLayouts.forEach { window ->
                            HorizontalDivider()
                            Text(
                                "${window.name} · ${window.controls.size} 个控件" +
                                    (window.position?.let { " · ${it.width}×${it.height}" } ?: ""),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "背景：${window.backgroundImage ?: "无"}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            window.controls.forEach { control ->
                                val rect = control.position?.let { "${it.left},${it.top} – ${it.right},${it.bottom}" } ?: "无坐标"
                                val image = control.image?.let { " · $it" }.orEmpty()
                                Text(
                                    "• ${control.name}  $rect$image",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
                        Text("尚未导入 V7 皮肤。", Modifier.padding(14.dp), fontSize = 12.sp)
                    }
                }
                if (message.isNotBlank()) {
                    Text(message, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onImport) { Text("导入 .skn") }
                TextButton(onClick = onImportConfig, enabled = skin != null) { Text("导入配套 XML") }
                TextButton(onClick = onApply, enabled = skin != null) { Text("设为当前皮肤") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
