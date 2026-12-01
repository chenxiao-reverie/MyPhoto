package com.chenxiao.myphoto.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * PermissionGate（UI 规格 §5）：全屏引导。
 * 状态诚实原则：权限未授予时相册页只呈现此页。
 * 「去授权」跳系统「所有文件访问权」页（方案书 §16.1）；「重新检查」供授权返回后自检。
 */
@Composable
fun PermissionGate(onRecheck: () -> Unit) {
    val ink = myPhoto()
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.bg)
            .padding(horizontal = SpacingTokens.pageMargin),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.FolderOpen,
            contentDescription = null,
            tint = ink.outline,
            modifier = Modifier.size(72.dp)
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = "MyPhoto 需要「所有文件访问权」才能建立索引",
            style = TypeTokens.section.copy(color = ink.textPrimary),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "仅用于扫描本机照片与视频，不上传任何数据",
            style = TypeTokens.meta.copy(color = ink.textSecondary),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(32.dp))
        Button(
            onClick = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = ShapeTokens.button,
            colors = ButtonDefaults.buttonColors(
                containerColor = ink.accent,
                contentColor = androidx.compose.ui.graphics.Color.White
            )
        ) {
            Text("去授权", style = TypeTokens.section)
        }
        TextButton(
            onClick = onRecheck,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
        ) {
            Text("我已授权，重新检查", style = TypeTokens.body.copy(color = ink.textSecondary))
        }
    }
}
