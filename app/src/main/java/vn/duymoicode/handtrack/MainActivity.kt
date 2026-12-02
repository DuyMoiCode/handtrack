package vn.duymoicode.handtrack

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import vn.duymoicode.handtrack.camera.CameraManager
import android.view.HapticFeedbackConstants
import vn.duymoicode.handtrack.data.DisplaySettings
import vn.duymoicode.handtrack.data.FrameThrottle
import android.content.res.Configuration
import android.view.Surface
import vn.duymoicode.handtrack.ar.ARCard
import vn.duymoicode.handtrack.ar.ARCardStore
import vn.duymoicode.handtrack.ar.ARScene
import vn.duymoicode.handtrack.ar.ARSceneState
import vn.duymoicode.handtrack.ar.CardMedia
import vn.duymoicode.handtrack.ar.DragStatus
import vn.duymoicode.handtrack.ar.DragCoordinateMapper
import vn.duymoicode.handtrack.ar.MediaProbe
import vn.duymoicode.handtrack.ui.HeartBurst
import vn.duymoicode.handtrack.ui.HeartContact
import vn.duymoicode.handtrack.ui.HeartField
import vn.duymoicode.handtrack.ar.DragInteractionController
import vn.duymoicode.handtrack.gesture.FingerThresholds
import vn.duymoicode.handtrack.gesture.PinchFinger
import vn.duymoicode.handtrack.gesture.TouchCalibration
import vn.duymoicode.handtrack.gesture.TouchCalibrationStore
import vn.duymoicode.handtrack.gesture.TouchTestRun
import vn.duymoicode.handtrack.gesture.TouchThresholds
import vn.duymoicode.handtrack.gesture.TouchTracker
import vn.duymoicode.handtrack.morse.MorseCode
import vn.duymoicode.handtrack.morse.MorseTextBuilder
import vn.duymoicode.handtrack.debug.CrashGuard
import vn.duymoicode.handtrack.debug.PerfLog
import vn.duymoicode.handtrack.debug.SysStats
import vn.duymoicode.handtrack.ui.ARSceneOverlay
import vn.duymoicode.handtrack.ui.HandOverlayView
import vn.duymoicode.handtrack.ui.HandTrackScreen
import vn.duymoicode.handtrack.ui.SettingsRow
import vn.duymoicode.handtrack.ui.SettingsSection
import vn.duymoicode.handtrack.ui.TouchRow
import vn.duymoicode.handtrack.ui.TouchSheet
import vn.duymoicode.handtrack.ui.UiStatus
import vn.duymoicode.handtrack.vision.HandLandmarkerManager
import vn.duymoicode.handtrack.vision.HandTrackingProcessor
import vn.duymoicode.handtrack.vision.PerfMonitor
import vn.duymoicode.handtrack.vision.RawResult
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Màn hình duy nhất: camera toàn màn hình + skeleton + marker đầu ngón + bảng trạng thái/số đo.
 *
 * Thứ tự lớp (FrameLayout thay vì AndroidView trong Compose để chắc chắn đúng thứ tự vẽ):
 * PreviewView (camera) → HandOverlayView (skeleton) → ComposeView (chữ, nút).
 *
 * Luồng dữ liệu: ImageAnalysis (KEEP_ONLY_LATEST) → FrameConverter → MediaPipe (LIVE_STREAM,
 * không chặn camera) → HandTrackingProcessor → HandOverlayView (tự invalidate, không recompose).
 */
class MainActivity : ComponentActivity() {

    private val analysisExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hand-analysis").apply { priority = Thread.NORM_PRIORITY }
    }

    private val processor = HandTrackingProcessor()

    private lateinit var calibrationStore: TouchCalibrationStore
    /** Ngưỡng đang chạy — mặc định, hoặc bản đã hiệu chỉnh (nạp từ máy). */
    @Volatile private var thresholds: TouchThresholds = TouchThresholds()
    private val tracker = TouchTracker { thresholds }
    private val calibration = TouchCalibration()
    private val testRun = TouchTestRun()
    private var calibrationReport: TouchCalibration.Report? = null
    private var testReport: TouchTestRun.Report? = null
    @Volatile private var lastTouch: TouchTracker.Result = TouchTracker.Result()

    /** Sân khấu AR (nhiều thẻ) + bộ điều khiển kéo (thuần logic, test được trên JVM). */
    private val arState = ARSceneState()
    private val dragController = DragInteractionController()
    private lateinit var cardStore: ARCardStore
    private var selectedCardId by mutableStateOf<Int?>(null)
    private var pendingCardId: Int? = null
    @Volatile private var dragCardId: Int? = null
    private var settingsOpen by mutableStateOf(false)
    private val morse = MorseTextBuilder()
    private var morseText by mutableStateOf("")
    private var morsePending by mutableStateOf("")

    /** Nhóm đang đánh dạng "." "-" (bảng ký hiệu dùng để làm tối ký tự không khả thi). */
    private var morsePendingRaw by mutableStateOf("")

    /** Các đợt tim đang bay (chạm ngón trỏ) — mỗi đợt tự tắt sau ~1,7 s. */
    private var heartBursts by mutableStateOf<List<vn.duymoicode.handtrack.ui.HeartBurst>>(emptyList())
    private var heartSeq = 0L
    /** Hai đầu ngón trỏ đang chạm nhau (chỉ luồng phân tích đọc/ghi). */
    private var heartTouching = false
    private var heartLastSpawnMs = 0L
    private var cardsRestored = false
    private val perf = PerfMonitor()
    private lateinit var sys: SysStats
    private lateinit var perfLog: PerfLog

    private var landmarker: HandLandmarkerManager? = null
    private var cameraManager: CameraManager? = null

    private val overlayRef = AtomicReference<HandOverlayView?>(null)
    private var previewView: PreviewView? = null


    private lateinit var settings: DisplaySettings
    private var status by mutableStateOf(UiStatus())
    private var hasPermission by mutableStateOf(false)
    private var requestedLens = CameraSelector.LENS_FACING_FRONT
    private var started = false

    /** Preview có đang lật gương không — overlay phải lật y hệt. */
    @Volatile private var mirrorOverlay = false

    @Volatile private var lastSubmitMs = 0L

    @Volatile private var tickerRunning = true

    @Volatile private var lastHands = 0
    @Volatile private var lastSides: List<String> = emptyList()
    @Volatile private var lastHeldLandmarks = 0

    /** Ô sáng của 4 ngón — chỉ đổi khi trạng thái đổi nên không gây recomposition mỗi khung. */
    private var pinchMask by mutableStateOf(0)
    @Volatile private var lastPinchMask = 0
    @Volatile private var pinchRatio = 0f
    @Volatile private var pinchUsing3d = false
    @Volatile private var thumbUnreliable = false

    /** Lưu sáng ngắn sau khi chạm để mắt kịp thấy (ms, theo uptimeMillis). */
    private val glowUntil = LongArray(PinchFinger.ALL.size)

    private var debugEnabled by mutableStateOf(false)
    private var debugRows by mutableStateOf<List<TouchRow>>(emptyList())
    private var sheet by mutableStateOf<TouchSheet?>(null)
    private var sheetMode by mutableStateOf(SheetMode.NONE)

    private enum class SheetMode { NONE, CALIBRATION_RUN, CALIBRATION_REPORT, TEST_RUN, TEST_REPORT }

    /** Báo cáo lỗi của lần chạy trước (null = lần trước thoát bình thường). */
    private var crashReport by mutableStateOf<String?>(null)

    /** Chọn ảnh hoặc video cho thẻ AR. Dùng hộp chọn tệp của hệ thống → không cần quyền bộ nhớ. */
    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val cardId = pendingCardId
        pendingCardId = null
        if (uri == null || cardId == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: ""
        val media = if (mime.startsWith("video")) CardMedia.VIDEO else CardMedia.IMAGE
        val uriText = uri.toString()
        // Đọc tỉ lệ ảnh/video ở luồng nền (MediaMetadataRetriever có thể mất ~100 ms) rồi mới
        // đặt vào thẻ, để khung thẻ tự khớp đúng hình thay vì cắt mất hai bên.
        thread(name = "media-probe") {
            val aspect = MediaProbe.aspect(this, uriText, media) ?: 0f
            runOnUiThread {
                arState.setContent(cardId, uriText, media, aspect)
                persistCards()
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted && started) startCamera()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.install(this)
        crashReport = CrashGuard.read(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        hasPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

        settings = DisplaySettings(this)
        morse.telex = settings.telex
        calibrationStore = TouchCalibrationStore(this)
        thresholds = calibrationStore.load() ?: TouchThresholds()
        cardStore = ARCardStore(this)
        sys = SysStats(this)
        perfLog = PerfLog(this)
        cameraManager = CameraManager(this, this)
        status = status.copy(
            targetFps = DisplaySettings.TARGET_FPS,
            analysisResolution = settings.analysisSize.let { "${it.width}×${it.height}" },
            numHands = settings.numHands,
            confidence = settings.confidence,
            pinchEnter = settings.pinchEnter
        )
        setContentView(buildContentView())
        startTicker()
    }

    private fun buildContentView(): FrameLayout {
        val root = FrameLayout(this)

        val preview = PreviewView(this).apply {
            // COMPATIBLE = TextureView: cần thiết để lớp vẽ phía trên hiển thị đúng
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        previewView = preview

        // Lớp AR nằm GIỮA camera và khung xương: kéo khung không che mất tay đang chạm
        val arCompose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                ARSceneOverlay(
                    scene = arState,
                    debugEnabled = debugEnabled,
                    onSizeChanged = { width, height ->
                        arState.updateBounds(
                            viewWidth = width.toFloat(),
                            viewHeight = height.toFloat(),
                            margin = AR_MARGIN_DP * resources.displayMetrics.density
                        )
                        applyStoredCardsIfNeeded()
                    },
                    onCardTap = { id -> openPickerFor(id) }
                )
            }
        }

        val overlay = HandOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isClickable = false
            isFocusable = false
            onDrawn = { drawMs, endToEndMs ->
                perf.onRendered(drawMs, endToEndMs, SystemClock.uptimeMillis())
            }
        }
        overlayRef.set(overlay)

        val compose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                MaterialTheme(
                    colorScheme = darkColorScheme(background = Color.Transparent, surface = Color.Transparent)
                ) {
                    HandTrackScreen(
                        status = status.copy(pinchMask = pinchMask),
                        hasPermission = hasPermission,
                        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onOpenSettings = { settingsOpen = true },
                        debugEnabled = debugEnabled,
                        debugRows = debugRows,
                        settingsSections = if (settingsOpen) settingsSections() else null,
                        onCloseSettings = { settingsOpen = false },
                        morseText = morseText,
                        morsePending = morsePending,
                        morsePendingRaw = morsePendingRaw,
                        hearts = heartBursts,
                        onMorseBackspace = {
                            morse.backspace()
                            morseText = morse.text
                            morsePending = morse.pendingDisplay()
                            morsePendingRaw = morse.pending
                        },
                        onMorseClear = {
                            morse.clear()
                            morseText = ""
                            morsePending = ""
                            morsePendingRaw = ""
                        },
                        sheet = sheet,
                        onSheetPrimary = { onSheetPrimary() },
                        onSheetSecondary = { onSheetSecondary() },
                        crashReport = crashReport,
                        onDismissCrash = {
                            CrashGuard.clear(this@MainActivity)
                            crashReport = null
                        }
                    )
                }
            }
        }

        root.addView(preview)
        root.addView(arCompose)
        root.addView(overlay)
        root.addView(compose)
        return root
    }

    override fun onResume() {
        super.onResume()
        started = true
        syncCameraRotation()
        if (hasPermission) startCamera()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncCameraRotation()
        // Một số ROM cập nhật hướng xoay của display chậm hơn callback → đồng bộ lại sau 300 ms
        window.decorView.postDelayed({ syncCameraRotation() }, 300L)
    }

    /**
     * Đồng bộ hướng xoay cho cả preview lẫn luồng phân tích.
     * Không có bước này thì khi xoay máy, ảnh vào model lệch 90°/180° so với preview → khung xương
     * nằm ngược (lỗi "màn hình ngang bị ngược").
     */
    private fun syncCameraRotation() {
        val rotation = runCatching {
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        }.getOrDefault(Surface.ROTATION_0)
        cameraManager?.updateTargetRotation(rotation)
        // Đổi chiều màn hình có thể đổi chế độ lật → bind lại để preview + overlay cùng cập nhật
        if (hasPermission) startCamera()
        status = status.copy(rotationDegrees = landmarker?.lastRotationDegrees ?: status.rotationDegrees)
    }

    override fun onPause() {
        super.onPause()
        started = false
        stopEngine()
    }

    override fun onDestroy() {
        tickerRunning = false
        stopEngine()
        analysisExecutor.shutdown()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- camera + model

    private fun startCamera() {
        val provider = cameraManager ?: return
        val preview = previewView ?: return
        ensureLandmarker()
        provider.bind(
            previewView = preview,
            analyzer = analyzer,
            executor = analysisExecutor,
            requestedLens = requestedLens,
            mirrorPreview = settings.previewMirror,
            flipVertical = effectiveFlip(),
            previewSize = settings.previewSize,
            onBound = { bound ->
                mirrorOverlay = bound.mirrored
                status = status.copy(
                    cameraReady = true,
                    cameraError = null,
                    mirrored = bound.mirrored,
                    previewResolution = bound.previewResolution,
                    analysisResolution = settings.analysisSize.let { "${it.width}×${it.height}" },
                    aspectMismatch = bound.aspectMismatch,
                    targetFps = DisplaySettings.TARGET_FPS
                )
                requestedLens = bound.lensFacing
            },
            onError = { error ->
                status = status.copy(
                    cameraReady = false,
                    cameraError = ("Camera: " + error.javaClass.simpleName + " — " +
                        (error.message ?: "")).take(150)
                )
            }
        )
    }

    private fun switchCamera() {
        requestedLens = if (requestedLens == CameraSelector.LENS_FACING_FRONT) {
            CameraSelector.LENS_FACING_BACK
        } else {
            CameraSelector.LENS_FACING_FRONT
        }
        // Đổi camera: xoá khung cũ để skeleton không dính vị trí cũ trong lúc rebind
        rebindCamera()
    }

    private fun ensureLandmarker() {
        val existing = landmarker
        if (existing != null && (existing.isReady || existing.isLoading)) return
        val created = HandLandmarkerManager(this)
        landmarker = created
        status = status.copy(delegate = "đang nạp model…")
        thread(name = "hand-model-init") {
            val ok = created.init(onOutput = output@{ output ->
                // Cỡ ảnh phải lấy từ chính khung đã đưa vào model: landmark chuẩn hoá theo khung đó.
                val imageWidth = created.lastFrameWidth
                val imageHeight = created.lastFrameHeight
                if (imageWidth <= 0 || imageHeight <= 0) return@output
                val now = SystemClock.uptimeMillis()
                perf.onResult(output.inferenceMs, output.delayMs, now)
                val frame = runCatching {
                    processor.onResult(
                        raw = RawResult(output.hands, output.timestampMs),
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                        // ảnh đưa vào model luôn chưa lật; overlay lật đúng như preview đang lật
                        mirrored = mirrorOverlay != settings.skeletonFlipX,
                        nowMs = now,
                        captureMs = output.captureAtMs,
                        // Overlay KHÔNG lật khi lật preview: landmark đã đúng trong hệ màn hình
                        // (màn dọc luôn khớp). Build 14 lật cả hai → khung xương lệch 180°.
                        flippedY = false,
                        orientation = settings.skeletonRotation,
                        flipSide = false
                    )
                }.onFailure { error -> CrashGuard.record(this, "xử lý kết quả", error) }
                    .getOrNull()
                if (frame != null) {
                    lastHeldLandmarks = frame.heldLandmarks
                    lastHands = frame.hands.size
                    lastSides = frame.hands.map { hand -> hand.side.label }
                    runCatching { overlayRef.get()?.submit(frame) }

                    // Thao tác: ngón cái chạm đầu ngón → máy trạng thái + sự kiện.
                    val gesture = tracker.update(frame, now)
                    lastTouch = gesture
                    pinchUsing3d = gesture.using3d
                    thumbUnreliable = gesture.thumbUnreliable
                    pinchRatio = gesture.debug.values.maxOfOrNull { it.score } ?: 0f

                    // ghi mẫu cho hiệu chỉnh / bài test đang chạy
                    if (calibration.isRunning) {
                        calibration.sample(gesture.debug.mapValues { it.value.score }, now)
                    }
                    if (testRun.isRunning) {
                        testRun.sample(
                            touchedMask = gesture.touchedMask,
                            touchEvents = gesture.touchEvents,
                            releaseEvents = gesture.releaseEvents,
                            nowMs = now
                        )
                    }

                    // ---- kéo khung AR bằng chạm ngón cái – ngón trỏ
                    runCatching {
                        dragController.config = DragInteractionController.Config(
                            enterRatio = settings.pinchEnter,
                            releaseRatio = settings.pinchEnter * 1.7f
                        )
                        val pinching = DragCoordinateMapper.sample(
                            frame = frame,
                            viewWidth = arState.viewWidth,
                            viewHeight = arState.viewHeight
                        )
                        // Thẻ đích: đang kéo thì giữ nguyên; chưa kéo thì tìm thẻ dưới điểm chạm
                        val targetId = if (dragController.status == DragStatus.DRAGGING) {
                            dragCardId
                        } else {
                            val index = pinching?.let {
                                ARScene.hitTest(arState.rects(), it.midpointX, it.midpointY)
                            }
                            index?.let { arState.cards.getOrNull(it)?.id }
                        }
                        val targetRect = arState.cardAt(targetId ?: -1)?.rect
                            ?: arState.rects().firstOrNull()
                            ?: vn.duymoicode.handtrack.ar.FrameRect(0f, 0f, 0f, 0f)
                        val drag = dragController.update(pinching, now, targetRect, arState.bounds)
                        if (drag.started) {
                            dragCardId = targetId
                            selectedCardId = targetId
                        }
                        if (drag.ended) dragCardId = null
                        val activeCardId = dragCardId ?: targetId
                        if (drag.falseActivation) {
                            perfLog.append("cử chỉ: kích hoạt nhầm (kéo quá ngắn) · tổng ${dragController.falseActivations}")
                        }
                        if (drag.newRect != null || drag.pinchPoint != null) {
                            runOnUiThread { arState.applyDrag(drag, activeCardId) }
                        }
                    }.onFailure { error -> CrashGuard.record(this, "kéo khung AR", error) }

                    // ---- Morse: ngón trỏ = •, ngón giữa = −, áp út = ␣ (bỏ qua khi đang kéo thẻ)
                    if (gesture.touchEvents != 0) {
                        val pinchSample = DragCoordinateMapper.sample(
                            frame = frame,
                            viewWidth = arState.viewWidth,
                            viewHeight = arState.viewHeight
                        )
                        val insideCardDragZone = pinchSample != null &&
                            ARScene.hitTest(arState.rects(), pinchSample.midpointX, pinchSample.midpointY) != null
                        var typed = false
                        for (finger in PinchFinger.ALL) {
                            if (gesture.touchEvents and finger.bit == 0) continue
                            // ngón út = xoá ký tự (không phải phần tử Morse)
                            if (MorseCode.isDelete(finger, insideCardDragZone)) {
                                morse.backspace()
                                typed = true
                                continue
                            }
                            val symbol = MorseCode.symbolFor(finger, insideCardDragZone) ?: continue
                            morse.push(symbol)
                            typed = true
                        }
                        if (typed) {
                            val text = morse.text
                            val pending = morse.pendingDisplay()
                            val pendingRaw = morse.pending
                            runOnUiThread {
                                morseText = text
                                morsePending = pending
                                morsePendingRaw = pendingRaw
                            }
                        }
                    }

                    // Tim: chỉ khi **hai đầu ngón trỏ của hai tay chạm vào nhau**, và chạy
                    // liên tục chừng nào còn chạm (mỗi 260 ms một đợt).
                    val tips = DragCoordinateMapper.indexTips(
                        frame = frame,
                        viewWidth = arState.viewWidth,
                        viewHeight = arState.viewHeight
                    )
                    val density = resources.displayMetrics.density
                    val tipDistance = if (tips.size >= 2) {
                        val dx = tips[0].first - tips[1].first
                        val dy = tips[0].second - tips[1].second
                        kotlin.math.hypot(dx, dy)
                    } else {
                        Float.MAX_VALUE
                    }
                    heartTouching = HeartContact.update(heartTouching, tipDistance, density)
                    if (heartTouching && tips.size >= 2 &&
                        HeartContact.shouldSpawn(now, heartLastSpawnMs)
                    ) {
                        heartLastSpawnMs = now
                        val mx = (tips[0].first + tips[1].first) / 2f
                        val my = (tips[0].second + tips[1].second) / 2f
                        runOnUiThread {
                            heartBursts = HeartField.prune(heartBursts, now) + HeartBurst(
                                id = ++heartSeq,
                                x = mx,
                                y = my,
                                startMs = now,
                                seed = (heartSeq * 7919).toInt()
                            )
                        }
                    } else if (!heartTouching) {
                        heartLastSpawnMs = 0L
                    }

                    // lưu sáng ngắn để mắt kịp thấy, rồi chỉ đẩy lên giao diện khi mặt nạ ĐỔI
                    for (finger in PinchFinger.ALL) {
                        if (gesture.touchEvents and finger.bit != 0) glowUntil[finger.ordinal] = now + GLOW_MS
                    }
                    if (gesture.touchEvents != 0) {
                        runOnUiThread {
                            overlayRef.get()?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        }
                    }
                    if (gesture.releaseEvents != 0) {
                        runOnUiThread {
                            overlayRef.get()?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                    }
                    var displayMask = gesture.touchedMask
                    for (finger in PinchFinger.ALL) {
                        if (glowUntil[finger.ordinal] > now && displayMask and finger.bit == 0) {
                            displayMask = displayMask or finger.bit
                        }
                    }
                    if (displayMask != lastPinchMask) {
                        lastPinchMask = displayMask
                        runOnUiThread { pinchMask = displayMask }
                    }
                }
            },
                forceCpu = settings.forceCpu,
                // Luôn nhận tối đa 2 tay: hiệu ứng tim cần **hai** đầu ngón trỏ của hai tay.
                // Đo trên VPS cho thấy 2 tay không chậm hơn 1 tay (24,4 ms vs 26,6 ms).
                numHands = maxOf(2, settings.numHands),
                confidence = settings.confidence)

            perf.setDelegateNote(created.delegateNote)
            runOnUiThread {
                status = status.copy(
                    delegate = if (ok) created.delegateLabel else "lỗi",
                    delegateNote = created.delegateNote,
                    modelError = if (ok) null else created.lastError ?: "Không nạp được model"
                )
            }
        }
    }

    /**
     * Callback CameraX. Chạy trên [analysisExecutor] — **không** chặn, không chờ model.
     *
     * Không còn kiểm tra `isBusy` ở đây: chính việc đó làm pipeline 2 khe mất tác dụng (mỗi khi
     * model bận là bỏ khung, khe chờ không bao giờ được lấp). Giờ cứ đưa khung vào, việc chọn khe
     * do [HandLandmarkerManager.submitFrame] lo.
     */
    private val analyzer = ImageAnalysis.Analyzer { image: ImageProxy ->
        val captureAt = SystemClock.uptimeMillis()
        try {
            val manager = landmarker
            if (manager == null || !manager.isReady) return@Analyzer
            perf.onCameraFrame(captureAt)

            // Trần FPS do người dùng chọn — chỉ để bớt nóng, không phải cơ chế chính
            // Dung sai 6 ms: nguồn 30 fps (khung cách 33,3 ms) không bị loại oan như khi so với
            // đúng 33 ms — đây là lý do FPS thực tế tụt từ 30 xuống ~20.
            if (!FrameThrottle.shouldAccept(captureAt, lastSubmitMs, DisplaySettings.TARGET_FPS)) {
                return@Analyzer
            }
            lastSubmitMs = captureAt

            val target = settings.analysisSize
            val submitted = manager.submitFrame(image, target.width, target.height, captureAt)
            if (submitted) {
                perf.onConvert(manager.lastConvertMs, captureAt)
                perf.onSubmit(captureAt)
            } else {
                // Cả 2 khe bận: khung này bị bỏ (không xếp hàng, không xử lý khung cũ)
                perf.onDrop(captureAt)
                manager.watchDog(captureAt)
            }
        } catch (error: Throwable) {
            val message = "Xử lý khung: " + (error.message ?: error.javaClass.simpleName)
            runOnUiThread { status = status.copy(modelError = message) }
        } finally {
            image.close()
        }
    }

    // ---------------------------------------------------------------- đổi cấu hình

    private fun cycleAnalysisSize() {
        val size = settings.cycleAnalysisSize()
        status = status.copy(analysisResolution = "${size.width}×${size.height}")
    }

    private fun toggleNumHands() {
        settings.cycleNumHands()
        status = status.copy(numHands = settings.numHands)
        reloadModel()
    }

    private fun cyclePinchEnter() {
        val value = settings.cyclePinchEnter()
        status = status.copy(pinchEnter = value)
    }

    private fun cycleConfidence() {
        val value = settings.cycleConfidence()
        status = status.copy(confidence = value)
        reloadModel()
    }

    /** Đổi engine nhận diện: CPU ↔ GPU (nạp lại model, không rebind camera). */
    private fun toggleEngine() {
        settings.forceCpu = !settings.forceCpu
        reloadModel()
    }

    /** Nạp lại model với cấu hình mới (engine / số bàn tay / ngưỡng tin cậy). */
    private fun reloadModel() {
        val old = landmarker
        landmarker = null
        runCatching { old?.close() }
        processor.reset()
        tracker.reset()
        dragController.reset()
        perf.reset()
        overlayRef.get()?.submit(null)
        lastHands = 0
        lastSides = emptyList()
        lastPinchMask = 0
        pinchMask = 0
        dragController.reset()
        status = status.copy(delegate = "đang nạp model…", modelError = null, delegateNote = "…")
        if (hasPermission && started) ensureLandmarker()
    }

    private fun cyclePreviewSize() {
        settings.cyclePreviewSize()
        rebindCamera()
    }


    /** Lật preview 180° — dùng khi máy để ngang mà hình bị lộn ngược. */
    /** Lật/tắt gương preview camera trước — dành cho máy hiển thị không gương (Sony Xperia). */
    private fun togglePreviewMirror() {
        settings.togglePreviewMirror()
        if (hasPermission) startCamera()
    }

    private fun cycleSkeletonRotation() {
        settings.cycleSkeletonRotation()
        processor.reset()
        tracker.reset()
        dragController.reset()
    }

    /**
     * Lật **preview** hay không (scaleY = −1). Chỉ áp cho preview — overlay giữ nguyên hệ toạ độ
     * màn hình. Bằng chứng: build 14 lật preview thì hình xuôi, nhưng lật cả overlay thì khung
     * xương lệch 180°; build 15 không lật preview thì hình lộn ngược trở lại.
     */
    private fun effectiveFlip(): Boolean =
        DisplaySettings.PREVIEW_FLIP_IN_LANDSCAPE &&
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun rebindCamera() {
        overlayRef.get()?.submit(null)
        processor.reset()
        tracker.reset()
        dragController.reset()
        perf.reset()
        lastHands = 0
        lastSides = emptyList()
        lastPinchMask = 0
        pinchMask = 0
        dragController.reset()
        if (hasPermission && started) startCamera()
    }

    private fun stopEngine() {
        runCatching { cameraManager?.stop() }
        runCatching { landmarker?.close() }
        landmarker = null
        processor.reset()
        tracker.reset()
        dragController.reset()
        perf.reset()
        lastHands = 0
        lastSides = emptyList()
        lastPinchMask = 0
        pinchMask = 0
        dragController.reset()
        overlayRef.get()?.submit(null)
        status = status.copy(cameraReady = false, hands = 0, sides = emptyList(), delegate = "…")
    }

    /** Chia sẻ log số đo + báo cáo lỗi qua hộp chia sẻ của hệ thống (không cần quyền mạng). */
    private fun shareLog() {
        val body = buildString {
            append(perfLog.text())
            crashReport?.let {
                append("\n# Lỗi lần trước\n")
                append(it)
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "HandTrack · log hiệu năng")
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Gửi log")) }
    }

    // ---------------------------------------------------------------- thẻ AR

    /** Chạm vào thẻ → chọn ảnh hoặc video cho thẻ đó. */
    private fun openPickerFor(cardId: Int) {
        selectedCardId = cardId
        pendingCardId = cardId
        runCatching { pickMedia.launch(arrayOf("image/*", "video/*")) }
            .onFailure { pendingCardId = null }
    }

    private fun addCard() {
        val id = arState.addCard() ?: return
        selectedCardId = id
        persistCards()
    }

    private fun addCardAndPick() {
        val id = arState.addCard() ?: return
        persistCards()
        openPickerFor(id)
    }

    private fun removeSelectedCard() {
        val id = selectedCardId ?: arState.cards.firstOrNull()?.id ?: return
        if (arState.removeCard(id)) {
            selectedCardId = arState.cards.firstOrNull()?.id
            persistCards()
        }
    }

    private fun selectedCardLabel(): String {
        val id = selectedCardId ?: arState.cards.firstOrNull()?.id
        val card = id?.let { arState.cardAt(it) } ?: return "—"
        val kind = when (card.card.media) {
            CardMedia.IMAGE -> "ảnh"
            CardMedia.VIDEO -> "video"
            CardMedia.NONE -> "trống"
        }
        return "thẻ ${card.id}: $kind"
    }

    /** Lưu danh sách thẻ (URI + loại) để mở lại app vẫn còn. */
    private fun persistCards() {
        runCatching { cardStore.save(arState.cards.map { it.card }) }
    }

    /** Nạp lại nội dung thẻ từ máy — gọi sau khi có kích thước view (thẻ đã được tạo). */
    private fun applyStoredCardsIfNeeded() {
        if (cardsRestored) return
        cardsRestored = true
        val stored = cardStore.load()
        if (stored.isEmpty()) return
        // App giờ mặc định 0 thẻ, nên phải tạo đủ thẻ trước khi gắn nội dung đã lưu.
        while (arState.cards.size < stored.size && ARScene.canAdd(arState.cards.size)) {
            arState.addCard() ?: break
        }
        val ids = arState.cards.map { it.id }
        stored.forEachIndexed { index, card ->
            val targetId = ids.getOrNull(index) ?: return@forEachIndexed
            arState.setContent(targetId, card.uri, card.media, card.aspect)
        }
    }

    // ---------------------------------------------------------------- cài đặt

    private fun settingsSections(): List<SettingsSection> {
        val canAdd = ARScene.canAdd(arState.cards.size)
        return listOf(
            SettingsSection(
                title = "Nhận diện",
                rows = listOf(
                    SettingsRow("Engine", status.delegate) { toggleEngine() },
                    SettingsRow("Số bàn tay", "${settings.numHands}") { toggleNumHands() },
                    SettingsRow("Ngưỡng tin cậy", f2(settings.confidence)) { cycleConfidence() },
                    SettingsRow("Cỡ ảnh AI", status.analysisResolution, highlight = true) { cycleAnalysisSize() },
                    SettingsRow("Cỡ camera", status.previewResolution) { cyclePreviewSize() },
                    SettingsRow(
                        "Gõ tiếng Việt (Telex)",
                        if (settings.telex) "bật" else "tắt",
                        highlight = settings.telex
                    ) {
                        val on = settings.toggleTelex()
                        morse.telex = on
                    },
                )
            ),
            SettingsSection(
                title = "Khung AR",
                rows = listOf(
                    SettingsRow(
                        "Thêm thẻ",
                        if (canAdd) "＋" else "tối đa ${ARScene.MAX_CARDS}",
                        enabled = canAdd
                    ) { addCardAndPick() },
                    SettingsRow("Đặt ảnh/video", selectedCardLabel()) {
                        selectedCardId?.let { openPickerFor(it) }
                            ?: arState.cards.firstOrNull()?.let { openPickerFor(it.id) }
                    },
                    SettingsRow("Bỏ nội dung thẻ", "xoá ảnh/video") {
                        val id = selectedCardId ?: arState.cards.firstOrNull()?.id
                        if (id != null) {
                            arState.setContent(id, null, CardMedia.NONE)
                            persistCards()
                        }
                    },
                    SettingsRow(
                        "Xoá thẻ",
                        if (arState.cards.isEmpty()) "chưa có thẻ" else "còn ${arState.cards.size}",
                        danger = true,
                        enabled = arState.cards.isNotEmpty()
                    ) { removeSelectedCard() },
                    SettingsRow("Xếp thẻ về giữa", "sắp lại") {
                        arState.resetLayout()
                        persistCards()
                    },
                    SettingsRow("Ngưỡng chạm để kéo", f2(settings.pinchEnter), highlight = true) {
                        cyclePinchEnter()
                    }
                ),
                note = "Chạm trực tiếp vào thẻ để đặt ảnh/video. Chạm 1/3 dưới thẻ rồi kéo bằng ngón cái–trỏ."
            ),
            SettingsSection(
                title = "Camera",
                rows = listOf(
                    SettingsRow(
                        "Chiều khung xương",
                        settings.skeletonRotationLabel(),
                        highlight = settings.skeletonRotation != 0
                    ) { cycleSkeletonRotation() },
                    SettingsRow(
                        "Lật khung xương",
                        settings.skeletonFlipXLabel(),
                        highlight = settings.skeletonFlipX
                    ) { settings.toggleSkeletonFlipX() },
                    SettingsRow(
                        "Gương hình (camera trước)",
                        settings.previewMirrorLabel(),
                        highlight = settings.previewMirror
                    ) { togglePreviewMirror() },
                    SettingsRow(
                        "Đổi camera",
                        if (requestedLens == CameraSelector.LENS_FACING_FRONT) "trước → sau" else "sau → trước"
                    ) { switchCamera() }
                )
            ),
            SettingsSection(
                title = "Công cụ",
                rows = listOf(
                    SettingsRow("Hiệu chỉnh chạm", "chạy") { settingsOpen = false; startCalibration() },
                    SettingsRow("Test chạm trên máy", "chạy") { settingsOpen = false; startTest() }
                ),
                note = "Đã hiệu chỉnh ${thresholds.calibratedCount}/4 ngón · " +
                    "kích hoạt nhầm ${dragController.falseActivations} lần"
            )
        )
    }

    // ---------------------------------------------------------------- hiệu chỉnh + test

    private fun startCalibration() {
        calibrationReport = null
        calibration.start(SystemClock.uptimeMillis())
        sheetMode = SheetMode.CALIBRATION_RUN
        sheet = calibrationSheet(SystemClock.uptimeMillis())
    }

    private fun startTest() {
        testReport = null
        testRun.start(SystemClock.uptimeMillis())
        sheetMode = SheetMode.TEST_RUN
        sheet = testSheet(SystemClock.uptimeMillis())
    }

    /** Ticker gọi mỗi giây: chuyển tư thế, và chốt kết quả khi kịch bản xong. */
    private fun advanceTouchSession(now: Long) {
        when (sheetMode) {
            SheetMode.CALIBRATION_RUN -> {
                calibration.advanceIfDue(now)
                if (calibration.isFinished(now)) {
                    val report = calibration.finish()
                    calibrationReport = report
                    sheetMode = SheetMode.CALIBRATION_REPORT
                    sheet = calibrationReportSheet(report)
                } else {
                    sheet = calibrationSheet(now)
                }
            }

            SheetMode.TEST_RUN -> {
                val done = testRun.advanceIfDue(now)
                if (done) {
                    val report = testRun.report()
                    testReport = report
                    sheetMode = SheetMode.TEST_REPORT
                    sheet = testReportSheet(report)
                } else {
                    sheet = testSheet(now)
                }
            }

            else -> Unit
        }
    }

    private fun calibrationSheet(now: Long): TouchSheet {
        val pose = calibration.pose ?: return TouchSheet("Hiệu chỉnh", "Đang chuẩn bị…")
        val remaining = ((calibration.poseCount - (calibration.progress(now) * calibration.poseCount))
            .coerceAtLeast(0f)).toInt()
        return TouchSheet(
            title = pose.label,
            body = pose.hint,
            step = "Bước ${(calibration.progress(now) * calibration.poseCount).toInt() + 1}/${calibration.poseCount}" +
                " · còn ~${remaining + 1} bước",
            progress = calibration.progress(now),
            rows = listOf(
                TouchRow("Trạng thái", if (calibration.collecting(now)) "đang lấy mẫu" else "chuẩn bị")
            ),
            primaryLabel = "Huỷ"
        )
    }

    private fun calibrationReportSheet(report: TouchCalibration.Report): TouchSheet {
        val rows = PinchFinger.ALL.map { finger ->
            val item = report.perFinger[finger]
            if (item == null || !item.accepted) {
                TouchRow(
                    label = finger.label,
                    value = "giữ mặc định ${f2(FingerThresholds.DEFAULT_ENTER)}" +
                        if (item != null) " · tách ${f2(item.separation)}" else "",
                    status = TouchRow.Status.WARN
                )
            } else {
                TouchRow(
                    label = finger.label,
                    value = "vào ${f2(item.enterScore)} · ra ${f2(item.releaseScore)} · " +
                        "chất lượng ${(item.quality * 100).toInt()}%",
                    status = TouchRow.Status.GOOD
                )
            }
        }
        val body = buildString {
            append("Đã thu ${report.perFinger.values.sumOf { it.positives + it.negatives }} mẫu. ")
            append(if (report.successful) "Cả 4 ngón tách được." else
                "${report.acceptedCount}/4 ngón tách được — ngón còn lại giữ ngưỡng mặc định.")
            report.notes.take(3).forEach { append("\n• ").append(it) }
        }
        return TouchSheet(
            title = "Kết quả hiệu chỉnh",
            body = body,
            rows = rows,
            primaryLabel = if (report.acceptedCount > 0) "Lưu" else null,
            secondaryLabel = "Đóng"
        )
    }

    private fun testSheet(now: Long): TouchSheet {
        val phase = testRun.phase ?: return TouchSheet("Bài test", "Đang chuẩn bị…")
        return TouchSheet(
            title = phase.label,
            body = phase.hint,
            step = "Pha ${(testRun.progress(now) * testRun.phaseCount).toInt() + 1}/${testRun.phaseCount}",
            progress = testRun.progress(now),
            rows = listOf(
                TouchRow("Đang phát hiện", maskLabel(lastTouch.touchedMask)),
                TouchRow("Số mẫu", testRun.sampleCount.toString())
            ),
            primaryLabel = "Huỷ"
        )
    }

    private fun testReportSheet(report: TouchTestRun.Report): TouchSheet {
        val rows = PinchFinger.ALL.mapNotNull { finger ->
            report.perFinger[finger]?.let { score ->
                TouchRow(
                    label = finger.label,
                    value = "P ${(score.precision * 100).toInt()}% · R ${(score.recall * 100).toInt()}% · " +
                        "FPR ${(score.falsePositiveRate * 100).toInt()}% · " +
                        "chạm ${score.touchEvents}/nhả ${score.releaseEvents}",
                    status = when {
                        score.recall >= 0.85f && score.falsePositiveRate <= 0.05f -> TouchRow.Status.GOOD
                        score.recall >= 0.6f -> TouchRow.Status.WARN
                        else -> TouchRow.Status.BAD
                    }
                )
            }
        }
        val body = buildString {
            append("${report.samples} mẫu. ")
            append("P trung bình ${(report.averagePrecision * 100).toInt()}% · ")
            append("R trung bình ${(report.averageRecall * 100).toInt()}%.")
            if (report.repeatedEvents) append(" Có dấu hiệu phát lặp sự kiện khi đang giữ.")
        }
        return TouchSheet(
            title = "Kết quả test trên máy",
            body = body,
            rows = rows,
            primaryLabel = "Gửi",
            secondaryLabel = "Đóng"
        )
    }

    private fun onSheetPrimary() {
        when (sheetMode) {
            SheetMode.CALIBRATION_RUN, SheetMode.TEST_RUN -> closeSheet()
            SheetMode.CALIBRATION_REPORT -> {
                val report = calibrationReport
                if (report != null) {
                    calibrationStore.save(report)
                    thresholds = calibrationStore.load() ?: thresholds
                    tracker.reset()
                }
                closeSheet()
            }
            SheetMode.TEST_REPORT -> {
                shareTouchReport()
                closeSheet()
            }
            SheetMode.NONE -> Unit
        }
    }

    private fun onSheetSecondary() {
        closeSheet()
    }

    private fun closeSheet() {
        if (sheetMode == SheetMode.CALIBRATION_RUN) calibration.cancel()
        if (sheetMode == SheetMode.TEST_RUN) testRun.cancel()
        sheetMode = SheetMode.NONE
        sheet = null
    }

    private fun shareTouchReport() {
        val text = touchSummary()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Gửi kết quả test")) }
    }

    /** Tóm tắt bằng chữ để dán vào báo cáo — số liệu thật, không suy diễn. */
    private fun touchSummary(): String = buildString {
        append("HandTrack · hiệu chỉnh & test chạm ngón\n")
        append("Ngưỡng đang chạy: mặc định vào ${f2(thresholds.fallback.enterScore)} / ra " +
            "${f2(thresholds.fallback.releaseScore)}")
        append(" · đã hiệu chỉnh ${thresholds.calibratedCount}/4 ngón\n")
        thresholds.perFinger.forEach { (finger, value) ->
            append("  ${finger.label}: vào ${f2(value.enterScore)} · ra ${f2(value.releaseScore)}")
            append(" · chất lượng ${(value.quality * 100).toInt()}%\n")
        }
        testReport?.let { report ->
            append("\nKết quả test (${report.samples} mẫu):\n")
            report.perFinger.forEach { (finger, score) ->
                append("  ${finger.label}: P ${(score.precision * 100).toInt()}% ")
                append("R ${(score.recall * 100).toInt()}% ")
                append("FPR ${(score.falsePositiveRate * 100).toInt()}% ")
                append("FNR ${(score.falseNegativeRate * 100).toInt()}% ")
                append("chạm=${score.touchEvents} nhả=${score.releaseEvents}\n")
            }
        }
        calibrationReport?.let { report ->
            append("\nHiệu chỉnh:\n")
            report.perFinger.forEach { (finger, item) ->
                append("  ${finger.label}: ${if (item.accepted) "đạt" else "không đạt"}")
                append(" tách ${f2(item.separation)} q ${(item.quality * 100).toInt()}%\n")
            }
        }
    }

    private fun buildDebugRows(): List<TouchRow> {
        val result = lastTouch
        val rotation = TouchRow(
            label = "khung ảnh",
            value = "${landmarker?.lastRotationDegrees ?: 0}° · " +
                "${landmarker?.lastFrameWidth ?: 0}×${landmarker?.lastFrameHeight ?: 0} · " +
                "lật ${if (effectiveFlip()) "có" else "không"} · xoay ${settings.skeletonRotationLabel()}" +
                " · kéo ${dragController.status.name}",
            status = if ((landmarker?.lastRotationDegrees ?: 0) % 180 == 90) TouchRow.Status.NEUTRAL
            else TouchRow.Status.WARN
        )
        if (!result.handPresent) {
            return listOf(rotation, TouchRow("tay", "không thấy", TouchRow.Status.WARN))
        }
        if (result.thumbUnreliable) {
            return listOf(rotation, TouchRow("ngón cái", "model gán sai → khoá", TouchRow.Status.BAD))
        }
        return listOf(rotation) + PinchFinger.ALL.mapNotNull { finger ->
            val debug = result.debug[finger] ?: return@mapNotNull null
            val status = when (debug.state) {
                TouchTracker.State.TOUCHED -> TouchRow.Status.GOOD
                TouchTracker.State.CANDIDATE, TouchTracker.State.RELEASING -> TouchRow.Status.WARN
                else -> TouchRow.Status.NEUTRAL
            }
            TouchRow(
                label = "${finger.label} ${debug.state.name.lowercase()}",
                value = "2D ${f2(debug.r2)} · 3D ${f2(debug.r3)} · điểm ${f2(debug.score)} · " +
                    "jít ${f2(debug.jitter)} · góc ${debug.geometry?.let { "${it.fingerFlex.toInt()}°" } ?: "—"} · " +
                    "≥${f2(debug.thresholds.enterScore)}",
                status = status
            )
        }
    }

    private fun maskLabel(mask: Int): String {
        val names = PinchFinger.ALL.filter { mask and it.bit != 0 }.map { it.label }
        return if (names.isEmpty()) "không" else names.joinToString(", ")
    }

    private fun f2(value: Float): String = String.format(Locale.US, "%.2f", value)

    // ---------------------------------------------------------------- status ticker

    private fun startTicker() {
        thread(name = "status-ticker", isDaemon = true) {
            var lastSlow = 0L
            while (tickerRunning) {
                Thread.sleep(250)
                val now = SystemClock.uptimeMillis()
                val snapshot = perf.snapshot(now)
                val slow = now - lastSlow > 1_000L
                if (slow) {
                    lastSlow = now
                    runCatching { sys.sample() }
                }
                if (heartBursts.isNotEmpty()) {
                    val pruned = HeartField.prune(heartBursts, SystemClock.uptimeMillis())
                    if (pruned.size != heartBursts.size) runOnUiThread { heartBursts = pruned }
                }
                val delegateLabel = landmarker?.delegateLabel
                val modelError = landmarker?.lastError
                val hands = lastHands
                val sides = lastSides

                if (slow && snapshot.aiFps > 0f) {
                    perfLog.append(logLine(snapshot))
                }
                if (slow) {
                    advanceTouchSession(now)
                    if (debugEnabled) {
                        val rows = buildDebugRows()
                        runOnUiThread { debugRows = rows }
                    }
                }

                runOnUiThread {
                    status = status.copy(
                        hands = hands,
                        sides = sides,
                        camFps = snapshot.cameraFps,
                        aiFps = snapshot.aiFps,
                        renderFps = snapshot.renderFps,
                        dropsPerSecond = snapshot.dropsPerSecond,
                        convertMs = snapshot.convertMs,
                        inferenceMs = snapshot.inferenceShortMs,
                        inferenceLongMs = snapshot.inferenceLongMs,
                        callbackDelayMs = snapshot.callbackDelayMs,
                        endToEndMs = snapshot.endToEndShortMs,
                        endToEndLongMs = snapshot.endToEndLongMs,
                        drawMs = snapshot.drawMs,
                        heldLandmarks = lastHeldLandmarks,
                        pinchRatio = pinchRatio,
                        pinchUsing3d = pinchUsing3d,
                        thumbUnreliable = thumbUnreliable,
                        ramMb = sys.ramMb,
                        cpuPercent = sys.processCpuPercent,
                        systemCpuPercent = sys.systemCpuPercent,
                        gpuPercent = sys.gpuPercent,
                        temperatureC = sys.batteryTempC,
                        thermalStatus = sys.thermalStatus,
                        delegate = delegateLabel ?: status.delegate,
                        delegateNote = snapshot.delegateNote,
                        modelError = modelError
                    )
                }
            }
        }
    }

    /** Một dòng log đủ để dựng lại báo cáo: ba loại FPS, từng chặng, tài nguyên, nhiệt, cấu hình. */
    private companion object {
        /** Thời gian giữ sáng ô sau khi chạm (ms) — chỉ để nhìn thấy, không ảnh hưởng logic. */
        const val GLOW_MS = 350L

        /** Lề an toàn quanh khung AR (dp) để khung không dính sát mép màn hình. */
        const val AR_MARGIN_DP = 12f

    }

    private fun logLine(snapshot: PerfMonitor.Snapshot): String = String.format(
        Locale.US,
        "cam=%.0f ai=%.0f draw=%.0f drop=%d conv=%.1f inf=%.1f/%.1f cb=%.1f e2e=%.1f/%.1f " +
            "hands=%d eng=%s ram=%d cpu=%d sys=%s gpu=%s temp=%.1f th=%d res=%dx%d nh=%d conf=%.1f",
        snapshot.cameraFps,
        snapshot.aiFps,
        snapshot.renderFps,
        snapshot.dropsPerSecond,
        snapshot.convertMs,
        snapshot.inferenceShortMs,
        snapshot.inferenceLongMs,
        snapshot.callbackDelayMs,
        snapshot.endToEndShortMs,
        snapshot.endToEndLongMs,
        lastHands,
        landmarker?.delegateLabel ?: "?",
        sys.ramMb,
        sys.processCpuPercent,
        if (sys.systemCpuPercent < 0) "n/a" else "${sys.systemCpuPercent}%",
        sys.gpuPercent?.toString() ?: "n/a",
        sys.batteryTempC,
        sys.thermalStatus,
        settings.analysisSize.width,
        settings.analysisSize.height,
        settings.numHands,
        settings.confidence,
        lastTouch.touchedMask,
        dragController.status.name,
        dragController.falseActivations,
        morse.text.length
    )
}
