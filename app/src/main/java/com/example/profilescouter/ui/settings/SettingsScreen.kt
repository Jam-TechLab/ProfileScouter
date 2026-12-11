/*
 * PC接続、会話録音の時間、顔枠・解析の設定をまとめた独立画面。
 * 人物プロフィールは「会った人」から扱う。
 */
package com.example.profilescouter.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import com.example.profilescouter.R
import androidx.compose.ui.Modifier
import com.example.profilescouter.ui.conversation.ConversationViewModel
import com.example.profilescouter.ui.designsystem.*

@Composable
internal fun SettingsScreen(model: ConversationViewModel, showBoxes: Boolean, analysisEnabled: Boolean,
    onConnection: () -> Unit, onBoxesChanged: (Boolean) -> Unit, onAnalysisChanged: (Boolean) -> Unit) {
    var showRecordingHelp by rememberSaveable { mutableStateOf(false) }
    ScouterPage("設定", "") {
        ScouterSection("接続") {
            ScouterAction("PCに接続", "", onConnection)
        }
        Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.md)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("会話録音", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ScouterIconButton(if (showRecordingHelp) R.drawable.ic_close else R.drawable.ic_info, if (showRecordingHelp) "録音の説明を閉じる" else "録音の説明",
                    { showRecordingHelp = !showRecordingHelp })
            }
            if (showRecordingHelp) Text("相手に録音を伝えてから開始してください。画面を離れると録音は終了し、送信処理は続きます。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("相手を見失ってからの待機時間", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                listOf(10, 30, 60, 120).forEach { seconds ->
                    FilterChip(selected = model.graceSeconds == seconds,
                        onClick = { model.configure(seconds, model.maxMinutes) },
                        label = { Text(if (seconds < 60) "${seconds}秒" else "${seconds / 60}分") })
                }
            }
            if (showRecordingHelp) Text("待機中の音声は送信しません。待機時間を除いて10秒以下なら送信せずに終了します。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("1回の録音の長さ", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                listOf(1, 3, 5, 10).forEach { minutes ->
                    FilterChip(selected = model.maxMinutes == minutes,
                        onClick = { model.configure(model.graceSeconds, minutes) }, label = { Text("${minutes}分") })
                }
            }
            if (showRecordingHelp) Text("上限に達すると送信し、同じ相手との録音を続けます。別の人物や複数人を認識した場合は区切ります。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ScouterSection("カメラ表示・動作確認") {
            ScouterSwitch("顔の枠と認識の詳細", "顔枠・人物ID・推定距離をカメラ画面に表示", showBoxes, onBoxesChanged)
            HorizontalDivider()
            ScouterSwitch("顔の解析", "オフにすると顔検出と人物認識を停止", analysisEnabled, onAnalysisChanged)
        }
    }
}
