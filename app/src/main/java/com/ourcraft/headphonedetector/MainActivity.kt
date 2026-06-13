package com.ourcraft.headphonedetector

import android.Manifest
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private enum class Mode { REALTIME, PHOTO }

    private lateinit var rootLayout: FrameLayout
    private lateinit var previewView: PreviewView
    private lateinit var overlay: DetectionOverlay
    private lateinit var photoResultView: ImageView
    private lateinit var topBar: LinearLayout
    private lateinit var tabRealtime: TextView
    private lateinit var tabPhoto: TextView
    private lateinit var statusPill: TextView
    private lateinit var photoGuide: FrameLayout
    private lateinit var captureButton: View
    private lateinit var photoActions: LinearLayout
    private lateinit var resultCard: LinearLayout
    private lateinit var resultTitle: TextView
    private lateinit var resultSubtitle: TextView
    private lateinit var resultConfidence: TextView

    private lateinit var cameraExecutor: ExecutorService
    private var detector: ObjectDetector? = null
    private var processor = DetectionProcessor()
    private var currentMode = Mode.REALTIME
    private var analyzing = false
    private var captureBitmap: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()
        buildLayout()
        initDetector()
        if (hasCameraPermission()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        detector?.close()
        cameraExecutor.shutdown()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            statusPill.text = "需要相机权限"
        }
    }

    private fun buildLayout() {
        rootLayout = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0B1120")) }

        previewView = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        rootLayout.addView(previewView, matchParentParams())

        photoResultView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0B1120"))
        }
        rootLayout.addView(photoResultView, matchParentParams())

        overlay = DetectionOverlay(this)
        rootLayout.addView(overlay, matchParentParams())

        buildTopBar()
        rootLayout.addView(topBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP
            leftMargin = dp(12)
            rightMargin = dp(12)
            topMargin = statusBarHeight() + dp(8)
        })

        buildModeTabs()
        rootLayout.addView(tabContainer(), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = statusBarHeight() + dp(72)
        })

        statusPill = makePill("初始化中")
        rootLayout.addView(statusPill, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = statusBarHeight() + dp(74)
            rightMargin = dp(12)
        })

        buildPhotoGuide()
        photoGuide.visibility = View.GONE
        rootLayout.addView(photoGuide, matchParentParams())

        buildPhotoActions()
        rootLayout.addView(photoActions, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = navigationBarHeight() + dp(112)
        })

        buildResultCard()
        rootLayout.addView(resultCard, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM
            leftMargin = dp(12)
            rightMargin = dp(12)
            bottomMargin = navigationBarHeight() + dp(12)
        })

        val authorText = TextView(this).apply {
            text = "作者：武笑宇、张恩豪、罗淋星、谭永亮"
            setTextColor(Color.argb(120, 255, 255, 255))
            textSize = 11f
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        rootLayout.addView(authorText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = navigationBarHeight() + dp(4)
        })

        photoActions.bringToFront()
        setContentView(rootLayout)
    }

    private fun buildTopBar() {
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(Color.argb(130, 15, 23, 42), dp(20), Color.argb(45, 255, 255, 255))
            setPadding(dp(6), dp(6), dp(8), dp(6))
        }

        val logoView = ImageView(this).apply {
            try {
                assets.open("logo.png").use { setImageBitmap(BitmapFactory.decodeStream(it)) }
            } catch (_: Throwable) {
                val resId = resources.getIdentifier("ic_headphone", "drawable", packageName)
                if (resId != 0) setImageResource(resId)
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }
        topBar.addView(logoView, LinearLayout.LayoutParams(dp(36), dp(36)))

        val title = TextView(this).apply {
            text = "耳机检测"
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), 0, 0, 0)
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val settings = makeTopAction("高级")
        settings.setOnClickListener { showSettingsDialog() }
        topBar.addView(settings)

        val contact = makeTopAction("联系")
        contact.setOnClickListener { showContactDialog() }
        topBar.addView(contact, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(8) })
    }

    private fun buildModeTabs() {
        tabRealtime = makeTab("实时检测", true).apply { setOnClickListener { switchMode(Mode.REALTIME) } }
        tabPhoto = makeTab("拍照识别", false).apply { setOnClickListener { switchMode(Mode.PHOTO) } }
    }

    private fun tabContainer(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.argb(170, 30, 41, 59), dp(24), Color.argb(35, 255, 255, 255))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(tabRealtime)
            addView(tabPhoto)
        }
    }

    private fun buildPhotoGuide() {
        photoGuide = FrameLayout(this)
        val guide = View(this).apply {
            background = GradientDrawable().apply {
                setCornerRadius(dp(20).toFloat())
                setStroke(dp(2), Color.argb(120, 37, 99, 235))
                setColor(Color.argb(18, 37, 99, 235))
            }
        }
        photoGuide.addView(guide, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ).apply { setMargins(dp(36), dp(164), dp(36), dp(260)) })

        val hint = TextView(this).apply {
            text = "将耳机放入框内，点击下方按钮拍照识别"
            setTextColor(Color.argb(220, 255, 255, 255))
            textSize = 13f
            gravity = Gravity.CENTER
        }
        photoGuide.addView(hint, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = dp(140)
        })

        captureButton = buildCaptureButton()
        photoGuide.addView(captureButton, FrameLayout.LayoutParams(dp(74), dp(74)).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = navigationBarHeight() + dp(210)
        })
    }

    private fun buildPhotoActions() {
        photoActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            elevation = dp(32).toFloat()
        }
        val retake = makeActionButton("重新拍摄", Color.argb(210, 71, 85, 105))
        retake.setOnClickListener {
            captureBitmap = null
            photoResultView.visibility = View.GONE
            overlay.setDetections(emptyList())
            photoGuide.visibility = View.VISIBLE
            photoActions.visibility = View.GONE
            hideResultCard()
        }
        val detectAgain = makeActionButton("再次识别", Color.parseColor("#2563EB"))
        detectAgain.setOnClickListener { captureBitmap?.let { runPhotoDetection(it) } }
        photoActions.addView(retake)
        photoActions.addView(detectAgain, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(14) })
    }

    private fun buildResultCard() {
        resultCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBg(Color.argb(220, 15, 23, 42), dp(18), Color.argb(45, 55, 65, 81))
            translationY = dp(120).toFloat()
            visibility = View.INVISIBLE
            elevation = dp(20).toFloat()
        }
        val icon = ImageView(this).apply {
            val resId = resources.getIdentifier("ic_headphone", "drawable", packageName)
            if (resId != 0) setImageResource(resId)
            setColorFilter(Color.parseColor("#06B6D4"))
        }
        resultCard.addView(icon, LinearLayout.LayoutParams(dp(32), dp(32)))

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        resultTitle = TextView(this).apply {
            text = "未检测到耳机"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
        }
        resultSubtitle = TextView(this).apply {
            text = "请将耳机对准摄像头"
            setTextColor(Color.argb(185, 255, 255, 255))
            textSize = 12f
        }
        resultConfidence = TextView(this).apply {
            visibility = View.GONE
            setTextColor(Color.parseColor("#10B981"))
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        }
        textCol.addView(resultTitle)
        textCol.addView(resultSubtitle)
        textCol.addView(resultConfidence)
        resultCard.addView(textCol)
    }

    private fun switchMode(mode: Mode) {
        if (mode == currentMode) return
        currentMode = mode
        processor.reset()
        overlay.setDetections(emptyList())
        captureBitmap = null

        if (mode == Mode.REALTIME) {
            selectTab(tabRealtime, true)
            selectTab(tabPhoto, false)
            photoGuide.visibility = View.GONE
            photoResultView.visibility = View.GONE
            photoActions.visibility = View.GONE
            overlay.visibility = View.VISIBLE
            statusPill.visibility = View.VISIBLE
            statusPill.text = "实时检测中"
        } else {
            selectTab(tabRealtime, false)
            selectTab(tabPhoto, true)
            overlay.visibility = View.GONE
            photoResultView.visibility = View.GONE
            photoActions.visibility = View.GONE
            photoGuide.visibility = View.VISIBLE
            statusPill.visibility = View.GONE
            hideResultCard()
        }
    }

    private fun initDetector() {
        detector = try {
            ObjectDetector(this).also {
                statusPill.text = "模型就绪"
                Log.i(TAG, "Model loaded")
            }
        } catch (error: Throwable) {
            statusPill.text = "模型加载失败"
            Toast.makeText(this, "模型加载失败: ${error.message}", Toast.LENGTH_LONG).show()
            Log.e(TAG, "Model load failed", error)
            null
        }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(1280, 720))
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor) { image -> analyzeFrame(image) }

            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            statusPill.text = "就绪"
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeFrame(image: ImageProxy) {
        image.close()
        if (currentMode != Mode.REALTIME) {
            return
        }
        val currentDetector = detector
        if (currentDetector == null || analyzing) {
            return
        }
        analyzing = true

        runOnUiThread {
            val shot = previewView.bitmap
            if (shot == null) {
                analyzing = false
                return@runOnUiThread
            }
            val bitmap = shot.copy(Bitmap.Config.ARGB_8888, false)
            cameraExecutor.execute {
                try {
                    val filtered = processor.process(currentDetector.detect(bitmap))
                    runOnUiThread {
                        overlay.setDetections(filtered)
                        updateResult(filtered)
                        statusPill.text = if (filtered.isEmpty()) "对准耳机" else "已检测"
                    }
                } catch (error: Throwable) {
                    Log.e(TAG, "Inference failed", error)
                    runOnUiThread { statusPill.text = "推理失败" }
                } finally {
                    bitmap.recycle()
                    analyzing = false
                }
            }
        }
    }

    private fun capturePhoto() {
        animateClickFeedback(captureButton)
        val shot = previewView.bitmap
        if (shot == null) {
            Toast.makeText(this, "预览画面未就绪，请稍后再试", Toast.LENGTH_SHORT).show()
            return
        }
        val bitmap = shot.copy(Bitmap.Config.ARGB_8888, true)
        captureBitmap = bitmap
        photoGuide.visibility = View.GONE
        photoResultView.setImageBitmap(bitmap)
        photoResultView.visibility = View.VISIBLE
        photoActions.visibility = View.VISIBLE
        photoActions.bringToFront()
        runPhotoDetection(bitmap)
    }

    private fun runPhotoDetection(bitmap: Bitmap) {
        val currentDetector = detector
        if (currentDetector == null) {
            Toast.makeText(this, "模型未加载", Toast.LENGTH_SHORT).show()
            return
        }
        statusPill.visibility = View.VISIBLE
        statusPill.text = "识别中"

        Thread {
            try {
                val detections = currentDetector.detect(bitmap).take(8)
                val drawBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                drawDetectionBoxes(drawBitmap, detections)
                runOnUiThread {
                    statusPill.visibility = View.GONE
                    photoResultView.setImageBitmap(drawBitmap)
                    updateResult(detections)
                    showResultCard()
                    photoActions.visibility = View.VISIBLE
                    photoActions.bringToFront()
                }
            } catch (error: Throwable) {
                Log.e(TAG, "Photo detection failed", error)
                runOnUiThread {
                    statusPill.visibility = View.GONE
                    Toast.makeText(this, "识别失败: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun updateResult(detections: List<Detection>) {
        if (detections.isEmpty()) {
            resultTitle.text = "未检测到耳机"
            resultSubtitle.text = "请调整角度或靠近目标"
            resultConfidence.visibility = View.GONE
        } else {
            val best = detections.first()
            resultTitle.text = if (detections.size == 1) "检测到 1 个目标" else "检测到 ${detections.size} 个目标"
            resultSubtitle.text = detections.joinToString(" / ") { it.label }
            resultConfidence.text = "${(best.confidence * 100).toInt()}%"
            resultConfidence.visibility = View.VISIBLE
        }
        showResultCard()
    }

    private fun drawDetectionBoxes(bitmap: Bitmap, detections: List<Detection>) {
        val canvas = android.graphics.Canvas(bitmap)
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(37, 99, 235)
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 42f
            typeface = Typeface.DEFAULT_BOLD
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 15, 23, 42)
            style = Paint.Style.FILL
        }
        for (detection in detections) {
            val rect = RectF(
                detection.box.left * bitmap.width,
                detection.box.top * bitmap.height,
                detection.box.right * bitmap.width,
                detection.box.bottom * bitmap.height
            )
            canvas.drawRect(rect, boxPaint)
            val text = "${detection.label} ${(detection.confidence * 100).toInt()}%"
            val textWidth = textPaint.measureText(text)
            val top = maxOf(0f, rect.top - 54f)
            canvas.drawRoundRect(rect.left, top, rect.left + textWidth + 28f, top + 50f, 10f, 10f, bgPaint)
            canvas.drawText(text, rect.left + 14f, top + 36f, textPaint)
        }
    }

    private fun showSettingsDialog() {
        val currentDetector = detector ?: return
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(16))
            background = roundedBg(Color.argb(238, 15, 23, 42), dp(24), Color.argb(60, 255, 255, 255))
        }

        panel.addView(panelHeader("高级设置", "完成") { dialog.dismiss() })

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }

        currentDetector.classLabels.forEachIndexed { index, label ->
            val value = TextView(this).apply {
                text = "$label：${formatPercent(currentDetector.getClassThreshold(index))}"
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(4), dp(10), dp(4), 0)
            }
            val minValue = if (index <= 1) 0.08f else 0.18f
            val maxValue = if (index == 4) 0.90f else 0.75f
            val seek = settingSeekBar(currentDetector.getClassThreshold(index), minValue, maxValue) {
                currentDetector.setClassThreshold(index, it)
                value.text = "$label：${formatPercent(it)}"
                processor.reset()
            }
            content.addView(value)
            content.addView(seek)
        }

        val lowSwitch = Switch(this).apply {
            text = "显示低置信度结果"
            setTextColor(Color.WHITE)
            textSize = 14f
            isChecked = currentDetector.showLowConfidence
            setOnCheckedChangeListener { _, checked ->
                currentDetector.showLowConfidence = checked
                processor.reset()
            }
        }
        content.addView(lowSwitch)

        addDivider(content)

        val networkSwitch = Switch(this).apply {
            text = "联网联合检测"
            setTextColor(Color.WHITE)
            textSize = 14f
            isChecked = currentDetector.networkAssistEnabled
            setOnCheckedChangeListener { _, checked ->
                currentDetector.networkAssistEnabled = checked
                processor.reset()
            }
        }
        content.addView(networkSwitch)

        val endpointInput = EditText(this).apply {
            hint = "云端接口地址，默认留空"
            setSingleLine(true)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(currentDetector.networkAssistEndpoint)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.argb(145, 255, 255, 255))
            textSize = 13f
            background = roundedBg(Color.argb(120, 30, 41, 59), dp(14), Color.argb(45, 255, 255, 255))
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        content.addView(endpointInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        val note = TextView(this).apply {
            text = "开启后会把当前帧发到接口做复核；未填写接口时仍只使用本地 ncnn。"
            setTextColor(Color.argb(165, 255, 255, 255))
            textSize = 11f
            setPadding(dp(4), dp(8), dp(4), dp(2))
        }
        content.addView(note)

        scroll.addView(content)
        panel.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.56f).toInt()
        ))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }
        val reset = makePanelButton("恢复默认", Color.argb(200, 71, 85, 105)).apply {
            setOnClickListener {
                currentDetector.resetSettings()
                processor.reset()
                dialog.dismiss()
                showSettingsDialog()
            }
        }
        val done = makePanelButton("应用", Color.parseColor("#2563EB")).apply {
            setOnClickListener {
                currentDetector.networkAssistEndpoint = endpointInput.text.toString().trim()
                dialog.dismiss()
            }
        }
        actions.addView(reset, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(done, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12) })
        panel.addView(actions)

        showBottomPanel(dialog, panel)
    }

    private fun showContactDialog() {
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(16))
            background = roundedBg(Color.argb(238, 15, 23, 42), dp(24), Color.argb(60, 255, 255, 255))
        }
        panel.addView(panelHeader("联系我们", "关闭") { dialog.dismiss() })

        val qr = ImageView(this).apply {
            try {
                assets.open("QRcode.png").use { setImageBitmap(BitmapFactory.decodeStream(it)) }
            } catch (_: Throwable) {
                setBackgroundColor(Color.argb(70, 255, 255, 255))
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = roundedBg(Color.WHITE, dp(18), Color.TRANSPARENT)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        panel.addView(qr, LinearLayout.LayoutParams(dp(190), dp(190)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(14)
        })

        val info = TextView(this).apply {
            text = "作者微信：Yuncan6683\n作者：武笑宇、张恩豪、罗淋星、谭永亮"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(14), 0, dp(10))
        }
        panel.addView(info)

        val copy = makePanelButton("复制微信", Color.parseColor("#2563EB")).apply {
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("微信", "Yuncan6683"))
                Toast.makeText(this@MainActivity, "已复制微信号", Toast.LENGTH_SHORT).show()
            }
        }
        panel.addView(copy, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })

        showBottomPanel(dialog, panel)
    }

    private fun panelHeader(title: String, action: String, onAction: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val titleView = TextView(context).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
            }
            addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(makePanelButton(action, Color.argb(155, 37, 99, 235)).apply {
                textSize = 13f
                setPadding(dp(16), dp(9), dp(16), dp(9))
                setOnClickListener { onAction() }
            })
        }
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(this).apply {
            setBackgroundColor(Color.argb(38, 255, 255, 255))
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            1
        ).apply { setMargins(dp(4), dp(12), dp(4), dp(10)) })
    }

    private fun showBottomPanel(dialog: Dialog, panel: View) {
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setContentView(panel)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.55f)
            attributes = attributes.apply {
                gravity = Gravity.BOTTOM
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
        }
    }

    private fun settingSeekBar(value: Float, minValue: Float, maxValue: Float, onChanged: (Float) -> Unit): SeekBar {
        return SeekBar(this).apply {
            this.max = 100
            progress = (((value - minValue) / (maxValue - minValue)) * 100f).toInt().coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChanged(minValue + (maxValue - minValue) * progress / 100f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
    }

    private fun makeTab(label: String, selected: Boolean): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 14f
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply { setCornerRadius(dp(20).toFloat()) }
            selectTab(this, selected)
        }
    }

    private fun selectTab(tab: TextView, selected: Boolean) {
        tab.setTextColor(if (selected) Color.WHITE else Color.argb(180, 255, 255, 255))
        tab.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        tab.background = if (selected) roundedBg(Color.parseColor("#2563EB"), dp(20), Color.TRANSPARENT)
        else GradientDrawable().apply { setCornerRadius(dp(20).toFloat()) }
    }

    private fun makePill(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = roundedBg(Color.argb(145, 37, 99, 235), dp(12), Color.argb(60, 255, 255, 255))
        }
    }

    private fun makeTopAction(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBg(Color.argb(130, 37, 99, 235), dp(16), Color.argb(50, 255, 255, 255))
        }
    }

    private fun makePanelButton(text: String, color: Int): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = roundedBg(color, dp(18), Color.argb(45, 255, 255, 255))
        }
    }

    private fun makeActionButton(text: String, color: Int): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(24), dp(14), dp(24), dp(14))
            background = roundedBg(color, dp(24), Color.TRANSPARENT)
        }
    }

    private fun buildCaptureButton(): View {
        return FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(4), Color.argb(190, 37, 99, 235))
                setColor(Color.argb(65, 37, 99, 235))
            }
            setPadding(dp(8), dp(8), dp(8), dp(8))
            addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(230, 37, 99, 235))
                }
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            setOnClickListener { capturePhoto() }
            elevation = dp(24).toFloat()
        }
    }

    private fun roundedBg(color: Int, radius: Int, stroke: Int): GradientDrawable {
        return GradientDrawable().apply {
            setCornerRadius(radius.toFloat())
            setColor(color)
            if (stroke != Color.TRANSPARENT) setStroke(1, stroke)
        }
    }

    private fun showResultCard() {
        resultCard.visibility = View.VISIBLE
        if (resultCard.translationY > 0f) {
            resultCard.animate()
                .translationY(0f)
                .setDuration(320L)
                .setInterpolator(OvershootInterpolator(0.8f))
                .start()
        }
    }

    private fun hideResultCard() {
        resultCard.animate()
            .translationY(dp(120).toFloat())
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { resultCard.visibility = View.INVISIBLE }
            .start()
    }

    private fun animateClickFeedback(view: View) {
        view.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90L).withEndAction {
            view.animate().scaleX(1f).scaleY(1f).setDuration(140L).setInterpolator(OvershootInterpolator(1.5f)).start()
        }.start()
    }

    private fun matchParentParams(): FrameLayout.LayoutParams {
        return FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun formatPercent(value: Float): String = "${(value * 100).toInt()}%"
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun navigationBarHeight(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }

    private fun ImageProxy.toBitmap(): Bitmap {
        val plane = planes[0]
        val buffer = plane.buffer
        buffer.rewind()
        val pixelStride = plane.pixelStride.coerceAtLeast(1)
        val rowStride = plane.rowStride.coerceAtLeast(width * pixelStride)
        val bitmapWidth = rowStride / pixelStride
        val rowBitmap = Bitmap.createBitmap(bitmapWidth, height, Bitmap.Config.ARGB_8888)
        rowBitmap.copyPixelsFromBuffer(buffer)
        if (bitmapWidth == width) return rowBitmap
        val cropped = Bitmap.createBitmap(rowBitmap, 0, 0, width, height)
        rowBitmap.recycle()
        return cropped
    }

    private fun Bitmap.rotate(degrees: Int): Bitmap {
        if (degrees == 0) return this
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    }

    companion object {
        private const val TAG = "HeadphoneDetector"
        private const val CAMERA_PERMISSION = 1001
    }
}
