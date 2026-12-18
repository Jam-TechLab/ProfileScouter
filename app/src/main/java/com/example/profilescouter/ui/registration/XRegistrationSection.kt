/*
 * X認証の確認・入力への反映と、登録後の投稿取得・解析の状態を表示する。
 */
package com.example.profilescouter.ui.registration

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.profilescouter.ui.designsystem.*
import com.example.profilescouter.R
import com.example.profilescouter.model.XImportStatus

@Composable
internal fun XRegistrationSection(model: RegistrationViewModel, onBeginX: () -> Unit,
    onApply: (String, String) -> Unit) {
    val user = model.xUser
    var menu by remember { mutableStateOf(false) }
    if (user == null) {
        Text("Xと連携", style = MaterialTheme.typography.titleLarge)
        Text("ブラウザでXのアカウントを確認します。",
            style = MaterialTheme.typography.bodyLarge)
        Text("登録後に最近の投稿を取得・解析して、プロフィールに追加します。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (model.xSessionId != null) TextButton(enabled = !model.xBusy, onClick = { model.refreshX() }) { Text("認証状態を確認") }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = "X連携済み", modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ScouterSpace.xs)) {
                Text(user.name.ifBlank { user.username }, style = MaterialTheme.typography.bodyLarge)
                Text("X：@${user.username}", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                ScouterIconButton(R.drawable.ic_more, "X連携のその他の操作", { menu = true }, enabled = !model.xBusy)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Xの名前と自己紹介を使う") }, onClick = {
                        menu = false; onApply(user.name.ifBlank { user.username }, user.description)
                    })
                    DropdownMenuItem(text = { Text("アカウントを変更") }, onClick = { menu = false; onBeginX() })
                }
            }
        }
        if (user.description.isNotBlank()) Text(user.description, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { onApply(user.name.ifBlank { user.username }, user.description) }) {
            Text("Xの名前と自己紹介を使う")
        }
    }
    model.xProgressMessage?.let { message ->
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message)
    }
    model.xError?.let { ScouterNotice(it, isError = true) }
}

@Composable
internal fun XImportProgress(result: XImportStatus) {
    Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
        Text(if (result.isDemo) "Xの投稿（デモ）" else "Xの投稿", style = MaterialTheme.typography.titleMedium)
        if (result.status in setOf("pending", "fetching", "analyzing")) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(result.message, style = MaterialTheme.typography.bodyMedium)
            Text("この画面を閉じても、PCで処理を続けます。", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (result.status == "ready") {
            Text("${result.fetchedCount}件取得・${result.analyzedCount}件解析・${result.registeredCount}件のプロフィール情報を保存",
                style = MaterialTheme.typography.bodyMedium)
        } else ScouterNotice(result.message, isError = result.status == "error")
    }
}
