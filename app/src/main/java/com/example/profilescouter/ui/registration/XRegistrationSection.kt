/*
 * 新規登録に必要なX認証、取得情報とプロフィール案の確認・入力への反映を表示する。
 * 認証と要約の成否を分け、生成できない場合は手入力で続けられるようにする。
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

@Composable
internal fun XRegistrationSection(model: RegistrationViewModel, onBeginX: () -> Unit,
    onApply: (String, String) -> Unit) {
    val user = model.xUser
    val draft = model.xDraft
    var menu by remember { mutableStateOf(false) }
    var applied by remember(model.xSessionId, draft?.summary) { mutableStateOf(false) }
    if (user == null) {
        Text("Xと連携", style = MaterialTheme.typography.titleLarge)
        Text("自己紹介と最近の投稿から、プロフィール案を作ります。",
            style = MaterialTheme.typography.bodyLarge)
        Text("ブラウザでアカウントと取得する情報を確認してください。",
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
                    DropdownMenuItem(text = { Text("案を作り直す") }, enabled = !model.summaryBusy,
                        onClick = { menu = false; model.requestSummary() })
                    DropdownMenuItem(text = { Text("アカウントを変更") }, onClick = { menu = false; onBeginX() })
                }
            }
        }
        when {
            model.summaryBusy -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("プロフィール案を作成中。先に入力を進められます。",
                    style = MaterialTheme.typography.bodyMedium)
            }
            draft?.status == "ready" -> {
                Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                    Text("プロフィール案", style = MaterialTheme.typography.titleMedium)
                    Text(draft.summary, style = MaterialTheme.typography.bodyLarge)
                    Text("自己紹介と${draft.postCount}件の投稿から作成", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                        OutlinedButton(onClick = { onApply(user.name.ifBlank { user.username }, draft.summary); applied = true }) {
                            Text(if (applied) "もう一度使う" else "名前と案を使う")
                        }
                        if (applied) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(20.dp))
                            Text("反映しました", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            else -> {
                ScouterNotice(draft?.message?.ifBlank { "案を作成できませんでした。手入力で続けられます。" }
                    ?: "手入力で続けられます。")
                TextButton(onClick = { model.requestSummary() }) { Text("再試行") }
            }
        }
    }
    model.xProgressMessage?.let { message ->
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message)
    }
    model.xError?.let { ScouterNotice(it, isError = true) }
}
