# BiliEnhancer

<img align="right" src=".github/logo.png" width="128" alt="BiliEnhancer 图标">

哔哩哔哩 Android 客户端 Xposed 模块。支持去广告、内容与评论过滤、播放增强、空降助手、番剧地区解锁、隐私保护与界面精简。

[![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)](#兼容性)
[![libxposed API 101+](https://img.shields.io/badge/libxposed%20API-101%2B-F57C00)](https://github.com/libxposed/api)
[![哔哩哔哩 9.21–9.26](https://img.shields.io/badge/%E5%93%94%E5%93%A9%E5%93%94%E5%93%A9-9.21%E2%80%939.26-FB7299?logo=bilibili&logoColor=white)](#兼容性)

## 功能概览

所有可选功能默认关闭，各选项的截图与详细说明见 [WIKI](WIKI.md)。

- **去广告**：开屏、首页推荐与热门、搜索、视频详情页、相关推荐、暂停、播放结束页、横屏全屏、竖屏视频、评论区、动态以及激励广告跳过。
- **内容过滤**：首页推荐可还原视频的原标题和封面。首页和视频下方的推荐可分别按卡片类型、标题关键词、时长、UP 主等级、播放量和发布时间过滤。评论可按等级、用户名或关键词过滤。
- **播放与解锁**：画质与码率增强、自定义长按倍速与下滑锁定、3 倍速、解除后台听视频 / 小窗 / 投屏 / 番剧缓存的版权限制、视频下载与 AI 总结、禁用 P2P、直播间双击暂停。
- **空降助手**：接入[小电视空降助手](https://github.com/BilibiliSponsorBlock/plugin)社区数据库，自动或手动跳过恰饭、片头片尾等片段，支持投票与提交。
- **番剧地区解锁**：配合自备的 BiliRoaming 协议解析服务器观看地区受限番剧，支持分地区节点配置与 CDN 测速择优。
- **隐私保护**：拦截常见广告追踪与设备指纹上报，净化分享链接，隐藏统计与崩溃报告中的敏感标识。
- **界面精简**：隐藏首页游戏中心、底栏入口、运营弹窗、直播关注卡片、青少年模式提醒、自动更新提示，阻止首页自动刷新，支持悬浮底栏、悬浮视频卡片和自定义「我的」页面。

## 兼容性

- **客户端**：仅支持国内版 `tv.danmaku.bili`（不支持 HD 版与国际版）。适配 9.21.0–9.26.0，其中 9.24.0、9.25.0、9.26.0 经过实测。其他版本若部分 hook 点失效会自动跳过，不影响其余功能。
- **系统与架构**：Android 10+，`arm64-v8a`。
- **Xposed 框架**：需支持 libxposed API 101+：

| 框架 | 最低版本 | 需要 Root | 实测系统 |
| --- | --- | --- | --- |
| [LSPosed](https://github.com/LSPosed/LSPosed) | 2.2.1 | 是 | Android 14 |
| [Vector](https://github.com/JingMatrix/Vector) | 2.2 | 是 | Android 14 |
| [NPatch](https://github.com/7723mod/NPatch) 本地模式 | 1.1.0 | 否 | Android 17 |

> [!NOTE]
> 请勿使用 NPatch 集成模式：该模式缺少 Remote Preferences，无法读取模块配置。

## 安装与使用

1. 安装并激活上表中的任一框架。
2. 从 [Releases](https://github.com/GuMengSama/BiliEnhancer/releases) 或 [Telegram 频道](https://t.me/BiliEnhancer) 下载安装 APK，或参考[开发指南](CONTRIBUTING.md#从源码构建)自行构建。
3. 在框架中启用 BiliEnhancer，作用域勾选哔哩哔哩（NPatch 需先以本地模式修补哔哩哔哩）。
4. 强行停止并重启哔哩哔哩。
5. 在哔哩哔哩「我的 → 更多服务 → BiliEnhancer」或长按首页左上角头像进入设置页，按需开启功能。

更新：从桌面打开 BiliEnhancer（隐藏图标后从哔哩哔哩内的设置页进入「BiliEnhancer 主页」），点「关于 → 检查更新」，按提示下载安装后，强行停止并重新打开哔哩哔哩。首次更新需允许 BiliEnhancer 安装应用。

## 常见问题

- **状态卡显示「工作异常」**：点状态卡进入「运行状态」，点「重新扫描」或重启哔哩哔哩，仍未恢复时按下一条反馈。
- **功能没效果、闪退或无法连接**：在「运行状态」点「导出日志」，把保存的文件附在 [Issue](https://github.com/GuMengSama/BiliEnhancer/issues/new/choose) 中。闪退后重新打开哔哩哔哩再导出，日志会带上闪退前的记录。详见 [WIKI](WIKI.md#导出日志)。
- **在哔哩哔哩内点设置入口无响应**：部分 ROM 限制跨应用可见性。从桌面或框架管理器打开 BiliEnhancer，在「使用说明 → 打开设置」中点「在这里打开设置」。
- **空降助手没有跳过片段**：该视频可能尚无社区标注、对应分类未设为自动跳过，或手动拖动进度条落在了片段开始 2 秒之后。
- **相关推荐翻页或播放结束页异常**：不要与 BiliRoaming 等同样改写相关推荐的模块同时开启对应功能。

## 网络与隐私

模块本身不做任何统计上报，运行记录只保存在本机。仅在使用以下功能时发起额外网络请求：

- **番剧地区解锁**：默认关闭。填写解析服务器后，仅向所填地址发送番剧 / 分集 ID、清晰度、地区、搜索词等查询参数（地址需为 `https://`，本机与内网可用 `http://`）。默认不带 Cookie 或账号信息；仅开启「向解析服务器提供账号密钥」时附带 `access_key`。CDN 测速与自动择优会直接测试 B 站 CDN 节点；若使用自填 CDN 域名，播放链接中含账号 ID，对方可见。
- **空降助手**：仅发送 BV 号 SHA-256 前 4 位向 `bsb.prts.cc` 及[社区镜像](https://github.com/BilibiliSponsorBlock/server_list)拉取片段，不含账号与 Cookie；投票、提交片段与设置用户名仅发往主站并附带本地私人 ID。
- **检查更新**：仅在点击「检查更新」，或开启「自动检查更新」（默认关闭）后打开 BiliEnhancer 主页时，向 GitHub 查询最新版本，不含账号与设备信息；点「下载并安装」后从 GitHub 下载安装包。
- **还原首页视频的标题和封面**：默认关闭。仅对首页带素材标记的普通视频，按 AV 号向 `api.bilibili.com` 查询公开标题和封面地址。不主动附带登录凭据，查询结果与推荐视频条件过滤共用进程内缓存。
- **推荐视频条件过滤**：默认关闭。仅限制时长或播放量时在本地处理。设置 UP 主最低等级或发布时间后，会向 `api.bilibili.com` 查询候选视频的公开信息。只查等级时优先使用 UP 主 UID，其他情况使用视频 AV 号。不主动附带登录凭据，结果仅在进程内缓存。
- **过滤后自动补足**：默认关闭。首页推荐有卡片被过滤时，用 B 站自己的请求方式和当前登录态向 `app.bilibili.com` 请求补充卡片。
- **视频下载与数据**：仅在点击「视频数据」「下载视频」「AI 总结」时，携带当前登录态直连哔哩哔哩官方接口与 CDN。

> [!WARNING]
> `access_key` 可直接登录并操作你的 B 站账号，且搜索时会发送给所有已填写的解析服务器。仅在完全信任对应服务器时再开启。

## 开发

构建方式、架构设计与发布流程见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 致谢

- [libxposed](https://github.com/libxposed/api)
- [NPatch-Remote-API](https://github.com/7723mod/NPatch-Remote-API)
- [DexKit](https://github.com/LuckyPray/DexKit)
- [miuix](https://github.com/compose-miuix-ui/miuix)
- [小电视空降助手](https://github.com/BilibiliSponsorBlock/plugin)

## 声明

BiliEnhancer 为第三方模块，与哔哩哔哩官方无关。

## 许可证

Copyright (C) 2026 GuMengSama。本项目以 [GPL-3.0](LICENSE) 许可证开源，修改后再发布需提供源码并沿用同一许可证。
