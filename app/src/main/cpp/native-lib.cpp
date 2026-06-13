#include <android/asset_manager_jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <cmath>
#include <memory>
#include <string>
#include <vector>

#include "net.h"

namespace {

constexpr int kInputSize = 640;
constexpr int kClassCount = 5;
constexpr int kMaxDetections = 30;
constexpr const char* kLogTag = "HeadphoneNCNN";

struct DetectionNative {
    float left;
    float top;
    float right;
    float bottom;
    float score;
    int class_id;
    int box_index;
};

struct Detector {
    ncnn::Net net;
};

float clamp01(float value) {
    return std::max(0.0f, std::min(1.0f, value));
}

float iou(const DetectionNative& a, const DetectionNative& b) {
    const float left = std::max(a.left, b.left);
    const float top = std::max(a.top, b.top);
    const float right = std::min(a.right, b.right);
    const float bottom = std::min(a.bottom, b.bottom);
    const float inter = std::max(0.0f, right - left) * std::max(0.0f, bottom - top);
    const float area_a = std::max(0.0f, a.right - a.left) * std::max(0.0f, a.bottom - a.top);
    const float area_b = std::max(0.0f, b.right - b.left) * std::max(0.0f, b.bottom - b.top);
    const float total = area_a + area_b - inter;
    return total <= 0.0f ? 0.0f : inter / total;
}

std::vector<DetectionNative> nms(std::vector<DetectionNative>& detections, float threshold) {
    std::sort(detections.begin(), detections.end(), [](const auto& a, const auto& b) {
        return a.score > b.score;
    });

    std::vector<DetectionNative> kept;
    std::vector<char> removed(detections.size(), 0);
    for (size_t i = 0; i < detections.size(); ++i) {
        if (removed[i]) continue;
        kept.push_back(detections[i]);
        if (kept.size() >= kMaxDetections) break;
        for (size_t j = i + 1; j < detections.size(); ++j) {
            if (!removed[j] && detections[i].class_id == detections[j].class_id &&
                iou(detections[i], detections[j]) > threshold) {
                removed[j] = 1;
            }
        }
    }
    return kept;
}

float output_value(const ncnn::Mat& out, int attr, int box) {
    if (out.dims == 2) {
        if (out.h == 9 && out.w >= box + 1) {
            return out.row(attr)[box];
        }
        if (out.w == 9 && out.h >= box + 1) {
            return out.row(box)[attr];
        }
    }
    if (out.dims == 3) {
        if (out.h == 9 && out.w >= box + 1) {
            return out.channel(0).row(attr)[box];
        }
        if (out.w == 9 && out.h >= box + 1) {
            return out.channel(0).row(box)[attr];
        }
    }
    return 0.0f;
}

void output_shape(const ncnn::Mat& out, int& attr_count, int& box_count) {
    attr_count = 0;
    box_count = 0;
    if (out.dims == 2) {
        if (out.h <= 128) {
            attr_count = out.h;
            box_count = out.w;
        } else {
            attr_count = out.w;
            box_count = out.h;
        }
    } else if (out.dims == 3) {
        if (out.h <= 128) {
            attr_count = out.h;
            box_count = out.w;
        } else {
            attr_count = out.w;
            box_count = out.h;
        }
    }
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_ourcraft_headphonedetector_ObjectDetector_nativeCreate(
    JNIEnv* env,
    jobject,
    jobject asset_manager,
    jstring model_dir) {
    auto* mgr = AAssetManager_fromJava(env, asset_manager);
    if (!mgr) return 0;

    const char* model_dir_chars = env->GetStringUTFChars(model_dir, nullptr);
    const std::string dir(model_dir_chars ? model_dir_chars : "");
    env->ReleaseStringUTFChars(model_dir, model_dir_chars);

    auto detector = std::make_unique<Detector>();
    detector->net.opt.use_vulkan_compute = false;
    detector->net.opt.num_threads = 4;
    detector->net.opt.use_fp16_arithmetic = true;
    detector->net.opt.use_fp16_packed = true;
    detector->net.opt.use_fp16_storage = true;

    const std::string param_path = dir + "/model.ncnn.param";
    const std::string bin_path = dir + "/model.ncnn.bin";
    const int param_status = detector->net.load_param(mgr, param_path.c_str());
    const int model_status = detector->net.load_model(mgr, bin_path.c_str());
    if (param_status != 0 || model_status != 0) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "load failed param=%d model=%d", param_status, model_status);
        return 0;
    }

    __android_log_print(ANDROID_LOG_INFO, kLogTag, "model loaded from %s", dir.c_str());
    return reinterpret_cast<jlong>(detector.release());
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_ourcraft_headphonedetector_ObjectDetector_nativeDetect(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject bitmap,
    jfloat conf_threshold,
    jfloat nms_threshold) {
    auto* detector = reinterpret_cast<Detector*>(handle);
    if (!detector || !bitmap) return env->NewFloatArray(0);

    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "bitmap format invalid");
        return env->NewFloatArray(0);
    }

    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "lock bitmap failed");
        return env->NewFloatArray(0);
    }

    const int width = static_cast<int>(info.width);
    const int height = static_cast<int>(info.height);
    const float scale = std::min(kInputSize / static_cast<float>(width), kInputSize / static_cast<float>(height));
    const int resized_width = std::max(1, static_cast<int>(std::round(width * scale)));
    const int resized_height = std::max(1, static_cast<int>(std::round(height * scale)));
    const int pad_left = (kInputSize - resized_width) / 2;
    const int pad_top = (kInputSize - resized_height) / 2;
    const int pad_right = kInputSize - resized_width - pad_left;
    const int pad_bottom = kInputSize - resized_height - pad_top;

    ncnn::Mat resized = ncnn::Mat::from_pixels_resize(
        static_cast<const unsigned char*>(pixels),
        ncnn::Mat::PIXEL_RGBA2RGB,
        width,
        height,
        resized_width,
        resized_height);
    AndroidBitmap_unlockPixels(env, bitmap);

    ncnn::Mat input;
    ncnn::copy_make_border(
        resized,
        input,
        pad_top,
        pad_bottom,
        pad_left,
        pad_right,
        ncnn::BORDER_CONSTANT,
        114.0f);
    const float norm_vals[3] = {1.0f / 255.0f, 1.0f / 255.0f, 1.0f / 255.0f};
    input.substract_mean_normalize(nullptr, norm_vals);

    ncnn::Extractor ex = detector->net.create_extractor();
    ex.input("in0", input);

    ncnn::Mat out;
    const int extract_status = ex.extract("out0", out);
    if (extract_status != 0) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "extract failed %d", extract_status);
        return env->NewFloatArray(0);
    }

    int attr_count = 0;
    int box_count = 0;
    output_shape(out, attr_count, box_count);
    if (attr_count < 4 + kClassCount || box_count <= 0) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "bad output dims=%d w=%d h=%d c=%d", out.dims, out.w, out.h, out.c);
        return env->NewFloatArray(0);
    }

    std::vector<DetectionNative> proposals;
    proposals.reserve(64);
    for (int i = 0; i < box_count; ++i) {
        int class_id = -1;
        float best_score = 0.0f;
        for (int c = 0; c < kClassCount; ++c) {
            const float score = output_value(out, 4 + c, i);
            if (score > best_score) {
                best_score = score;
                class_id = c;
            }
        }
        if (best_score < conf_threshold || class_id < 0) continue;

        const float x = output_value(out, 0, i);
        const float y = output_value(out, 1, i);
        const float w = output_value(out, 2, i);
        const float h = output_value(out, 3, i);
        DetectionNative det{};
        det.left = clamp01((x - w * 0.5f - pad_left) / resized_width);
        det.top = clamp01((y - h * 0.5f - pad_top) / resized_height);
        det.right = clamp01((x + w * 0.5f - pad_left) / resized_width);
        det.bottom = clamp01((y + h * 0.5f - pad_top) / resized_height);
        det.score = best_score;
        det.class_id = class_id;
        det.box_index = i;
        if (det.right > det.left && det.bottom > det.top) proposals.push_back(det);
    }

    auto kept = nms(proposals, nms_threshold);
    __android_log_print(ANDROID_LOG_DEBUG, kLogTag, "detected proposals=%zu kept=%zu", proposals.size(), kept.size());

    std::vector<float> result;
    result.reserve(kept.size() * (6 + kClassCount));
    for (const auto& det : kept) {
        result.push_back(det.left);
        result.push_back(det.top);
        result.push_back(det.right);
        result.push_back(det.bottom);
        result.push_back(det.score);
        result.push_back(static_cast<float>(det.class_id));
        for (int c = 0; c < kClassCount; ++c) {
            result.push_back(output_value(out, 4 + c, det.box_index));
        }
    }

    jfloatArray array = env->NewFloatArray(static_cast<jsize>(result.size()));
    if (!result.empty()) {
        env->SetFloatArrayRegion(array, 0, static_cast<jsize>(result.size()), result.data());
    }
    return array;
}

extern "C" JNIEXPORT void JNICALL
Java_com_ourcraft_headphonedetector_ObjectDetector_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Detector*>(handle);
}
