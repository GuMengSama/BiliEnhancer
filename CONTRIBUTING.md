# 开发指南

## 从源码构建

环境要求：JDK 21、Android SDK Platform 37、Android NDK `29.0.14206865`。

```bash
./gradlew assembleRelease                  # 构建 release APK
./gradlew testReleaseUnitTest lintRelease  # 运行单元测试与 lint（与 CI 一致）
```

产物输出在 `app/build/outputs/apk/release/app-release.apk`。本地默认使用 debug 签名，无法直接覆盖 Releases 版本；如需使用正式密钥签名，设置环境变量 `SIGNING_STORE_FILE` 和 `SIGNING_PASSWORD`。

其他构建变体：

- `assembleDebug`：开启「记录网络路由」后，会将 gRPC 原始回包转存到哔哩哔哩缓存目录的 `bilienhancer-dump/`，用于制作测试夹具。夹具只留规则会读的字段和少量其他字段，不带播放地址；其中的账号、设备和网络标识统一用等长占位值，由 `FixturePlaceholderTest` 检查。
- `assembleEmpty`：不安装任何 hook 的空壳模块，用作冷启动耗时对照基线。

## 代码结构

源码位于 `app/src/main/java/io/github/bilienhancer/`：

| 目录 | 运行进程 | 职责 |
| --- | --- | --- |
| `core/` | 共用 | 功能定义、过滤与改写规则。不依赖 Xposed 与 Android UI API，可直接在 JVM 上运行单元测试 |
| `hook/` | 哔哩哔哩 | 模块入口 `BiliEnhancerModule`、hook 适配层、宿主内设置页与状态上报 |
| `app/` | BiliEnhancer | 独立设置界面、配置通道与 DexKit 扫描 |

所有功能在 `core/Features.kt` 的 `Features.all` 统一注册，设置页开关、配置读取和运行状态诊断均由此生成。`build-logic/` 中的 Gradle 插件会将 UI 代码拆入 `assets/ui.jar`，宿主进程不加载该部分代码。

## 核心设计

- **数据层改写**：主要在 `GrpcEngine` 中按字段号修改 protobuf 回包，内容在进入界面前即被处理，Java 与 KMP 界面同时生效。
- **单点故障隔离**：hook 点定位失败或规则抛出异常时仅停用该项并放行原数据，原因记录在「运行状态」页。
- **特征定位兜底**：类名变动导致按名查找失败时，由模块进程通过 DexKit 按特征扫描并缓存结果。
- **诊断与反馈**：故障在发生处以 `EventCode` 记录（`core/Events.kt`），报告格式为 `bilienhancer-diag/3`，新字段只能加在可跳过的新行里。「运行状态」页和导出的日志都由同一份 `Diagnostics` 生成。
- **按需与延迟挂载**：启动时仅挂载已启用功能和设置入口的 hook，其余在后台延迟补装以减少冷启动开销。

## 处理反馈

日志正文使用英文。先看 `snapshot`、`state` 和 `config`，再用文件内的运行编号把 `[Faults]`、`[Timeline | ms relative to export]` 和功能明细对应起来。`CACHED` 表示状态来自缓存。故障偏移从所属进程启动时刻算起，时间线以导出时刻为零。判断码见 `core/Findings.kt`，事件码见 `core/Events.kt`。

导出字段由 `app/LogFields.kt` 限定。禁止直接拼接异常消息、用户输入、路由、请求或回包。每个栈的 `trace` 行标明构建和映射文件。`BiliEnhancerHost` 用 `host-mapping.txt`，`BiliEnhancerUi` 用 `mapping.txt`。两者都在对应构建的产物中，其他构建的映射会得到错误的方法名。标为 `local` 的构建只能用当次编译的映射。

```bash
$ANDROID_HOME/cmdline-tools/latest/bin/retrace host-mapping.txt trace.txt
```

为功能增加业务分支：在分支处调用 `Trail.note(功能, EventCode, 数量)`。记录常驻开启，只放在一次请求或一次决策这样的节点，不放在逐帧路径。只传数量，不传内容、链接和编号。

正式构建的日志一律经过 `Redact`，不要直接调用 `android.util.Log`：宿主侧用 `Logger`，应用侧用 `AppLog`。

## CI 与发布

推送 `main`、提交 PR 或手动触发均会运行 [CI](.github/workflows/ci.yml)（产物保留 14 天）。仅 `main` 与发布标签使用正式签名，PR 和其他分支使用临时 debug 签名。

发布步骤：

1. 在 `app/build.gradle.kts` 中递增 `versionCode` 并更新 `versionName`，合入 `main`。
2. 推送对应标签（如 `git tag v0.1.0 && git push origin v0.1.0`），由 [Release 工作流](.github/workflows/release.yml)自动构建、签名并创建 GitHub Release。
3. 发布后会自动同步到 [Xposed 模块仓库](https://github.com/Xposed-Modules-Repo/io.github.gumengsama.bilienhancer)，之后编辑 Release 说明也会同步。失败时可手动运行 [Xposed Repo 工作流](.github/workflows/xposed-repo.yml)重试。

正式签名依赖以下仓库 Secrets（更换密钥时需同步更新 `.github/workflows/ci.yml` 中的 `EXPECTED_SHA256`）：

- `SIGNING_KEYSTORE_BASE64`：PKCS12 密钥库的 base64 编码（alias 为 `bilienhancer`）
- `SIGNING_PASSWORD`：密钥库及密钥密码

同步到 Xposed 模块仓库依赖 `XPOSED_REPO_TOKEN`：对该仓库有写权限的 classic token，勾选 `public_repo`。
