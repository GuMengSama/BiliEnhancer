package io.github.bilienhancer.core

import io.github.bilienhancer.core.Playerunite.AnyMessage
import io.github.bilienhancer.core.Playerunite.PlayArc
import io.github.bilienhancer.core.Playerunite.PlayViewUniteReply
import io.github.bilienhancer.core.Playerunite.PlayViewUniteReq
import io.github.bilienhancer.core.Playerunite.VideoVod
import io.github.bilienhancer.core.Viewunite.IntroductionTab
import io.github.bilienhancer.core.Viewunite.Module
import io.github.bilienhancer.core.Viewunite.OgvData
import io.github.bilienhancer.core.Viewunite.OgvRights
import io.github.bilienhancer.core.Viewunite.OgvUserStatus
import io.github.bilienhancer.core.Viewunite.Rights
import io.github.bilienhancer.core.Viewunite.SectionData
import io.github.bilienhancer.core.Viewunite.SectionsReply
import io.github.bilienhancer.core.Viewunite.ViewEpisode
import io.github.bilienhancer.core.Viewunite.ViewPgcAny
import io.github.bilienhancer.core.Viewunite.ViewReply
import org.json.JSONObject
import java.lang.reflect.Modifier

/** `AuthCode` of the app's offline library. The codes between are about membership and purchases, and stand. */
private const val AUTH_PASS = 0
private const val AUTH_AREA_LIMITED = 13

private fun ProtoMessage.allow(rights: Int, download: Int) {
    if (!has(rights)) addMessage(rights, ByteArray(0))
    message(rights)?.setVarint(download, 1)
}

private fun allowEpisodes(sections: List<ProtoMessage>) = sections.flatMap { it.messages(SectionData.EPISODES) }
    .forEach { it.allow(ViewEpisode.RIGHTS, Rights.ALLOW_DOWNLOAD) }

/** The season's right lights the 缓存 button, and each episode's puts it in the list to pick from. */
private fun allowSeason(bytes: ByteArray): ByteArray = ProtoMessage.edit(bytes) { reply ->
    val supplement = reply.message(ViewReply.SUPPLEMENT)
    if (supplement?.string(AnyMessage.TYPE_URL)?.endsWith("ViewPgcAny") != true) return@edit
    supplement.message(AnyMessage.VALUE)?.message(ViewPgcAny.OGV_DATA)?.allow(OgvData.RIGHTS, OgvRights.ALLOW_DOWNLOAD)
    allowEpisodes(introductionTabs(reply).flatMap { it.messages(IntroductionTab.MODULES) }.mapNotNull { it.message(Module.SECTION_DATA) })
}

/**
 * The 缓存 sheet turns non-members away by the labels of the page, before it asks for a stream. In a season of another region
 * the parse server decides instead. Only that sheet reads `pay`, which opens the episodes and the qualities alike.
 */
private fun allowRestrictedSeason(bytes: ByteArray): ByteArray = ProtoMessage.edit(bytes) { reply ->
    val season = reply.message(ViewReply.SUPPLEMENT)?.takeIf { it.string(AnyMessage.TYPE_URL)?.endsWith("ViewPgcAny") == true }
        ?.message(AnyMessage.VALUE)?.message(ViewPgcAny.OGV_DATA) ?: return@edit
    if (!RegionUnlock.isRestricted(season.varint(OgvData.SEASON_ID) ?: 0)) return@edit
    if (!season.has(OgvData.USER_STATUS)) season.addMessage(OgvData.USER_STATUS, ByteArray(0))
    season.message(OgvData.USER_STATUS)?.setVarint(OgvUserStatus.PAY, 1)
    season.message(OgvData.RIGHTS)?.remove(OgvRights.ONLY_VIP_DOWNLOAD)
    season.remove(OgvData.CACHE_AUTH_CONFIG)
}

/**
 * Bilibili refuses to have some episodes downloaded that it plays. Asked again as a player it gives the same streams, or, of an
 * episode for members, only a preview, which must not be saved as the episode.
 */
private fun askAsPlayer(request: ByteArray): Exchange? {
    val message = ProtoMessage.parse(request)
    val vod = message.message(PlayViewUniteReq.VOD) ?: return null
    if ((vod.varint(VideoVod.DOWNLOAD) ?: 0) == 0L) return null
    return Exchange(request) { code, send ->
        if (code != DOWNLOAD_REFUSED) return@Exchange null
        vod.remove(VideoVod.DOWNLOAD)
        val reply = send(message.toByteArray())?.takeIf { playsEpisode(ProtoMessage.parse(it)) }
        Trail.note(Features.BANGUMI_CACHE, if (reply == null) EventCode.CACHE_NOT_PLAYED else EventCode.CACHE_PLAYED)
        reply
    }
}

private fun playsEpisode(reply: ProtoMessage): Boolean =
    reply.message(PlayViewUniteReply.SUPPLEMENT)?.string(AnyMessage.TYPE_URL)?.endsWith("PGCAnyModel") == true &&
        reply.message(PlayViewUniteReply.PLAY_ARC)?.bool(PlayArc.IS_PREVIEW) != true && RegionPlay.plays(reply)

private const val TASK_GROUP = "video.biz.offline.base.infra.download.TaskGroup"
private const val VIDEO = "video.biz.offline.base.model.entity.OfflineVideoEntity"

/**
 * Finds the reason not to download a members-only quality, before the download asks for its streams. It knows an episode by
 * its quality and the account alone, so here too the servers decide.
 */
internal val MEMBER_CHECK = MethodRef(TASK_GROUP, "b", listOf(TASK_GROUP))

/** Whether [taskGroup] downloads an episode. Its fields, and those of the [video] in it, have R8 names, and the types do not. */
internal fun downloadsEpisode(taskGroup: Any, video: String = VIDEO): Boolean = taskGroup.fieldValues()
    .filter { it.javaClass.name == video }
    .flatMap { it.fieldValues() }
    .any { it is Enum<*> && it.declaringJavaClass.name == "$video\$BizType" && it.name == "OGV" }

internal fun Any.fieldValues(): List<Any> = javaClass.declaredFields.filterNot { Modifier.isStatic(it.modifiers) || it.type.isPrimitive }
    .mapNotNull { it.isAccessible = true; it.get(this) }

private fun allowSections(bytes: ByteArray): ByteArray =
    ProtoMessage.edit(bytes) { allowEpisodes(it.messages(SectionsReply.SECTIONS)) }

/** The app checks cached episodes again when it lists them, and refuses to play those whose code is not [AUTH_PASS]. */
private fun passAreaLimited(result: JSONObject) =
    result.optJSONArray("ep_qn_check_list").objects().filter { it.optInt("code") == AUTH_AREA_LIMITED }.forEach { it.put("code", AUTH_PASS) }

internal val bangumiCache = Feature(
    key = Features.BANGUMI_CACHE,
    title = "解锁番剧缓存",
    summary = "地区受限的番剧还需开启「番剧地区解锁」",
    category = Category.PLAYER,
    topic = Topic.PLAYER_DOWNLOAD,
    defaultOn = false,
    subprocesses = setOf(Contract.DOWNLOAD_PROCESS),
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/View", edit = ::allowSeason),
        // After [RegionView], which notes the season.
        Rule.Moss("${Viewunite.SERVICE}/View", needs = Features.REGION_UNLOCK, edit = ::allowRestrictedSeason),
        Rule.Moss(Viewunite.SECTIONS_FOR_CACHE, needs = Features.REGION_UNLOCK, prepare = RegionView::prepareSections) { it },
        Rule.Moss(Viewunite.SECTIONS_FOR_CACHE, edit = ::allowSections),
        // Before a parse server is asked.
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", prepare = ::askAsPlayer) { it },
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", needs = Features.REGION_UNLOCK, prepare = RegionPlay::prepareDownload) { it },
        Rule.Method(MEMBER_CHECK, optional = true, needs = Features.REGION_UNLOCK) { call ->
            val group = call.args[0]
            if (group != null && call.returnType.simpleName == "DownloadException" && downloadsEpisode(group)) Outcome.Return(null) else Outcome.Proceed
        },
        Rule.Kx("video.biz.offline.base.infra.auth.EpAuthResult", edit = ::passAreaLimited),
    ),
)
