/*
 * ARCoreのカメラ映像から顔を検出・追跡し、人物の横の空間座標にプロフィールを表示する中心画面。
 */
package com.example.profilescouter.ui.scouter

import com.example.profilescouter.core.camera.cameraImageRotation
import com.example.profilescouter.core.network.normalizeEndpointPath
import com.example.profilescouter.core.network.normalizeServerUrl
import com.example.profilescouter.model.FaceCandidate
import com.example.profilescouter.model.FaceRecognitionResult
import com.example.profilescouter.model.PersonProfile
import com.example.profilescouter.model.paddedFaceCrop
import com.example.profilescouter.ui.conversation.ConversationViewModel
import com.example.profilescouter.ui.designsystem.ScouterSpace
import com.example.profilescouter.ui.designsystem.ScouterIconButton
import com.example.profilescouter.R

import android.Manifest
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.opengl.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import com.google.ar.core.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import io.github.sceneview.ar.ARScene
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.exp

private data class SpatialPerson(
    val number: Int,
    var trackingId: Int?,
    var anchor: Anchor?,
    var lastSeen: Long,
    var depthMeters: Float,
    var faceWorld: FloatArray,
    var cardOffset: FloatArray,
    var targetLocal: FloatArray? = null,
    var renderedLocal: FloatArray? = null,
    var hits: Int = 1,
    var recognitionKey: String = java.util.UUID.randomUUID().toString()
)

private data class DetectedFaceBox(val trackingId: Int?, val left: Float, val top: Float,
    val right: Float, val bottom: Float)

private data class WorldFaceBox(val trackingId: Int?, val corners: List<FloatArray>)

private data class ProjectedProfile(
    val number: Int, val x: Float, val y: Float,
    val width: Float, val height: Float, val depthMeters: Float,
    val recognition: FaceRecognitionResult?
)

/** ARCore owns the camera; face JPEGs are made from the same frame as detection. */
@Composable
internal fun SpatialScouter(modifier: Modifier = Modifier, showFaceBoxes: Boolean, analysisEnabled: Boolean,
    onEnableAnalysis: () -> Unit, onOpenConnection: () -> Unit, conversations: ConversationViewModel) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val executor = remember(context) { ContextCompat.getMainExecutor(context) }
    val detector = remember {
        FaceDetection.getClient(FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .enableTracking().build())
    }
    val people = remember { mutableListOf<SpatialPerson>() }
    var cards by remember { mutableStateOf<List<ProjectedProfile>>(emptyList()) }
    val currentCards = rememberUpdatedState(cards)
    var expandedProfile by remember { mutableStateOf<PersonProfile?>(null) }
    var status by remember { mutableStateOf("端末をゆっくり動かして周囲を認識してください") }
    var failure by remember { mutableStateOf<String?>(null) }
    var detectedBoxes by remember { mutableStateOf<List<DetectedFaceBox>>(emptyList()) }
    var detectionCount by remember { mutableIntStateOf(0) }
    val runtime = remember { SpatialRuntime() }
    val recognitionScope = rememberCoroutineScope()
    val pipeline = remember { ScouterState(recognitionScope, conversations::cacheFace) }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) conversations.arm()
    }
    val currentAnalysis = rememberUpdatedState(analysisEnabled)
    var performance by remember { mutableStateOf("計測中") }
    val preferences = remember(context) { context.getSharedPreferences("server_connection", 0) }
    var connectionRevision by remember { mutableIntStateOf(0) }
    val connectionReady = remember(connectionRevision) {
        runCatching {
            normalizeServerUrl(preferences.getString("base_url", "").orEmpty())
            normalizeEndpointPath(preferences.getString("recognition_path", "/recognize").orEmpty())
        }.isSuccess
    }
    DisposableEffect(preferences, pipeline) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "base_url" || key == "recognition_path") {
                conversations.disable()
                pipeline.reset()
                expandedProfile = null
                connectionRevision++
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(conversations.latestSummaries.toMap()) {
        val server = runCatching { normalizeServerUrl(preferences.getString("base_url", "").orEmpty()) }.getOrNull()
        conversations.latestSummaries.forEach { (key, entry) ->
            if (key == "$server|${entry.personId}") pipeline.updateConversationSummary(entry.personId, entry.summary)
        }
    }
    LaunchedEffect(analysisEnabled) { pipeline.setRunning(analysisEnabled) }
    DisposableEffect(detector) {
        onDispose {
            conversations.foregroundEnded()
            runtime.active = false
            people.forEach { it.anchor?.detach() }
            people.clear()
            detector.close()
        }
    }
    BoxWithConstraints(modifier.clipToBounds()) {
        val viewportWidth = constraints.maxWidth.toFloat()
        val viewportHeight = constraints.maxHeight.toFloat()
        ARScene(
            modifier = Modifier.fillMaxSize(),
            planeRenderer = false,
            sessionConfiguration = { _, config ->
                // Rendering must not wait for the next camera exposure.
                config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                config.lightEstimationMode = Config.LightEstimationMode.DISABLED
                config.planeFindingMode = Config.PlaneFindingMode.DISABLED
                config.depthMode = Config.DepthMode.DISABLED
            },
            onViewCreated = {
                // Keep the camera stream's color/tone conversion enabled.
                view.isPostProcessingEnabled = true
                view.antiAliasing = com.google.android.filament.View.AntiAliasing.NONE
            },
            onSessionFailed = {
                failure = "空間ARを開始できませんでした。ARCore対応端末とGoogle Play開発者サービス（AR）を確認してください。\n${it.javaClass.simpleName}"
            },
            onSessionPaused = { runtime.generation++; conversations.foregroundEnded(); cards = emptyList(); detectedBoxes = emptyList(); runtime.worldBoxes = emptyList(); pipeline.reset() },
            onSessionUpdated = { session, frame ->
                val tick = android.os.SystemClock.elapsedRealtime()
                if (runtime.metricsStart == 0L) runtime.metricsStart = tick
                runtime.renderFrames++
                if (frame.timestamp != runtime.lastCameraTimestamp) {
                    runtime.cameraFrames++
                    runtime.lastCameraTimestamp = frame.timestamp
                }
                if (tick - runtime.metricsStart >= 1000) {
                    val seconds = (tick - runtime.metricsStart) / 1000f
                    performance = "AR %.0f fps / カメラ更新 %.0f fps".format(
                        runtime.renderFrames / seconds, runtime.cameraFrames / seconds)
                    runtime.metricsStart = tick; runtime.renderFrames = 0; runtime.cameraFrames = 0
                }
                val camera = frame.camera
                if (camera.trackingState != TrackingState.TRACKING) {
                    cards = emptyList()
                    detectedBoxes = emptyList()
                    status = "空間の追跡待ち：明るい場所で端末をゆっくり動かしてください"
                } else {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val view = runtime.viewMatrix
                    val projection = runtime.projectionMatrix
                    camera.getViewMatrix(view, 0)
                    camera.getProjectionMatrix(projection, 0, 0.05f, 100f)
                    val vp = runtime.viewProjectionMatrix
                    Matrix.multiplyMM(vp, 0, projection, 0, view, 0)
                    // Screen right/up differ from sensor right/up by 90 degrees in portrait.
                    val right = camera.displayOrientedPose.rotateVector(floatArrayOf(1f, 0f, 0f))
                    val up = camera.displayOrientedPose.rotateVector(floatArrayOf(0f, 1f, 0f))
                    val dt = if (runtime.lastRender == 0L) 16L else (now - runtime.lastRender).coerceIn(1, 100)
                    runtime.lastRender = now
                    val blend = (1.0 - exp(-dt / 55.0)).toFloat()
                    // Reproject diagnostic boxes every frame, just like the AR cards.
                    // Face inference remains throttled; camera movement needs no new inference.
                    detectedBoxes = if (now - runtime.lastDetection > 700) emptyList() else
                        runtime.worldBoxes.mapNotNull { box ->
                            val points = box.corners.map { project(it, vp, viewportWidth, viewportHeight) }
                            if (points.any { it == null }) null else {
                                val valid = points.filterNotNull()
                                DetectedFaceBox(box.trackingId, valid.minOf { it[0] }, valid.minOf { it[1] },
                                    valid.maxOf { it[0] }, valid.maxOf { it[1] })
                            }
                        }
                    people.filter { isTrackExpired(it.hits, now - it.lastSeen) }
                        .toList().forEach { it.anchor?.detach(); people.remove(it) }
                    // Anchors stay in world space, including while their cards are off-screen.
                    cards = people.filter { it.hits >= 2 && it.anchor?.trackingState == TrackingState.TRACKING }
                        .mapNotNull { person ->
                            val target = person.targetLocal ?: return@mapNotNull null
                            val rendered = person.renderedLocal ?: target.copyOf().also { person.renderedLocal = it }
                            for (axis in 0..2) rendered[axis] += (target[axis] - rendered[axis]) * blend
                            val facePoint = person.anchor!!.pose.transformPoint(rendered)
                            val faceOnScreen = project(facePoint, vp, viewportWidth, viewportHeight)
                                ?.let { it[0] in 0f..viewportWidth && it[1] in 0f..viewportHeight } ?: false
                            // Off-screen cards persist briefly; in-view false detections disappear promptly.
                            if (faceOnScreen && now - person.lastSeen > 1500) return@mapNotNull null
                            val p = FloatArray(3) { facePoint[it] + person.cardOffset[it] }
                            val origin = project(p, vp, viewportWidth, viewportHeight)
                            val corner = project(FloatArray(3) { i -> p[i] + right[i] * 0.24f - up[i] * 0.12f },
                                vp, viewportWidth, viewportHeight)
                            if (origin == null || corner == null) null
                            else ProjectedProfile(person.number, origin[0], origin[1],
                                abs(corner[0] - origin[0]), abs(corner[1] - origin[1]),
                                person.depthMeters, pipeline.results[person.recognitionKey])
                        }
                    status = "追跡中：${people.count { it.hits >= 2 }}人／確認中：${people.count { it.hits < 2 }}人"
                    if (analysisEnabled && !runtime.busy && now - runtime.lastAnalysis >= 200 && failure == null) {
                        try {
                            val image = frame.acquireCameraImage()
                            runtime.busy = true
                            runtime.lastAnalysis = now
                            val pose = camera.pose
                            val screenPose = camera.displayOrientedPose
                            val intrinsics = camera.imageIntrinsics
                            val focal = intrinsics.focalLength
                            val principal = intrinsics.principalPoint
                            val sensorOrientation = runtime.sensorOrientation ?: (
                                context.getSystemService(android.hardware.camera2.CameraManager::class.java)
                                    .getCameraCharacteristics(session.cameraConfig.cameraId)
                                    .get(android.hardware.camera2.CameraCharacteristics.SENSOR_ORIENTATION)
                                    ?: 90).also { runtime.sensorOrientation = it }
                            val displayDegrees = when (hostView.display?.rotation) {
                                android.view.Surface.ROTATION_90 -> 90
                                android.view.Surface.ROTATION_180 -> 180
                                android.view.Surface.ROTATION_270 -> 270
                                else -> 0
                            }
                            val rotation = (sensorOrientation - displayDegrees + 360) % 360
                            val imageWidth = image.width
                            val imageHeight = image.height
                            val epoch = runtime.generation
                            val viewMapping = FloatArray(6)
                            frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,
                                floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), Coordinates2d.VIEW_NORMALIZED, viewMapping)
                            var retainedForJpeg = false
                            val task = try {
                                detector.process(InputImage.fromMediaImage(image, rotation))
                            } catch (exception: Exception) {
                                image.close()
                                throw exception
                            }
                            task
                                .addOnSuccessListener(executor) { faces ->
                                    if (runtime.active && currentAnalysis.value && runtime.generation == epoch) {
                                        runtime.lastDetection = android.os.SystemClock.elapsedRealtime()
                                        val indices = uniqueFaceIndices(faces.map {
                                            val b = it.boundingBox
                                            FaceRectangle(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                                        }, faces.map { it.trackingId })
                                        val uniqueFaces = indices.map { faces[it] }
                                        detectionCount = uniqueFaces.size
                                        detectedBoxes = uniqueFaces.map { face ->
                                            val b = face.boundingBox
                                            val corners = listOf(
                                                toRawImage(b.left.toFloat(), b.top.toFloat(), imageWidth, imageHeight, rotation),
                                                toRawImage(b.right.toFloat(), b.top.toFloat(), imageWidth, imageHeight, rotation),
                                                toRawImage(b.left.toFloat(), b.bottom.toFloat(), imageWidth, imageHeight, rotation),
                                                toRawImage(b.right.toFloat(), b.bottom.toFloat(), imageWidth, imageHeight, rotation)
                                            ).map { raw ->
                                                floatArrayOf(
                                                    (viewMapping[0] + (viewMapping[2] - viewMapping[0]) * raw[0] +
                                                        (viewMapping[4] - viewMapping[0]) * raw[1]) * viewportWidth,
                                                    (viewMapping[1] + (viewMapping[3] - viewMapping[1]) * raw[0] +
                                                        (viewMapping[5] - viewMapping[1]) * raw[1]) * viewportHeight)
                                            }
                                            DetectedFaceBox(face.trackingId, corners.minOf { it[0] }, corners.minOf { it[1] },
                                                corners.maxOf { it[0] }, corners.maxOf { it[1] })
                                        }
                                        val claimed = mutableSetOf<Int>()
                                        val faceCandidates = mutableListOf<FaceCandidate>()
                                        val nextWorldBoxes = mutableListOf<WorldFaceBox>()
                                        uniqueFaces.filter { it.boundingBox.width() >= 35 }.forEach { face ->
                                            val box = face.boundingBox
                                            val uprightWidth = if (rotation % 180 == 0) imageWidth else imageHeight
                                            val uprightHeight = if (rotation % 180 == 0) imageHeight else imageWidth
                                            if (!isFaceFullyVisible(box.left.toFloat(), box.top.toFloat(),
                                                    box.right.toFloat(), box.bottom.toFloat(), uprightWidth, uprightHeight)) {
                                                // Keep the existing anchor and card offset as the face leaves the view.
                                                return@forEach
                                            }
                                            val raw = toRawImage(box.exactCenterX(), box.exactCenterY(),
                                                imageWidth, imageHeight, rotation)
                                            val x = raw[0]
                                            val y = raw[1]
                                            // Distance assumes an approximately 16 cm wide face.
                                            val faceFocal = if (rotation % 180 == 0) focal[0] else focal[1]
                                            val approximate = faceFocal * 0.16f / box.width()
                                            val prior = people.firstOrNull {
                                                canReuseTrackingId(it.trackingId, face.trackingId, now - it.lastSeen)
                                            }
                                            val z = prior?.let { it.depthMeters * 0.7f + approximate * 0.3f } ?: approximate
                                            if (z in 0.25f..8f) {
                                                val worldCorners = listOf(
                                                    box.left.toFloat() to box.top.toFloat(),
                                                    box.right.toFloat() to box.top.toFloat(),
                                                    box.left.toFloat() to box.bottom.toFloat(),
                                                    box.right.toFloat() to box.bottom.toFloat()
                                                ).map { (bx, by) ->
                                                    val rawCorner = toRawImage(bx, by, imageWidth, imageHeight, rotation)
                                                    pose.transformPoint(floatArrayOf(
                                                        (rawCorner[0] - principal[0]) * z / focal[0],
                                                        -(rawCorner[1] - principal[1]) * z / focal[1], -z))
                                                }
                                                nextWorldBoxes += WorldFaceBox(face.trackingId, worldCorners)
                                                val local = floatArrayOf(
                                                    (x - principal[0]) * z / focal[0],
                                                    -(y - principal[1]) * z / focal[1], -z)
                                                val faceWorld = pose.transformPoint(local)
                                                // Align the panel's top-left with the detected face's top-right.
                                                // Use the same distance as the face, plus a 4 cm horizontal gap.
                                                val edgeRaw = toRawImage(box.right.toFloat(), box.top.toFloat(),
                                                    imageWidth, imageHeight, rotation)
                                                val edgeWorld = pose.transformPoint(floatArrayOf(
                                                    (edgeRaw[0] - principal[0]) * z / focal[0],
                                                    -(edgeRaw[1] - principal[1]) * z / focal[1], -z))
                                                val gap = screenPose.rotateVector(floatArrayOf(0.04f, 0f, 0f))
                                                val side = FloatArray(3) { edgeWorld[it] - faceWorld[it] + gap[it] }
                                                val available = people.filter { it.number !in claimed }
                                                val screenMatches = available.filter { now - it.lastSeen < 1000 }
                                                    .mapNotNull { candidate ->
                                                        val world = candidate.anchor?.let { anchor ->
                                                            candidate.targetLocal?.let { anchor.pose.transformPoint(it) }
                                                        } ?: candidate.faceWorld
                                                        val localPosition = pose.inverse().transformPoint(world)
                                                        if (localPosition[2] >= -0.1f) return@mapNotNull null
                                                        val rawX = focal[0] * localPosition[0] / -localPosition[2] + principal[0]
                                                        val rawY = principal[1] - focal[1] * localPosition[1] / -localPosition[2]
                                                        val upright = toUprightImage(rawX, rawY, imageWidth, imageHeight, rotation)
                                                        val cost = faceAssociationCost(upright[0], upright[1],
                                                            FaceRectangle(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat()))
                                                        candidate to cost
                                                    }.filter { it.second <= 0.64f }.sortedBy { it.second }
                                                val screenMatch = screenMatches.firstOrNull()?.takeIf {
                                                    screenMatches.size == 1 || screenMatches[1].second - it.second > 0.15f
                                                }?.first
                                                // Identity within a continuous track takes priority over noisy depth.
                                                val existing = available.firstOrNull {
                                                    canReuseTrackingId(it.trackingId, face.trackingId, now - it.lastSeen)
                                                } ?: screenMatch ?: available.minByOrNull { distance(it.faceWorld, faceWorld) }
                                                    ?.takeIf { now - it.lastSeen < 1200 && distance(it.faceWorld, faceWorld) < 0.7f }
                                                if (existing != null || people.size < 12) {
                                                    if (existing != null) {
                                                        // A short, unambiguous continuous screen track keeps its app ID.
                                                        if (existing.trackingId != face.trackingId && existing !== screenMatch)
                                                            existing.recognitionKey = java.util.UUID.randomUUID().toString()
                                                        existing.hits = consecutiveHits(existing.hits, now - existing.lastSeen)
                                                        existing.faceWorld = FloatArray(3) {
                                                            existing.faceWorld[it] * 0.10f + faceWorld[it] * 0.90f
                                                        }
                                                        if (existing.hits >= 2 && existing.anchor == null) {
                                                            existing.anchor = runCatching {
                                                                session.createAnchor(Pose.makeTranslation(existing.faceWorld))
                                                            }.getOrNull()
                                                        }
                                                        // Reuse one anchor; move a lightweight local target instead.
                                                        existing.anchor?.let { anchor ->
                                                            existing.targetLocal = anchor.pose.inverse().transformPoint(existing.faceWorld)
                                                        }
                                                        // Preserve the world-space side selected at acquisition.
                                                        // Recomputing it from the turning phone pulls cards across the scene.
                                                        existing.trackingId = face.trackingId
                                                        // Refresh actual face-edge geometry while visible, then retain it off-screen.
                                                        existing.cardOffset = FloatArray(3) {
                                                            existing.cardOffset[it] * 0.7f + side[it] * 0.3f
                                                        }
                                                        existing.lastSeen = now
                                                        existing.depthMeters = z
                                                        claimed += existing.number
                                                    } else {
                                                        val number = runtime.nextNumber++
                                                        // A single detection never creates a visible card or anchor.
                                                        people += SpatialPerson(number, face.trackingId, null, now,
                                                            z, faceWorld, side)
                                                        claimed += number
                                                    }
                                                    val person = existing ?: people.last()
                                                    if (person.hits >= 2 && face.trackingId != null) {
                                                        faceCandidates += FaceCandidate(person.recognitionKey, person.number,
                                                            paddedFaceCrop(box.left, box.top, box.right, box.bottom,
                                                                uprightWidth, uprightHeight))
                                                    }
                                                }
                                            }
                                        }
                                        runtime.worldBoxes = nextWorldBoxes
                                        val visibleProfiles = faceCandidates.mapNotNull { candidate ->
                                            pipeline.results[candidate.key]?.takeIf { it.matched }?.profile
                                        }
                                        conversations.observe(visibleProfiles, uniqueFaces.size,
                                            preferences.getString("base_url", "").orEmpty(), pipeline.enabled)
                                        val configured = runCatching {
                                            normalizeServerUrl(preferences.getString("base_url", "").orEmpty())
                                            normalizeEndpointPath(preferences.getString("recognition_path", "/recognize").orEmpty())
                                        }.isSuccess
                                        (if (configured) pipeline.choose(faceCandidates, android.os.SystemClock.elapsedRealtime()) else null)?.let { selected ->
                                            retainedForJpeg = true
                                            pipeline.submit(image, rotation, selected, android.os.SystemClock.elapsedRealtime(),
                                                preferences.getString("base_url", "").orEmpty(),
                                                preferences.getString("recognition_path", "/recognize").orEmpty()) { key ->
                                                runtime.active && runtime.generation == epoch &&
                                                    people.any { it.recognitionKey == key &&
                                                        android.os.SystemClock.elapsedRealtime() - it.lastSeen < 1200 }
                                            }
                                        }
                                    }
                                }
                                .addOnFailureListener(executor) {
                                    if (runtime.active) status = "顔検出を再試行中：${it.javaClass.simpleName}"
                                }
                                .addOnCompleteListener(executor) {
                                    if (!retainedForJpeg) image.close()
                                    runtime.busy = false
                                }
                        } catch (_: com.google.ar.core.exceptions.NotYetAvailableException) {
                            runtime.busy = false
                        } catch (_: Exception) {
                            runtime.busy = false
                            status = "カメラ画像の取得を再試行しています"
                        }
                    }
                }
            }
        )
        val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
        val palette = MaterialTheme.colorScheme
        val type = MaterialTheme.typography
        val fontScale = LocalDensity.current.fontScale
        val profileStyle = ProfileCardStyle(palette.surface.copy(alpha = 0.88f).toArgb(),
            palette.onSurface.toArgb(), palette.onSurfaceVariant.toArgb(), palette.primary.toArgb(),
            type.titleLarge.fontSize.value * fontScale, type.bodyMedium.fontSize.value * fontScale,
            type.labelSmall.fontSize.value * fontScale)
        val profileRenderer = remember(profileStyle) { ProfileCardRenderer(profileStyle) }
        Canvas(Modifier.fillMaxSize().pointerInput(profileRenderer, showFaceBoxes, pipeline.enabled) {
            detectTapGestures { point ->
                currentCards.value.lastOrNull { card ->
                    card.width > 10 && card.height > 10 &&
                        point.x >= card.x && point.x <= card.x + card.width &&
                        point.y >= card.y && point.y <= card.y + card.height / 180f * profileRenderer.height(
                            profileCardContent(card.number, card.recognition, pipeline.enabled), showFaceBoxes)
                }?.recognition?.takeIf { it.matched }?.profile?.let { expandedProfile = it }
            }
        }) {
            if (showFaceBoxes) {
                val canvas = drawContext.canvas.nativeCanvas
                paint.clearShadowLayer()
                paint.color = palette.secondary.toArgb()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.dp.toPx()
                detectedBoxes.forEach { box ->
                    canvas.drawRect(box.left, box.top, box.right, box.bottom, paint)
                    paint.style = Paint.Style.FILL
                    paint.textSize = 13.dp.toPx()
                    canvas.drawText("face ${box.trackingId ?: "?"}", box.left, box.top - 5.dp.toPx(), paint)
                    paint.style = Paint.Style.STROKE
                }
            }
            cards.forEach { card ->
                if (card.width > 10 && card.height > 10) {
                    val canvas = drawContext.canvas.nativeCanvas
                    val saved = canvas.save()
                    canvas.translate(card.x, card.y)
                    // Scale all text and panel geometry together with perspective.
                    canvas.scale(card.width / 320f, card.height / 180f)
                    profileRenderer.draw(canvas, profileCardContent(card.number, card.recognition, pipeline.enabled),
                        if (showFaceBoxes) String.format(java.util.Locale.US, "%.2f m · 顔幅推定", card.depthMeters) else null)
                    canvas.restoreToCount(saved)
                }
            }
        }
        Surface(modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(ScouterSpace.md).fillMaxWidth(),
            shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.padding(ScouterSpace.md), verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ScouterSpace.sm),
                    verticalAlignment = Alignment.CenterVertically) {
                    ScouterIconButton(if (pipeline.enabled) R.drawable.ic_pause else R.drawable.ic_play,
                        if (pipeline.enabled) "人物認識を一時停止" else "人物認識を再開", enabled = connectionReady, onClick = {
                        if (pipeline.enabled) { conversations.disable(); pipeline.setRunning(false) }
                        else { onEnableAnalysis(); pipeline.setRunning(true) }
                    })
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(ScouterSpace.sm)) {
                        val recording = conversations.recordingName != null
                        ScouterIconButton(if (conversations.enabled) R.drawable.ic_stop else R.drawable.ic_mic,
                            if (recording) "録音を終了して送信" else if (conversations.enabled) "会話録音を停止" else "会話録音を開始",
                            modifier = Modifier.size(64.dp),
                            containerColor = if (recording) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                            enabled = conversations.enabled || (pipeline.enabled && connectionReady && analysisEnabled),
                            onClick = {
                                if (conversations.enabled) conversations.disable()
                                else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                            })
                        Text(if (!connectionReady) "PC未接続" else if (recording)
                            "録音中 · %d:%02d".format(conversations.recordingSeconds / 60, conversations.recordingSeconds % 60)
                            else if (conversations.enabled) "録音待機" else if (!pipeline.enabled) "認識を停止中" else "録音オフ",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (recording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        conversations.recordingName?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    ScouterIconButton(R.drawable.ic_computer, "PCに接続", onOpenConnection)
                }
                if (failure != null || pipeline.status.startsWith("認識エラー")) Text(
                    failure ?: "認識できません。PC接続を確認してください",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2)
                if (conversations.recordingName == null && conversations.status !in listOf("会話録音は停止中", "録音待機")) {
                    Text(conversations.recordingLabel, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (conversations.cameraUploadStatus.isNotBlank()) Text(conversations.cameraUploadStatus,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (showFaceBoxes) Text("${if (detectedBoxes.isEmpty()) 0 else detectionCount}人を検出\n$status\n$performance", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    expandedProfile?.let { profile ->
        AlertDialog(onDismissRequest = { expandedProfile = null },
            title = { Text(profile.displayName) },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (profile.affiliation.isNotBlank()) Text(profile.affiliation,
                        style = MaterialTheme.typography.titleSmall)
                    Text(profile.bio.ifBlank { "表示する内容がありません" }, style = MaterialTheme.typography.bodyLarge)
                }
            },
            confirmButton = { TextButton(onClick = { expandedProfile = null }) { Text("閉じる") } })
    }
}

private class SpatialRuntime {
    var metricsStart = 0L
    var renderFrames = 0
    var cameraFrames = 0
    var lastCameraTimestamp = 0L
    var worldBoxes: List<WorldFaceBox> = emptyList()
    var active = true
    var busy = false
    var lastAnalysis = 0L
    var nextNumber = 1
    var generation = 0
    var sensorOrientation: Int? = null
    var lastRender = 0L
    var lastDetection = 0L
    val viewMatrix = FloatArray(16)
    val projectionMatrix = FloatArray(16)
    val viewProjectionMatrix = FloatArray(16)
}

private fun distance(a: FloatArray, b: FloatArray): Float =
    sqrt(a.indices.sumOf { ((a[it] - b[it]) * (a[it] - b[it])).toDouble() }).toFloat()
