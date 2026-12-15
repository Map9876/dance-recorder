# Hassle-Kam-CN 分析：它能不能解决画质闪烁？

> 克隆：`/workspace/camera-ref-3/hassle`（只有 APK，无源码，jadx 反编译 487 类）
> APK：7.3MB，包名 com.xpanmode.app.cn，无 native so（零算法库）

## 一、它是什么

**哈苏风格 UI 皮肤 + 专业拍照 App**，不是相机引擎：
- README 明确：闭源第三方 App 的中文汉化版，功能代码没改，只翻译文案。
- APK 里**没有任何 native so**——没有夜景/HDR/MFNR 算法库，算法不在 App 里。
- 核心卖点是滤镜/LUT/相框/哈苏 UI，不是底层画质。

## 二、它真正优秀的地方（反编译证据）

它有一个**完整的专业拍照引擎**（`o/O1O.java`、`o/lO0.java`），亮点：

1. **所有参数从 CameraCharacteristics 查询设备实际支持值再设置**，而不是写死：
   - `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES` → 挑一个上限≥8 的帧率范围（不是写死 [30,30]，所以不会快放）
   - `SENSOR_INFO_SENSITIVITY_RANGE` → ISO 范围
   - `NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES` → 降噪模式
   - `EDGE_AVAILABLE_EDGE_MODES` → 锐化模式
   - `CONTROL_AE_COMPENSATION_RANGE` → 曝光补偿范围
2. **手动/自动双模式**：手动 `AE_MODE=0` + 手动 `SENSOR_EXPOSURE_TIME`/`SENSOR_SENSITIVITY`；自动 `AE_MODE=1` + 曝光补偿。
3. **硬件降噪**：`NOISE_REDUCTION_MODE` 设 FAST/HIGH_QUALITY（调用手机 ISP 硬件降噪，不是软件算法）。
4. **关 ZSL**：`CONTROL_ENABLE_ZSL=FALSE`（减少预览延迟/抖动）。
5. **支持 Camera Extensions**（`CameraExtensionSession` + `getSupportedExtensions()`）：调用厂商夜景/HDR/人像（仅拍照）。

## 三、它能不能解决我们的"明暗闪烁"？——基本不能

1. **它也没设 ANTIBANDING（防频闪）**——连专业相机都没专门防工频频闪。
2. **它是拍照引擎**（CaptureRequest + ImageReader），我们的场景是**持续录像**——路径不同。
3. **它的画质靠的是**：硬件降噪 + 手动曝光 + Extensions（拍照）——这些在录像时：
   - 硬件降噪 `NOISE_REDUCTION_MODE`：CameraX 录像路径也会用，但收益有限。
   - 手动曝光/锁曝光：我们试过 AE_LOCK，用户反馈"曝光太高不能自适应"，已回退。
   - Extensions：官方明确**不支持视频录制**。
4. **它没有魔法**：没有 native 算法库，调的全是标准 Camera2 API——跟我们同一个能力上限。

## 四、唯一可能借鉴的一点

`NOISE_REDUCTION_MODE` / `EDGE_MODE` 从设备支持列表里选并显式设置（硬件降噪/锐化）。
CameraX 默认不一定开满硬件降噪，可以在 VideoCapture 的 CaptureRequest 上试设
`NOISE_REDUCTION_MODE=FAST(1)`。但这是**帧内降噪**，对"明暗抽搐"（AE 震荡）帮助有限，
主要压的是颗粒噪点。

## 五、结论

- 它作为"哈苏 UI + 专业拍照 App"是优秀的（参数都查设备支持值、手动曝光、硬件降噪、Extensions）。
- 但它**解决不了持续录像的明暗闪烁**：没防频闪、是拍照路径、无算法库、无私有能力。
- 我们已做的（回退 AE_LOCK、加 50Hz 防频闪、点击对焦）方向是对的；
  闪烁若是低光 AE 震荡，标准 API 本来就难根治——这台机型的 Debug 裸相机如果也闪，就是硬件极限。
