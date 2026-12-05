# 开发

## 工具链

使用 JDK 21、Gradle 8.11.1、AGP 8.9.2、Android SDK Platform 36、NDK 28.2.13676358 和 CMake 3.22.1。应用使用 Java 17，最低 Android SDK 为 26。Windows 建议把 SDK 和原生编译目录放在较短的路径下。

生产源码在 `app/src/main`，JVM 测试和设备测试分别在 `app/src/test` 和 `app/src/androidTest`。

## 本地模型

1. 在隔离的 Python 环境安装 `scripts/models/requirements.txt`。
2. 用 `scripts/models/prepare_models.py` 获取并校验清单指定的模型和词表。已有文件时可加 `--offline`。权重放在 `.tools/model-package/models`。
3. 用 `scripts/models/prepare_native.py --root <短路径>` 获取并校验固定版本的 SentencePiece。
4. 运行 Gradle 时把 SentencePiece 源码目录和短路径构建目录分别传给 `-PsentencepieceSource` 和 `-PnativeBuildRoot`。离线正式包加 `-PbundleLocalModels`，仅构建 ARM64 手机包再加 `-PphoneArm64`。

[模型清单](app/src/main/assets/local-ai-manifest.json)

## 验证与安装

- 配好工具链后运行 Gradle 的 `:app:testDebugUnitTest` 和 `:app:lintDebug`。用 `-PdiscoveryStoreUi :app:assembleDebugAndroidTest` 构建推荐、存储与阅读专项测试。在测试设备上执行，并检查各条断言。
- Windows 短路径环境可以用 `scripts/models/build-probe.ps1 -Offline -BundleModels` 构建设备探针。`-Target store` 选择推荐和存储专项测试。
- 使用 `:app:assembleRelease` 构建正式包。签名材料和密码留在本机。覆盖安装需要和设备上已装包的签名一致。
- `scripts/package-source.ps1 -OutputPath <源码 ZIP 路径>` 打包源码。SDK、模型权重、构建产物和私有签名材料不进入源码包。
