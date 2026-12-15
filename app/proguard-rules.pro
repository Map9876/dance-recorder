# 保留所有自研类（Compose 组件经反射/lambda 调用，避免被裁剪）
-keep class com.dancecam.recorder.** { *; }

# AndroidX Compose / CameraX 自带 consumer proguard 规则，无需全量 keep。
-dontwarn androidx.compose.**
-dontwarn androidx.camera.**

# 保留注解、泛型签名、内部类、lambda 生成的类
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes InnerClasses
-keep class **$$Lambda* { *; }
