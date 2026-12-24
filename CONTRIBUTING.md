# 开发指南

## 从源码构建

需要 JDK 21、Android SDK Platform 37 和 Android NDK `29.0.14206865`。用 `ANDROID_HOME` 或 `local.properties` 里的 `sdk.dir` 指定 SDK 路径。

```bash
./gradlew assembleRelease                  # 构建 release APK
./gradlew testReleaseUnitTest lintRelease  # 单元测试和 lint，与 CI 一致
```

APK 输出到 `app/build/outputs/apk/release/app-release.apk`。本地构建默认使用 debug 密钥，不能与 Releases 上的 APK 互相覆盖安装。要用正式密钥签名，设置环境变量 `SIGNING_STORE_FILE`（密钥库路径）和 `SIGNING_PASSWORD`。

另有两个开发用的构建类型：

- `assembleDebug`：开启「记录网络路由」后，把 gRPC 原始回包存进哔哩哔哩缓存目录的 `bilienhancer-dump/`，用来制作测试夹具。
- `assembleEmpty`：不安装任何 hook 的空模块，用作冷启动耗时的对照基线。

## 设计

- **改数据，不藏 View。** 在 `GrpcEngine` 按字段号改写 protobuf 回包，广告进入界面前就被移除，Java 和 KMP 两套界面同时生效。
- **单项失败不连累其他功能。** hook 点找不到或规则抛出异常时，只停用这一项并放行原数据，原因显示在「运行状态」页。
- **类名变化时自动找回。** 按名称找不到 hook 点时，在模块自己的进程里用 DexKit 按特征扫描并缓存结果。
- **冷启动开销小。** 启动时只安装已开启功能和设置入口的 hook，其余约 5 秒后在后台补装。关闭全部可选功能时，主线程占用约 51 ms（Pixel 8 模拟器，8 次冷启动的中位数）。

## 代码结构

源码在 `app/src/main/java/io/github/bilienhancer/` 下：

| 目录 | 运行位置 | 内容 |
| --- | --- | --- |
| `core/` | 两个进程共用 | 功能注册表、规则和过滤函数。不依赖 Xposed 和 Android 界面 API，可直接在 JVM 上测试。 |
| `hook/` | 哔哩哔哩进程 | 模块入口 `BiliEnhancerModule`、各类改写入口、哔哩哔哩内的设置页和状态上报。 |
| `app/` | BiliEnhancer 进程 | 设置界面、配置通道和 DexKit 扫描。 |

每个功能都在 `core/Features.kt` 的 `Features.all` 里登记，设置页开关、配置读取和诊断信息都由它生成。`build-logic/` 里的 Gradle 插件把界面代码拆进 `assets/ui.jar`，哔哩哔哩进程不加载它。

## 持续集成与发布

推送到 `main`、提交 Pull Request 或手动运行都会触发 [CI](.github/workflows/ci.yml)，产物保留 14 天。只有 `main` 和发布标签生成正式签名的 APK；PR 和其他分支的 APK 使用临时 debug 密钥，不能覆盖正式版。

发布新版本：

1. 在 `app/build.gradle.kts` 里增大 `versionCode`，修改 `versionName`，合入 `main`。
2. 推送等于 `v` 加 `versionName` 的标签，例如 `git tag v0.1.0 && git push origin v0.1.0`，由[发布流程](.github/workflows/release.yml)创建 GitHub Release。

签名需要两个仓库 Secret：

| Secret | 内容 |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | PKCS12 密钥库的 base64 编码，密钥别名为 `bilienhancer`。 |
| `SIGNING_PASSWORD` | 密钥库和密钥的密码。 |

更换密钥时须同步更新 CI 中的证书指纹 `EXPECTED_SHA256`。仓库写入者可以修改工作流，开放协作前应保护 `main`、发布标签和签名环境。
