/*
 * X連携の有無を選べるプロフィール登録と、登録後の投稿取り込みの状態を保持する。
 * 画面回転による重複送信を防ぎ、長い解析はPCへ依頼して結果だけを照会する。
 */
package com.example.profilescouter.ui.registration

import com.example.profilescouter.data.conversation.ConversationClient
import com.example.profilescouter.data.registration.RegistrationRejected
import com.example.profilescouter.data.registration.RegistrationRepository
import com.example.profilescouter.model.FaceDirection
import com.example.profilescouter.model.XAccount
import com.example.profilescouter.model.XImportStatus
import com.example.profilescouter.core.network.normalizeServerUrl

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.io.File

internal sealed interface RegistrationState {
    data object Ready : RegistrationState
    data object Sending : RegistrationState
    data class Done(val personId: Long) : RegistrationState
    data class Failed(val message: String, val uncertain: Boolean) : RegistrationState
}

/** Activity-scoped: a configuration change must not start a second registration. */
internal class RegistrationViewModel(application: Application) : AndroidViewModel(application) {
    var state: RegistrationState by mutableStateOf(RegistrationState.Ready)
        private set
    var xSessionId: String? by mutableStateOf(null); private set
    var xUser: XAccount? by mutableStateOf(null); private set
    var xSkipped: Boolean by mutableStateOf(false); private set
    var xProgressMessage: String? by mutableStateOf(null); private set
    val xBusy: Boolean get() = xProgressMessage != null
    var xError: String? by mutableStateOf(null); private set
    var xImport: XImportStatus? by mutableStateOf(null); private set
    private var xServer = ""
    private var importJob: Job? = null
    var ownConversationSummary: String? by mutableStateOf(null); private set
    var ownConversationError: String? by mutableStateOf(null); private set
    var ownConversationLoading by mutableStateOf(false); private set
    private var ownConversationJob: Job? = null

    /** 登録時の自己紹介を保持しつつ、DBに保存された自分の最新会話を取得する。 */
    fun refreshOwnConversation(personId: Long) {
        ownConversationJob?.cancel()
        ownConversationSummary = null; ownConversationError = null; ownConversationLoading = true
        ownConversationJob = viewModelScope.launch {
            try {
                val server = configuredServer()
                val page = withContext(Dispatchers.IO) { ConversationClient(server).history(personId, limit = 1) }
                ownConversationSummary = page.entries.firstOrNull()?.summary
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { ownConversationError = "前回の会話を取得できませんでした：${error.message}" }
            finally { if (kotlinx.coroutines.currentCoroutineContext().isActive) ownConversationLoading = false }
        }
    }
    val xAuthenticated: Boolean get() = xUser != null && xSessionId != null

    private fun configuredServer() = normalizeServerUrl(getApplication<Application>()
        .getSharedPreferences("server_connection", 0).getString("base_url", "").orEmpty())

    fun beginX(openBrowser: (String) -> Unit) {
        if (xBusy || state == RegistrationState.Sending) return
        xSkipped = false
        xProgressMessage = "Xの認証ページを開いています…"
        xError = null; xUser = null; xSessionId = null
        viewModelScope.launch {
            try {
                val base = configuredServer()
                val repository = RegistrationRepository(base)
                val id = withContext(Dispatchers.IO) { repository.startXRegistration() }
                xServer = base; xSessionId = id
                openBrowser(repository.xLoginUrl(id))
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { xError = error.message ?: "X連携を開始できませんでした" }
            finally { xProgressMessage = null }
        }
    }

    fun acceptXReturn(id: String?) {
        if (xSkipped) return
        if (id == null || id != xSessionId) {
            xError = "この登録のX認証を確認できません。もう一度Xと連携してください"
            return
        }
        refreshX()
    }

    fun skipX() {
        if (xBusy || state == RegistrationState.Sending || state is RegistrationState.Done) return
        xSkipped = true
        xSessionId = null; xUser = null; xError = null; xImport = null
        xServer = ""
    }

    fun refreshX() {
        val id = xSessionId ?: return
        if (xBusy || state == RegistrationState.Sending || state is RegistrationState.Done) return
        xProgressMessage = "Xの認証結果を確認しています…"
        viewModelScope.launch {
            try {
                check(configuredServer() == xServer) { "接続先が変わりました。X連携をやり直してください" }
                val result = withContext(Dispatchers.IO) { RegistrationRepository(xServer).xStatus(id) }
                if (id != xSessionId) return@launch
                when (result.status) {
                    "x_authenticated" -> { xUser = result.user; xError = null }
                    "registered" -> { xUser = null; state = RegistrationState.Failed("PCでは登録済みです。再登録せず、登録結果を確認してください", true) }
                    "x_auth_failed" -> { xUser = null; xError = result.message.ifBlank { "X認証が完了しませんでした。もう一度連携してください" } }
                    else -> { xUser = null; xError = "Xの認証がまだ完了していません。ブラウザで許可してから戻ってください" }
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { xError = error.message ?: "Xの認証を確認できませんでした"; xUser = null }
            finally { xProgressMessage = null }
        }
    }

    fun importXPosts() {
        val id = xSessionId ?: return
        if (state !is RegistrationState.Done || importJob?.isActive == true) return
        xImport = XImportStatus("pending", "投稿の取り込みを開始しています…", 0, 0, 0)
        val server = xServer
        importJob = viewModelScope.launch {
            try {
                val repository = RegistrationRepository(server)
                var result = withContext(Dispatchers.IO) { repository.xImport(id, start = true) }
                xImport = result
                withTimeout(900_000) {
                    while (result.status in setOf("pending", "fetching", "analyzing")) {
                        delay(2000)
                        result = withContext(Dispatchers.IO) { repository.xImport(id) }
                        xImport = result
                    }
                }
            } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
                xImport = xImport?.copy(status = "error", message = "取り込み結果の確認を終了しました。PC側では処理が続いている可能性があります。")
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { xImport = xImport?.copy(status = "error", message = "投稿の取り込み結果を確認できません。プロフィールの登録は完了しています。") }
        }
    }

    fun reset() {
        if (state == RegistrationState.Sending) return
        xSessionId = null; xUser = null; xError = null; xSkipped = false
        state = RegistrationState.Ready
    }

    fun markInterrupted() {
        if (state == RegistrationState.Ready)
            state = RegistrationState.Failed("前回の登録結果を復元できませんでした", uncertain = true)
    }

    fun submit(base: String, name: String, department: String, description: String, paths: List<String>, personId: Long? = null) {
        if (state == RegistrationState.Sending || state is RegistrationState.Done) return
        state = RegistrationState.Sending
        viewModelScope.launch {
            try {
                if (personId == null) check(xSkipped || (xAuthenticated && xServer == normalizeServerUrl(base))) {
                    "X連携を完了するか、スキップしてください"
                }
                val id = withContext(Dispatchers.IO) {
                    val repository = RegistrationRepository(base)
                    val registeredId = if (personId != null) {
                        repository.update(personId, name, department, description); personId
                    } else {
                        val photos = FaceDirection.entries.associateWith { File(paths[it.ordinal]).readBytes() }
                        repository.register(name, department, description, photos, if (xSkipped) null else requireNotNull(xSessionId))
                    }
                    val context = getApplication<Application>()
                    context.getSharedPreferences("own_profile", 0).edit().putLong("person_id", registeredId)
                        .putString("name", name.trim()).putString("department", department.trim())
                        .putString("description", description.trim()).apply()
                    if (personId == null) {
                        val editor = context.getSharedPreferences("own_profile", 0).edit()
                        val account = xUser
                        if (account != null) editor.putString("x_id", account.id).putString("x_username", account.username)
                        else editor.remove("x_id").remove("x_username")
                        editor.apply()
                    }
                    if (personId == null) runCatching {
                        File(paths[FaceDirection.FRONT.ordinal]).copyTo(File(context.noBackupFilesDir, "own-profile.jpg"), overwrite = true)
                        context.getSharedPreferences("own_profile", 0).edit()
                            .putString("photo_path", File(context.noBackupFilesDir, "own-profile.jpg").path).apply()
                    }
                    registeredId
                }
                state = RegistrationState.Done(id)
                if (personId == null && !xSkipped) importXPosts()
            } catch (exception: CancellationException) { throw exception }
            catch (exception: Exception) {
                val message = when (exception) {
                    is java.net.ConnectException -> "PCへ接続できません。アドレス・ポート・Wi-FiとPC側の起動設定を確認してください"
                    is java.net.SocketTimeoutException -> "応答がタイムアウトしました"
                    else -> exception.message ?: "登録結果を確認できませんでした"
                }
                state = RegistrationState.Failed(message, personId == null && exception !is RegistrationRejected)
            }
        }
    }
}
