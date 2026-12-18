/*
 * 初回の接続・任意の登録と、カメラ・会った人・設定の画面遷移を管理する。
 */
package com.example.profilescouter

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.profilescouter.ui.connection.ConnectionPanel
import com.example.profilescouter.ui.conversation.ConversationScreen
import com.example.profilescouter.ui.conversation.ConversationViewModel
import com.example.profilescouter.ui.registration.OwnProfileScreen
import com.example.profilescouter.ui.registration.RegistrationViewModel
import com.example.profilescouter.ui.scouter.SpatialScouter
import com.example.profilescouter.ui.settings.SettingsScreen
import com.example.profilescouter.ui.theme.ProfileScouterTheme

class MainActivity : ComponentActivity() {
    private var xReturned by mutableStateOf(false)

    private fun handleXReturn(value: Intent?) {
        val uri = value?.data ?: return
        if (value.action != Intent.ACTION_VIEW || uri.scheme != "profilescouter" || uri.host != "x" || uri.path != "/callback") return
        ViewModelProvider(this)[RegistrationViewModel::class.java].acceptXReturn(uri.getQueryParameter("registration_id"))
        xReturned = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleXReturn(intent)
        val conversations = ViewModelProvider(this)[ConversationViewModel::class.java]
        setContent { ProfileScouterTheme { ScouterScreen(conversations, xReturned) { xReturned = false } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleXReturn(intent)
    }
}

private enum class Screen(val label: String, val icon: Int) {
    CAMERA("カメラ", R.drawable.ic_nav_camera),
    PEOPLE("会った人", R.drawable.ic_nav_history),
    SETTINGS("設定", R.drawable.ic_nav_settings)
}

@Composable
private fun ScouterScreen(conversations: ConversationViewModel, xReturned: Boolean, onReturnHandled: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val display = remember { context.getSharedPreferences("scouter_display", 0) }
    val setup = remember { context.getSharedPreferences("first_use", 0) }
    val ownProfile = remember { context.getSharedPreferences("own_profile", 0) }
    val connection = remember { context.getSharedPreferences("server_connection", 0) }
    var firstUse by rememberSaveable { mutableStateOf(!setup.getBoolean("finished", false) &&
        ownProfile.getLong("person_id", 0) <= 0) }
    val needsConnection = connection.getString("base_url", "").isNullOrBlank()
    var showBoxes by rememberSaveable { mutableStateOf(display.getBoolean("boxes", false)) }
    var analysisEnabled by rememberSaveable { mutableStateOf(display.getBoolean("analysis", true)) }
    var screen by rememberSaveable { mutableStateOf(if (xReturned) Screen.PEOPLE else Screen.CAMERA) }
    var showConnection by rememberSaveable { mutableStateOf(firstUse && needsConnection && !xReturned) }
    var showProfile by rememberSaveable { mutableStateOf(xReturned || (firstUse && !needsConnection)) }
    fun finishFirstUse() {
        setup.edit().putBoolean("finished", true).apply()
        firstUse = false; showConnection = false; showProfile = false; screen = Screen.CAMERA
    }
    LaunchedEffect(xReturned) {
        if (xReturned) { screen = Screen.PEOPLE; showProfile = true; onReturnHandled() }
    }
    fun cameraGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(cameraGranted()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = cameraGranted()
            if (event == Lifecycle.Event.ON_STOP) conversations.foregroundEnded()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    if (showProfile) {
        OwnProfileScreen(initialSetup = firstUse, onClose = {
            if (firstUse) finishFirstUse() else showProfile = false
        })
        return
    }
    if (showConnection) {
        ConnectionPanel(initialSetup = firstUse,
            onConnected = if (firstUse) ({ showConnection = false; showProfile = true }) else null,
            onDismiss = { if (firstUse) finishFirstUse() else showConnection = false })
        return
    }
    BackHandler(enabled = screen != Screen.CAMERA) { screen = Screen.CAMERA }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0), bottomBar = {
            NavigationBar {
                Screen.entries.forEach { target ->
                    NavigationBarItem(selected = screen == target, onClick = { screen = target },
                        icon = { Icon(painterResource(target.icon), contentDescription = null) }, label = { Text(target.label) })
                }
            }
        }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            when (screen) {
                Screen.PEOPLE -> ConversationScreen(conversations, onOwnProfile = { showProfile = true })
                Screen.SETTINGS -> SettingsScreen(conversations, showBoxes, analysisEnabled,
                    onConnection = { showConnection = true },
                    onBoxesChanged = { showBoxes = it; display.edit().putBoolean("boxes", it).apply() },
                    onAnalysisChanged = { analysisEnabled = it; display.edit().putBoolean("analysis", it).apply() })
                Screen.CAMERA -> if (granted) SpatialScouter(Modifier.fillMaxSize(),
                    showFaceBoxes = showBoxes, analysisEnabled = analysisEnabled,
                    onEnableAnalysis = { analysisEnabled = true; display.edit().putBoolean("analysis", true).apply() },
                    onOpenConnection = { showConnection = true }, conversations = conversations)
                else Column(Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("カメラへのアクセス", style = MaterialTheme.typography.titleLarge)
                    Text("人物の認識とAR表示にカメラを使用します。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { requested = true; launcher.launch(Manifest.permission.CAMERA) }) { Text("カメラを許可") }
                    if (requested) TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    }) { Text("アプリの設定を開く") }
                }
            }
        }
    }
}
