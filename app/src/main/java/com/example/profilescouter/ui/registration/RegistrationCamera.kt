/*
 * 登録写真を撮るアプリ内カメラ。毎回インカメラから開始し、保存画像は鏡像にしない。
 * 撮影に成功したファイルだけ親画面へ渡し、閉じるとカメラと未完了の一時写真を解放する。
 */
package com.example.profilescouter.ui.registration

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.profilescouter.model.FaceDirection
import com.example.profilescouter.ui.designsystem.ScouterNotice
import com.example.profilescouter.ui.designsystem.ScouterSpace
import com.example.profilescouter.ui.designsystem.ScouterIconButton
import com.example.profilescouter.R
import androidx.compose.ui.unit.dp
import java.io.File

@Composable
internal fun RegistrationCamera(direction: FaceDirection, directory: File,
    onDismiss: () -> Unit, onCaptured: (File) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember(context) { ContextCompat.getMainExecutor(context) }
    val controller = remember(context) {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
        }
    }
    var active by remember { mutableStateOf(true) }
    var initialized by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf(true) }
    var capturing by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showGuide by rememberSaveable(direction) { mutableStateOf(false) }

    DisposableEffect(controller, owner) {
        controller.initializationFuture.addListener({
            if (active) try {
                controller.initializationFuture.get()
                initialized = true
                check(controller.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) { "インカメラが見つかりません。背面カメラへ切り替えてください。" }
                controller.bindToLifecycle(owner)
                ready = true
            } catch (exception: Exception) { error = exception.cause?.message ?: exception.message ?: "カメラを開始できませんでした" }
        }, executor)
        onDispose { active = false; controller.unbind(); pending?.delete() }
    }

    Dialog(onDismissRequest = { if (!capturing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !capturing,
            dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(ScouterSpace.lg),
                verticalArrangement = Arrangement.spacedBy(ScouterSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScouterIconButton(R.drawable.ic_back, "撮影を閉じる", onDismiss, enabled = !capturing)
                    Text(when (direction) {
                        FaceDirection.FRONT -> "正面を向く"
                        FaceDirection.LEFT -> "自分の右を向く"
                        FaceDirection.RIGHT -> "自分の左を向く"
                    }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    ScouterIconButton(if (showGuide) R.drawable.ic_close else R.drawable.ic_info, "撮影の説明",
                        { showGuide = !showGuide })
                }
                if (showGuide) Text(direction.guide + "\nスマホは正面に置いたまま撮影します。",
                    style = MaterialTheme.typography.bodyMedium)
                FaceDirectionCue(direction, Modifier.fillMaxWidth().height(48.dp))
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AndroidView(factory = { viewContext ->
                        PreviewView(viewContext).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FIT_CENTER
                            this.controller = controller
                        }
                    }, modifier = Modifier.width(minOf(maxWidth, maxHeight * 3f / 4f))
                        .aspectRatio(3f / 4f).clip(MaterialTheme.shapes.medium))
                }
                error?.let { ScouterNotice(it, isError = true) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                ScouterIconButton(R.drawable.ic_camera_switch,
                    if (front) "背面カメラに切り替え" else "インカメラに切り替え",
                    enabled = initialized && !capturing, onClick = {
                    val selector = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                    try {
                        check(controller.hasCamera(selector)) { "切り替え先のカメラが見つかりません" }
                        controller.cameraSelector = selector
                        controller.bindToLifecycle(owner)
                        front = !front; ready = true; error = null
                    } catch (exception: Exception) { error = exception.message ?: "カメラを切り替えられませんでした" }
                })
                ScouterIconButton(R.drawable.ic_shutter, if (capturing) "撮影中" else "撮影",
                    enabled = ready && !capturing, modifier = Modifier.size(64.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer, onClick = {
                    var output: File? = null
                    try {
                        val file = File.createTempFile("registration-", ".jpg", directory)
                        output = file; pending = file; capturing = true; error = null
                        val metadata = ImageCapture.Metadata().apply { isReversedHorizontal = false }
                        val options = ImageCapture.OutputFileOptions.Builder(file).setMetadata(metadata).build()
                        controller.takePicture(options, executor, object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                pending = null; capturing = false
                                if (active) onCaptured(file) else file.delete()
                            }
                            override fun onError(exception: ImageCaptureException) {
                                file.delete(); pending = null; capturing = false
                                if (active) error = "撮影できませんでした。もう一度お試しください。"
                            }
                        })
                    } catch (exception: Exception) {
                        output?.delete(); pending = null; capturing = false
                        error = exception.message ?: "撮影できませんでした"
                    }
                })
                Spacer(Modifier.size(48.dp))
                }
            }
        }
    }
}
