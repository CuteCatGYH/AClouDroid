# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in getDefaultProguardFile("proguard-android-optimize.txt").
-keep class ai.onnxruntime.** { *; }

# WorkManager 通过反射实例化 Worker，需保留所有 ListenableWorker 子类的构造函数
-keep class * extends androidx.work.ListenableWorker {
    public <init>(...);
}
# Shizuku 通过 Binder 反射访问系统服务
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
# JNI 回调：保留所有 native 方法及其声明类
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
# 保留反射/序列化所需属性
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
