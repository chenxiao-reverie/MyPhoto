package com.chenxiao.myphoto.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * ConfirmDialog（UI 规格 §5）：M3 AlertDialog，标题 + 说明 + 取消 / 危险主按钮（danger 文字）。
 * 用于 删除 / 清空 / 恢复默认 / 全盘重扫。
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val ink = myPhoto()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ink.surface,
        titleContentColor = ink.textPrimary,
        textContentColor = ink.textSecondary,
        title = { Text(title, style = TypeTokens.section) },
        text = { Text(text, style = TypeTokens.body) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, style = TypeTokens.section, color = ink.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = TypeTokens.body, color = ink.textSecondary)
            }
        }
    )
}

/**
 * BatchActionBar（UI 规格 §5）：深色浮条 #26251F 圆角 16，悬浮底部 16dp；
 * 左「已选 N 项 · 全选」，右操作按钮组（由调用方按来源传入）+ 次按钮「取消」。
 */
@Composable
fun BatchActionBar(
    selectedCount: Int,
    onSelectAll: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit
) {
    val ink = myPhoto()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp)
            .height(64.dp)
            .background(ink.batchBarBg, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                "已选 ${Format.count(selectedCount)} 项",
                style = TypeTokens.section.copy(color = ink.onBatchBar),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "全选",
                style = TypeTokens.meta.copy(color = ink.onBatchBar),
                modifier = Modifier
                    .clickable(onClick = onSelectAll)
                    .padding(top = 2.dp, bottom = 2.dp, end = 8.dp)
            )
        }
        Spacer(Modifier.weight(1f))
        actions()
        TextButton(onClick = onCancel) {
            Text("取消", style = TypeTokens.body, color = ink.onBatchBar)
        }
    }
}

/** 浮条上的 danger 主按钮（移入回收站） */
@Composable
fun BatchDangerButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = myPhoto()
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ShapeTokens.button,
        colors = ButtonDefaults.buttonColors(
            containerColor = ink.danger,
            contentColor = Color.White,
            disabledContainerColor = ink.danger.copy(alpha = 0.4f),
            disabledContentColor = Color.White.copy(alpha = 0.7f)
        )
    ) {
        Text(label, style = TypeTokens.body, maxLines = 1)
    }
}

/** 浮条上的 accent 次主按钮（压缩；M2 阶段占位禁用） */
@Composable
fun BatchAccentButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = myPhoto()
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ShapeTokens.button,
        colors = ButtonDefaults.buttonColors(
            containerColor = ink.accent,
            contentColor = Color.White,
            disabledContainerColor = ink.outline,
            disabledContentColor = ink.textSecondary
        )
    ) {
        Text(label, style = TypeTokens.body, maxLines = 1)
    }
}

/**
 * 勾选圈（UI 规格 P1 §5）：未选 radio_button_unchecked 白描边；已选 check_circle accent。
 * 压在缩略图右上角（多选态替代 RAW 角标）/ 列表行尾。
 */
@Composable
fun SelectionCircle(selected: Boolean, modifier: Modifier = Modifier) {
    val ink = myPhoto()
    if (selected) {
        Box(
            modifier = modifier
                .size(22.dp)
                .background(ink.accent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Check,
                contentDescription = "已选中",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    } else {
        Icon(
            Icons.Outlined.RadioButtonUnchecked,
            contentDescription = "未选中",
            tint = Color.White,
            modifier = modifier.size(22.dp)
        )
    }
}
