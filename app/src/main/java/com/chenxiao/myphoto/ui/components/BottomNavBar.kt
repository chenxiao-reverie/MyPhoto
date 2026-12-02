package com.chenxiao.myphoto.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.chenxiao.myphoto.ui.theme.GridTokens
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * BottomNavBar（UI 规格 §5）：3 Tab，选中 accentWeak 胶囊包图标，
 * 标签 t.badge；回收站非空时图标右上 4dp accent 圆点（无数字徽标）。
 * 高度 64dp + 系统 navigationBars inset。
 */
@Composable
fun BottomNavBar(
    currentRoute: String,
    trashCount: Int = 0,
    modifier: Modifier = Modifier,
    onSelect: (route: String) -> Unit
) {
    val ink = myPhoto()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ink.surface)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ink.outline)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .height(GridTokens.bottomNavHeight.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Box(Modifier.weight(1f)) {
                NavTab(
                    icon = Icons.Outlined.PhotoLibrary,
                    label = "相册",
                    selected = currentRoute == com.chenxiao.myphoto.ui.navigation.Routes.GALLERY,
                    badgeDot = false
                ) { onSelect(com.chenxiao.myphoto.ui.navigation.Routes.GALLERY) }
            }
            Box(Modifier.weight(1f)) {
                NavTab(
                    icon = Icons.Outlined.DonutLarge,
                    label = "统计",
                    selected = currentRoute == com.chenxiao.myphoto.ui.navigation.Routes.STATS,
                    badgeDot = false
                ) { onSelect(com.chenxiao.myphoto.ui.navigation.Routes.STATS) }
            }
            Box(Modifier.weight(1f)) {
                NavTab(
                    icon = Icons.Outlined.Delete,
                    label = "回收站",
                    selected = currentRoute == com.chenxiao.myphoto.ui.navigation.Routes.TRASH,
                    badgeDot = trashCount > 0
                ) { onSelect(com.chenxiao.myphoto.ui.navigation.Routes.TRASH) }
            }
        }
    }
}

@Composable
private fun NavTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badgeDot: Boolean,
    onClick: () -> Unit
) {
    val ink = myPhoto()
    val pill by animateColorAsState(
        targetValue = if (selected) ink.accentWeak else Color.Transparent,
        animationSpec = tween(200), label = "pill"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) ink.accent else ink.textSecondary,
        animationSpec = tween(200), label = "iconTint"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = MutableInteractionSource(),
                indication = null
            ) { onClick() }
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 32.dp)
                    .clip(ShapeTokens.chip)
                    .background(pill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp)
                )
            }
            if (badgeDot) {
                Box(
                    modifier = Modifier
                        .offset(x = (-2).dp, y = 2.dp)
                        .size(GridTokens.badgeDot.dp)
                        .clip(CircleShape)
                        .background(ink.accent)
                )
            }
        }
        Text(
            text = label,
            style = TypeTokens.badge.copy(
                color = if (selected) ink.accent else ink.textSecondary
            ),
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}
