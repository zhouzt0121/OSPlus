# Compose / Kotlin 元数据
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontwarn kotlinx.coroutines.**
-dontwarn org.jetbrains.annotations.**
# Miuix 依赖 Compose Runtime 的反射能力
-keep class top.yukonga.miuix.** { *; }
# JNI 按类名与方法名解析 Rust 导出符号，release 混淆时需保留。
-keep class com.osplus.tools.core.fps.RustFpsParser { *; }
-keepclassmembers class ** {
    @androidx.compose.runtime.Composable <methods>;
}
