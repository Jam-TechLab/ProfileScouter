/*
 * 顔認識・登録・履歴で共通のPC接続先と、APIパスを設定・接続確認する画面。
 */
package com.example.profilescouter.ui.connection

import com.example.profilescouter.core.network.normalizeEndpointPath
import com.example.profilescouter.core.network.normalizeServerUrl
import com.example.profilescouter.data.recognition.RecognitionRepository
import com.example.profilescouter.ui.designsystem.ScouterNotice
import com.example.profilescouter.ui.designsystem.ScouterSheet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.*

@Composable
internal fun ConnectionPanel(onDismiss: () -> Unit) {
    val preferences = LocalContext.current.getSharedPreferences("server_connection", 0)
    var url by remember { mutableStateOf(preferences.getString("base_url", "").orEmpty()
        .removePrefix("http://").let { if (preferences.getString("base_url", "").orEmpty().startsWith("https://"))
            preferences.getString("base_url", "").orEmpty() else it }) }
    var busy by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var healthResponse by remember { mutableStateOf<String?>(null) }
    var healthPath by remember { mutableStateOf(preferences.getString("health_path", "/health").orEmpty()) }
    var imagePath by remember { mutableStateOf(preferences.getString("recognition_path", "/recognize").orEmpty()) }
    var result by remember { mutableStateOf("PCのアドレスを入力して、接続を確認してください。") }
    var xStartUrl by remember { mutableStateOf(preferences.getString("x_start_url", "").orEmpty()) }
    val scope = rememberCoroutineScope()
    fun saveSettings(): String {
        val base = normalizeServerUrl(url)
        val health = normalizeEndpointPath(healthPath)
        val image = normalizeEndpointPath(imagePath)
        preferences.edit().putString("base_url", base).putString("health_path", health)
            .putString("recognition_path", image).putString("x_start_url", xStartUrl.trim()).apply()
        return base
    }

    fun execute(action: suspend () -> String) {
        scope.launch {
            busy = true
            failed = false
            result = "処理中…"
            try { result = action() }
            catch (exception: CancellationException) { throw exception }
            catch (exception: Exception) {
                failed = true
                result = when (exception) {
                    is java.net.ConnectException -> "PCに接続できません。APIの起動・IP・Wi-Fi・ファイアウォールを確認してください。"
                    is java.net.SocketTimeoutException -> "応答がタイムアウトしました。"
                    else -> exception.message ?: exception.javaClass.simpleName
                }
            } finally { busy = false }
        }
    }

    ScouterSheet("PCに接続", "顔認識・プロフィール登録・会話履歴で同じ接続先を使います。", onDismiss,
        dismissEnabled = !busy) {
                OutlinedTextField(value = url, onValueChange = { url = it }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("PCのアドレス") }, placeholder = { Text("192.168.1.10:8000") },
                    supportingText = { Text("http:// は省略できます。HTTPSの場合は https:// を指定。") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true)
                Text("接続先を保存すると、AR画面でPC認識を使用できます。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    execute {
                        val base = saveSettings()
                        val response = withContext(Dispatchers.IO) { RecognitionRepository(base, healthPath, imagePath).health() }
                        healthResponse = response
                        "接続できました。AR画面でPC認識を使用できます。"
                    }
                }) { Text("保存して接続を確認") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                ScouterNotice(result, isError = failed)
                TextButton(enabled = !busy, onClick = { details = !details }) {
                    Text(if (details) "詳細を閉じる" else "APIパス・X連携先")
                }
                if (details) {
                healthResponse?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
                OutlinedTextField(value = healthPath, onValueChange = { healthPath = it }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("接続確認パス（GET）") }, placeholder = { Text("/hello") }, singleLine = true)
                OutlinedTextField(value = imagePath, onValueChange = { imagePath = it }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("画像送信パス（POST）") }, placeholder = { Text("/image") }, singleLine = true)
                OutlinedTextField(value = xStartUrl, onValueChange = { xStartUrl = it }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth(), label = { Text("X連携の開始URL（任意）") },
                    supportingText = { Text("PC側の連携ページが用意できたら設定します。") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                TextButton(enabled = !busy, onClick = { execute { saveSettings(); "接続先を保存しました" } }) {
                    Text("設定を保存")
                }
                }
    }
}
