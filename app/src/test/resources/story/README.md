Pages of the vertical-video feed (`/x/v2/feed/index/story`) of Bilibili 9.21.0 (9210300), captured on 2026-12-09 on the
`Pixel_8` AVD with a debug build that wrote each response's `StoryFeedResponse` as JSON before any rule ran. A story
session was opened with `bilibili://story/<aid>` for several popular videos and
scrolled; 243 cards in 47 pages were seen.

Each file keeps one page as the host sent it, cut down to the fields a story rule reads or a reader needs to see why a
card matches: `param`, `goto`, `card_goto`, `title`, `aid`, `bvid`, `cid`, `idx`, `display_id`, `owner.mid` and `owner.name`,
`player_args`, `story_cart_icon.goto`, `.icon_text` and `.icon_title`, `ad_info.creative_id`, `.is_ad` and `.card_type`,
`live_room.live_status`, `.cover_tag`, `.area_id` and `.parent_area_id`. Stream URLs, the live card's `uri` (it carries the
account's mid and a signature) and every other field were dropped. The order and values of the kept fields are untouched.

- `ad-page.json`: six cards. Two `vertical_ad_av` ads, and organic `vertical_av` cards whose cart entry is `music_new`
  (音乐) or `spotlight_single`.
- `live-page.json`: five cards. One `vertical_ad_av` ad, one organic live room (`goto` and `card_goto` `vertical_live`,
  `player_args.type` `live`, `player_args.rid` the room number, a `live_room` object), and a `spotlight_single` cart card.
- `shopping-page.json`: five cards. Two `vertical_ad_av` ads and two `vertical_av` cards whose cart entry has `goto` `cart`
  (`icon_text` 购物, `icon_title` 视频同款 立即购买).

Across all 243 captured cards the `goto` and `card_goto` pairs were `vertical_av` (213), `vertical_ad_av` (29) and
`vertical_live` (1), always equal to each other. Cart entry `goto` values were `cart` (20 cards), `music_new` (16), `spotlight_single` (15), `charge` (4, a 番剧 link),
`topic_new` (3), `anchor_nature` (2), `youku_program` (1) and `b_tool` (1). No card carried `vertical_pgc`,
`vertical_course`, `vertical_ad_live` or `vertical_ad_picture`.
