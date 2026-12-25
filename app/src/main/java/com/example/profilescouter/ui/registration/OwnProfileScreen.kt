/*
 * プロフィールの入力、正面・左右の撮影、内容確認、PCへの登録と結果表示を行う画面。
 */
package com.example.profilescouter.ui.registration

import com.example.profilescouter.core.camera.bitmapToJpeg
import com.example.profilescouter.core.network.normalizeServerUrl
import com.example.profilescouter.model.FaceDirection
import com.example.profilescouter.model.validateRegistration
import com.example.profilescouter.ui.designsystem.ScouterNotice
import com.example.profilescouter.ui.designsystem.ScouterSpace
import com.example.profilescouter.ui.designsystem.ScouterIconButton
import com.example.profilescouter.R

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import java.io.File

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun OwnProfileScreen(initialSetup: Boolean = false, onClose: () -> Unit) {
    val context = LocalContext.current
    val model = remember(context) { ViewModelProvider(context as ComponentActivity)[RegistrationViewModel::class.java] }
    val preferences = remember { context.getSharedPreferences("server_connection", 0) }
    val ownProfile = remember { context.getSharedPreferences("own_profile", 0) }
    val personId = remember { ownProfile.getLong("person_id", 0).takeIf { it > 0 } }
    val scope = rememberCoroutineScope()
    val address = preferences.getString("base_url", "").orEmpty()
    var editing by rememberSaveable { mutableStateOf(personId == null) }
    var name by rememberSaveable { mutableStateOf(ownProfile.getString("name", "").orEmpty()) }
    var department by rememberSaveable { mutableStateOf(ownProfile.getString("department", "").orEmpty()) }
    var description by rememberSaveable { mutableStateOf(ownProfile.getString("description", "").orEmpty()) }
    var photos by rememberSaveable { mutableStateOf(arrayListOf("", "", "")) }
    var showCamera by rememberSaveable { mutableStateOf(false) }
    var pendingDirection by rememberSaveable { mutableIntStateOf(0) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmRetry by remember { mutableStateOf(false) }
    val state = model.state
    val busy = preparing || state == RegistrationState.Sending || model.xBusy
    val needsX = personId == null && !model.xAuthenticated && !model.xSkipped
    val scroll = rememberScrollState()
    LaunchedEffect(step, needsX, editing) { scroll.scrollTo(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, personId, address, editing) {
        if (personId != null && !editing) lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.refreshOwnConversation(personId)
        }
    }
    DisposableEffect(lifecycleOwner, model) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && model.xUser == null) model.refreshX()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun beginX() = model.beginX { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    val directory = remember { File(context.cacheDir, "profile_capture").apply { mkdirs() } }

    fun removePhoto(path: String?) {
        path?.takeIf { it.isNotEmpty() }?.let {
            val file = File(it)
            if (file.parentFile?.canonicalPath == directory.canonicalPath) file.delete()
        }
    }
    fun clearPhotos() { photos.forEach { removePhoto(it) }; photos = arrayListOf("", "", "") }
    fun leave() { if (!busy) { clearPhotos(); model.reset(); onClose() } }
    fun close() {
        if (!busy) {
            if (!editing || state is RegistrationState.Done || (name.isBlank() && department.isBlank() &&
                    description.isBlank() && photos.all { it.isEmpty() })) leave()
            else confirmLeave = true
        }
    }
    fun back() {
        if (busy) return
        if (editing && !needsX && step > 0 && state !is RegistrationState.Done) {
            step = if (personId != null) 0 else step - 1
            error = null
        } else close()
    }
    BackHandler { back() }
    LaunchedEffect(Unit) {
        if (submitted && model.state == RegistrationState.Ready) model.markInterrupted()
    }
    LaunchedEffect(state) { if (state is RegistrationState.Done) clearPhotos() }

    fun preparePhoto(file: File, direction: Int) {
        val path = file.path
        scope.launch {
            preparing = true; error = null
            try {
                val candidate = withContext(Dispatchers.IO) { readRegistrationPhoto(File(path)) }
                try {
                    // Side profiles may be rejected by ML Kit; their final validation belongs to Python.
                    if (direction == FaceDirection.FRONT.ordinal)
                        withContext(NonCancellable) { validateRegistrationFace(candidate) }
                    withContext(Dispatchers.IO) {
                        val bytes = bitmapToJpeg(candidate, maxEdge = 1280)
                        File(path).writeBytes(bytes)
                    }
                } finally { candidate.recycle() }
                removePhoto(photos[direction])
                photos = ArrayList(photos.toMutableList().also { it[direction] = path })
            } catch (exception: CancellationException) { removePhoto(path); throw exception }
            catch (exception: Exception) { removePhoto(path); error = exception.message ?: "写真を準備できませんでした" }
            finally { preparing = false }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) showCamera = true else error = "顔写真の撮影にはカメラの許可が必要です"
    }
    fun validate(requirePhotos: Boolean = true) {
        validateRegistration(name, department, description)
        require(address.isNotBlank()) { "「設定 → PCに接続」で接続先を指定してください" }
        normalizeServerUrl(address)
        if (personId == null) require(model.xAuthenticated || model.xSkipped) { "X連携を完了するか、スキップしてください" }
        if (personId == null && requirePhotos) require(photos.all { it.isNotEmpty() && File(it).isFile }) { "3方向の写真を撮影してください" }
    }
    fun submit() {
        try {
            validate()
            val base = normalizeServerUrl(address)
            error = null; submitted = true
            model.submit(base, name, department, description, photos.toList(), personId)
        } catch (exception: Exception) { error = exception.message }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            TopAppBar(title = { Text(if (state is RegistrationState.Done) "保存完了" else if (personId != null) "自分のプロフィール" else "プロフィール登録") },
                navigationIcon = { ScouterIconButton(R.drawable.ic_back, "戻る", enabled = !busy, onClick = ::back) },
                actions = {
                    if (initialSetup && state !is RegistrationState.Done)
                        TextButton(enabled = !busy, onClick = ::close) { Text("あとで登録") }
                })
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = ScouterSpace.lg),
                verticalArrangement = Arrangement.spacedBy(ScouterSpace.lg)) {
                if (editing && state !is RegistrationState.Done) RegistrationProgress(
                    if (personId == null && !model.xSkipped) listOf("X連携（任意）", "プロフィール", "顔写真", "確認")
                    else if (personId == null) listOf("プロフィール", "顔写真", "確認") else listOf("プロフィール", "確認"),
                    if (personId == null) { if (needsX) 0 else if (model.xSkipped) step else step + 1 } else if (step == 0) 0 else 1)
                if (personId != null && !editing) {
                    ProfileReview(name, department, description,
                        ownProfile.getString("photo_path", File(context.noBackupFilesDir, "own-profile.jpg").path).orEmpty())
                    ownProfile.getString("x_username", null)?.let { Text("X：@$it", style = MaterialTheme.typography.bodyMedium) }
                    if (model.ownConversationLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    model.ownConversationSummary?.let { summary ->
                        Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                            Text("前回の会話", style = MaterialTheme.typography.titleMedium)
                            Text(summary, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    model.ownConversationError?.let { ScouterNotice(it, isError = true) }
                    model.xImport?.let { XImportProgress(it) }
                } else if (state is RegistrationState.Done) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text(if (personId == null) "登録しました" else "保存しました", style = MaterialTheme.typography.titleLarge)
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                    model.xImport?.let { XImportProgress(it) }
                } else if (needsX) {
                    XRegistrationSection(model, ::beginX, onApply = { _, _ -> })
                    OutlinedButton(enabled = !busy, onClick = { model.skipX(); error = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("X連携せずに登録")
                    }
                } else {
                    if (step == 0) {
                        if (personId == null && !model.xSkipped) XRegistrationSection(model, ::beginX, onApply = { xName, xBio ->
                            name = xName.take(100); description = xBio.take(1000)
                        })
                        if (personId == null && model.xSkipped) TextButton(enabled = !busy, onClick = ::beginX) {
                            Text("Xと連携する（任意）")
                        }
                        OutlinedTextField(name, { if (it.length <= 100) name = it }, enabled = !busy, singleLine = true,
                            label = { Text("名前（必須）") },
                            supportingText = if (name.length >= 90) ({ Text("${name.length}/100") }) else null,
                            modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(department, { if (it.length <= 100) department = it }, enabled = !busy, singleLine = true,
                            label = { Text("所属") },
                            supportingText = if (department.length >= 90) ({ Text("${department.length}/100") }) else null,
                            modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(description, { if (it.length <= 1000) description = it }, enabled = !busy,
                            label = { Text("自己紹介") },
                            supportingText = if (description.length >= 900) ({ Text("${description.length}/1000") }) else null,
                            minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth())
                        if (personId != null) ScouterNotice("プロフィール更新はPC側の対応待ちです。")
                    } else if (step == 1 && personId == null) {
                        Text("3方向の顔を撮影", style = MaterialTheme.typography.titleLarge)
                        Text("向きの枠をタップして撮影します。", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                            FaceDirection.entries.forEach { direction ->
                                RegistrationPhotoTile(direction, photos[direction.ordinal], Modifier.weight(1f), enabled = !busy) {
                                    pendingDirection = direction.ordinal
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) showCamera = true
                                    else permission.launch(Manifest.permission.CAMERA)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically) {
                            val count = photos.count { it.isNotEmpty() }
                            if (count == 3) Icon(painterResource(R.drawable.ic_check), contentDescription = null,
                                modifier = Modifier.size(20.dp))
                            Text(if (count == 3) "3枚とも撮影済み" else "$count / 3枚 撮影済み",
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        Text(if (personId == null) "この内容で登録します" else "変更内容の確認", style = MaterialTheme.typography.titleLarge)
                        ProfileReview(name.trim(), department.trim(), description.trim(),
                            if (personId == null) photos[0] else ownProfile.getString("photo_path", "").orEmpty())
                        if (personId == null) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                                FaceDirection.entries.forEach { direction ->
                                    RegistrationPhotoTile(direction, photos[direction.ordinal], Modifier.weight(1f), enabled = !busy) { step = 1 }
                                }
                            }
                            model.xUser?.let { Text("X：@${it.username}", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                if (state is RegistrationState.Failed) ScouterNotice(state.message +
                    if (state.uncertain) "\n登録済みの可能性があります。再送前にPC側で確認してください。" else "", isError = true)
                error?.let { ScouterNotice(it, isError = true) }
                if (preparing || state == RegistrationState.Sending) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (preparing) "写真を準備しています…" else "登録しています…", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(ScouterSpace.sm))
            }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth().padding(ScouterSpace.lg), onClick = {
                if (state is RegistrationState.Done) leave()
                else if (personId != null && !editing) editing = true
                else if (needsX) beginX()
                else if (step == 0) {
                    try { validate(requirePhotos = false); error = null; step = if (personId == null) 1 else 2 }
                    catch (exception: Exception) { error = exception.message }
                } else if (step == 1) {
                    try { validate(); error = null; step = 2 } catch (exception: Exception) { error = exception.message }
                } else if (state is RegistrationState.Failed && state.uncertain) confirmRetry = true
                else submit()
            }) { Text(if (state is RegistrationState.Done) "完了" else if (personId != null && !editing) "編集"
                else if (needsX) "Xと連携" else if (step == 0) "次へ" else if (step == 1) "確認へ" else if (personId == null) "登録する" else "保存する") }
        }
    }
    if (showCamera) RegistrationCamera(FaceDirection.entries[pendingDirection], directory,
        onDismiss = { showCamera = false }, onCaptured = { file ->
            showCamera = false
            preparePhoto(file, pendingDirection)
        })
    if (confirmLeave) AlertDialog(onDismissRequest = { confirmLeave = false }, title = { Text("入力を破棄しますか？") },
        text = { Text("入力と撮影した一時写真を破棄します。PCに登録済みのデータは削除されません。") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; leave() }) { Text("破棄して戻る") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("編集を続ける") } })
    if (confirmRetry) AlertDialog(onDismissRequest = { confirmRetry = false }, title = { Text("登録を再送しますか？") },
        text = { Text("前回の登録が完了していると、同じ人が重複登録されます。PC側で未登録と確認できた場合だけ再送してください。") },
        confirmButton = { TextButton(onClick = { confirmRetry = false; submit() }) { Text("確認したので再送") } },
        dismissButton = { TextButton(onClick = { confirmRetry = false }) { Text("戻る") } })
}

@Composable
internal fun RegistrationPhotoPreview(path: String, label: String,
    modifier: Modifier = Modifier.fillMaxWidth().height(150.dp), mirrored: Boolean = false) {
    val bitmap by produceState<Bitmap?>(null, path) {
        value = null
        value = if (path.isEmpty()) null else withContext(Dispatchers.IO) { runCatching { readRegistrationPhoto(File(path)) }.getOrNull() }
    }
    val current = bitmap
    // 画面切替後も描画側が参照する場合がある。表示用BitmapはGCで解放する。
    if (current != null) Image(current.asImageBitmap(), "$label の撮影画像",
        // 確認表示だけを鏡像にする。保存・送信する写真は反転しない。
        modifier.graphicsLayer { scaleX = if (mirrored) -1f else 1f }, contentScale = ContentScale.Fit)
    else Box(modifier, contentAlignment = Alignment.Center) {
        if (path.isEmpty()) Icon(painterResource(R.drawable.ic_face), contentDescription = null,
            modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else Text("読込中", style = MaterialTheme.typography.bodyMedium)
    }
}

/** 現在の段階は数と見出しでも伝え、進捗を色だけで区別させない。 */
@Composable
private fun RegistrationProgress(stages: List<String>, current: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
        Text("${current + 1} / ${stages.size}  ${stages[current]}",
            style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(progress = { (current + 1).toFloat() / stages.size }, modifier = Modifier.fillMaxWidth())
    }
}

/** 読むためのプロフィールは枠で囲わず、写真・名前・所属・本文の順に表示する。 */
@Composable
private fun ProfileReview(name: String, department: String, description: String, photo: String) {
    Column(verticalArrangement = Arrangement.spacedBy(ScouterSpace.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ScouterSpace.md)) {
            RegistrationPhotoPreview(photo, "正面", Modifier.size(72.dp).clip(CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ScouterSpace.xs)) {
                Text(name, style = MaterialTheme.typography.titleLarge)
                if (department.isNotBlank()) Text(department, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyLarge)
    }
}

/** 3方向を一度に見渡せる撮影タイル。チェックと文字で完了を伝える。 */
@Composable
private fun RegistrationPhotoTile(direction: FaceDirection, path: String, modifier: Modifier,
    enabled: Boolean = true, onClick: () -> Unit) {
    val title = when (direction) {
        FaceDirection.FRONT -> "正面"
        FaceDirection.LEFT -> "右を向く"
        FaceDirection.RIGHT -> "左を向く"
    }
    Surface(onClick = onClick, enabled = enabled, modifier = modifier, shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(ScouterSpace.sm), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
            if (path.isEmpty()) FaceDirectionCue(direction, Modifier.fillMaxWidth().aspectRatio(0.8f))
            else RegistrationPhotoPreview(path, direction.label, Modifier.fillMaxWidth().aspectRatio(0.8f),
                mirrored = direction != FaceDirection.FRONT)
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ScouterSpace.xs)) {
                Icon(painterResource(if (path.isNotEmpty()) R.drawable.ic_check else R.drawable.ic_nav_camera),
                    contentDescription = null, modifier = Modifier.size(16.dp))
                Text(if (path.isNotEmpty()) "撮影済み" else "撮影する", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** 本人が向く方向を顔と矢印で示す。左右の写真名を読み替える必要を減らす。 */
@Composable
internal fun FaceDirectionCue(direction: FaceDirection, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (direction == FaceDirection.RIGHT) Icon(painterResource(R.drawable.ic_back), contentDescription = null,
            modifier = Modifier.size(20.dp))
        Icon(painterResource(R.drawable.ic_face), contentDescription = null, modifier = Modifier.size(40.dp))
        if (direction == FaceDirection.LEFT) Icon(painterResource(R.drawable.ic_chevron), contentDescription = null,
            modifier = Modifier.size(20.dp))
    }
}
