Live responses of `GET https://bsb.prts.cc/api/skipSegments/<first 4 hex of sha256(bvid)>`. These three files matched that server on 2026-12-08.

- `0000.json`: bucket of `BV1Yo3sz6EbG` (one `sponsor`/`skip` of 30.0 to 45.979 s, cid 30808542485, 141 s video).
- `f0f6.json`: bucket of `BV17x411w7KC`. Has a `sponsor`/`full` entry (`[0, 0]`), `filler` and `preview` segments, and one real sponsor segment.
- `d1cc.json`: bucket of `BV1L9Uoa9EUx`. Has `interaction`, `outro` and `poi_highlight`/`poi` segments next to sponsor ones.
