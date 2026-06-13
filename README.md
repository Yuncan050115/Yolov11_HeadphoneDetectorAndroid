# YOLO-ncnn Android 耳机检测 App

这是一个基于 YOLO-ncnn 模型的 Android 端耳机检测项目，采用现代化移动端 UI，可用于大学毕业设计、大学课程设计和移动端目标检测部署演示。

项目支持在 Android 手机上离线运行目标检测模型，通过 CameraX 获取相机画面，使用 Kotlin 编写界面逻辑，通过 JNI 调用腾讯 ncnn 推理库完成本地识别。App 当前用于识别五类耳机：入耳式有线耳机、入耳式蓝牙耳机、头戴式有线耳机、头戴式蓝牙耳机、挂颈式耳机。

## 功能特点

- Android 离线实时检测，不依赖网络即可运行
- YOLO11 模型导出为 ncnn 格式，适配手机端部署
- CameraX 实时预览，检测框、类别名和置信度同步显示
- 支持拍照识别，便于固定画面演示检测结果
- 支持五类耳机独立阈值设置，便于降低误检和漏检
- 预留联网联合检测入口，默认关闭
- 内置联系我们页面，支持二维码展示
- 深色现代化 UI，适合课程答辩和项目展示

## 技术栈

- Android
- Kotlin
- CameraX
- JNI / C++
- Tencent ncnn
- YOLO11
- Gradle

## 当前方案

- 数据来源：`YOLO_Gemini_Dataset`
- 推理后端：Tencent ncnn，当前使用 CPU 推理
- 模型目录：`app/src/main/assets/best_ncnn_model`
- 模型文件：`model.ncnn.param`、`model.ncnn.bin`
- 类别文件：`app/src/main/assets/labels.txt`
- 联系二维码：`app/src/main/assets/QRcode.png`
- 展示指标：以 `mAP50`、`Precision`、`Recall` 为主
- 当前版本：`1.0.2`
- 作者：武笑宇、张恩豪、罗淋星、谭永亮

## 目录结构

```text
HeadphoneDetectorAndroid/
  app/
    src/main/
      assets/
        best_ncnn_model/
        labels.txt
        model_meta.json
        QRcode.png
      cpp/
        native-lib.cpp
        CMakeLists.txt
      java/com/ourcraft/headphonedetector/
        MainActivity.kt
        ObjectDetector.kt
        DetectionOverlay.kt
        DetectionProcessor.kt
        Detection.kt
  third_party/
    ncnn-20260526-android-vulkan/
  build.gradle.kts
  settings.gradle.kts
```

## 构建

在项目根目录运行：

```powershell
$env:JAVA_HOME="C:\Program Files\Java\jdk-21"
$env:ANDROID_HOME="C:\Android\Sdk"
$env:ANDROID_SDK_ROOT="C:\Android\Sdk"
$env:Path="C:\Gradle\gradle-8.10.2\bin;C:\Android\Sdk\platform-tools;$env:Path"
gradle -p HeadphoneDetectorAndroid assembleDebug
```

APK 输出路径：

```text
HeadphoneDetectorAndroid/app/build/outputs/apk/debug/app-debug.apk
```

安装到已连接手机：

```powershell
adb install -r HeadphoneDetectorAndroid/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.ourcraft.headphonedetector/.MainActivity
```

## 重新导出模型

在上级项目目录中运行：

```powershell
.\--force\Scripts\python.exe 09_export_mobile.py --format ncnn --weight models\best_gemini.pt --imgsz 640
```

导出后重新构建 APK 即可。依赖下载较慢时可使用本机代理 `127.0.0.1:7897`。

## 适用场景

本项目适合作为大学毕业设计、大学课程设计、移动端 AI 部署实验、YOLO 模型 Android 落地示例。项目覆盖数据集、模型训练、ncnn 导出、Android 本地推理、现代化 UI 和答辩展示，便于从算法到 App 做完整说明。
