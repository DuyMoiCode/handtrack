package vn.duymoicode.handtrack.camera

import android.content.Context
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import vn.duymoicode.handtrack.data.MirrorPolicy
import vn.duymoicode.handtrack.data.ViewFlip
import java.util.concurrent.Executor

/**
 * Quản lý camera: gắn Preview + ImageAnalysis vào vòng đời, đổi camera trước/sau, đổi độ phân giải.
 *
 * **Lật gương là chuyện của cả hai lớp.** CameraX chỉ lật preview khi được yêu cầu rõ ràng —
 * và trên nhiều máy (không hỗ trợ transform) nó *không* lật dù đã đặt `ON_FRONT_ONLY`, làm
 * khung xương bị ngược tay. Vì vậy ở đây mặc định `MIRROR_MODE_OFF` cho **cả preview** và
 * overlay cũng vẽ ở hệ chưa lật → hai lớp luôn khớp nhau, không phụ thuộc máy.
 */
class CameraManager(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner
) {

    data class Bound(
        val lensFacing: Int,
        val previewResolution: String,
        val analysisResolution: String,
        val aspectMismatch: Boolean,
        /** true nếu preview ĐANG được lật gương → overlay cũng phải lật. */
        val mirrored: Boolean
    ) {
        val isFront: Boolean get() = lensFacing == CameraSelector.LENS_FACING_FRONT
    }

    private var provider: ProcessCameraProvider? = null
    /** SENSOR_ORIENTATION của camera đang bind (0/90/180/270). 0 = chưa biết. */
    var lastSensorRotation: Int = 0
        private set

    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null

    @Volatile
    var lensFacing: Int = CameraSelector.LENS_FACING_FRONT
        private set

    val isFrontCamera: Boolean get() = lensFacing == CameraSelector.LENS_FACING_FRONT

    fun bind(
        previewView: PreviewView,
        analyzer: ImageAnalysis.Analyzer,
        executor: Executor,
        requestedLens: Int,
        mirrorPreview: Boolean,
        flipVertical: Boolean,
        previewSize: Size,
        onBound: (Bound) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val cameraProvider = runCatching { future.get() }.getOrElse { error ->
                onError(error)
                return@addListener
            }
            provider = cameraProvider
            lensFacing = requestedLens
            try {
                bindInternal(
                    cameraProvider = cameraProvider,
                    previewView = previewView,
                    analyzer = analyzer,
                    executor = executor,
                    requestedLens = requestedLens,
                    mirrorPreview = mirrorPreview,
                    flipVertical = flipVertical,
                    previewSize = previewSize,
                    onBound = onBound
                )
            } catch (error: Throwable) {
                onError(error)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindInternal(
        cameraProvider: ProcessCameraProvider,
        previewView: PreviewView,
        analyzer: ImageAnalysis.Analyzer,
        executor: Executor,
        requestedLens: Int,
        mirrorPreview: Boolean,
        flipVertical: Boolean,
        previewSize: Size,
        onBound: (Bound) -> Unit
    ) {
        cameraProvider.unbindAll()

        // Chỉ camera trước mới có khái niệm "như gương soi" — và phải khớp với overlay
        val mirrored = MirrorPolicy.mirrored(
            mirrorEnabled = mirrorPreview,
            frontCamera = requestedLens == CameraSelector.LENS_FACING_FRONT
        )

        // Hướng xoay của MÀN HÌNH hiện tại.
        //
        // QUAN TRỌNG: chỉ đặt cho luồng phân tích. `Preview` đã được CameraX tự xoay theo hướng
        // màn hình (qua transform của PreviewView); đặt thêm `targetRotation` cho nó là **xoay hai
        // lần** → khi xoay máy, preview bị lật 180° (đúng lỗi đã thấy trên máy).
        val targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0

        val previewUseCase = Preview.Builder()
            .setResolutionSelector(sizeSelector(previewSize))
            // KHÔNG nhờ CameraX lật: nhiều máy không hỗ trợ transform nên đặt ON_FRONT_ONLY
            // vẫn ra hình không lật, trong khi overlay lật → lệch. Lật bằng scaleX bên dưới.
            .setMirrorMode(MirrorMode.MIRROR_MODE_OFF)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        // Lật gương phần mềm cho cả preview (TextureView) — luôn hoạt động trên mọi máy.
        // Overlay dùng đúng cờ này nên hai lớp không thể lệch nhau.
        // Lật phần mềm cho preview. `flipVertical` ở đây nghĩa là **quay 180°** (lật cả hai trục),
        // vì đó là sai số thật của ROM khi máy nằm ngang. Overlay KHÔNG áp các hệ số này.
        val (scaleX, scaleY) = ViewFlip.scaleSigns(mirrored = mirrored, flip180 = flipVertical)
        previewView.scaleX = scaleX
        previewView.scaleY = scaleY

        // Luồng AI cố định 1280×720 (CameraX chỉ có vài cỡ); app tự thu nhỏ về cỡ xử lý đã chọn
        val analysisUseCase = ImageAnalysis.Builder()
            .setTargetRotation(targetRotation)
            .setResolutionSelector(sizeSelector(ANALYSIS_STREAM_SIZE))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { it.setAnalyzer(executor, analyzer) }

        val selector = CameraSelector.Builder().requireLensFacing(requestedLens).build()
        val bound = cameraProvider.bindToLifecycle(lifecycleOwner, selector, previewUseCase, analysisUseCase)
        // Hướng cảm biến của camera đang dùng — quyết định có cần quay 180° preview hay không.
        // Xiaomi 15 (cảm biến trước 270°) cần, Sony X5M1 (90°) không.
        lastSensorRotation = runCatching { bound.cameraInfo.sensorRotationDegrees }.getOrDefault(0)

        preview = previewUseCase
        analysis = analysisUseCase
        lensFacing = requestedLens

        val actualPreview = previewUseCase.resolutionInfo?.resolution
        val actualAnalysis = analysisUseCase.resolutionInfo?.resolution
        onBound(
            Bound(
                lensFacing = requestedLens,
                previewResolution = actualPreview?.let { "${it.width}×${it.height}" } ?: "?",
                analysisResolution = actualAnalysis?.let { "${it.width}×${it.height}" } ?: "?",
                aspectMismatch = aspectMismatch(actualPreview, actualAnalysis),
                mirrored = mirrored
            )
        )
    }

    /** Cùng tỉ lệ 16:9 cho cả hai luồng để vùng nhìn (crop) khớp nhau. */
    private fun sizeSelector(target: Size): ResolutionSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(
            ResolutionStrategy(target, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
        )
        .build()

    private fun aspectMismatch(previewSize: Size?, analysisSize: Size?): Boolean {
        if (previewSize == null || analysisSize == null) return false
        if (previewSize.width <= 0 || previewSize.height <= 0) return false
        if (analysisSize.width <= 0 || analysisSize.height <= 0) return false
        val previewRatio = previewSize.width.toFloat() / previewSize.height
        val analysisRatio = analysisSize.width.toFloat() / analysisSize.height
        return kotlin.math.abs(previewRatio - analysisRatio) > 0.02f
    }

    companion object {
        /**
         * Cỡ luồng phân tích cố định. Không phụ thuộc lựa chọn "AI …" của người dùng —
         * lựa chọn đó được áp bằng cách thu nhỏ trong [FrameConverter].
         */
        val ANALYSIS_STREAM_SIZE = Size(1280, 720)
    }

    /**
     * Cập nhật hướng xoay cho cả preview lẫn luồng phân tích khi màn hình xoay.
     * Gọi từ `onConfigurationChanged` — không dựng lại activity nên phải tự đồng bộ.
     */
    fun updateTargetRotation(rotation: Int) {
        // Chỉ luồng phân tích: preview do CameraX tự xoay theo màn hình.
        runCatching { analysis?.targetRotation = rotation }
    }

    fun stop() {
        runCatching { preview?.setSurfaceProvider(null as Preview.SurfaceProvider?) }
        runCatching { analysis?.clearAnalyzer() }
        runCatching { provider?.unbindAll() }
        preview = null
        analysis = null
    }
}
