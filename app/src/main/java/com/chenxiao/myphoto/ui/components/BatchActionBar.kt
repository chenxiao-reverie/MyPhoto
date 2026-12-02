package com.chenxiao.myphoto.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * ConfirmDialog（UI 规格 §5）：标题 + 说明 + 取消 / 确认（危险操作 danger 文字，其余 accent）。
 * 视觉走项目令牌：白卡（surface）+ 1px outline 细线描边、无阴影无色调，
 * 按钮为文字钮、底部 1px 分隔线。用于 删除 / 清空 / 恢复默认 / 全盘重扫 / 重命名等。
 */
@Composable
fun MyPhotoDialog(
    title: String,
    text: String? = null,
    confirmLabel: String,
    destructive: Boolean = true,
    confirmEnabled: Boolean = true,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: (@Composable () -> Unit)? = null
) {
    val ink = myPhoto()
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = ink.surface,
            shape = ShapeTokens.card,
            border = BorderStroke(1.dp, ink.outline)
        ) {
            Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
                Text(title, style = TypeTokens.section.copy(color = ink.textPrimary))
                if (text != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(text, style = TypeTokens.body.copy(color = ink.textSecondary))
                }
                if (content != null) {
                    Spacer(Modifier.height(12.dp))
                    content()
                }
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = ink.outline, thickness = 1.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消", style = TypeTokens.section, color = ink.textSecondary)
                    }
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = onConfirm, enabled = confirmEnabled) {
                        Text(
                            confirmLabel,
                            style = TypeTokens.section,
                            color = when {
                                !confirmEnabled -> ink.textSecondary.copy(alpha = 0.4f)
                                destructive -> ink.danger
                                else -> ink.accent
                            }
                        )
                    }
                }
            }
        }
    }
}

/** 兼容旧调用：危险确认（删除/清空/恢复默认） */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) = MyPhotoDialog(
    title = title,
    text = text,
    confirmLabel = confirmLabel,
    destructive = false,
    onConfirm = onConfirm,
    onDismiss = onDismiss
)

/**
 * BatchActionBar（UI 规格 §5）：深色浮条 #26251F 圆角 16，悬浮底部 16dp；
 * 左「已选 N 项 · 全选」，右操作按钮组（由调用方按来源传入）+ 溢出菜单（M7「元数据净化」）+ 次按钮「取消」。
 * （v1.5：压缩入口随功能整体移除，actions 仅回收站/净化等来源自用。）
 */
@Composable
fun BatchActionBar(
    selectedCount: Int,
    onSelectAll: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit,
    /** M7-T3：溢出菜单「元数据净化」点击；null = 不显示溢出菜单（回收站来源不显示） */
    onOverflowSanitize: (() -> Unit)? = null
) {
    val ink = myPhoto()
    var menuOpen by remember { mutableStateOf(false) }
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
        if (onOverflowSanitize != null) {
            androidx.compose.material3.IconButton(onClick = { menuOpen = true }) {
                Icon(
                    Icons.Outlined.MoreVert,
                    contentDescription = "更多",
                    tint = ink.onBatchBar,
                    modifier = Modifier.size(20.dp)
                )
            }
            androidx.compose.material3.DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = ink.surface
            ) {
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Text("元数据净化", style = TypeTokens.body.copy(color = ink.textPrimary))
                    },
                    onClick = {
                        menuOpen = false
                        onOverflowSanitize()
                    }
                )
            }
        }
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

/** 浮条上的 accent 次主按钮（如回收站「恢复」；v1.5 起压缩入口已移除） */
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
