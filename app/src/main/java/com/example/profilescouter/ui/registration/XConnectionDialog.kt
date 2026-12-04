/*
 * X連携の説明と、PC側の連携開始ページをブラウザで開く画面。
 * OAuth認証・DB保存はPC側が担当し、ブラウザを開いただけでは連携済みと扱わない。
 */
package com.example.profilescouter.ui.registration

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.profilescouter.ui.designsystem.ScouterNotice
import com.example.profilescouter.ui.designsystem.ScouterSpace
import java.net.URI

@Composable
internal fun XConnectionDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("x_connection", 0) }
    var address by rememberSaveable { mutableStateOf(preferences.getString("start_url", "").orEmpty()) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(ScouterSpace.lg),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Xと連携", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onDismiss) { Text("閉じる") }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(horizontal = ScouterSpace.lg),
                    verticalArrangement = Arrangement.spacedBy(ScouterSpace.lg)) {
                    Text("Xのプロフィールや最近のポストを取得し、スカウターの人物情報に活用する予定です。",
                        style = MaterialTheme.typography.bodyLarge)
                    Text("認証はブラウザで行います。Xの画面でアカウントと取得権限を確認してから許可してください。",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ScouterNotice(if (opened)
                        "ブラウザを開きました。連携結果のアプリへの反映は準備中です。"
                    else "PC側の連携機能は準備中です。連携先が決まり次第、認証を開始できます。")
                    TextButton(onClick = { showSettings = !showSettings }) {
                        Text(if (showSettings) "接続設定を閉じる" else "連携先の接続設定")
                    }
                    if (showSettings) {
                        OutlinedTextField(value = address, onValueChange = {
                            address = it; error = null; opened = false
                        }, label = { Text("PC側の連携開始URL") },
                            placeholder = { Text("http://192.168.1.10:5000/…") },
                            supportingText = { Text("DB担当が用意する、ブラウザで開く開始URLを入力します。認識用の接続先は変更しません。") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    error?.let { ScouterNotice(it, isError = true) }
                    Spacer(Modifier.height(ScouterSpace.sm))
                }
                Button(modifier = Modifier.fillMaxWidth().padding(ScouterSpace.lg),
                    onClick = {
                        if (address.isBlank()) showSettings = true
                        else try {
                            val input = address.trim()
                            val uri = URI(if (input.contains("://")) input else "http://$input")
                            require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() &&
                                uri.userInfo == null && uri.fragment == null &&
                                (uri.port == -1 || uri.port in 1..65535)) { "連携開始URLの形式を確認してください" }
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri.toString())))
                            preferences.edit().putString("start_url", uri.toString()).apply()
                            address = uri.toString(); error = null; opened = true
                        } catch (exception: Exception) {
                            error = if (exception is java.net.URISyntaxException) "連携開始URLの形式を確認してください"
                                else exception.message ?: "ブラウザを開けませんでした"
                        }
                    }) { Text(if (address.isBlank()) "連携先を設定" else "ブラウザで連携を始める") }
            }
        }
    }
}
