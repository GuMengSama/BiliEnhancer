package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private fun newer(version: String, installed: String) = Release(version, emptyList(), "", null).isNewerThan(installed)

    @Test
    fun versionsCompareByNumber() {
        assertTrue(newer("1.0.1", "1.0.0"))
        assertTrue(newer("1.10.0", "1.9.0"))
        assertTrue(newer("2.0", "1.9.9"))
        assertFalse(newer("1.0.0", "1.0.0"))
        assertFalse(newer("1.0", "1.0.0"))
        assertFalse("a build ahead of the release", newer("1.0.0", "1.1.0"))
    }

    @Test
    fun aPreReleaseIsOlderThanItsRelease() {
        assertTrue(newer("1.1.0", "1.1.0-beta"))
        assertFalse(newer("1.1.0-beta", "1.1.0"))
        assertTrue(newer("1.1.0-beta", "1.0.0"))
        val inOrder = listOf("1.1.0-1", "1.1.0-alpha", "1.1.0-beta", "1.1.0-beta.2", "1.1.0-beta.10", "1.1.0-rc.1", "1.1.0")
        for ((i, older) in inOrder.withIndex()) for ((j, later) in inOrder.withIndex()) assertEquals("$later over $older", j > i, newer(later, older))
    }

    @Test
    fun theApkIsPickedOverTheMapping() {
        val release = Release.parse(
            """{"tag_name":"v1.2.0","html_url":"https://example.com/page","body":"## 修复\r\n\r\n- **崩溃**：见 [WIKI](https://example.com/w)\r\n  * `a_b`",
            "assets":[{"name":"M-mapping.zip","size":1,"browser_download_url":"https://example.com/m.zip"},{"name":"M.apk","size":42,"digest":"sha256:ab12","browser_download_url":"https://example.com/m.apk"}]}""",
        )
        assertEquals(
            Release(
                version = "1.2.0",
                notes = listOf(
                    NoteBlock.Heading("修复"),
                    NoteBlock.Item(
                        title = "崩溃",
                        body = listOf(NoteSpan("见 "), NoteSpan("WIKI", url = "https://example.com/w")),
                    ),
                    NoteBlock.Item(
                        title = null,
                        body = listOf(NoteSpan("a_b")),
                        level = 1,
                    ),
                ),
                page = "https://example.com/page",
                apk = Apk("https://example.com/m.apk", 42, "ab12"),
            ),
            release,
        )
    }

    @Test
    fun anApkMayComeWithoutADigest() {
        for (digest in listOf("", """"digest":null,""")) {
            val release = Release.parse(
                """{"tag_name":"v1.2.0","html_url":"p","body":"","assets":[{"name":"M.apk","size":42,$digest"browser_download_url":"u"}]}""",
            )
            assertEquals(Apk("u", 42, null), release.apk)
        }
    }

    @Test
    fun aReleaseWithoutAnApkOrNotesLeadsToItsPage() {
        val release = Release.parse("""{"tag_name":"v1.2.0","html_url":"https://example.com/page","body":null,"assets":[]}""")
        assertEquals(Release("1.2.0", emptyList(), "https://example.com/page", null), release)
    }

    @Test
    fun parsesV130ReleaseNotes() {
        val body = """
            **本版适配哔哩哔哩 9.26.0。** 直接覆盖安装，然后强行停止并重新打开哔哩哔哩。

            ## 新功能

            - **阻止首页自动刷新**　切回哔哩哔哩或从其他页面返回首页时，「推荐」「热门」「直播」停在离开前的列表与位置。下拉或点按首页图标仍会刷新。默认关闭。
            - **导出日志**　点主页的状态卡进入「运行状态」，可以把运行日志保存为 txt 文件，反馈问题时附上即可。日志不含账号凭据和观看内容。

            ## 修复

            - **悬浮底栏**　修复在哔哩哔哩 9.26 使用装扮时卡在启动页的问题，并适配装扮在屏幕底部的显示。
            - **空降助手、视频下载与数据**　修复哔哩哔哩 9.26 新版播放页的进度条不显示片段标记、「更多」面板缺少入口的问题。
            - **阻止设备指纹上报**　修复在哔哩哔哩 9.26 无法关闭数盟 SDK 的问题。
            - **隐私保护**　设备指纹、行为统计和崩溃报告的保护现在也覆盖桌面小组件。

            [功能说明](https://github.com/GuMengSama/BiliEnhancer/blob/v1.3.0/WIKI.md) · [完整变更](https://github.com/GuMengSama/BiliEnhancer/compare/v1.2.0...v1.3.0)
        """.trimIndent()
        val notes = Release.parseNotes(body)
        assertEquals(10, notes.size)
        assertEquals(
            NoteBlock.Paragraph(
                listOf(
                    NoteSpan("本版适配哔哩哔哩 9.26.0。", bold = true),
                    NoteSpan(" 直接覆盖安装，然后强行停止并重新打开哔哩哔哩。"),
                ),
            ),
            notes[0],
        )
        assertEquals(NoteBlock.Heading("新功能"), notes[1])
        assertEquals(
            NoteBlock.Item(
                title = "阻止首页自动刷新",
                body = listOf(NoteSpan("切回哔哩哔哩或从其他页面返回首页时，「推荐」「热门」「直播」停在离开前的列表与位置。下拉或点按首页图标仍会刷新。默认关闭。")),
            ),
            notes[2],
        )
        assertEquals(NoteBlock.Heading("修复"), notes[4])
        assertEquals("隐私保护", (notes[8] as NoteBlock.Item).title)
        assertEquals(
            NoteBlock.Paragraph(
                listOf(
                    NoteSpan("功能说明", url = "https://github.com/GuMengSama/BiliEnhancer/blob/v1.3.0/WIKI.md"),
                    NoteSpan(" · "),
                    NoteSpan("完整变更", url = "https://github.com/GuMengSama/BiliEnhancer/compare/v1.2.0...v1.3.0"),
                ),
            ),
            notes[9],
        )
    }

    @Test
    fun parsesV120ReleaseNotesWithOrderedStepsInlineCodeAndSentenceBeforeLinks() {
        val body = """
            **本版更换了包名，旧版无法直接更新到本版，应用内更新也会失败，请按下面的步骤迁移。**

            ## 迁移步骤

            1. 在旧版 BiliEnhancer 中点「配置备份 → 导出配置」。设置过空降助手私人 ID 的，另在「贡献者账号」中单独备份。
            2. 下载并安装下方的 **BiliEnhancer-v1.2.0.apk**。
            3. 在框架中启用新的 BiliEnhancer，作用域勾选哔哩哔哩，并停用旧版。
            4. 在新版中点「导入配置」，选择刚才导出的文件。
            5. 卸载旧版，然后强行停止并重新打开哔哩哔哩。

            请勿同时启用新旧两版，否则功能会重复生效。

            ## 变更

            - 包名由 `io.github.bilienhancer` 改为 `io.github.gumengsama.bilienhancer`，以便上架 Xposed 模块仓库。

            功能与 v1.1.1 相同。[功能说明](https://github.com/GuMengSama/BiliEnhancer/blob/v1.2.0/WIKI.md) · [完整变更](https://github.com/GuMengSama/BiliEnhancer/compare/v1.1.1...v1.2.0)
        """.trimIndent()
        val notes = Release.parseNotes(body)
        assertEquals(NoteBlock.Heading("迁移步骤"), notes[1])
        val step2 = notes[3] as NoteBlock.Item
        assertNull(step2.title)
        assertEquals(2, step2.ordinal)
        assertEquals(
            listOf(
                NoteSpan("下载并安装下方的 "),
                NoteSpan("BiliEnhancer-v1.2.0.apk", bold = true),
                NoteSpan("。"),
            ),
            step2.body,
        )
        assertEquals(5, (notes[6] as NoteBlock.Item).ordinal)
        assertEquals(NoteBlock.Paragraph(listOf(NoteSpan("请勿同时启用新旧两版，否则功能会重复生效。"))), notes[7])
        assertEquals(NoteBlock.Heading("变更"), notes[8])
        assertEquals(
            NoteBlock.Item(
                title = null,
                body = listOf(NoteSpan("包名由 io.github.bilienhancer 改为 io.github.gumengsama.bilienhancer，以便上架 Xposed 模块仓库。")),
            ),
            notes[9],
        )
        assertEquals(
            NoteBlock.Paragraph(
                listOf(
                    NoteSpan("功能与 v1.1.1 相同。"),
                    NoteSpan("功能说明", url = "https://github.com/GuMengSama/BiliEnhancer/blob/v1.2.0/WIKI.md"),
                    NoteSpan(" · "),
                    NoteSpan("完整变更", url = "https://github.com/GuMengSama/BiliEnhancer/compare/v1.1.1...v1.2.0"),
                ),
            ),
            notes[10],
        )
    }

    @Test
    fun parsesV110ReleaseNotesWithIntroLinkAndUpgradeSection() {
        val body = """
            **本版最低支持 Android 10（arm64-v8a）。** 使用 Android 9 的用户请继续使用 [v1.0.0](https://github.com/GuMengSama/BiliEnhancer/releases/tag/v1.0.0)。

            ## 新功能

            - **推荐过滤**　首页和视频详情页下方的推荐可以分别按视频时长、UP 主最低等级、播放量和发布时间筛选。
            - **悬浮底栏**　旧版首页底栏支持毛玻璃背景和左右滑动切换标签。

            ## 升级说明

            从 v1.0.0 升级时，请下载下方的 **BiliEnhancer-v1.1.0.apk** 覆盖安装。

            [功能说明](https://github.com/GuMengSama/BiliEnhancer/blob/v1.1.0/WIKI.md) · [完整变更](https://github.com/GuMengSama/BiliEnhancer/compare/v1.0.0...v1.1.0)
        """.trimIndent()
        val notes = Release.parseNotes(body)
        assertEquals(
            NoteBlock.Paragraph(
                listOf(
                    NoteSpan("本版最低支持 Android 10（arm64-v8a）。", bold = true),
                    NoteSpan(" 使用 Android 9 的用户请继续使用 "),
                    NoteSpan("v1.0.0", url = "https://github.com/GuMengSama/BiliEnhancer/releases/tag/v1.0.0"),
                    NoteSpan("。"),
                ),
            ),
            notes[0],
        )
        assertEquals(NoteBlock.Heading("升级说明"), notes[4])
        assertEquals(
            NoteBlock.Paragraph(
                listOf(
                    NoteSpan("从 v1.0.0 升级时，请下载下方的 "),
                    NoteSpan("BiliEnhancer-v1.1.0.apk", bold = true),
                    NoteSpan(" 覆盖安装。"),
                ),
            ),
            notes[5],
        )
    }

    @Test
    fun handlesEmptyBodyCrlfAndUnknownMarkdownWithoutDroppingText() {
        assertEquals(emptyList<NoteBlock>(), Release.parseNotes(""))
        assertEquals(emptyList<NoteBlock>(), Release.parseNotes("  \r\n\t\r\n  "))

        val unknown = "> 引用内容\r\n\r\n---\r\n\r\n~~删除线~~ 与未闭合 **粗体\r\n第二行"
        assertEquals(
            listOf(
                NoteBlock.Paragraph(listOf(NoteSpan("> 引用内容"))),
                NoteBlock.Paragraph(listOf(NoteSpan("---"))),
                NoteBlock.Paragraph(listOf(NoteSpan("~~删除线~~ 与未闭合 **粗体\n第二行"))),
            ),
            Release.parseNotes(unknown),
        )
    }

    @Test
    fun onlyHttpAndHttpsUrlsBecomeLinks() {
        val notes = Release.parseNotes(
            "[ok](http://example.com) [tls](https://example.com/a_(b)) [js](javascript:alert(1)) [file](file:///etc/hosts) [mail](mailto:a@b.c)",
        )
        assertEquals(
            listOf(
                NoteBlock.Paragraph(
                    listOf(
                        NoteSpan("ok", url = "http://example.com"),
                        NoteSpan(" "),
                        NoteSpan("tls", url = "https://example.com/a_(b)"),
                        NoteSpan(" js file mail"),
                    ),
                ),
            ),
            notes,
        )
    }

    @Test
    fun leadingBoldWithoutTitleSeparatorStaysInBody() {
        val notes = Release.parseNotes("- **注意** 这不是标题\n- **A** 和 **B**：也不是标题")
        assertEquals(
            listOf(
                NoteBlock.Item(null, listOf(NoteSpan("注意", bold = true), NoteSpan(" 这不是标题"))),
                NoteBlock.Item(null, listOf(NoteSpan("A", bold = true), NoteSpan(" 和 "), NoteSpan("B", bold = true), NoteSpan("：也不是标题"))),
            ),
            notes,
        )
    }
}
