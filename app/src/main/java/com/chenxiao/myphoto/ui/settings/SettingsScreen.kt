package com.chenxiao.myphoto.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.SanitizeOutputMode
import com.chenxiao.myphoto.data.settings.SanitizeSaveLocation
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * P8 设置页（M6-T2 最小版：净化输出方式 / 另存位置 / 保留期；完整组归 M8-T2）。
 * （v1.5：「压缩」组改名「净化」，三态策略服务净化；prefs key 沿用存量。）
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    val mode by viewModel.outputMode.collectAsState()
    val saveLocation by viewModel.saveLocation.collectAsState()
    val retentionDays by viewModel.retentionDays.collectAsState()

    var dialog by remember { mutableStateOf<DialogKind?>(null) }

    Column(Modifier.fillMaxSize().background(ink.bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "返回", tint = ink.textPrimary)
            }
            Text("设置", style = TypeTokens.pageTitle.copy(color = ink.textPrimary))
        }
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SpacingTokens.pageMargin)
        ) {
            SectionTitle("净化")
            SettingsRow("默认输出方式", mode.label) { dialog = DialogKind.MODE }
            SettingsRow("另存位置", saveLocation.label) { dialog = DialogKind.SAVE_LOC }
            Spacer(Modifier.height(SpacingTokens.blockGap))
            SectionTitle("回收站")
            SettingsRow("保留期", AppSettings.label(retentionDays)) { dialog = DialogKind.RETENTION }
        }
    }

    when (dialog) {
        DialogKind.MODE -> SelectionDialog(
            title = "净化输出方式",
            options = SanitizeOutputMode.entries.map { it.store to it.label },
            current = mode.store,
            onSelect = { viewModel.setOutputMode(SanitizeOutputMode.from(it)); dialog = null },
            onDismiss = { dialog = null }
        )
        DialogKind.SAVE_LOC -> SelectionDialog(
            title = "另存位置",
            options = SanitizeSaveLocation.entries.map { it.store to it.label },
            current = saveLocation.store,
            onSelect = { viewModel.setSaveLocation(SanitizeSaveLocation.from(it)); dialog = null },
            onDismiss = { dialog = null }
        )
        DialogKind.RETENTION -> SelectionDialog(
            title = "回收站保留期",
            options = AppSettings.OPTIONS.map { (it ?: -1).toString() to AppSettings.label(it) },
            current = (retentionDays ?: -1).toString(),
            onSelect = { key -> viewModel.setRetentionDays(key.toIntOrNull()?.takeIf { it >= 0 }); dialog = null },
            onDismiss = { dialog = null }
        )
        null -> Unit
    }
}

private enum class DialogKind { MODE, SAVE_LOC, RETENTION }

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = TypeTokens.section.copy(color = myPhoto().accent),
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

@Composable
private fun SettingsRow(label: String, value: String, onClick: () -> Unit) {
    val ink = myPhoto()
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = TypeTokens.body.copy(color = ink.textPrimary), modifier = Modifier.weight(1f))
        Text(value, style = TypeTokens.meta.copy(color = ink.textSecondary))
    }
}

@Composable
private fun SelectionDialog(
    title: String,
    options: List<Pair<String, String>>,
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val ink = myPhoto()
    Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(
            color = ink.surface,
            shape = ShapeTokens.card,
            border = androidx.compose.foundation.BorderStroke(1.dp, ink.outline)
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(title, style = TypeTokens.section.copy(color = ink.textPrimary))
                Spacer(Modifier.height(10.dp))
                options.forEach { (key, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(key) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = key == current,
                            onClick = { onSelect(key) },
                            colors = RadioButtonDefaults.colors(selectedColor = ink.accent)
                        )
                        Text(label, style = TypeTokens.body.copy(color = ink.textPrimary))
                    }
                }
            }
        }
    }
}
