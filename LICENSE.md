# Licence

This repository mixes three things and they are not under one licence. Read the
one that covers what you intend to reuse.

## Application code — MIT

`app/src/main/java`, `app/src/main/cpp`, the Gradle build files and the docs in
this repository are © 2026 武笑宇 (Yuncan), MIT licensed:

> Permission is hereby granted, free of charge, to any person obtaining a copy of
> this software and associated documentation files (the "Software"), to deal in
> the Software without restriction, including without limitation the rights to
> use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
> the Software, and to permit persons to whom the Software is furnished to do so,
> subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
> FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
> COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
> AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
> WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

## Detection weights — AGPL-3.0-only

`app/src/main/assets/best_ncnn_model/` holds a YOLO11 model exported to ncnn
format. YOLO11 originates with [Ultralytics](https://github.com/ultralytics/ultralytics),
which is **AGPL-3.0-only**. Weights derived from that architecture inherit the
same obligation. If you ship an app using these weights, AGPL §13 (network use)
applies to your combined work — obtain an Ultralytics commercial licence or train
your own detector on a non-AGPL architecture before you distribute.

## Inference backend — BSD-3-Clause

`third_party/ncnn-*/` is [Tencent ncnn](https://github.com/Tencent/ncnn),
BSD-3-Clause. Its own licence text ships inside that directory.

## Training data

The detector was trained on `YOLO_Gemini_Dataset`. Its licence terms are the
dataset's own and are not granted by this file; check them before redistributing
the weights.
