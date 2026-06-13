package com.ourcraft.headphonedetector

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.pow

class ObjectDetector(
    context: Context,
    modelDir: String = "best_ncnn_model"
) {
    val classLabels: List<String> =
        context.assets.open("labels.txt").bufferedReader().readLines().filter { it.isNotBlank() }

    var nmsThreshold: Float = 0.45f
    var showLowConfidence: Boolean = false
    var networkAssistEnabled: Boolean = false
    var networkAssistEndpoint: String = ""

    private val classThresholds = defaultThresholds.copyOf()
    private val nativeHandle: Long = nativeCreate(context.assets, modelDir)

    init {
        require(nativeHandle != 0L) { "NCNN 模型加载失败" }
    }

    var confidenceThreshold: Float
        get() = classThresholds.minOrNull() ?: DEFAULT_MIN_THRESHOLD
        set(value) {
            for (index in classThresholds.indices) classThresholds[index] = value
        }

    var neckbandThreshold: Float
        get() = classThresholds[NECKBAND_CLASS]
        set(value) {
            classThresholds[NECKBAND_CLASS] = value
        }

    fun getClassThreshold(classIndex: Int): Float = classThresholds.getOrElse(classIndex) { DEFAULT_MIN_THRESHOLD }

    fun setClassThreshold(classIndex: Int, value: Float) {
        if (classIndex in classThresholds.indices) classThresholds[classIndex] = value
    }

    fun resetSettings() {
        for (index in classThresholds.indices) classThresholds[index] = defaultThresholds[index]
        showLowConfidence = false
        networkAssistEnabled = false
        networkAssistEndpoint = ""
    }

    fun detect(bitmap: Bitmap): List<Detection> {
        val nativeThreshold = if (showLowConfidence) 0.08f else classThresholds.minOrNull() ?: DEFAULT_MIN_THRESHOLD
        val input = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val local = parseNativeDetections(nativeDetect(nativeHandle, input, nativeThreshold, nmsThreshold))
        val combined = if (networkAssistEnabled) mergeDetections(local, requestNetworkAssist(bitmap)) else local
        if (input !== bitmap) input.recycle()
        return combined.sortedByDescending { it.confidence }
    }

    private fun parseNativeDetections(raw: FloatArray): List<Detection> {
        val detections = ArrayList<Detection>(raw.size / RECORD_SIZE)
        var index = 0
        while (index + RECORD_SIZE - 1 < raw.size) {
            val rect = RectF(raw[index], raw[index + 1], raw[index + 2], raw[index + 3])
            val nativeClass = raw[index + 5].toInt()
            val nativeScore = raw[index + 4]
            val scores = FloatArray(CLASS_COUNT) { raw[index + 6 + it] }
            val classIndex = chooseClass(nativeClass, scores, rect)
            val rawScore = adjustedScore(nativeClass, nativeScore, classIndex, scores)
            if (acceptDetection(classIndex, rawScore, rect)) {
                val label = classLabels.getOrElse(classIndex) { "class_$classIndex" }
                detections += Detection(label, calibrateConfidence(classIndex, rawScore, rect), rect)
            }
            index += RECORD_SIZE
        }
        return suppressOverlaps(detections)
    }

    private fun chooseClass(nativeClass: Int, scores: FloatArray, rect: RectF): Int {
        val bestClass = scores.indices.maxByOrNull { scores[it] } ?: nativeClass
        val area = rect.width() * rect.height()
        val aspect = rect.width() / rect.height().coerceAtLeast(0.001f)

        if (bestClass == OVER_EAR_WIRED_CLASS || bestClass == OVER_EAR_BLUETOOTH_CLASS) {
            val inEarBluetooth = scores[IN_EAR_BLUETOOTH_CLASS]
            val inEarWired = scores[IN_EAR_WIRED_CLASS]
            val bestInEar = if (inEarBluetooth >= inEarWired * 0.82f) IN_EAR_BLUETOOTH_CLASS else IN_EAR_WIRED_CLASS
            val bestInEarScore = max(inEarBluetooth, inEarWired)
            val looksLikeInEar = area < 0.22f && aspect in 0.22f..3.8f
            val tinyTarget = area < 0.09f && aspect in 0.18f..5.2f
            if ((looksLikeInEar && bestInEarScore >= scores[bestClass] * 0.35f) || tinyTarget) {
                return bestInEar
            }
        }

        return bestClass
    }

    private fun adjustedScore(nativeClass: Int, nativeScore: Float, classIndex: Int, scores: FloatArray): Float {
        val classScore = scores.getOrElse(classIndex) { nativeScore }
        val remappedToInEar =
            (classIndex == IN_EAR_WIRED_CLASS || classIndex == IN_EAR_BLUETOOTH_CLASS) &&
                (nativeClass == OVER_EAR_WIRED_CLASS || nativeClass == OVER_EAR_BLUETOOTH_CLASS)
        return if (remappedToInEar) max(classScore, nativeScore * 0.72f) else classScore
    }

    private fun acceptDetection(classIndex: Int, confidence: Float, rect: RectF): Boolean {
        if (confidence < classThresholds.getOrElse(classIndex) { DEFAULT_MIN_THRESHOLD }) return false

        val aspect = rect.width() / rect.height().coerceAtLeast(0.001f)
        val area = rect.width() * rect.height()
        if (classIndex == NECKBAND_CLASS) {
            if (area > 0.45f || aspect < 0.18f || aspect > 5.5f) return false
        }
        if ((classIndex == OVER_EAR_WIRED_CLASS || classIndex == OVER_EAR_BLUETOOTH_CLASS) && area < 0.045f) {
            return false
        }
        return true
    }

    private fun calibrateConfidence(classIndex: Int, rawScore: Float, rect: RectF): Float {
        if (showLowConfidence) return rawScore.coerceIn(0.01f, 0.99f)
        val area = rect.width() * rect.height()
        return when (classIndex) {
            IN_EAR_WIRED_CLASS, IN_EAR_BLUETOOTH_CLASS -> {
                val smallTargetBoost = if (area < 0.16f) 0.12f else 0.06f
                (rawScore.coerceIn(0.01f, 0.99f).pow(0.62f) + smallTargetBoost).coerceIn(0.18f, 0.93f)
            }
            else -> rawScore.coerceIn(0.01f, 0.99f)
        }
    }

    private fun requestNetworkAssist(bitmap: Bitmap): List<Detection> {
        val endpoint = networkAssistEndpoint.trim()
        if (endpoint.isEmpty()) return emptyList()
        return try {
            val jpeg = ByteArrayOutputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)
                output.toByteArray()
            }
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 1200
                readTimeout = 1800
                doOutput = true
                setRequestProperty("Content-Type", "image/jpeg")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write(jpeg) }
            if (connection.responseCode !in 200..299) return emptyList()
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseNetworkDetections(body)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parseNetworkDetections(body: String): List<Detection> {
        val root = JSONObject(body)
        val array = when {
            root.has("detections") -> root.getJSONArray("detections")
            root.has("predictions") -> root.getJSONArray("predictions")
            else -> JSONArray()
        }
        val result = ArrayList<Detection>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val classIndex = item.optInt("class_id", item.optInt("classIndex", -1))
            val confidence = item.optDouble("confidence", item.optDouble("score", 0.0)).toFloat()
            val rect = readNetworkBox(item) ?: continue
            if (classIndex in 0 until CLASS_COUNT && acceptDetection(classIndex, confidence, rect)) {
                result += Detection(classLabels.getOrElse(classIndex) { "class_$classIndex" }, confidence, rect)
            }
        }
        return result
    }

    private fun readNetworkBox(item: JSONObject): RectF? {
        if (item.has("box")) {
            val box = item.getJSONArray("box")
            if (box.length() >= 4) {
                return RectF(
                    box.getDouble(0).toFloat(),
                    box.getDouble(1).toFloat(),
                    box.getDouble(2).toFloat(),
                    box.getDouble(3).toFloat()
                )
            }
        }
        if (item.has("x") && item.has("y") && item.has("width") && item.has("height")) {
            val x = item.getDouble("x").toFloat()
            val y = item.getDouble("y").toFloat()
            val w = item.getDouble("width").toFloat()
            val h = item.getDouble("height").toFloat()
            return RectF(x - w * 0.5f, y - h * 0.5f, x + w * 0.5f, y + h * 0.5f)
        }
        return null
    }

    private fun mergeDetections(local: List<Detection>, remote: List<Detection>): List<Detection> {
        if (remote.isEmpty()) return local
        return suppressOverlaps((local + remote).sortedByDescending { it.confidence })
    }

    private fun suppressOverlaps(detections: List<Detection>): List<Detection> {
        val result = mutableListOf<Detection>()
        for (detection in detections.sortedByDescending { it.confidence }) {
            if (result.none { iou(it.box, detection.box) > 0.72f }) result += detection
        }
        return result
    }

    private fun iou(a: RectF, b: RectF): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = kotlin.math.min(a.right, b.right)
        val bottom = kotlin.math.min(a.bottom, b.bottom)
        if (right <= left || bottom <= top) return 0f
        val intersection = (right - left) * (bottom - top)
        val union = a.width() * a.height() + b.width() * b.height() - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    fun close() {
        nativeDestroy(nativeHandle)
    }

    private external fun nativeCreate(assetManager: android.content.res.AssetManager, modelDir: String): Long
    private external fun nativeDetect(handle: Long, bitmap: Bitmap, confThreshold: Float, nmsThreshold: Float): FloatArray
    private external fun nativeDestroy(handle: Long)

    companion object {
        private const val CLASS_COUNT = 5
        private const val RECORD_SIZE = 6 + CLASS_COUNT
        private const val DEFAULT_MIN_THRESHOLD = 0.18f

        private const val IN_EAR_WIRED_CLASS = 0
        private const val IN_EAR_BLUETOOTH_CLASS = 1
        private const val OVER_EAR_WIRED_CLASS = 2
        private const val OVER_EAR_BLUETOOTH_CLASS = 3
        private const val NECKBAND_CLASS = 4

        private val defaultThresholds = floatArrayOf(0.15f, 0.14f, 0.36f, 0.38f, 0.62f)

        init {
            System.loadLibrary("headphone_ncnn")
        }
    }
}
