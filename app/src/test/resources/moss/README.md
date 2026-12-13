Raw gRPC replies of Bilibili 9.21.0 (9210300), as `ReplyDump` wrote them before any rule ran: plain protobuf, no
gRPC frame. Captured 2026-12-03 on the `Pixel_8_Vector` AVD, signed in to a test account that follows nobody.
IDs, names and addresses of accounts, devices and commenters are placeholders of the same byte length.

- `*View_View/ad-video.bin`, `*Reply_MainList/ad-video.bin`, `*View_RelatesFeed/ad-video-*.bin`, `*View_ViewProgress/ad-video.bin`:
  BV1771CzSEso. On screen its 简介 showed a 视频提及 module with a game download card (疯狂水世界), the second relate card
  had a 查看详情 link, and the UP's pinned comment linked the same game.
- `*View_View/plain-*.bin`, `*Reply_MainList/plain.bin`, `*View_ViewProgress/plain.bin`: other videos from 热门, no ad seen.
- `*Popular_Index/*.bin`: two pages of 热门.
- `*Search_SearchAll/*.bin`: the 综合 results for `iphone` and `taobao`.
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

Captured 2026-12-09:

- `*DM_DmView/yst.bin`: BV1pfKp6XE8V (av116952093695524, cid 40132938141), unauthenticated gRPC `DM/DmView` reply
  carrying `activity_meta` id `10011` (云视听小电视同步播出贴片).
- `*DM_DmView/effect.bin`: av117687220968906, carrying `activity_meta` id `20028` (弹幕特效包). Its `command` field also
  holds a `#VOTE#`.
- `*DM_DmView/plain.bin`: av117748676040072, no `activity_meta`.

Captured 2026-12-11 on the emulator with `ReplyDump` from a debug build:

- `*DM_DmView/vote.bin`: BV1oqkYz5EWA (av117733307981182, cid 44194923826). `command` (field 22) carries 1 `#VOTE#`,
  6 `#GRADE#` and 1 `#ATTENTION#` command danmaku.
