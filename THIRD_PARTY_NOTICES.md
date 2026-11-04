# Third-party notices

| Component | Where | Upstream | Licence |
|---|---|---|---|
| ncnn prebuilt Android libs | `third_party/ncnn-20260526-android-vulkan/` | https://github.com/Tencent/ncnn | BSD-3-Clause |
| YOLO11 → ncnn exported weights | `app/src/main/assets/best_ncnn_model/` | https://github.com/ultralytics/ultralytics | AGPL-3.0-only |
| CameraX, Jetpack Compose, Material 3 | Gradle dependencies | https://developer.android.com/jetpack/androidx | Apache-2.0 |
| Training dataset | not shipped | `YOLO_Gemini_Dataset` | see dataset terms |

The app links ncnn statically through JNI (`app/src/main/cpp`). Rebuild the native
part with `./gradlew :app:externalNativeBuildDebug` after replacing the toolchain.

**Distributing this app with the bundled weights puts you inside AGPL-3.0.**
See `LICENSE.md`.
