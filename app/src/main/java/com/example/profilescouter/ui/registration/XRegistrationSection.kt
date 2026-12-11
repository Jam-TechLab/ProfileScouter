/*
 * 新規登録に必要なX認証、取得情報とプロフィール案の確認・入力への反映を表示する。
 * 認証と要約の成否を分け、生成できない場合は手入力で続けられるようにする。
 */
package com.example.profilescouter.ui.registration

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.profilescouter.ui.designsystem.*

@Composable
internal fun XRegistrationSection(model: RegistrationViewModel, onBeginX: () -> Unit,
    onApply: (String, String) -> Unit) {
    val user = model.xUser
    if (user == null) {
        Text("Xと連携してプロフィールを登録", style = MaterialTheme.typography.titleLarge)
        Text("Xの自己紹介と最近の投稿からプロフィール案を作ります。内容は確認・編集してから登録できます。",
            style = MaterialTheme.typography.bodyLarge)
        Text("認証はブラウザで行います。取得する情報とアカウントを確認して許可してください。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (model.xSessionId != null) TextButton(enabled = !model.xBusy, onClick = { model.refreshX() }) { Text("認証状態を確認") }
    } else {
        ScouterSection("連携したXアカウント") {
            Column(Modifier.padding(ScouterSpace.md), verticalArrangement = Arrangement.spacedBy(ScouterSpace.xs)) {
                Text(user.name.ifBlank { user.username }, style = MaterialTheme.typography.titleMedium)
                Text("@${user.username}", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (user.description.isNotBlank()) Text(user.description, style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = !model.xBusy, onClick = onBeginX) { Text("別のアカウントで連携") }
            }
        }
        Text("プロフィール案", style = MaterialTheme.typography.titleMedium)
        val draft = model.xDraft
        when {
            model.summaryBusy -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("自己紹介と最近の投稿を要約しています。先に手入力や撮影を進めることもできます。",
                    style = MaterialTheme.typography.bodyMedium)
            }
            draft?.status == "ready" -> {
                Text(draft.summary, style = MaterialTheme.typography.bodyLarge)
                Text("${draft.postCount}件の投稿と自己紹介を使用。内容を確認してから反映してください。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { onApply(user.name.ifBlank { user.username }, draft.summary) }) {
                    Text("名前とプロフィール案を入力に反映")
                }
            }
            else -> ScouterNotice(draft?.message?.ifBlank { "プロフィール案を作れませんでした。手入力で続けられます。" }
                ?: "プロフィール案を取得できていません。手入力で続けられます。")
        }
        if (!model.summaryBusy) TextButton(onClick = { model.requestSummary() }) { Text("プロフィール案を作り直す") }
        TextButton(onClick = { onApply(user.name.ifBlank { user.username }, user.description) }) { Text("Xの名前と自己紹介を入力に反映") }
    }
    model.xProgressMessage?.let { message ->
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message)
    }
    model.xError?.let { ScouterNotice(it, isError = true) }
}
