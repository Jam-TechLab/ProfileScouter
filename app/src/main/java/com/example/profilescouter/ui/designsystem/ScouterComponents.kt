/*
 * 余白の共通値と、設定シート・操作行・選択肢・通知などの再利用できるUI部品を定義する。
 */
package com.example.profilescouter.ui.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.example.profilescouter.R

internal object ScouterSpace {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
}

/** 操作名は読み上げ・長押しで確認でき、通常は共通のアイコンだけを表示する。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScouterIconButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, containerColor: Color? = null) {
    TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState()) {
        if (containerColor == null) IconButton(onClick = onClick, enabled = enabled,
            modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(painterResource(icon), contentDescription = label)
        } else FilledIconButton(onClick = onClick, enabled = enabled,
            modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = containerColor,
                contentColor = contentColorFor(containerColor))) {
            Icon(painterResource(icon), contentDescription = label)
        }
    }
}

/** 一覧・履歴・設定の共通ページ。縦操作は本文のスクロールに使う。 */
@Composable
internal fun ScouterPage(title: String, subtitle: String,
    content: @Composable ColumnScope.() -> Unit) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = ScouterSpace.lg)
                    .padding(top = ScouterSpace.lg, bottom = ScouterSpace.sm),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                }
                key(title) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
                        .padding(horizontal = ScouterSpace.lg).padding(bottom = ScouterSpace.lg),
                        verticalArrangement = Arrangement.spacedBy(ScouterSpace.lg)) {
                        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        content()
                    }
                }
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScouterSheet(title: String, subtitle: String, onDismiss: () -> Unit,
    dismissEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = { if (dismissEnabled) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { dismissEnabled || it != SheetValue.Hidden }),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.86f)
            .imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = ScouterSpace.lg).padding(bottom = ScouterSpace.lg),
            verticalArrangement = Arrangement.spacedBy(ScouterSpace.md)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                ScouterIconButton(R.drawable.ic_close, "閉じる", onDismiss, enabled = dismissEnabled)
            }
            Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
internal fun ScouterSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
internal fun ScouterAction(title: String, description: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth()) {
        ListItem(headlineContent = { Text(title) },
            supportingContent = if (description.isNotBlank()) ({ Text(description) }) else null,
            trailingContent = { Icon(painterResource(R.drawable.ic_chevron), contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest))
    }
}

@Composable
internal fun ScouterSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
        .padding(ScouterSpace.md), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ScouterSpace.md)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ScouterSpace.xs)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun ScouterNotice(message: String, isError: Boolean = false) {
    if (isError) Surface(shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Text(message, Modifier.fillMaxWidth().padding(ScouterSpace.md), style = MaterialTheme.typography.bodyMedium)
    } else Text(message, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
