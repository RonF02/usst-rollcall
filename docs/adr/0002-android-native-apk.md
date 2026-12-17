# 管理端采用原生 Android APK

管理端用 Kotlin + Jetpack Compose（Material 3）编写，源码放在仓库 `android/`，产出 debug 签名 APK 供侧载安装，而不是 PWA 或网页。要求所有操作经服务端间接完成、手机上不出现 SSH/CLI；原生 APK 也符合当前已有的 Android 工具链（JDK、Gradle、Android SDK 环境变量）。
