# BiliEnhancer

<img align="right" src=".github/logo.svg" width="160" alt="BiliEnhancer 图标">

哔哩哔哩 Android 客户端的 Xposed 模块。它去掉广告和运营弹窗，解锁后台听视频、小窗播放和投屏，跳过恰饭片段，并按等级、用户名或关键词过滤评论。

[![Android 9+](https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white)](#兼容性)
[![libxposed API 101+](https://img.shields.io/badge/libxposed%20API-101%2B-F57C00)](https://github.com/libxposed/api)
[![哔哩哔哩 9.21.0](https://img.shields.io/badge/%E5%93%94%E5%93%A9%E5%93%94%E5%93%A9-9.21.0-FB7299?logo=bilibili&logoColor=white)](#兼容性)

## 功能

功能名与设置页一致。所有带开关的功能安装后默认关闭，每一项都可以在设置页按需单独开启。

### 去广告

| 功能 | 效果 |
| --- | --- |
| 屏蔽开屏广告 | 冷启动不再出现开屏广告，磁盘里缓存的旧广告一并清掉。 |
| 屏蔽推荐流广告 | 去掉首页推荐流里的广告卡片和轮播图里的广告项。双列中去掉一张广告卡后，同一行落单的那张推荐由哔哩哔哩自己收起，不留空位。 |
| 屏蔽热门广告 | 移除热门页的广告卡片，包括带广告标记的普通视频卡片。 |
| 屏蔽搜索广告 | 移除搜索结果里的广告、会员购商品、游戏和付费课程卡片。 |
| 屏蔽视频详情页广告 | 清掉播放器下方、相关推荐位和半屏的广告，移除简介里的活动横幅、视频提及和 UP 主商品橱窗。话题标签、搜索词、预约和问卷照常显示。 |
| 屏蔽竖屏视频广告 | 移除竖屏视频流的广告卡片和左下角带货、推广入口，保留番剧、影视正片跳转入口。「同时移除的内容类型」可另选「直播」（直播间卡片）和「带货」（挂购物车的带货视频），默认都不选，只移除广告。你点开的那条视频不受类型筛选影响。 |
| 屏蔽相关推荐广告 | 移除相关推荐和播放结束页里的游戏、广告、直播、小程序和运营位视频卡片，并清掉结束页的半屏广告。 |
| 屏蔽评论区广告 | 清除评论区顶部的广告、公告和运营条，去掉评论挂的商品推荐，整条移除带商业链接的评论。UP 主精选、投票和评分卡片保留。 |
| 屏蔽动态广告 | 移除动态页的广告和话题推荐卡片，去掉动态下挂的商品卡片和广告附加卡。关注的人发的动态照常显示。 |
| 屏蔽暂停广告 | 暂停视频时不再请求暂停广告，暂停面板和倒计时都不会出现。 |
| 跳过激励广告 | 视频激励广告和小游戏激励广告一打开就按看完发放奖励并关闭，无需观看。小游戏运行在 B 站的 `:web` 进程，模块也在那里生效。 |
| 屏蔽播放器运营卡片 | 清除播放器里定时弹出的运营卡片和关注引导，以及画面上的活动、BGM 和拍同款标签。互动浮层、章节和指令弹幕照常显示。 |
| 屏蔽「云视听小电视」贴片 | 移除播放器左上角在开头弹出的「云视听小电视」同步播出推广贴片，不影响视频里的其他弹幕特效。 |

### 臃肿组件

| 功能 | 效果 |
| --- | --- |
| 隐藏首页游戏中心 | 移除首页右上角的游戏中心入口，消息和离线缓存等其他按钮照常显示。修改后从下一次冷启动开始生效。 |

### 首页过滤

| 功能 | 效果 |
| --- | --- |
| 过滤推荐流卡片 | 按勾选类型移除首页推荐流里的图文、游戏推广、直播、课堂、番剧、竖屏或大屏卡片，并同步清理轮播图里的直播和番剧推广。未勾选时不起作用。 |
| 按关键词屏蔽推荐流 | 移除首页推荐流里标题包含任一关键词的卡片。关键词逐个添加、可单独删除，不分大小写，用 `/…/` 包起来的一项按正则表达式匹配。名单为空时不起作用。 |

### 弹窗与更新

| 功能 | 效果 |
| --- | --- |
| 关闭青少年模式提醒 | 启动时不再弹出青少年模式提醒。服务器下发的强制青少年模式、宵禁和家长控制不受影响。 |
| 屏蔽首页运营弹窗 | 拦截首页的运营活动、应用评分邀请、推送开启引导、裂变活动、游戏预约和应用跳转引导弹窗，其他弹窗照常显示。 |
| 屏蔽自动检查更新 | 启动和网络变化时不再自动检查更新，也不再弹出缓存的强制更新提示。「关于」页里的手动检查更新照常可用。 |

### 播放

| 功能 | 效果 |
| --- | --- |
| 跳过恰饭片段 | 恰饭片段来自 [小电视空降助手](https://github.com/BilibiliSponsorBlock/plugin) 的社区数据库，在进度条上显示为绿色，播放到时自动跳过。往回拖进片段则正常播放。 |
| 解锁后台听视频 | 版权受限的视频也能使用顶栏与全屏的「听视频」入口，并在「更多」面板打开后台听视频开关，退到后台或锁屏后继续播放声音。 |
| 解锁小窗播放 | 版权受限的视频也能进入小窗播放。进入小窗仍需要系统悬浮窗权限。 |
| 解锁投屏 | 解除版权视频的投屏入口和设备搜索拦截限制。部分版权视频在第三方 DLNA 投屏取流时仍可能受服务端限制。 |
| 禁用客户端 P2P | 禁止点播与直播客户端初始化 P2P 及 WebRTC 分发，避免占用上行带宽，直播仍保留杜比音频。点播禁用修改后从下一次冷启动生效，直播禁用在下次进入直播间时生效。 |

### 评论

| 功能 | 效果 |
| --- | --- |
| 评论最低等级 | 只显示等级不低于门槛的用户发的评论和楼中楼回复。门槛可选 Lv1 到 Lv6，默认 Lv3。UP 主本人的评论和置顶评论始终显示，「查看对话」页不过滤。 |
| 按用户名屏蔽评论 | 隐藏用户名包含所列关键词的用户发的评论和回复，置顶评论和 UP 主的评论也不例外。关键词逐个添加、可单独删除，不分大小写。用 `/…/` 包起来的一项按正则表达式匹配。名单为空时不起作用。 |
| 按关键词屏蔽评论 | 隐藏内容包含所列关键词的评论和回复，置顶评论和 UP 主的评论也不例外。写法同「按用户名屏蔽评论」：逐个添加，不分大小写，`/…/` 按正则匹配。名单为空时不起作用。 |
| 解锁评论区动图 | 去掉评论图片右上角的「大会员专属」角标，并让评论里的 GIF 一律在列表中直接播放。只影响看评论，发带动图的评论仍需大会员，服务端会拒绝。 |

### 我的

| 功能 | 效果 |
| --- | --- |
| 自定义「我的」页面 | 在模拟真实页面的画布上点选隐藏「我的」页的顶部工具栏按钮、大会员卡片、创作推广卡、直播提醒与各类服务菜单项，修改后立即生效。「BiliEnhancer」和「设置」入口受保护，不会被隐藏。 |

### 显示

| 功能 | 效果 |
| --- | --- |
| 完整数字显示 | 禁用万、亿等数字缩写，在视频详情、评论、动态、搜索等页面显示完整数字。服务端未下发原始数值的卡片保持原样。 |

### 调试

| 功能 | 效果 |
| --- | --- |
| 记录网络路由 | 把每条 gRPC 调用名、REST 路径和 kotlinx 序列化名在首次出现时写入 logcat，标签为 `BiliEnhancer`。适配新版本或新功能时用。 |

## 设计

- **在数据进入界面前删除。** 广告卡片在服务器回包解码时就被移除，列表里不留空位，也不靠隐藏 View。
- **只改回包，不改请求。** BiliEnhancer 不修改哔哩哔哩发出的任何请求。
- **一处改写覆盖两套界面。** 在 9.21.0 中，视频详情、评论、动态、搜索和热门等页面有 Java 和 KMP 两套实现，由服务端开关切换。两套实现共用同一种 protobuf 线格式，并且都经过 `GrpcEngine`。BiliEnhancer 在 `GrpcEngine` 按字段号改写回包字节，所以两套界面都生效。
- **单项失败不连累其他功能。** 某个 hook 点找不到，或规则抛出异常时，BiliEnhancer 只停用这一项并放行原数据。哔哩哔哩不会因此崩溃。
- **失效看得见。** 设置页的状态卡显示有几项功能未生效。「运行状态」页列出原因、每个 hook 点的状态和触发次数，并可以复制报告。
- **类名改了也能找回。** 按名称找不到 hook 点时，BiliEnhancer 在自己的进程里用 [DexKit](https://github.com/LuckyPray/DexKit) 扫描哔哩哔哩的 APK，按特征定位并缓存结果。扫描不在哔哩哔哩进程里进行，所以不拖慢它的启动。
- **冷启动几乎没有额外开销。** 设置界面、Compose 和 DexKit 打包在 `assets/ui.jar` 里，只由 BiliEnhancer 自己的进程加载。哔哩哔哩进程只加载 hook 代码。开发中在模拟器上做过三轮冷启动对比，BiliEnhancer 与只打一条日志的空模块之间的中位数差异都在测量噪声以内。其中一轮在 Pixel 8 模拟器上各启动 12 次，中位数相差 4 ms。

## 兼容性

BiliEnhancer 只作用于包名为 `tv.danmaku.bili` 的哔哩哔哩，不支持 HD 版和国际版。所有 hook 点按 9.21.0 适配并实测，对应 versionCode 9210300。在其他版本上，找不到 hook 点的功能会在「运行状态」页标为未生效，其余功能照常工作。

设备需要 Android 9 及以上，CPU 架构为 arm64-v8a。

BiliEnhancer 只使用 libxposed modern API，要求框架支持 API 101 及以上。下表是已验证的框架：

| 框架 | 最低版本 | 需要 root | 实测系统 |
| --- | --- | --- | --- |
| [LSPosed](https://github.com/LSPosed/LSPosed) | 2.2.1 | 是 | Android 14 |
| [Vector](https://github.com/JingMatrix/Vector) | 2.2 | 是 | Android 14 |
| [NPatch](https://github.com/7723mod/NPatch) 本地模式 | 1.1.0 | 否 | Android 17 |

> [!NOTE]
> NPatch 集成模式不提供 Remote Preferences。在集成模式下，BiliEnhancer 只能使用默认配置（所有功能均为关闭状态），不能修改开关，不能重新扫描，也没有 DexKit 兜底。免 root 使用时选择本地模式。

## 安装

1. 安装并激活上表中的一个框架。
2. 从 [Releases](https://github.com/GuMengSama/BiliEnhancer/releases) 下载 BiliEnhancer 的 APK 并安装。也可以按[从源码构建](#从源码构建)自己打包。
3. 在框架中启用 BiliEnhancer，作用域勾选哔哩哔哩。使用 NPatch 时，用本地模式修补哔哩哔哩，再为它启用 BiliEnhancer。
4. 强行停止哔哩哔哩，然后重新打开。
5. 打开 BiliEnhancer 的设置页。状态卡显示「工作中」，然后按需开启需要的功能。

设置页有三个入口：

- 桌面上的 BiliEnhancer 图标。
- 哔哩哔哩的「我的」页，「更多服务」列表中「设置」上方。这个入口在哔哩哔哩内直接打开 BiliEnhancer 的设置页，改动立即保存。页尾的「运行状态」一行打开 BiliEnhancer 应用的运行状态页，查看各功能是否生效。
- 长按哔哩哔哩首页左上角头像，同样在哔哩哔哩内直接打开设置页。

大部分开关修改后立即生效，不需要重启哔哩哔哩。开屏广告、青少年模式提醒、自动检查更新只在启动时触发，隐藏首页游戏中心的顶栏只在启动时加载，禁用客户端 P2P 的点播拦截也只在初始化时读取，这些项修改后从下一次冷启动开始生效（直播 P2P 禁用在下次进入直播间时生效）。设置页给这些项标了「重启生效」，改动后会提醒重启哔哩哔哩。框架未激活时，设置页不能修改配置。

## 常见问题

1. **状态卡显示「未激活」或「框架未连接」。**
   框架中没有启用 BiliEnhancer，或者作用域没有勾选哔哩哔哩。在 LSPosed、Vector 或 NPatch 本地模式中启用 BiliEnhancer，勾选哔哩哔哩，然后回到设置页。

2. **状态卡显示「已激活」，但一直没有报告。**
   打开一次哔哩哔哩。哔哩哔哩启动后会自动向 BiliEnhancer 报告各功能的状态。

3. **状态卡显示「工作异常」。**
   点状态卡上的「查看详情」，进入「运行状态」页，查看哪些功能未生效及其原因。先点「重新扫描」，或者重启哔哩哔哩。如果功能仍未生效，点「复制报告」，把报告附在 [Issue](https://github.com/GuMengSama/BiliEnhancer/issues) 里。

4. **在哔哩哔哩设置里点 BiliEnhancer 入口，设置页打不开。**
   部分系统限制应用之间的包可见性，哔哩哔哩因此无法打开 BiliEnhancer。从桌面图标打开设置页。

5. **恰饭片段没有被跳过。**
   这个视频可能还没有人标注。`bsb.prts.cc` 无法访问时，进度条上不显示绿色色带，也不跳过任何片段，播放不受影响。

## 隐私

BiliEnhancer 不收集或上传任何数据，模块 App 本身没有申请网络权限。

唯一的外发请求来自「跳过恰饭片段」。开启后，这个功能在哔哩哔哩进程中向 `bsb.prts.cc` 发送一个 GET 请求。请求路径里只有当前视频 BV 号 SHA-256 的前 4 位十六进制字符，不包含 BV 号本身、账号或 Cookie。与任何网络请求一样，服务器能看到你的 IP 地址和系统默认的 User-Agent。未开启这个功能时，BiliEnhancer 不发出任何请求。

## 从源码构建

构建需要：

- JDK 21。
- Android SDK Platform 37。用 `ANDROID_HOME` 环境变量或 `local.properties` 里的 `sdk.dir` 指定 SDK 路径。

仓库自带 Gradle Wrapper，其余依赖版本见 [`gradle/libs.versions.toml`](gradle/libs.versions.toml)。

构建 release APK：

```bash
./gradlew assembleRelease
```

APK 输出到 `app/build/outputs/apk/release/app-release.apk`。本地构建默认使用 debug 密钥签名，与 Releases 上的 APK 签名不同，两者不能互相覆盖安装。

运行单元测试：

```bash
./gradlew test
```

另外两个构建类型用于开发：

- `assembleDebug` 构建调试版。开启「记录网络路由」后，调试版会把每个 gRPC 调用的原始回包存进哔哩哔哩的缓存目录 `bilienhancer-dump/`，用来制作单元测试夹具。
- `assembleEmpty` 构建空模块。空模块只打一条启动日志，不安装任何 hook，用作冷启动耗时的对照基线。它与 release 版包名和签名相同，可以互相覆盖安装。

### 持续集成与发布

推送到 `main` 和每个 Pull Request 都会触发 [CI](.github/workflows/ci.yml)：运行单元测试，构建 release APK，并把 APK 上传为 Actions 产物；lint 检查在另一个 job 里并行运行。

推送 `v` 开头的标签会触发[发布流程](.github/workflows/release.yml)：用 release 密钥签名构建，再创建 GitHub Release，附上 APK 和 R8 混淆映射文件。标签必须与 `app/build.gradle.kts` 里的 `versionName` 一致，否则发布失败。发布新版本：

1. 在 `app/build.gradle.kts` 里增大 `versionCode`，修改 `versionName`，提交并推送。
2. 打标签并推送，例如 `git tag v0.1.0 && git push origin v0.1.0`。

发布流程需要两个仓库 Secret：

| Secret | 内容 |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | PKCS12 密钥库的 base64 编码，密钥别名为 `bilienhancer`。 |
| `SIGNING_PASSWORD` | 密钥库和密钥的密码。 |

本地构建时设置环境变量 `SIGNING_STORE_FILE`（密钥库路径）和 `SIGNING_PASSWORD`，即可用同一个 release 密钥签名。

### 代码结构

源码在 `app/src/main/java/io/github/bilienhancer/` 下，分为三个包：

| 目录 | 运行位置 | 内容 |
| --- | --- | --- |
| `core/` | 两个进程共用 | 功能注册表、规则和过滤函数。不依赖 Xposed 和 Android 界面 API，可以直接在 JVM 上测试。 |
| `hook/` | 哔哩哔哩进程 | 模块入口 `BiliEnhancerModule`，Moss、REST、kotlinx 和方法 hook 四个改写入口，哔哩哔哩设置页里的 BiliEnhancer 入口和设置页，以及状态上报。 |
| `app/` | BiliEnhancer 进程 | 设置界面、配置通道、替哔哩哔哩保存设置的 `ConfigProvider` 和 DexKit 扫描。 |

仓库根目录的 `build-logic/` 是一个 Gradle 插件，它在 release 和 empty 构建中把界面代码拆进 `assets/ui.jar`。

每个功能都在 `core/Features.kt` 的 `Features.all` 里登记。设置页开关、配置读取和诊断信息都由这张表生成。

## 致谢

- [libxposed](https://github.com/libxposed/api)：modern Xposed API 和配置服务。
- [NPatch-Remote-API](https://github.com/7723mod/NPatch-Remote-API)：NPatch 本地模式下的配置通道。
- [DexKit](https://github.com/LuckyPray/DexKit)：类名失效时定位 hook 点。
- [miuix](https://github.com/compose-miuix-ui/miuix)：设置界面的组件库。
- [小电视空降助手](https://github.com/BilibiliSponsorBlock/plugin)：恰饭片段的社区数据。
- [LSPosed](https://github.com/LSPosed/LSPosed)、[Vector](https://github.com/JingMatrix/Vector) 和 [NPatch](https://github.com/7723mod/NPatch)：运行 BiliEnhancer 的框架。

## 声明

BiliEnhancer 是第三方模块，与哔哩哔哩官方无关。
