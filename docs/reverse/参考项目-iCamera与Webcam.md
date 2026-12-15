# 参考项目分析：iCamera 与 Android-Webcam-Project

> 克隆位置：`/workspace/camera-ref-2/iCamera`、`/workspace/camera-ref-2/webcam`
> 分析目的：为「随拍」的曝光/对焦/预览问题找成熟参考实现。

## 一、iCamera（Shouheng88/iCamera，Apache-2.0）

功能齐全的相机库，Camera1/Camera2 双实现，API 14+。
- 核心：`CameraView.kt` + `manager/impl/Camera2Manager.kt`
- 支持：拍照/录像、闪光灯、**触摸对焦**（`FocusMarkerLayout`）、手势缩放、
  预览自适应策略、**实时预览数据 + 光线明暗计算**（README 明确提到）、尺寸缓存加速启动。
- 触摸对焦：`Camera2Manager.setAutoFocus` → 通过 `setRepeatingRequest` 刷新 captureRequest。
- 相机尺寸计算：`config/calculator/` 下内置两种算法（按目标尺寸选最接近的预览/图片尺寸）。
- 可借鉴：
  1. 光线明暗算法（计算预览帧 Y 平均值 → 判断环境亮度）——可做"暗光提示"
  2. 触摸对焦的 marker 交互（点哪显示一个对焦框动画，体验好）
  3. 尺寸选择策略（避免 4:3/16:9 拉伸）

## 二、Android-Webcam-Project（soubhagyajit，把手机变网络摄像头）

**技术栈跟我们几乎完全一样**：CameraX + Compose + Camera2Interop + PreviewView，
所以它的相机控制代码可以直接对照移植。Google Play 上架项目，成熟度高。

### 1. 触摸对焦（关键差异）
```kotlin
fun tapToFocus(x: Float, y: Float, width: Float, height: Float) {
    val cameraControl = camera?.cameraControl ?: return
    val factory = SurfaceOrientedMeteringPointFactory(width, height) // ← 传感器方向坐标
    val point = factory.createPoint(x, y)
    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF) // 只 AF
        .setAutoCancelDuration(3, TimeUnit.SECONDS)
        .build()
    cameraControl.startFocusAndMetering(action)
}
```
- **用 `SurfaceOrientedMeteringPointFactory(width,height)`，不是 PreviewView.meteringPointFactory**。
  因为摄像头传感器方向与屏幕方向有旋转差，前者按传感器坐标系算点，对焦更准。
- 只带 `FLAG_AF`（对焦），不带 AE（避免点测光导致曝光跳变）——这一点很关键，
  跟用户"曝光别乱跳"的诉求一致：**点哪对焦，但曝光仍由系统自动统一控制**。

### 2. 曝光调节 = 曝光补偿（不是锁定）
```kotlin
fun setExposure(index: Int) {
    val clamped = index.coerceIn(range.first, range.last)
    camera.cameraControl.setExposureCompensationIndex(clamped) // ±N 档补偿
}
```
- 读取 `cameraInfo.exposureState.exposureCompensationRange` 得到可补偿范围。
- **保留自动 AE，只在自动基础上做 EV 补偿**——这才是"调曝光"的正确做法，
  不会像 AE_LOCK 那样破坏自动曝光。用户问"能不能调曝光"，答案：能，用这个。

### 3. 预览拉伸修正
- `PreviewView.ImplementationMode.COMPATIBLE`（TextureView）规避 SurfaceView+Compose 在 Android 10/11 的拉伸 bug（CameraX issue 183864890）。
- `scaleType = FILL_CENTER` + 按 `stretchFix` 动态缩放 X/Y 修正某些机型 1080p 被拉伸的问题。

### 4. 分辨率查询
- 从相机实际查询支持的分辨率，按 4:3/16:9 归类；CameraX 只认这两种比例。

## 三、对我们 App 的结论（v2.4 已做 / 待借鉴）

已做（v2.4）：
- 回退 AE_LOCK / 固定帧率 → 恢复系统自动曝光
- 点击对焦：`FocusMeteringAction` + `startFocusAndMetering`，几秒自动取消

待借鉴（可提升）：
1. **对焦坐标工厂换成 `SurfaceOrientedMeteringPointFactory`**（我们现用 `view.meteringPointFactory`），
   并把 flag 从 `AF or AE` 改为只 `AF`——避免点测光引起曝光跳变，对焦也更准。
   这是 webcam 踩过坑后的成熟做法，值得采纳。
2. **曝光补偿滑块**（可选）：用 `setExposureCompensationIndex` 让用户手动 ±EV，
   而不是锁曝光。若要加"调曝光"入口，用这个方案。
3. **暗光提示**：借鉴 iCamera 的光线算法（Y 平均），暗光时给个提示。
4. **预览用 COMPATIBLE 模式**规避部分机型拉伸（如果真机有拉伸问题）。

## 法律
iCamera = Apache-2.0（可自由商用，需保留声明）；Android-Webcam = 见其 LICENSE。
借鉴思路/API 用法，不整段 copy 代码。
