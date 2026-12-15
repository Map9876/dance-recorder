# 荣耀相机深度逆向（二）：AIDL 协议与图像处理管线

> 这次追到最底层：从 UI 一路挖到 `ServiceManager.getService()` 拿系统服务的那一行代码。
> 全部证据来自 jadx 反编译产物 `/workspace/rea-reverse/jadx_out/sources/`（7775 个 java 文件）。

## 一、完整调用链（从 App 到系统图像处理服务）

```
CameraActivity / 各 ModePlugin（夜景/微距/双景/HDR UI）
   ↓
PlatformService.getService(XXXService.class)        ← 服务定位器
   ↓
ImageProcessManager.createIPSession("normal"/"pp"/"d3d")
   ↓
ServiceFetcher.get().getImageProcessService()
   ↓
ServiceManager.getService("com.hihonor.servicehost") ← ★ 拿到系统服务 Binder
   ↓
IServiceHost.getImageProcessService() → IImageProcessService
   ↓
IImageProcessService.createIPSession(str) → IImageProcessSession
   ↓
IImageProcessSession.createIPRequest("createpipeline"/"startcapture"/...)
   ↓
IImageProcessSession.process(IPRequest, bool)         ← ★ 真正执行图像处理
   ↓
（进程外）系统相机服务进程 + 虹软/自研算法 so + ISP/NPU 硬件
```

## 二、证据 1：服务获取的那行代码（ServiceFetcher.java）

```java
package com.hihonor.servicehost;
public class ServiceFetcher implements IBinder.DeathRecipient {
    private static final String SERVICE_NAME = "com.hihonor.servicehost";  // ★ 系统服务名
    private final Object lock = new Object();
    private final IServiceHostClient client = new IServiceHostClient.Stub() {};

    private IServiceHost getServiceHost() {
        IBinder service = ServiceManager.getService(SERVICE_NAME);  // ★ 隐藏 API
        if (service == null) { Log.e(TAG, "Connect to camera servicehost failed."); return null; }
        service.linkToDeath(this, 0);
        IServiceHost host = IServiceHost.Stub.asInterface(service);
        host.connect(this.client);   // 注册客户端回调
        this.serviceHost = host;
        return host;
    }
    public IImageProcessService getImageProcessService() {
        return this.serviceHost.getImageProcessService();
    }
}
```

**关键点**：
1. 用的是 `android.os.ServiceManager.getService()` —— 这是**隐藏 API**，不是公开的 `Context.getSystemService()`。
   从 Android 9 起，`ServiceManager.getService` 被加入 greylist，普通 App 调用会被限制/抛异常。
2. 服务名 `"com.hihonor.servicehost"` 是系统开机时注册的系统服务，第三方 App 进程里 `getService` 返回 null。
3. 就算拿到 Binder，`connect()` 那一步系统服务会校验调用方签名——signature 权限不匹配直接拒绝。

## 三、证据 2：图像处理 AIDL 接口（完整协议）

### IServiceHost（服务入口）
```java
public interface IServiceHost extends IInterface {
    String DESCRIPTOR = "com.hihonor.servicehost.IServiceHost";
    int connect(IServiceHostClient client);
    int disconnect(IServiceHostClient client);
    IBufferShareService getBufferShareService();   // 共享内存传图
    IImageProcessService getImageProcessService();  // 图像处理
}
```
TRANSACTION 号：getBufferShareService=1, getImageProcessService=2, connect=3, disconnect=4。

### IImageProcessService（图像处理服务）
```java
public interface IImageProcessService extends IInterface {
    IImageProcessSession createIPSession(String sessionType);  // "normal"/"pp"/"d3d"
    int dualCameraMode();                          // 双摄模式查询
    IGlobalSession getGlobalSession();             // 全局会话
    ILivePhotoManagerProxy getLivePhotoManagerProxy();
    int getSupportedMode();                        // 支持的能力位掩码
    void queryCapability(String, CameraMetadataNative);
}
```

### IImageProcessSession（处理会话 = 算法管线的执行器）
```java
public interface IImageProcessSession extends IInterface {
    IIPRequest createIPRequest(String requestType);   // 创建某种请求
    int process(IIPRequest request, boolean sync);    // ★ 执行
    void setIPListener(IIPListener listener);         // 结果回调
    IBinder createIPObject(String name);
}
```

### 管线指令集（ServiceHostSession.java 的 REQUEST_TYPE 常量）
```java
REQUEST_TYPE_CREATE_PIPELINE   = "createpipeline"    // 创建处理管线
REQUEST_TYPE_D3D_START_CAPTURE = "startcapture"      // 开始 3D/人像采集
REQUEST_TYPE_D3D_START_FACE3D  = "startface3d"
REQUEST_TYPE_D3D_SET_SEX      = "setsex"
REQUEST_TYPE_D3D_CANCEL_CAPTURE = "cancelcapture"
REQUEST_TYPE_SEND_METADATA    = "metadata"          // 送相机元数据
REQUEST_TYPE_DESTROY_PIPELINE = "destorypipeline"
```
会话类型：`normal` / `pp`（后处理）/ `d3d`（3D 人像）
事件类型：`result` / `status` / `thumbnail` / `metadata` / `keyframe`

### 完整的 IIPRequest / IIPEvent 家族（说明能力覆盖面）
- 请求：`IIPRequest4CreatePipeline`、`IIPRequest4StartCapture`、`IIPRequest4Algo`、`IIPRequest4Surfaceless`、`IIPRequest4SetSex`、`IIPRequest4CancelCapture`、`IIPRequest4Metadata`
- 事件：`IIPEvent4Result`、`IIPEvent4PPResult`（后处理结果）、`IIPEvent4D3DResult`、`IIPEvent4D3DStatus`、`IIPEvent4Thumbnail`、`IIPEvent4Status`、`IIPEvent4CaptureInfo`、`IIPEvent4Algo`
- 其他能力：`IGlobalSession`（全局会话）、`ISegment3D`/`ISegmentData`（3D 分割）、`IHairMorphProcess`（发型/美颜）、`ILivePhotoManagerProxy`（实况照片）、`IImage3D`、`ITextureJpeg`

**这是一整套完整的、进程外的计算摄影管线**——所有算法在这个系统服务进程里跑，图像通过 `IBufferShareService`（共享内存 + GraphicBuffer）在进程间零拷贝传输。

## 四、证据 3：厂商私有的 CaptureResult key

`SensorHdrFunction.java`：
```java
Byte b7 = (Byte) totalCaptureResult.get(d.f18495C);  // 私有 key（混淆后）
if (b7.byteValue() == 1) showHint();  // 高对比度/HDR 提示
```
`d.f18495C` 是荣耀 HAL 在 `CameraMetadataNative` 里塞的 vendor tag。标准 Camera2 的 `CaptureResult` 里没有这个 key，
第三方 App 连 key 对象都构造不出来——因为它的字符串名和类型只在厂商 framework jar 里。

## 五、证据 4：native 算法库（商业 so）

从 `split_ArcsoftPanoramaSoLib.apk` 提取：
- `libarcsoft_panorama.so`（431KB）—— 虹软商业全景拼接算法，符号含 `ARC_PANO_*` / `stitch`
- `libmpbase.so`、`libpanorama.so`
这是**虹软的商业授权 SDK**，不是开源的。即使拿到 so，没有虹软 license 也用不了，且只在 APK 内，不解决视频问题。

## 六、signature 权限（调用方身份锁）

Manifest 中与能力相关的 signature 级权限：
```
hihonor.android.permission.HW_SIGNATURE_OR_SYSTEM
com.hihonor.permission.HW_SERVICE_HOST
com.hihonor.camera.permission.PRIVATE
com.hihonor.camera.permission.ACCESS_PLUGIN_MARKET
com.hihonor.aipluginengine.permission.ACCESS_PLUGIN
```
这些权限只有用荣耀平台私钥签名的 App 才能获得。第三方 App（用自己 keystore 签名）拿不到 →
连 `ServiceManager.getService("com.hihonor.servicehost")` 拿到的 Binder 调用都会被拒。

## 七、最终结论（用证据说话，不再泛泛而谈）

1. **系统相机的全部能力都在一个独立的系统服务进程 `com.hihonor.servicehost` 里**：
   - 通过隐藏 API `ServiceManager.getService()` 获取
   - 用一整套 AIDL（IImageProcessService / IImageProcessSession / IBufferShareService）调用
   - 图像经共享内存零拷贝传输，算法在进程外跑（自研 + 虹软 + ISP/NPU）
2. **第三方 App 无法接入这条管线**，原因有三，任一都致命：
   - 隐藏 API `ServiceManager.getService` 在高版本受限
   - 服务有 signature 权限校验
   - 私有 CaptureResult key / 商业 so license 拿不到
3. **能借鉴的只有"设计思想"**（管线化、共享内存传图、事件回调），实现全部依赖系统特权，无法照搬。
4. **视频能力**（HDR 视频 `HDRVideoFlow`、双景 `DualBackVideoFlow`）也走这条管线，同样封闭。
   这解释了为什么 AOSP 官方文档说 Camera Extensions 不支持视频——厂商的视频算法是私有管线的一部分。

## 八、真机验证建议（本机无 adb，留给用户）
在系统相机 App 里连续录两段视频，观察：
- 超级夜景/微距是拍照模式（split 包名即 Mode），视频里没有独立夜景开关
- 双景录像（`DualVideoMode`）是系统相机独有，第三方无对应公开 API
若要进一步确认服务权限，可在 rooted 设备上 `adb shell service list | grep hihonor` 看
`com.hihonor.servicehost` 是否存在，再用 `dumpsys -l` 查其权限声明。

---

## 附：本次深挖新增的关键文件（相对上一版报告）
- `IServiceHost.java` / `ServiceFetcher.java` —— 服务获取（隐藏 API + 服务名）
- `IImageProcessService.java` / `IImageProcessSession.java` / `IBufferShareService.java` —— 图像处理 AIDL 协议
- `ServiceHostSession.java` —— 管线指令集（REQUEST_TYPE_*）
- `SensorHdrFunction.java` —— 私有 CaptureResult key 证据
- `ImageProcessManager.java` —— 服务管理 + 死亡监听
- 虹软 so —— 商业算法库证据
