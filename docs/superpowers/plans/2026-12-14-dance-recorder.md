# 随拍 (DanceCam) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** 实现一个边看教程边用摄像头自拍录制的极简 Android App：主卡片一键开始 → 可拖动半透明胶囊悬浮窗 → 丝滑形变成可调大小的摄像头预览 → 一键结束存到系统 Downloads 并可分享。

**Architecture:** 纯逻辑层（`*Logic.kt` / `MorphAnimation` / `VideoSession`）用 JUnit4 做 JVM 单测，与 Android 平台层解耦。平台层用 CameraX (Preview + VideoCapture) 绑定悬浮窗内的 PreviewView，MediaRecorder/VideoCapture 直接写 MediaStore.Downloads 的 fd，前台服务保活。悬浮窗用 WindowManager + ComposeView，形变动画在 Compose 内用预烘焙帧表驱动。

**Tech Stack:** Kotlin 1.9.23, Compose Compiler 1.5.11, Compose BOM 2024.02.00, CameraX 1.3.4, minSdk 28 / targetSdk 34 / compileSdk 34, JVM 17, JUnit4 单测。

**Spec:** `docs/superpowers/specs/2026-12-14-dance-recorder-design.md`（本计划逐条实现它；执行者须同时读两份）

## Global Constraints（所有任务隐含遵守，值逐字来自 spec）
- 包名 `com.dancecam.recorder`，应用名「随拍」，版本 0.1.0 / versionCode 1。
- minSdk 28 / targetSdk 34 / compileSdk 34；compileOptions & kotlinOptions jvmTarget = 17。
- 依赖版本照抄参考工程：Kotlin 1.9.23、compose compiler 1.5.11、compose-bom 2024.02.00、camerax 1.3.4、kotlinx-coroutines 1.7.3、core-ktx 1.12.0、lifecycle 2.7.0、activity-compose 1.8.2、junit 4.13.2。
- settings.gradle.kts 必须配置阿里云镜像（gradle-plugin / google / public）+ google() + mavenCentral()，`FAIL_ON_PROJECT_REPOS`，否则依赖下载失败。
- 采集视频不进 App 内部存储，直接写 MediaStore.Downloads，RELATIVE_PATH = `Download/随拍/`。
- 形变动画必须**预烘焙**：61 个 easeOutCubic Float 常量（t=0..1 步长 1/60），运行时只查表 + lerp，禁止实时 pow/sin/cos。
- 全 App 文案 ≤ 20 字；配色 #0A0A0B 底 / #F5F5F7 字 / #FF453A 录制红 / #81C7B4 青。
- 构建命令前缀：`cd /workspace/dance-recorder && source /workspace/env_activate.sh`（提供 JAVA_HOME=JDK21 与 ANDROID_HOME）。

## Review Focus（spec 暗示但无单测覆盖、最易出事的输入，各绑定到一个任务的验证步骤）
1. 用户拒绝/部分授予权限（悬浮窗、相机、麦克风、通知）时，不能崩溃，要引导去设置并能重试 → Task 9 的 `PermissionGate` 引导流程 + 真机流程清单。
2. MediaStore IS_PENDING 记录异常中断（App 被杀）：文件必须保留、标记「未完成」、可删除 → Task 4 的 pending 逻辑 + Task 7 的 `onDestroy` finalize 保底。
3. 切后台/锁屏录制不中断：前台服务 + 常驻通知 + WAKE_LOCK → Task 7 构建与服务声明验证。
4. 胶囊态透明区触摸穿透到下层教程 app，不能挡点击 → Task 8 命中检测（`FLAG_NOT_TOUCH_MODAL` + hitTest）+ Task 5 的命中纯逻辑测试。
5. 动画运行时零实时 pow/sin，且 600ms/36~61 帧区间正确 → Task 2 单测断言帧表长度/边界/单调 + Task 10 代码审查 grep `kotlin.math`。

---

### Task 1: Gradle 工程脚手架 + Manifest + 主题（可编译空壳）

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `app/build.gradle.kts`, `app/proguard-rules.pro`
- Create: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/res/values/strings.xml`, `res/values/themes.xml`
- Create: `app/src/main/java/com/dancecam/recorder/MainActivity.kt`（空 Compose 壳）
- Create: `app/src/main/java/com/dancecam/recorder/ui/theme/Theme.kt`

**Interfaces:**
- Produces: 可编译的 debug APK；`DanceCamTheme` composable；`MainActivity` 入口。

- [ ] **Step 1: 写 settings.gradle.kts（含阿里云镜像 + FAIL_ON_PROJECT_REPOS + rootProject.name = "DanceCam" + include(":app")）**
- [ ] **Step 2: 写根 build.gradle.kts（plugins 声明 AGP/Kotlin 版本并用 apply false）**
  AGP 8.5.x（兼容 Gradle 8.11 / JDK21），Kotlin 1.9.23。
- [ ] **Step 3: 写 app/build.gradle.kts**
  namespace/applicationId `com.dancecam.recorder`；compileSdk 34 / minSdk 28 / targetSdk 34；jvmTarget 17；compose=true + kotlinCompilerExtensionVersion 1.5.11；依赖照 Global Constraints 版本（不含 MNN/coil/camera 之外的 MNN 相关块）。只保留 core-ktx/lifecycle/activity-compose/viewmodel-compose/camera(core,camera2,lifecycle,view)/compose 一组/material-icons-extended/kotlinx-coroutines-android/junit。
- [ ] **Step 4: 写 AndroidManifest.xml**
  权限：CAMERA、RECORD_AUDIO、INTERNET(可省)、FOREGROUND_SERVICE、FOREGROUND_SERVICE_CAMERA、FOREGROUND_SERVICE_MICROPHONE、POST_NOTIFICATIONS、SYSTEM_ALERT_WINDOW、WAKE_LOCK、WRITE_EXTERNAL_STORAGE(maxSdkVersion 28)。
  `<uses-feature android.hardware.camera.any />`。
  application：allowBackup=false、theme=@style/Theme.DanceCam。
  注册 `.record.RecordService`（foregroundServiceType="camera|microphone", exported=false）与 `.MainActivity`（LAUNCHER）——本步先写占位 service 类或在 Task 7 前临时注释注册，保证本步可编译。
- [ ] **Step 5: 写 themes.xml / strings.xml / Theme.kt**
  Theme.DanceCam 继承 `Theme.Material3.DayNight.NoActionBar`；`DanceCamTheme` 用 darkColorScheme(primary #81C7B4, surface #0A0A0B, onSurface #F5F5F7) + lightColorScheme 同系；app_name="随拍"。
- [ ] **Step 6: 写空 MainActivity.kt**
  `setContent { DanceCamTheme { Text("随拍") } }`。
- [ ] **Step 7: 生成 gradle wrapper**
  `source /workspace/env_activate.sh && cd /workspace/dance-recorder && gradle wrapper --gradle-version 8.11.1`
- [ ] **Step 8: 编译验证**
  Run: `source /workspace/env_activate.sh && cd /workspace/dance-recorder && gradle :app:assembleDebug`
  Expected: BUILD SUCCESSFUL（若依赖因网络失败，确认已走阿里云镜像；依赖缓存来自参考工程 ~/.gradle）。
- [ ] **Step 9: Commit**
  `git init` 后 `git add . && git commit -m "chore: gradle skeleton and manifest"`

---

### Task 2: MorphAnimation 预烘焙形变动画（纯逻辑 + 单测）

**Files:**
- Create: `app/src/main/java/com/dancecam/recorder/ui/MorphAnimation.kt`
- Test: `app/src/test/java/com/dancecam/recorder/MorphAnimationTest.kt`

**Interfaces:**
- Produces:
  - `object MorphAnimation { const val FRAME_COUNT; val baked: FloatArray; fun easeAt(t: Float): Float; fun lerp(a: Float, b: Float, t: Float): Float; fun frameIndexFor(t: Float): Int }`
  - `data class MorphSpec(val width: Float, val height: Float, val corner: Float, val alpha: Float)` 与 `fun interpolate(from: MorphSpec, to: MorphSpec, t: Float): MorphSpec`
  - capsule spec（120×56, corner 28, alpha 0.88）与 expanded spec（默认 280×420, corner 20, alpha 0.96）常量。

- [ ] **Step 1: 写失败测试 MorphAnimationTest**
  断言：`baked.size == 61`；`baked[0] == 0f ±1e-6`；`baked[60] == 1f ±1e-6`；数组严格单调不减；`frameIndexFor(0f)==0`、`frameIndexFor(1f)==60`、`frameIndexFor(0.5f)` 在 30±1；`easeAt` 用查表，`easeAt(1f)==1f`；`interpolate` 在 t=0 返回 from、t=1 返回 to、t=0.5 各字段居中；断言源码不含 `kotlin.math.pow`（用读取文件字符串 contains 检查，保证烘焙契约）。
- [ ] **Step 2: 跑测试确认失败**
  Run: `source /workspace/env_activate.sh && cd /workspace/dance-recorder && gradle :app:testDebugUnitTest --tests '*MorphAnimationTest*'`
  Expected: FAIL（类不存在）。
- [ ] **Step 3: 实现 MorphAnimation.kt**
  `baked` 由 `companion object` 的 `init` 用 FloatArray(61) 一次性填 `1f - (1f-t)^3`，t = i/60f；`easeAt(t)` = `baked[frameIndexFor(t)]`，`frameIndexFor` = `(t*60).roundToInt().coerceIn(0,60)`；`lerp` = `a+(b-a)*easeAt(t)`；`interpolate` 逐字段 lerp。定义 capsule/expanded 两个 `MorphSpec` 常量。注意：烘焙只在 init 用一次 pow，运行时方法体内不得出现 pow/sin/cos。
- [ ] **Step 4: 跑测试确认通过**
  Run: 同 Step 2。Expected: PASS（全部 7+ 断言）。
- [ ] **Step 5: Commit**
  `git add ... && git commit -m "feat: baked morph animation with unit tests"`

---

### Task 3: VideoSession 录制状态机（纯逻辑 + 单测）

**Files:**
- Create: `app/src/main/java/com/dancecam/recorder/record/VideoSession.kt`
- Test: `app/src/test/java/com/dancecam/recorder/record/VideoSessionTest.kt`

**Interfaces:**
- Produces: `enum class RecordPhase { IDLE, COLLAPSED, EXPANDED, STOPPING, SAVED }`；`class VideoSession { val phase; fun canStart(): Boolean; fun onStart(): RecordPhase; fun onExpand(): RecordPhase; fun onCollapse(): RecordPhase; fun onStop(): RecordPhase; fun onSaved(): RecordPhase; fun isRecording(): Boolean }`
- 合法转移：IDLE→COLLAPSED→(EXPANDED↔COLLAPSED)→STOPPING→SAVED；非法转移（如 IDLE.onExpand、SAVED.onStart）应抛 `IllegalStateException` 或返回当前 phase（测试固定为抛异常，明确契约）。
- `isRecording()` 在 COLLAPSED / EXPANDED 为 true。

- [ ] **Step 1: 写失败测试 VideoSessionTest**（覆盖合法全链路 + 3 个非法转移 + isRecording 语义）
- [ ] **Step 2: 跑测试确认失败**（`gradle :app:testDebugUnitTest --tests '*VideoSessionTest*'` → FAIL）
- [ ] **Step 3: 实现 VideoSession.kt**（用 `var phase` + `when` 白名单转移，非法即抛 `IllegalStateException`）
- [ ] **Step 4: 跑测试确认通过**
- [ ] **Step 5: Commit**

---

### Task 4: VideoStoreLogic 存储纯逻辑 + 单测（文件名/路径/分享/pending）

**Files:**
- Create: `app/src/main/java/com/dancecam/recorder/storage/VideoStoreLogic.kt`
- Test: `app/src/test/java/com/dancecam/recorder/storage/VideoStoreLogicTest.kt`

**Interfaces:**
- Produces:
  - `fun videoFileName(timestampMillis: Long): String` → `随拍_yyyyMMdd_HHmmss.mp4`（用 `java.text.SimpleDateFormat`，Locale.CHINA，UTC 无关）。
  - `const val RELATIVE_PATH = "Download/随拍/"`
  - `fun isPending(pending: Int): Boolean` → `pending == 1`
  - `fun isProbablyIncomplete(sizeBytes: Long): Boolean` → `sizeBytes < 4096`
  - `fun shareMimeType(): String` → `"video/mp4"`
  - `fun displayPath(name: String): String` → `"Download/随拍/" + name`

- [ ] **Step 1: 写失败测试**（固定时间戳断言文件名精确值；isPending/isProbablyIncomplete 边界 4095/4096；displayPath 拼接）
- [ ] **Step 2: 跑测试确认失败**
- [ ] **Step 3: 实现 VideoStoreLogic.kt**
- [ ] **Step 4: 跑测试确认通过**
- [ ] **Step 5: Commit**

---

### Task 5: OverlayGesture 拖拽/缩放/命中纯逻辑 + 单测

**Files:**
- Create: `app/src/main/java/com/dancecam/recorder/overlay/OverlayGesture.kt`
- Test: `app/src/test/java/com/dancecam/recorder/overlay/OverlayGestureTest.kt`

**Interfaces:**
- Produces:
  - `data class WindowBox(var x: Int, var y: Int, var width: Int, var height: Int)`
  - `fun clampToScreen(box: WindowBox, screenW: Int, screenH: Int): WindowBox`（保证 box 至少 25% 留在屏内，不越界）
  - `fun applyDrag(box: WindowBox, dx: Int, dy: Int, screenW: Int, screenH: Int): WindowBox`
  - `fun applyScale(box: WindowBox, factor: Float, minW: Int, maxW: Int, minH: Int, maxH: Int): WindowBox`（等比，钳制范围）
  - `fun hitTest(box: WindowBox, px: Int, py: Int, transparentTopRatio: Float = 0f): Boolean`（胶囊态命中判定；透明区返回 false → 触摸穿透）

- [ ] **Step 1: 写失败测试**（clamp 越界回拉、drag _after_ clamp、scale 上下限、hitTest 中心 true / 透明顶部 false / 外部 false）
- [ ] **Step 2: 跑测试确认失败**
- [ ] **Step 3: 实现 OverlayGesture.kt**
- [ ] **Step 4: 跑测试确认通过**
- [ ] **Step 5: Commit**

---

### Task 6: 录制引擎 Recorder + CameraController（平台层，编译+审查验证）

**Files:**
- Create: `app/src/main/java/com/dancecam/recorder/record/Recorder.kt`
- Create: `app/src/main/java/com/dancecam/recorder/record/CameraController.kt`

**Interfaces:**
- Consumes: `VideoStoreLogic.videoFileName`, `RELATIVE_PATH`, `shareMimeType`（Task 4）
- Produces:
  - `class Recorder { suspend fun start(context: Context, fd: ParcelFileDescriptor, withAudio: Boolean, previewSurface: Surface); fun stop(); fun isRecording(): Boolean }`
  - `class CameraController { suspend fun bind(lifecycleOwner: LifecycleOwner, previewView: PreviewView, facing: Int, onVideoReady: (Surface)->Unit); fun switchFacing(); fun release() }`

- [ ] **Step 1: 实现 Recorder.kt**
  MediaRecorder 配置：setVideoSource(CAMERA)、setOutputFormat(MPEG_4)、setVideoEncoder(H264)、setVideoSize(1280x720)、setVideoFrameRate(30)、setVideoEncodingBitRate(4_000_000)；`withAudio` 时 setAudioSource(MIC)/setAudioEncoder(AAC)，否则不设；setOutputFile(fd.fileDescriptor)；setPreviewDisplay(previewSurface)（预览走 CameraX PreviewView 时此项可省，二选一，选 CameraX 路径则 MediaRecorder 不设 preview）；prepare()/start()/stop()/release() 包 try-catch，stop 异常不崩、向上抛可记录状态。
- [ ] **Step 2: 实现 CameraController.kt**
  CameraX ProcessCameraProvider：Preview use case 绑定传入的 PreviewView.surfaceProvider；VideoCapture use case（`androidx.camera.video` 的 `Recorder` + `FileDescriptorOutputOptions`）输出到 MediaStore fd；`CameraSelector.DEFAULT_FRONT_CAMERA / DEFAULT_BACK_CAMERA` 切换用 `provider.unbindAll()` + 重新 bind（切换前先 stopRecording 并 finalize 段落，或采用两段文件策略——本版采用**切换前后摄=结束当前段并新起一段**，写入同一个 session 的两个文件，储存页都列出，避免单文件拼接复杂度；在代码注释标明此取舍）。
  > 若 `androidx.camera.video` 依赖在本版 Compose BOM 下解析失败，回退方案：只用 MediaRecorder（Task 6 Step 1 路径）+ CameraX Preview 单独预览，二者共用同一 CameraDevice 由系统仲裁；在计划执行时以**先能让 assembleDebug 通过且逻辑自洽**为准，并在提交信息注明走了哪条路径。
- [ ] **Step 3: 编译验证**
  Run: `source /workspace/env_activate.sh && cd /workspace/dance-recorder && gradle :app:assembleDebug`
  Expected: BUILD SUCCESSFUL（若有依赖解析失败，按 Global Constraints 核对镜像与版本号）。
- [ ] **Step 4: Commit**

---

### Task 7: RecordService 前台服务（保活 + 通知 + 异常保文件）

**Files:**
- Create: `app/src/main/java/com/dancecam/recorder/record/RecordService.kt`
- Modify: `app/src/main/AndroidManifest.xml`（正式注册 service）

**Interfaces:**
- Consumes: `Recorder`, `CameraController`, `VideoStoreLogic`, `VideoSession`
- Produces: `class RecordService : Service()`，通过 `startForeground` 常驻通知；`onBind` 返回 `LocalBinder` 暴露 `session: VideoSession`、`start()/stop()`。

- [ ] **Step 1: 实现前台通知**
  channel id `dancecam_record`，通知文案「录制中」+ 小圆点图标（用 vector drawable，勿用 PNG）。targetSdk 34 需 `POST_NOTIFICATIONS` 运行时权限，缺失时降级为不显示通知但仍 `startForeground`（前台服务本身不依赖该权限显示）。`startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or FOREGROUND_SERVICE_TYPE_MICROPHONE)`。
- [ ] **Step 2: 实现 start/stop 与保底**
  start：建 MediaStore.Downloads 条目（IS_PENDING=1）→ 拿 fd → recorder.start。stop：recorder.stop → ContentValues IS_PENDING=0 + size → 通知储存页刷新（发 Broadcast）。`onDestroy` / `onTaskRemoved`：若仍在录制，强制 stop + finalize（即便缺 moov 也保留文件，标「未完成」），满足 Review Focus #2。
- [ ] **Step 3: Manifest 注册**
  `<service android:name=".record.RecordService" android:exported="false" android:foregroundServiceType="camera|microphone" />`
- [ ] **Step 4: 编译验证 + Commit**

---

### Task 8: FloatingOverlay 悬浮窗（WindowManager + ComposeView + 形变 + 手势）

**Files:**
- Create: `app/src/main/java/com/dancecam/recorder/overlay/FloatingOverlay.kt`
- Create: `app/src/main/res/drawable/ic_record_dot.xml`, `ic_stop.xml`, `ic_switch_camera.xml`, `ic_collapse.xml`（vector）

**Interfaces:**
- Consumes: `MorphAnimation` (Task 2), `OverlayGesture` (Task 5), `CameraController` (Task 6), `RecordService` (Task 7)
- Produces: `class FloatingOverlay(context, onStop: ()->Unit)`，`fun show()`, `fun hide()`, `fun setPhase(expanded: Boolean)`。

- [ ] **Step 1: 实现 WindowManager 添加/移除**
  `TYPE_APPLICATION_OVERLAY`（API 26+）；flags = `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_NO_LIMITS`；`WindowManager.LayoutParams` 初始为 capsule spec 尺寸，gravity TOP|START。
  ComposeView 需设置 `setViewTreeLifecycleOwner` / `setViewTreeSavedStateRegistryOwner`（从 Activity 传入或自建 LifecycleOwner），否则 Compose 在窗口里崩溃——这是本 task 最大坑，务必处理。
- [ ] **Step 2: 实现 Compose 内容 + 形变**
  单个 `MorphSurface` composable，由 `MorphAnimation.interpolate(capsule, expanded, progress)` 驱动 size/corner/alpha；`setPhase` 触发 `LaunchedEffect` 在 600ms 内把 progress 0→1 用查表帧逐帧更新（用 `FrameClock.withFrameNanos` + `frameIndexFor` 查表，不实时 pow）。胶囊态显示 ●计时▢，展开态显示 PreviewView + ⟳切摄 + ⤡收起 + 底部「结束录制」条。
- [ ] **Step 3: 集成手势与命中**
  `pointerInput` 里用 `OverlayGesture.applyDrag/applyScale` 更新 `WindowManager.LayoutParams.x/y/width/height`（容量变化时才 `updateViewLayout`——形变动画期间改 Compose 内部尺寸，不改 WMLP，避免卡顿；拖拽/缩放结束后一次性 updateViewLayout）。胶囊态透明区用 `hitTest(...transparentTopRatio)`，命中 false 时 `pointerInput` 不消费事件 → 穿透到教程 app（Review Focus #4）。
- [ ] **Step 4: 编译验证 + Commit**

---

### Task 9: UI 三页 + 权限引导 + MainActivity 串联（编译 + 真机流程清单验证）

**Files:**
- Create: `app/src/main/java/com/dancecam/recorder/ui/screens/HomeScreen.kt`, `StorageScreen.kt`, `AboutScreen.kt`
- Create: `app/src/main/java/com/dancecam/recorder/util/PermissionGate.kt`（纯逻辑，可加单测）
- Create/Modify: `app/src/main/java/com/dancecam/recorder/MainActivity.kt`
- Create: `app/src/main/res/values/strings.xml`, `themes.xml`, `app/src/main/res/xml/file_paths.xml`

**Interfaces:**
- Consumes: `FloatingOverlay`, `RecordService`, `VideoStore` (Task 4 平台部分，本 task 内联实现 MediaStore 查询/删除/分享), `MorphAnimation`
- Produces: `MainActivity` 完成 IDLE→录制→储存页全流程；`PermissionGate` 暴露 `fun missing(context): List<String>`、`fun requestAll(activity)`、`fun canDrawOverlays(context): Boolean`、`fun openSettings(context)`。

- [ ] **Step 1: 实现 PermissionGate.kt + 单测**
  纯逻辑部分 `fun missingFlags(overlay: Boolean, camera: Boolean, mic: Boolean, notif: Boolean): List<String>` 用 JUnit4 断言缺项；Android 部分用 `Settings.canDrawOverlays` / `ContextCompat.checkSelfPermission` / `ACTION_MANAGE_OVERLAY_PERMISSION` / `ACTION_APPLICATION_DETAILS_SETTINGS`。拒绝时 HomeScreen 显示最简引导文案 + 「去开启」按钮，不崩（Review Focus #1）。
- [ ] **Step 2: 实现 HomeScreen.kt**
  屏幕中下部一张大卡片（约 320×96，corner 28，录制红 ● +「开始录制」），右上角 ⓘ；点卡片 → PermissionGate.missing → 有缺则引导，无缺则 `startForegroundService` + `overlay.show()` + `session.onStart()`。
  卡片旁放一个**静音麦克风开关**（图标：🎤 / 🎤̸，无文字，用于 spec 第 3 节「不做 AI 去噪」的替代方案）：默认关（录麦克风），开启时把 `withAudio=false` 传给 RecordService（→ Recorder.start）；开关状态用 `rememberSaveable` 保持，切换瞬间不重起已进行中的录制（只在下一次 start 生效）。
- [ ] **Step 3: 实现 StorageScreen.kt**
  ContentResolver 查 `MediaStore.Downloads` where RELATIVE_PATH = `Download/随拍/`，按 date_added desc；列表项显示文件名 + 时长 + 「未完成」标记（`VideoStoreLogic.isProbablyIncomplete`）；点项 → ACTION_SEND + `FLAG_GRANT_READ_URI_PERMISSION` 分享（Review Focus #2 的删除入口也在此）；顶部显示路径 `Download/随拍/`。
- [ ] **Step 4: 实现关于页 AboutScreen.kt**
  极简 logo（vector：圆点→矩形形变，复用 MorphAnimation）+「边看手机屏幕的视频，边录制视频，支持前后摄像头」+ 一行极简噪音提示「戴蓝牙耳机可免扬声器串音」+ 仓库链接图标（点击 `ACTION_VIEW` 打开 spec 第 8 节指定的 CNB 链接）。文字总量仍受「全 App ≤20 字」约束——此提示算在关于页文案内，主页面保持零多余文字。
- [ ] **Step 5: MainActivity 串联 + strings/themes/file_paths**
  Scaffold 三页导航（Home / 储存 / 关于），接收 service 的 Broadcast 刷新储存页；`file_paths.xml` 配 `<external-path name="download" path="Download/"/>` 供 FileProvider 分享。
- [ ] **Step 6: 编译验证**
  Run: `source /workspace/env_activate.sh && cd /workspace/dance-recorder && gradle :app:assembleDebug`
  Expected: BUILD SUCCESSFUL。
- [ ] **Step 7: Commit**

---

### Task 10: 全量验证 + 真机流程文档 + 代码审查

**Files:**
- Create: `README.md`（真机验收清单 + 构建说明）

- [ ] **Step 1: 跑全部 JVM 单测**
  Run: `source /workspace/env_activate.sh && cd /workspace/dance-recorder && gradle :app:testDebugUnitTest`
  Expected: PASS（MorphAnimation / VideoSession / VideoStoreLogic / OverlayGesture / PermissionGate 全部通过）。
- [ ] **Step 2: 构建 release/debug APK**
  Run: `gradle :app:assembleDebug`，产物 `app/build/outputs/apk/debug/app-debug.apk`，记录路径。
- [ ] **Step 3: 代码审查 5 项**
  `grep -rn "kotlin.math.pow\|kotlin.math.sin\|kotlin.math.cos" app/src/main` → 仅允许 MorphAnimation init 内出现一次 pow；运行期方法体不得含。
  核对 Manifest 权限齐全、service 注册、file_paths 路径正确、compose 版本匹配。
- [ ] **Step 4: 写真机验收清单 README**
  列 spec 第 9 节全流程（安装→权限→开始→切后台→红点→展开→切摄→缩放→收起→结束→Downloads 可播→分享→关于链接），明确标注「本机无 adb 设备，需用户在真机手测，未验证项如实标注」。
- [ ] **Step 5: 最终 Commit**

## Execution
采用 **Native**（本会话内逐 task 实现），用户已授权后续无需逐项确认。每个 task 结束即 commit，全部完成后按 Task 10 做整体验证并如实报告未做的真机项。
