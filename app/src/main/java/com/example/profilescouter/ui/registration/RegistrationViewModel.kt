/*
 * プロフィール登録の送信中・成功・失敗の状態を保持し、画面回転による重複送信を防ぐ。
 */
package com.example.profilescouter.ui.registration

import com.example.profilescouter.data.registration.RegistrationRejected
import com.example.profilescouter.data.registration.RegistrationRepository
import com.example.profilescouter.model.FaceDirection
import com.example.profilescouter.model.XAccount
import com.example.profilescouter.model.XProfileDraft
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
    var xProgressMessage: String? by mutableStateOf(null); private set
    val xBusy: Boolean get() = xProgressMessage != null
    var xError: String? by mutableStateOf(null); private set
    var xDraft: XProfileDraft? by mutableStateOf(null); private set
    var summaryBusy by mutableStateOf(false); private set
    private var xServer = ""
    private var summaryJob: Job? = null
    val xAuthenticated: Boolean get() = xUser != null && xSessionId != null

    private fun configuredServer() = normalizeServerUrl(getApplication<Application>()
        .getSharedPreferences("server_connection", 0).getString("base_url", "").orEmpty())

    fun beginX(openBrowser: (String) -> Unit) {
        if (xBusy || state == RegistrationState.Sending) return
        summaryJob?.cancel()
        xProgressMessage = "Xの認証ページを開いています…"
        xError = null; xUser = null; xSessionId = null; xDraft = null; summaryBusy = false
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
        if (id == null || id != xSessionId) {
            xError = "この登録のX認証を確認できません。もう一度Xと連携してください"
            return
        }
        refreshX()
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
                    "x_authenticated" -> { xUser = result.user; xError = null; if (xDraft == null && !summaryBusy) requestSummary() }
                    "registered" -> { xUser = null; state = RegistrationState.Failed("PCでは登録済みです。再登録せず、登録結果を確認してください", true) }
                    else -> { xUser = null; xError = "Xの認証がまだ完了していません。ブラウザで許可してから戻ってください" }
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { xError = error.message ?: "Xの認証を確認できませんでした"; xUser = null }
            finally { xProgressMessage = null }
        }
    }

    fun requestSummary() {
        val id = xSessionId ?: return
        if (!xAuthenticated || summaryJob?.isActive == true) return
        summaryBusy = true; xDraft = null
        val server = xServer
        summaryJob = viewModelScope.launch {
            try {
                val repository = RegistrationRepository(server)
                var draft = withContext(Dispatchers.IO) { repository.xSummary(id, start = true) }
                withTimeout(900_000) {
                    while (draft.status == "pending") {
                        delay(2000)
                        draft = withContext(Dispatchers.IO) { repository.xSummary(id) }
                    }
                }
                if (id == xSessionId) xDraft = draft
            } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
                if (id == xSessionId) xDraft = XProfileDraft("error", "", "要約の確認がタイムアウトしました。手入力で登録を続けられます。", 0)
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { if (id == xSessionId) xDraft = XProfileDraft("error", "", "プロフィール案を取得できませんでした。手入力で登録を続けられます。", 0) }
            finally { if (id == xSessionId) summaryBusy = false }
        }
    }

    fun reset() {
        if (state == RegistrationState.Sending) return
        summaryJob?.cancel(); xSessionId = null; xUser = null; xDraft = null; xError = null; summaryBusy = false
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
                if (personId == null) check(xAuthenticated && xServer == normalizeServerUrl(base)) { "先にXと連携してください" }
                val id = withContext(Dispatchers.IO) {
                    val repository = RegistrationRepository(base)
                    val registeredId = if (personId != null) {
                        repository.update(personId, name, department, description); personId
                    } else {
                        val photos = FaceDirection.entries.associateWith { File(paths[it.ordinal]).readBytes() }
                        repository.register(name, department, description, photos, requireNotNull(xSessionId))
                    }
                    val context = getApplication<Application>()
                    context.getSharedPreferences("own_profile", 0).edit().putLong("person_id", registeredId)
                        .putString("name", name.trim()).putString("department", department.trim())
                        .putString("description", description.trim()).apply()
                    if (personId == null) xUser?.let { account ->
                        context.getSharedPreferences("own_profile", 0).edit().putString("x_id", account.id)
                            .putString("x_username", account.username).apply()
                    }
                    if (personId == null) runCatching {
                        File(paths[FaceDirection.FRONT.ordinal]).copyTo(File(context.noBackupFilesDir, "own-profile.jpg"), overwrite = true)
                        context.getSharedPreferences("own_profile", 0).edit()
                            .putString("photo_path", File(context.noBackupFilesDir, "own-profile.jpg").path).apply()
                    }
                    registeredId
                }
                state = RegistrationState.Done(id)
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
