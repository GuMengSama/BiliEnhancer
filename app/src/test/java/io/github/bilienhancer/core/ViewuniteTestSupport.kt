package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

private const val RELATES_CONFIG = 2
private const val RELATES_TAB = 3
private const val CARD_BASIC_INFO_ID = 12
private const val CARD_BASIC_INFO_TRACK_ID = 5

abstract class ViewuniteTest {
    protected val viewFixtures = "bilibili.app.viewunite.v1.View_View"
    protected val feedFixtures = "bilibili.app.viewunite.v1.View_RelatesFeed"
    protected val progressFixtures = "bilibili.app.viewunite.v1.View_ViewProgress"

    protected val relatedRecommend = 28L

    protected fun fixture(dir: String, name: String): ByteArray =
        checkNotNull(RecordingLogger::class.java.classLoader?.getResourceAsStream("moss/$dir/$name")) { "no fixture $dir/$name" }
            .use { it.readBytes() }

    protected fun route(method: String) = "${Viewunite.SERVICE}/$method"

    protected fun edit(feature: Feature, method: String): (ByteArray) -> ByteArray =
        feature.rules.filterIsInstance<Rule.Moss>().single { it.rpc == route(method) }.edit

    protected fun module(type: Long, body: ProtoWriter.() -> Unit = {}): ByteArray = proto {
        varint(Viewunite.Module.TYPE, type)
        body()
    }

    protected fun tabModule(type: Long, vararg modules: ByteArray): ByteArray = proto {
        varint(Viewunite.TabModule.TAB_TYPE, type)
        message(Viewunite.TabModule.INTRODUCTION) { modules.forEach { message(Viewunite.IntroductionTab.MODULES, it) } }
    }

    protected fun viewReply(vararg tabModules: ByteArray, cm: ByteArray? = null): ByteArray = proto {
        cm?.let { message(Viewunite.ViewReply.CM, it) }
        message(Viewunite.ViewReply.TAB) { tabModules.forEach { message(Viewunite.Tab.TAB_MODULE, it) } }
    }

    protected fun introductionReply(vararg modules: ByteArray, cm: ByteArray? = null): ByteArray =
        viewReply(tabModule(Viewunite.TabType.TAB_INTRODUCTION, *modules), cm = cm)

    protected fun relateCard(type: Long, id: Long, from: String? = null, cmStock: Boolean = false): ByteArray = proto {
        varint(Viewunite.RelateCard.RELATE_CARD_TYPE, type)
        message(Viewunite.RelateCard.BASIC_INFO) {
            varint(CARD_BASIC_INFO_ID, id)
            from?.let { string(Viewunite.CardBasicInfo.FROM, it) }
        }
        if (cmStock) message(Viewunite.RelateCard.CM_STOCK) { string(1, "type.googleapis.com/bilibili.ad.v1.SourceContentDto") }
    }

    protected fun relatesModule(vararg cards: ByteArray): ByteArray = module(relatedRecommend) {
        message(Viewunite.Module.RELATES) {
            cards.forEach { message(Viewunite.Relates.CARDS, it) }
            message(RELATES_CONFIG) { varint(1, 7) }
            message(RELATES_TAB) { string(2, "tab") }
        }
    }

    protected fun introductionModules(reply: ByteArray): List<ProtoMessage> =
        introductionTabs(ProtoMessage.parse(reply)).flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }

    protected fun moduleTypes(reply: ByteArray): List<Long?> = introductionModules(reply).map { it.varint(Viewunite.Module.TYPE) }

    protected fun moduleOf(reply: ByteArray, type: Long): ProtoMessage =
        introductionModules(reply).single { it.varint(Viewunite.Module.TYPE) == type }

    protected fun relatesIn(module: ProtoMessage): List<ProtoMessage> =
        module.message(Viewunite.Module.RELATES)!!.messages(Viewunite.Relates.CARDS)

    protected fun label(card: ProtoMessage): String {
        val info = card.message(Viewunite.RelateCard.BASIC_INFO)
        val id = info?.varint(CARD_BASIC_INFO_ID) ?: info?.string(CARD_BASIC_INFO_TRACK_ID)
        return "${card.varint(Viewunite.RelateCard.RELATE_CARD_TYPE)}:$id"
    }

    protected fun labels(cards: List<ProtoMessage>): List<String> = cards.map(::label)

    protected fun assertSameBytes(expected: List<ProtoMessage>, actual: List<ProtoMessage>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEachIndexed { index, (e, a) ->
            assertTrue("entry $index differs", e.toByteArray().contentEquals(a.toByteArray()))
        }
    }
}
