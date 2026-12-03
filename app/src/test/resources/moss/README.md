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
