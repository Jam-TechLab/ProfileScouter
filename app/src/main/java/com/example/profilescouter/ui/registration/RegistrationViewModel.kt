/*
 * プロフィール登録の送信中・成功・失敗の状態を保持し、画面回転による重複送信を防ぐ。
 */
package com.example.profilescouter.ui.registration

import com.example.profilescouter.data.registration.RegistrationRejected
import com.example.profilescouter.data.registration.RegistrationRepository
import com.example.profilescouter.model.FaceDirection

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

    fun reset() { if (state != RegistrationState.Sending) state = RegistrationState.Ready }

    fun markInterrupted() {
        if (state == RegistrationState.Ready)
            state = RegistrationState.Failed("前回の登録結果を復元できませんでした", uncertain = true)
    }

    fun submit(base: String, name: String, department: String, description: String, paths: List<String>, personId: Long? = null) {
        if (state == RegistrationState.Sending || state is RegistrationState.Done) return
        state = RegistrationState.Sending
        viewModelScope.launch {
            try {
                val id = withContext(Dispatchers.IO) {
                    val repository = RegistrationRepository(base)
                    val registeredId = if (personId != null) {
                        repository.update(personId, name, department, description); personId
                    } else {
                        val photos = FaceDirection.entries.associateWith { File(paths[it.ordinal]).readBytes() }
                        repository.register(name, department, description, photos)
                    }
                    val context = getApplication<Application>()
                    context.getSharedPreferences("own_profile", 0).edit().putLong("person_id", registeredId)
                        .putString("name", name.trim()).putString("department", department.trim())
                        .putString("description", description.trim()).apply()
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
