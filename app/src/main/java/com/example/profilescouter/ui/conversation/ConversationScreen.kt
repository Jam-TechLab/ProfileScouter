/*
 * 自分と会った人の一覧、人物プロフィール、共有会話履歴、音声送信の状況を表示する。
 */
package com.example.profilescouter.ui.conversation

import com.example.profilescouter.model.Encounter
import com.example.profilescouter.ui.designsystem.ScouterPage
import com.example.profilescouter.ui.designsystem.ScouterNotice
import com.example.profilescouter.ui.designsystem.ScouterSpace
import com.example.profilescouter.ui.designsystem.ScouterIconButton
import com.example.profilescouter.R

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun conversationTime(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

@Composable
internal fun ConversationScreen(model: ConversationViewModel, onOwnProfile: () -> Unit) {
    val context = LocalContext.current
    val ownProfile = context.getSharedPreferences("own_profile", 0)
    val ownId = ownProfile.getLong("person_id", 0)
    LaunchedEffect(Unit) { model.refreshEncounters() }
    var person by remember { mutableStateOf<Encounter?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var resendId by remember { mutableStateOf<String?>(null) }
    var showPending by remember { mutableStateOf(false) }
    var showConnection by remember(person?.personId) { mutableStateOf(false) }
    BackHandler(enabled = person != null) { person = null }
    ScouterPage(person?.name ?: "会った人", if (person == null) "相手を選ぶと、プロフィールと会話履歴を確認できます。"
        else "プロフィールと共有の会話履歴。他の端末で記録した会話も含みます。") {
        if (person == null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("最近会った人", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ScouterIconButton(R.drawable.ic_refresh, "会った人を更新", { model.refreshEncounters() }, enabled = !model.peopleLoading)
            }
            if (model.peopleLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            model.peopleError?.let { ScouterNotice(it) }
            if (model.avatarErrors.isNotEmpty()) ScouterNotice(
                "顔写真を保存できない人物がいます。カメラでもう一度認識してください。\n${model.avatarErrors.values.first()}", isError = true)
            if (model.encounters.isEmpty()) Text("カメラで人物を認識すると、ここに追加されます。")
            val people = listOf<Encounter?>(null) +
                model.encounters.filter { it.personId != ownId }.sortedByDescending { it.lastSeen }
            people.chunked(3).forEach { entries ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ScouterSpace.md)) {
                    entries.forEach { entry ->
                        if (entry == null) PersonTile(ownProfile.getString("name", "").orEmpty().ifBlank { "自分" },
                            ownProfile.getString("photo_path", File(context.noBackupFilesDir, "own-profile.jpg").path).orEmpty(),
                            model.avatarRevision, Modifier.weight(1f),
                            isOwn = true, onClick = onOwnProfile)
                        else PersonAvatar(entry, model, Modifier.weight(1f)) { person = entry; model.loadHistory(entry) }
                    }
                    repeat(3 - entries.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            HorizontalDivider()
            if (model.pending.isNotEmpty()) TextButton(onClick = { showPending = !showPending }) {
                Text(if (showPending) "送信状況・エラーを閉じる" else "送信状況・エラー（${model.pending.size}件）")
            }
            if (showPending) model.pending.sortedByDescending { it.endedAt }.forEach { item ->
                    Text("${item.name} · ${conversationTime(item.startedAt)}", style = MaterialTheme.typography.titleSmall)
                    Text(model.audioDetails(item), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (model.checkingId == item.id) "保存済みの結果を確認中（音声は再送しません）"
                        else if (item.error != null && item.awaitingResult) "結果未確認 · PCで処理中の場合があります"
                        else if (item.error != null) "未送信の音声を端末に保存しています"
                        else if (model.uploadingId == item.id) model.uploadStatus else "順番待ち",
                        style = MaterialTheme.typography.bodySmall)
                    if (item.error != null) {
                        var expanded by remember(item.id) { mutableStateOf(false) }
                        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "詳細を閉じる" else "エラーの詳細") }
                        if (expanded) Text("会話ID：${item.id}\n${item.error}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                    Row {
                        if (item.awaitingResult) TextButton(enabled = item.error != null && model.checkingId == null,
                            onClick = { model.checkResult(item.id) }) { Text("結果を確認") }
                        TextButton(enabled = item.error != null && model.checkingId != item.id,
                            onClick = { if (item.awaitingResult) resendId = item.id else model.retry(item.id) }) { Text("再送") }
                        TextButton(enabled = item.error != null && model.checkingId != item.id, onClick = { deleteId = item.id }) { Text("音声を削除") }
                    }
            }
        } else {
            val selected = model.encounters.firstOrNull { it.personId == person!!.personId } ?: person!!
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ScouterIconButton(R.drawable.ic_back, "会った人へ戻る", { person = null })
                ScouterIconButton(R.drawable.ic_refresh, "会話履歴を更新", { model.loadHistory(selected) }, enabled = !model.historyLoading)
            }
            Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                Text("プロフィール", style = MaterialTheme.typography.titleMedium)
                if (selected.affiliation.isNotBlank()) Text(selected.affiliation, style = MaterialTheme.typography.bodyMedium)
                Text(selected.bio.ifBlank { "保存済みのプロフィールはありません。もう一度カメラで認識すると更新されます。" },
                    style = MaterialTheme.typography.bodyLarge)
                Text("最後に認識したときの情報", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {
                    model.useAsOwnProfile(selected)
                    onOwnProfile()
                }) { Text("自分のプロフィールとして使う") }
            }
            HorizontalDivider()
            Text("会話履歴", style = MaterialTheme.typography.titleMedium)
            model.historyError?.let {
                if (model.historyFetchedAt != null) ScouterNotice("更新できなかったため、保存済みの履歴を表示しています。")
                else ScouterNotice(it, isError = true)
            }
            if (model.historyEntries.isEmpty() && !model.historyLoading) {
                if (model.historyFetchedAt != null) Text("取得した時点では会話履歴がありません。")
                else if (model.historyError == null) Text("会話履歴はまだありません。")
            }
            model.historyEntries.forEach { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                    Text(conversationTime(entry.endedAt), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(entry.summary, style = MaterialTheme.typography.bodyLarge)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            if (model.historyLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (model.historyNext != null) TextButton(enabled = !model.historyLoading,
                onClick = { model.loadHistory(selected, more = true) }) { Text("以前の会話を読み込む") }
            if (model.historyServer.isNotBlank()) TextButton(onClick = { showConnection = !showConnection }) {
                Text(if (showConnection) "取得情報を閉じる" else "履歴の取得情報")
            }
            if (showConnection) Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.xs)) {
                Text("接続先：${model.historyServer}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                model.historyFetchedAt?.let { time ->
                    Text("${if (model.historyFromCache) "端末に保存した履歴" else "PCから取得した履歴"}\n最終取得：${conversationTime(time)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    resendId?.let { id -> AlertDialog(onDismissRequest = { resendId = null },
        title = { Text("音声を再送しますか？") },
        text = { Text("PCで処理が続いている可能性があります。先に「結果を確認」を使い、PC側で処理の停止・失敗を確認してから再送してください。") },
        confirmButton = { TextButton(onClick = { model.retry(id, allowUnconfirmed = true); resendId = null }) { Text("再送する") } },
        dismissButton = { TextButton(onClick = { resendId = null }) { Text("待つ") } }) }
    deleteId?.let { id -> AlertDialog(onDismissRequest = { deleteId = null },
        title = { Text("送信待ちの音声を削除しますか？") },
        text = { Text("この端末の音声だけを削除します。PC側で処理済みの場合、会話履歴は残ります。") },
        confirmButton = { TextButton(onClick = { model.discard(id); deleteId = null }) { Text("削除") } },
        dismissButton = { TextButton(onClick = { deleteId = null }) { Text("キャンセル") } }) }
}

@Composable
private fun PersonAvatar(person: Encounter, model: ConversationViewModel, modifier: Modifier, onClick: () -> Unit) {
    PersonTile(person.name, model.avatar(person).absolutePath, model.avatarRevision, modifier, onClick = onClick)
}

@Composable
internal fun PersonTile(name: String, path: String, revision: Int, modifier: Modifier,
    isOwn: Boolean = false, onClick: () -> Unit) {
    val bitmap by produceState<Bitmap?>(null, path, revision) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path) }
    }
    // Composeが描画中の画像を参照し続けるため、明示的にrecycleせずGCへ任せる。
    Surface(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.medium,
        color = Color.Transparent) {
        Column(Modifier.padding(vertical = ScouterSpace.md, horizontal = ScouterSpace.xs), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
            Surface(Modifier.size(72.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                val image = bitmap
                if (image != null) Image(image.asImageBitmap(), "${name}の顔写真", Modifier.fillMaxSize().clip(CircleShape),
                    contentScale = ContentScale.Crop)
                else Box(contentAlignment = Alignment.Center) { Text(name.take(1), style = MaterialTheme.typography.headlineSmall) }
            }
            Text(name, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (isOwn && name != "自分") Text("自分", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
