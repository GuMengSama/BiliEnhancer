# BiliEnhancer

<img align="right" src=".github/logo.png" width="128" alt="BiliEnhancer 图标">

哔哩哔哩 Android 客户端的 Xposed 模块。它去掉广告和运营弹窗，解锁后台听视频、小窗播放和投屏，借助你自备的解析服务器播放地区受限的番剧，跳过恰饭等片段，并按等级、用户名或关键词过滤评论。

[![Android 9+](https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white)](#兼容性)
[![libxposed API 101+](https://img.shields.io/badge/libxposed%20API-101%2B-F57C00)](https://github.com/libxposed/api)
[![哔哩哔哩 9.25.0](https://img.shields.io/badge/%E5%93%94%E5%93%A9%E5%93%94%E5%93%A9-9.25.0-FB7299?logo=bilibili&logoColor=white)](#兼容性)

## 功能

可选功能默认全部关闭，在设置页按需开启。每个选项的作用见[选项说明](WIKI.md)。

- **去广告**：覆盖开屏、首页、搜索、播放页、竖屏视频、评论区和动态，也能跳过激励广告、清理播放结束页推荐。
- **内容过滤**：按类型或关键词过滤首页和相关推荐，按等级、用户名或关键词过滤评论。
- **播放**：画质增强、自定义长按倍速、长按下滑锁定倍速、3 倍速、番剧地区解锁、空降助手、视频下载和 AI 总结，并解除后台听视频、小窗、投屏和番剧缓存的版权限制。
- **隐私保护**：减少剪贴板、搜索词、设备标识、位置、应用列表和崩溃报告等信息的上报，净化分享链接。
- **界面精简**：隐藏底栏和「我的」页面入口，屏蔽运营弹窗、青少年模式提醒和自动更新。

### 番剧地区解锁

需要自备兼容 BiliRoaming 协议的解析服务器，在「番剧解锁」页按地区填写。地址须为 `https://`，本机和内网可用 `http://`。

- 画质由服务器决定，投屏可能失败，东南亚番剧通常没有 B 站评论和弹幕。
- 离线缓存还需开启「解锁番剧缓存」。
- 部分服务器要求登录，提供账号密钥前请先阅读[隐私](#隐私)中的风险说明。

### 空降助手

按[小电视空降助手](https://github.com/BilibiliSponsorBlock/plugin)社区数据库的标记跳过恰饭、片头等片段，也可以投票和提交片段。标记时的视频时长与当前视频相差超过 2 秒时，忽略该片段。

### 已知限制

- **画质增强**：实际画质和会员画质的试用时长取决于服务端。
- **伪装 Wi-Fi**：移动网络流量仍正常计费。
- **解锁投屏**：部分视频在第三方 DLNA 设备上仍可能受服务端限制。
- **去除播放结束推荐**：选「全部」后，番剧全屏结束页不再倒计时跳转到推荐。
- **自定义「我的」页面**：不支持平板等宽屏设备的新版「我的」页面。
- **过滤相关推荐**：BiliRoaming 等同样改写相关推荐的模块，可能使翻页和播放结束页失效。
- **隐私保护**：只处理已知的上报，不能阻止全部数据收集。搜索接口仍会收到搜索词，账号风控用的设备指纹里仍有部分应用名，开启「阻止设备指纹上报」后才去掉，但登录或风控可能要求更多验证。崩溃日志中仍可能残留网址，已写入的本地日志不会清理。「限制广告采集设备标识」不拦截第三方监测请求，需另开「阻止第三方广告监测」。

## 兼容性

- **哔哩哔哩**：只支持包名 `tv.danmaku.bili`，不支持 HD 版和国际版。已在 9.25.0 和 9.24.0 上实测。其他版本上可能有部分功能不生效，其余照常工作。
- **设备**：Android 9 及以上，arm64-v8a。
- **框架**：须支持 libxposed API 101 及以上。已验证的框架：

| 框架 | 最低版本 | 需要 root | 实测系统 |
| --- | --- | --- | --- |
| [LSPosed](https://github.com/LSPosed/LSPosed) | 2.2.1 | 是 | Android 14 |
| [Vector](https://github.com/JingMatrix/Vector) | 2.2 | 是 | Android 14 |
| [NPatch](https://github.com/7723mod/NPatch) 本地模式 | 1.1.0 | 否 | Android 17 |

> [!NOTE]
> 不要使用 NPatch 集成模式：它不提供 Remote Preferences，无法开启任何可选功能。

## 安装

1. 安装并激活上表中的一个框架。
2. 从 [Releases](https://github.com/GuMengSama/BiliEnhancer/releases) 下载并安装 APK，或[从源码构建](CONTRIBUTING.md#从源码构建)。
3. 在框架中启用 BiliEnhancer，作用域勾选哔哩哔哩。使用 NPatch 时，先用本地模式修补哔哩哔哩。
4. 强行停止哔哩哔哩，然后重新打开。
5. 点桌面上的 BiliEnhancer 图标，确认状态卡显示「工作中」。显示「上次正常」时，切到哔哩哔哩再回来。
6. 在哔哩哔哩「我的」页的「更多服务」中点 BiliEnhancer，或长按首页左上角头像，打开设置页开启功能。

> [!TIP]
> 导出的配置不含空降助手私人 ID，请在贡献者账号里单独备份。文件含解析服务器地址和关键词，分享前请检查。

## 常见问题

1. **状态卡显示「未激活」或「框架未连接」。**
   在框架中启用 BiliEnhancer，作用域勾选哔哩哔哩，然后回到插件主页。

2. **状态卡显示「已激活」，但一直没有报告。**
   打开一次哔哩哔哩，它启动后会自动报告各功能的状态。

3. **状态卡显示「工作异常」。**
   点「重新扫描」或重启哔哩哔哩。标有「:web 进程」等字样的，只在那个子进程里失效。仍未解决时，点「复制报告」，附在 [Issue](https://github.com/GuMengSama/BiliEnhancer/issues) 里。

4. **在哔哩哔哩里点 BiliEnhancer 入口，设置页打不开。**
   部分系统限制应用之间的可见性。从桌面图标打开插件主页，展开使用说明里的「打开设置」，点「在这里打开设置」。

5. **片段没有被跳过。**
   这个视频可能还没有人标注，或者该分类设成了「仅标记」或「关闭」，也可能是社区服务器都无法访问。拖动进度条或续播落在片段开头 2 秒之后时，也不会自动跳过。

## 隐私

BiliEnhancer 不收集遥测数据，也不向第三方分析服务上报。模块只因以下功能额外发起请求。

### 番剧地区解锁

默认关闭，填写服务器地址后才会请求。

- **发送内容**：向你填写的服务器发送搜索词、番剧或分集 ID、cid、清晰度、地区、客户端标识和请求签名，不带 Cookie。
- **账号密钥**：只有打开「向解析服务器提供账号密钥」（默认关闭），请求才附带 `access_key`。
- **撤回**：关闭功能、更换或清空地址、关闭账号密钥后，还没发出的请求不再发送。

> [!WARNING]
> `access_key` 足以登录并操作你的账号，且每次搜索都会发给所有已填写的服务器。只在完全信任这些服务器时打开。

- **测试连接**：点击后对每个地址的根路径发一次不带参数的 GET。
- **番剧 CDN 测速**：点击后从 `api.bilibili.com` 获取一个公开视频的地址，再测试 11 个 B 站 CDN 节点，不带账号和 Cookie，最多下载约 24 MB。
- **自动选择最快的 CDN**：默认关闭。从十余个 B 站 CDN 节点读取当前视频的开头，单次约 3 MB，结果缓存 45 分钟。
- **自填 CDN 域名**：播放链接带有签发对象的账号 ID，该域名会收到它。

### 空降助手

请求发往主站 `bsb.prts.cc`，读取片段和贡献统计时也可能使用[社区镜像](https://github.com/BilibiliSponsorBlock/server_list)。

- **读取片段**：只发送 BV 号 SHA-256 的前 4 位，不含 BV 号、B 站账号或 Cookie。
- **回报跳过次数**：随空降助手默认开启，可单独关闭。只发送片段的 UUID，已撤销的不回报。
- **查看贡献统计**：打开「贡献者账号」时发送公开 ID，不发送私人 ID。
- **投票、提交片段、设置用户名**：仅在你主动操作时发送，附带本地私人 ID，只发往主站。

### 自定义「我的」页面

打开哔哩哔哩的「我的」页时，从哔哩哔哩的服务器下载页面图标，供编辑页显示，不带账号和 Cookie。

### 视频下载与数据

仅在你点击「视频数据」「下载视频」或「AI 总结」时，带当前账号的 Cookie 请求哔哩哔哩官方接口和 CDN，不经过第三方服务器。

## 开发

构建、设计、代码结构和发布流程见[开发指南](CONTRIBUTING.md)。

## 致谢

- [libxposed](https://github.com/libxposed/api)：modern Xposed API 和配置服务。
- [NPatch-Remote-API](https://github.com/7723mod/NPatch-Remote-API)：NPatch 本地模式下的配置通道。
- [DexKit](https://github.com/LuckyPray/DexKit)：类名失效时定位 hook 点。
- [miuix](https://github.com/compose-miuix-ui/miuix)：设置界面的组件库。
- [小电视空降助手](https://github.com/BilibiliSponsorBlock/plugin)：恰饭片段的社区数据。
- [LSPosed](https://github.com/LSPosed/LSPosed)、[Vector](https://github.com/JingMatrix/Vector) 和 [NPatch](https://github.com/7723mod/NPatch)：运行 BiliEnhancer 的框架。

## 声明

BiliEnhancer 是第三方模块，与哔哩哔哩官方无关。
