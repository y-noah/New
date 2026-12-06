# 开发

## 工具链

使用 JDK 21、Gradle 8.11.1、AGP 8.9.2、Android SDK Platform 36。应用使用 Java 17，最低 Android SDK 为 26。

生产源码在 `app/src/main`，JVM 测试和设备测试分别在 `app/src/test` 和 `app/src/androidTest`。

## 验证与安装

- 配好工具链后运行 Gradle 的 `:app:testDebugUnitTest` 和 `:app:lintDebug`。用 `-PdiscoveryStoreUi :app:assembleDebugAndroidTest` 构建推荐、存储与阅读专项测试。在测试设备上执行，并检查各条断言。
- 使用 `:app:assembleRelease` 构建正式包。签名材料和密码留在本机。覆盖安装需要和设备上已装包的签名一致。
- `scripts/package-source.ps1 -OutputPath <源码 ZIP 路径>` 打包源码。SDK、构建产物和私有签名材料不进入源码包。
