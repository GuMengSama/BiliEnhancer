package io.github.bilienhancer.core

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * The private ID of a contributor to the SponsorBlock database. Nothing else proves who one is there, so whoever has the ID is
 * that contributor. The servers show others a hash of it, the public ID.
 */
object PrivateId {
    private const val SHORTEST = 4

    /** With their default settings the servers take no segments from a shorter ID, and drop its votes without a word. */
    private const val TRUSTED_FROM = 30
    private const val NEW_LENGTH = 36
    private const val HASHES = 5000
    private val LOOKS_LIKE_ONE = Regex("[A-Za-z0-9_-]{$TRUSTED_FROM,}")
    private val used: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val LETTERS = ('0'..'9') + ('a'..'z') + ('A'..'Z')

    const val WEAK_NOTE = "私人 ID 不足 $TRUSTED_FROM 位时，服务器一般不收提交的片段，投的票也不算数。看统计和改用户名不受影响。"
    const val SECRET_NOTE = "谁有这串 ID，谁就能用你的身份提交和投票。自己存一份，别发给别人。"
    const val IMPORT_NOTE = "在别处用过空降助手（比如浏览器插件）的话，填那边的私人 ID，贡献就都记在同一个账号上。最少 $SHORTEST 位，中间不能有空格。"
    const val CHANGE_NOTE = "以前的片段和投票会留在旧 ID 名下，换了之后就管不了它们了。想换回来只能靠旧 ID，先把它存好。"

    const val EXPOSED_NOTE = "里面像是有私人 ID，不能公开"
    const val COPIED_NOTE = "私人 ID 已复制，找个安全的地方存好"

    fun random(): String {
        val dice = SecureRandom()
        return String(CharArray(NEW_LENGTH) { LETTERS[dice.nextInt(LETTERS.size)] })
    }

    /** What keeps [id] from being a private ID, said to the person who typed it. Null when nothing does. */
    fun fault(id: String): String? = when {
        id.any { it.isWhitespace() || it.isISOControl() } -> "中间有空格或看不见的字符"
        id.length < SHORTEST -> "太短了，最少 $SHORTEST 位"
        else -> null
    }

    /** Remembers [id] for [isIn]. A former one still opens its account, and the clipboard may hold it. */
    fun remember(id: String) {
        if (id.isNotEmpty()) used += id
    }

    /** Whether [text] gives away an ID that this process has used, or anything that looks like a strong one. */
    fun isIn(text: String): Boolean = LOOKS_LIKE_ONE.containsMatchIn(text) || used.any(text::contains)

    /** Whether the servers ignore most of what [id] does. */
    fun isWeak(id: String): Boolean = id.length < TRUSTED_FROM

    /** The public ID of [id]. Takes tens of milliseconds on a phone. */
    fun publicId(id: String): String = generateSequence(id, SponsorBlock::sha256Hex).elementAt(HASHES)
}
