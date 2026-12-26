gRPC replies of Bilibili 9.21.0 (9210300), captured by `ReplyDump` before any rule ran: plain protobuf, no
gRPC frame. Captured 2026-12-03 on the `Pixel_8_Vector` AVD, signed in to a test account that follows nobody.
IDs, names and addresses of accounts, devices and commenters are placeholders of the same byte length.
`View_View`, `View_RelatesFeed`, `Reply_MainList` and `Search_SearchAll` keep the fields the rules read and some of the
others. Video and live links have no query, ads have no material, and a collection keeps its first three episodes.

- `*View_View/ad-video.bin`, `*Reply_MainList/ad-video.bin`, `*View_RelatesFeed/ad-video-2.bin`:
  BV1771CzSEso. On screen its 简介 showed a 视频提及 module with a game download card (疯狂水世界), the second relate card
  had a 查看详情 link, and the UP's pinned comment linked the same game.
- `*View_View/plain-*.bin`, `*Reply_MainList/plain.bin`: other videos from 热门, no ad seen.
- `*Search_SearchAll/iphone.bin`: the 综合 results for `iphone`.
- `*Dynamic_DynAll/1.bin`: the test account's own feed, one post, no ads.

Captured 2026-12-04 on the `Pixel_8` AVD, same test account:

- `*Player_PlayViewUnite/copyright.bin`, `*Player_PlayHalfChannels/copyright.bin`: BV1fx411N7bU (【经典】周杰伦全MV，
  av1415480). Its 更多 panel showed 后台听视频 as 版权受限, and the video paused when the app went to the background
  with 后台听视频 on. `PlayArcConf` entry 9 (BACKGROUNDPLAY) was `disabled` with 应版权方要求，该视频暂不支持, and
  entry 36 (LISTEN) was `disabled` with 版权受限, both of which `BackgroundPlayTest` uses. The same files carry
  entry 23 (SMALLWINDOW) `disabled` with 版权受限 and a `control` on the 小窗播放 row (type 4), which `SmallWindowTest`
  uses, and entry 2 (CASTCONF) `disabled` with 版权受限 and a `control` on the 投屏 row (type 22), which
  `ScreenCastTest` uses.
- `*Player_PlayViewUnite/plain.bin`, `*Player_PlayHalfChannels/plain.bin`: BV1771CzSEso, whose 后台听视频 switch
  worked and whose audio kept playing in the background.
- The two `PlayViewUnite` files keep only field 2 (`play_arc_conf`). The rest of the reply held stream URLs that carry
  the account's mid, the buvid and the emulator's IP address.

Captured 2026-12-11 on the emulator with `ReplyDump` from a debug build:

- `*DM_DmView/vote.bin`: BV1oqkYz5EWA (av117733307981182, cid 44194923826). `command` (field 22) carries 1 `#VOTE#`,
  6 `#GRADE#` and 1 `#ATTENTION#` command danmaku.

Captured 2026-12-23, Bilibili 9.24.0, on the `Pixel_8` AVD with a mainland IP:

- `*Player_PlayViewUnite/area-limit.bin`: ep285145 (香蕉喵 不可思議的夥伴們, 僅限港澳台地區). No streams;
  `PGCAnyModel`'s dialog and `view_info.dialog_map["start_playing"]` say `area_limit`. `RegionUnlockTest` uses it.
- `*View_View/area-limit.bin`: ss21680 (DARLING in the FRANXX, 僅限港澳台地區), cut down to the tabs and the first two
  episodes. Each episode's `rights` say `area_limit`, for which the page shows no comments. `RegionUnlockTest` uses it.
- `../region/playurl.json`: the app API's `pgc/player/api/playurl` body for ep100615, which parse servers pass on.
  `../region/search.json`: its `x/v2/search/type` body for 香蕉喵. URL queries are stripped from both.

Fetched 2026-12-23 from the official endpoint without a login:

- `*Search_SearchByType/no-result.bin`: the 番剧 tab for `DARLING in the FRANXX`, cut down to the 暂无搜索结果 header and
  the first three recommendations, without trackids and URL queries. `RegionSearchTest` uses it.
- `../region/search-th.json`: a parse server's `intl/gateway/v2/app/search/type` body for 海贼王, cut down to the first
  seven items, without descriptions. The first item is the server's own notice, its texts and link replaced.
