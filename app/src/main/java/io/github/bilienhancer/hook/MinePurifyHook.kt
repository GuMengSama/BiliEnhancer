package io.github.bilienhancer.hook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.core.graphics.createBitmap
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineBlockGroup
import io.github.bilienhancer.core.MineGroupAdapter
import io.github.bilienhancer.core.MineIcons
import io.github.bilienhancer.core.MinePurifier
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotGroup
import io.github.bilienhancer.core.MineSnapshotItem
import io.github.bilienhancer.core.MineTargets
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.minePurifySetting
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hides Mine-page blocks from a copy of the host's menu, publishes that copy for the visual editor, and rebuilds
 * the page when the config changes. The host objects are only rewritten from the saved copy, so turning the feature
 * off puts the original rows back.
 */
class MinePurifyHook(
    private val config: Config,
    private val router: Router,
    private val log: Logger,
    private val snapshotSender: MineSnapshotSender? = null,
    private val viewOf: (Any) -> View? = { fragment -> fragmentView(fragment) },
    private val findViewByName: (View, String) -> View? = { view, name -> namedView(view, name) },
    private val postOnView: (View, Runnable) -> Boolean = { view, runnable -> view.post(runnable) },
    private val now: () -> Long = System::currentTimeMillis,
    private val replaySections: ((Any, Any?) -> Unit)? = null,
    private val iconSender: MineIconSender? = null,
    private val postMain: (Runnable) -> Unit = { task -> mainHandler.post(task) },
    private val decode: (ByteArray) -> Bitmap? = { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size) },
    private val capture: (View) -> Bitmap? = { view -> drawn(view) },
    private val samePicture: (Bitmap, Bitmap) -> Boolean = { a, b -> a.sameAs(b) },
) : MineEditorSource {
    private var ufMethod: Method? = null
    private var sectionListV2Field: Field? = null
    private var liveTipField: Field? = null
    private var showCreativeField: Field? = null
    private var showVideoupField: Field? = null
    private var answerField: Field? = null
    private var topEntrancesField: Field? = null
    private var itemListField: Field? = null
    private var groupTitleField: Field? = null
    private var styleField: Field? = null
    private var moduleTypeField: Field? = null
    private var gwTypeField: Field? = null
    private var upTitleField: Field? = null
    private var beUpTitleField: Field? = null
    private var tipTitleField: Field? = null
    private var buttonField: Field? = null
    private var buttonTextField: Field? = null
    private var idField: Field? = null
    private var itemTitleField: Field? = null
    private var uriField: Field? = null
    private var iconField: Field? = null
    private var iconResIdField: Field? = null

    /** The host drawable of each `local:` key seen in the last snapshot. */
    private val localIcons = HashMap<String, Int>()
    @Volatile private var latest: MineSnapshot? = null
    @Volatile private var iconRequests: Map<String, MineIconRequest> = emptyMap()
    private val rawHolds = ArrayList<RawHold>()
    private var offlineRaw: RawMineData? = null
    private val naturalVisibility: MutableMap<View, Int> = Collections.synchronizedMap(WeakHashMap())
    private val guardedRoots: MutableSet<View> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))
    private val enforcing = AtomicBoolean()
    private val layoutListener = View.OnLayoutChangeListener { changed, _, _, _, _, _, _, _, _ ->
        if (!enforcing.compareAndSet(false, true)) return@OnLayoutChangeListener
        try {
            rehide(changed)
        } catch (t: Throwable) {
            log.warn("mine purify: could not keep a fixed view hidden", t)
        } finally {
            enforcing.set(false)
        }
    }
    private val listening = AtomicBoolean()
    private var replaying = false
    private var sawUpdate = false
    private var fragmentRef: WeakReference<Any>? = null
    private var accountMineRef: WeakReference<Any>? = null

    fun start() {
        if (!listening.compareAndSet(false, true)) return
        config.subscribe { onConfigChanged() }
    }

    fun bind(target: Any, classLoader: ClassLoader) {
        val method = target as? Method ?: return
        method.isAccessible = true
        ufMethod = method
        try {
            val mine = classLoader.load(SettingsPoints.ACCOUNT_MINE)
            sectionListV2Field = mine.optionalField("sectionListV2")
            liveTipField = mine.optionalField("liveTip")
            showCreativeField = mine.optionalField("showCreative")
            showVideoupField = mine.optionalField("showVideoup")
            answerField = mine.optionalField("answer")
            topEntrancesField = mine.optionalField("topEntrances")
            val menu = classLoader.load(SettingsPoints.MENU_GROUP)
            itemListField = menu.optionalField("itemList")
            groupTitleField = menu.optionalField("title")
            styleField = menu.optionalField("style")
            moduleTypeField = menu.optionalField("moduleType")
            gwTypeField = menu.optionalField("gwType")
            upTitleField = menu.optionalField("upTitle")
            beUpTitleField = menu.optionalField("beUpTitle")
            tipTitleField = menu.optionalField("tipTitle")
            buttonField = menu.optionalField("button")
            buttonTextField = buttonField?.type?.optionalField("text") ?: mineButtonText(classLoader)
            val item = classLoader.load(SettingsPoints.MENU_ITEM)
            idField = item.optionalField("id")
            itemTitleField = item.optionalField("title")
            uriField = item.optionalField("uri")
            iconField = item.optionalField("icon")
            iconResIdField = item.optionalField("iconResId")
        } catch (t: Throwable) {
            log.warn("mine purify: could not bind mine classes", t)
        }
    }

    /** Saves the host payload, publishes it, then hides or restores rows. False when the menu was left as the host sent it. */
    fun beforeSectionsUpdate(fragment: Any?, accountMine: Any?): Boolean {
        remember(fragment, accountMine)
        try {
            if (quizWithdrawn(accountMine)) forgetWithdrawn(fragment, MineBlock.ANSWER)
            if (themeWithdrawn(accountMine)) forgetWithdrawn(fragment, MineBlock.THEME_ENTRANCE)
        } catch (t: Throwable) {
            log.warn("mine purify: could not read the top bar's entries", t)
        }
        if (accountMine == null) return false
        return try {
            val raw = resolveRaw(accountMine) ?: return false
            publishSnapshot(fragment, accountMine, raw)
            rewrite(accountMine, raw)
        } catch (t: Throwable) {
            router.fail(Features.MINE_PURIFY, t)
            storedRaw(accountMine)?.let { raw ->
                try {
                    restore(accountMine, raw)
                } catch (restoreError: Throwable) {
                    log.warn("mine purify: could not restore", restoreError)
                }
            }
            false
        }
    }

    /**
     * Hides the offline menu when [offlineGroups] is the list the host built itself, then applies fixed views.
     * A hit is recorded only when purification actually changed the page or is holding a fixed view hidden.
     */
    fun afterSectionsUpdate(fragment: Any?, dataActed: Boolean, offlineGroups: List<Any>? = null) {
        val offlineActed = if (offlineGroups == null) {
            false
        } else {
            try {
                applyOffline(offlineGroups)
            } catch (t: Throwable) {
                router.fail(Features.MINE_PURIFY, t)
                false
            }
        }
        val fixed = try {
            applyFixedViews(fragment)
        } catch (t: Throwable) {
            log.warn("mine purify: could not update fixed views", t)
            FixedEffect(changed = false, holding = false)
        }
        if (router.live(Features.MINE_PURIFY) && (dataActed || offlineActed || fixed.changed || fixed.holding)) {
            try {
                router.decide(SettingsPoints.MINE_SECTIONS_UPDATE, Call(emptyList(), java.lang.Void.TYPE))
            } catch (t: Throwable) {
                log.warn("mine purify: could not record a hit", t)
            }
        }
    }

    private fun remember(fragment: Any?, accountMine: Any?) {
        sawUpdate = true
        fragmentRef = fragment?.let { WeakReference(it) }
        accountMineRef = if (accountMine == null) null else WeakReference(accountMine)
    }

    private fun onConfigChanged() {
        val fragment = fragmentRef?.get() ?: return
        val root = try {
            viewOf(fragment)
        } catch (_: Throwable) {
            null
        }
        if (root != null) {
            try {
                val reload = Runnable { replay(fragment) }
                if (!postOnView(root, reload)) postMain(reload)
            } catch (t: Throwable) {
                log.warn("mine purify: could not post reload", t)
                replay(fragment)
            }
        } else {
            replay(fragment)
        }
    }

    private fun replay(fragment: Any) {
        if (replaying) return
        replaying = true
        try {
            try {
                applyFixedViews(fragment)
            } catch (t: Throwable) {
                log.warn("mine purify: could not update fixed views", t)
            }
            if (ufMethod != null && sawUpdate && contextOf(fragment) != null) {
                try {
                    val accountMine = accountMineRef?.get()
                    replaySections?.invoke(fragment, accountMine) ?: ufMethod?.invoke(fragment, accountMine)
                } catch (t: Throwable) {
                    log.warn("mine purify: live reload failed", t)
                }
            }
        } finally {
            replaying = false
        }
    }

    private fun resolveRaw(accountMine: Any): RawMineData? {
        val groups = readGroups(accountMine) ?: return null
        // A later pass sees the groups we kept, which are a subset of the saved copy (empty when every one was dropped).
        storedRaw(accountMine)?.let { stored ->
            if (groups.isEmpty() || groups.all { group -> stored.groups.any { it.group === group } }) return stored
        }
        if (groups.isEmpty()) return null
        val data = RawMineData(groups.map { RawGroup(it, copyItems(it)) }, liveTipField?.get(accountMine))
        saveRaw(accountMine, data)
        return data
    }

    private fun readGroups(accountMine: Any): List<Any>? {
        val value = sectionListV2Field?.get(accountMine) as? List<*> ?: return null
        if (value.any { it == null }) return null
        @Suppress("UNCHECKED_CAST")
        return value as List<Any>
    }

    private fun storedRaw(accountMine: Any): RawMineData? {
        synchronized(rawHolds) {
            rawHolds.removeAll { !it.alive() }
            return rawHolds.firstOrNull { it.matches(accountMine) }?.data
        }
    }

    private fun saveRaw(accountMine: Any, data: RawMineData) {
        synchronized(rawHolds) {
            rawHolds.removeAll { !it.alive() || it.matches(accountMine) }
            if (rawHolds.size >= MAX_RAW) rawHolds.removeAt(0)
            rawHolds.add(RawHold(accountMine, data))
        }
    }

    /** The group's rows, without the entry this module inserts. Null when the group has no list (a banner). */
    private fun copyItems(group: Any): List<Any>? {
        val live = itemListField?.get(group) as? List<*> ?: return null
        val copy = ArrayList<Any>(live.size)
        for (item in live) {
            if (item == null) continue
            if (readString(uriField, item).trim() == SettingsPoints.MINE_ENTRY_URI) continue
            copy.add(item)
        }
        return copy
    }

    private fun publishSnapshot(fragment: Any?, accountMine: Any, raw: RawMineData) {
        try {
            val root = rootOf(fragment)
            val snapshot = snapshotOf(root, accountMine, raw)
            latest = snapshot
            snapshotSender?.send(snapshot)
            publishIcons(root, snapshot)
        } catch (t: Throwable) {
            log.warn("mine snapshot: could not capture", t)
        }
    }

    private fun rootOf(fragment: Any?): View? =
        if (fragment == null) null else try {
            viewOf(fragment)
        } catch (_: Throwable) {
            null
        }

    /**
     * Remembers how to load every icon of [snapshot] for the editor, and hands the ones the module app still lacks to
     * the icon sender, which sends each key once while the page shows it. A top-bar button is drawn on every refresh and
     * sent again when it looks different from last time, as the theme button does after a switch to night mode.
     */
    private fun publishIcons(root: View?, snapshot: MineSnapshot) {
        val known = LinkedHashMap<String, MineIconRequest>()
        iconSender?.retain(MineIcons.keysOf(snapshot))
        for (block in snapshot.topBar) {
            val key = MineIcons.topKey(block)
            val drawn = root?.let { pictureOf(it, block) }
            val request = if (drawn == null) {
                MineIconRequest.Kept(key).takeIf { iconSender?.cached(key) != null }
            } else {
                val before = pictures.put(block, drawn)
                if (before != null && !samePicture(before, drawn)) iconSender?.forget(key)
                MineIconRequest.Picture(key, drawn)
            }
            if (request != null) known[key] = request
        }
        for (item in snapshot.groups.flatMap { it.items }) {
            val key = item.icon
            when {
                key.isEmpty() -> Unit
                MineIcons.isLocal(key) -> localIcons[key]?.let { known[key] = MineIconRequest.Resource(key, it) }
                else -> known[key] = MineIconRequest.Remote(key)
            }
        }
        iconRequests = known
        val sender = iconSender ?: return
        val requests = known.values.filter { sender.needs(it.key) }
        if (requests.isNotEmpty()) sender.send(requests)
    }

    override fun snapshot(): MineSnapshot? = latest

    override fun stored(onReady: (MineSnapshot?) -> Unit) {
        latest?.let { postMain(Runnable { onReady(it) }); return }
        val sender = snapshotSender
        if (sender == null) {
            postMain(Runnable { onReady(null) })
            return
        }
        sender.stored { page -> postMain(Runnable { onReady(page) }) }
    }

    override fun icon(key: String, onReady: (Bitmap?) -> Unit) {
        val sender = iconSender
        if (sender == null) {
            postMain(Runnable { onReady(null) })
            return
        }
        val request = iconRequests[key] ?: MineIconRequest.Stored(key, orFetch = MineIcons.isRemote(key))
        sender.bytes(key, request) { bytes ->
            val bitmap = try {
                bytes?.let(decode)
            } catch (t: Throwable) {
                log.warn("mine icon: could not decode $key", t)
                null
            }
            postMain(Runnable { onReady(bitmap) })
        }
    }

    /** The last picture drawn of each top-bar button, to tell when one changed. Main thread only. */
    private val pictures = HashMap<MineBlock, Bitmap>()

    /** Blocks whose button could not be drawn, so a failure that repeats on every refresh is logged once. */
    private val drawFailed: MutableSet<MineBlock> = Collections.synchronizedSet(HashSet())

    /** A top-bar button drawn as it shows now, or null while it is hidden or not laid out. Runs on the main thread. */
    private fun pictureOf(root: View, block: MineBlock): Bitmap? {
        val name = block.viewIdName ?: return null
        return try {
            val view = findViewByName(root, name) ?: return null
            if (view.visibility != View.VISIBLE) return null
            capture(view)
        } catch (t: Throwable) {
            if (drawFailed.add(block)) log.warn("mine icon: could not draw ${block.id}", t)
            null
        }
    }

    private fun snapshotOf(root: View?, accountMine: Any, raw: RawMineData): MineSnapshot {
        localIcons.clear()
        return MineSnapshot(
            topBar = topBar(root),
            hasVipBanner = hasVipBanner(root),
            hasLiveTip = liveTipPresent(raw.liveTip),
            groups = withSettingIcon(root, snapshotGroups(accountMine, raw)),
            capturedAt = now().coerceAtLeast(0L),
        )
    }

    /** The host draws 设置 and BiliEnhancer's entry with its setting drawable; protected rows without an icon get that one. */
    private fun withSettingIcon(root: View?, groups: List<MineSnapshotGroup>): List<MineSnapshotGroup> {
        val resId = try {
            root?.context?.mineEntryIconId() ?: 0
        } catch (_: Throwable) {
            0
        }
        if (resId == 0) return groups
        return groups.map { group ->
            group.copy(
                items = group.items.map { item ->
                    if (!item.protected || item.icon.isNotEmpty() || item.id == 0L) {
                        item
                    } else {
                        val key = MineIcons.localKey(item.id)
                        localIcons[key] = resId
                        item.copy(icon = key)
                    }
                },
            )
        }
    }

    private fun topBar(root: View?): List<MineBlock> {
        if (root == null) return listOf(MineBlock.CAST, MineBlock.SCAN, MineBlock.THEME, MineBlock.DARK_MODE)
        return MineBlock.entries.filter { block ->
            block.group == MineBlockGroup.TOP_BAR && naturallyShown(root, block)
        }
    }

    private fun hasVipBanner(root: View?): Boolean {
        if (root == null) return true
        return naturallyShown(root, MineBlock.VIP_BANNER)
    }

    private fun naturallyShown(root: View, block: MineBlock): Boolean {
        val name = block.viewIdName ?: return false
        val view = try {
            findViewByName(root, name)
        } catch (_: Throwable) {
            null
        } ?: return false
        val current = view.visibility
        val natural = synchronized(naturalVisibility) {
            if (current != View.GONE && view in naturalVisibility) {
                naturalVisibility[view] = current
                current
            } else {
                naturalVisibility[view] ?: current
            }
        }
        return natural == View.VISIBLE
    }

    private fun liveTipPresent(tip: Any?): Boolean {
        if (tip == null) return false
        val method = tip.javaClass.methods.firstOrNull { it.name == "isValid" && it.parameterCount == 0 } ?: return true
        return try {
            method.invoke(tip) as? Boolean ?: true
        } catch (_: Throwable) {
            true
        }
    }

    private fun snapshotGroups(accountMine: Any, raw: RawMineData): List<MineSnapshotGroup> {
        val creative = readIntOrNull(showCreativeField, accountMine)
        val upload = readIntOrNull(showVideoupField, accountMine)
        val mapped = ArrayList<MineSnapshotGroup>(raw.groups.size)
        for (rawGroup in raw.groups) {
            val group = rawGroup.group
            val module = readInt(moduleTypeField, group)
            val style = readInt(styleField, group)
            val gw = readInt(gwTypeField, group)
            val title = readString(groupTitleField, group)
            if (module == MinePurifier.MODULE_CREATOR) {
                if (creative == 0 && upload == 0) continue
                if (creative == 0 && upload == 1) {
                    mapped += MineSnapshotGroup(
                        title = title,
                        style = style,
                        moduleType = module,
                        gwType = gw,
                        bannerTitle = readString(beUpTitleField, group),
                        bannerSubtitle = readString(tipTitleField, group),
                        buttonText = buttonText(group),
                    )
                } else {
                    val upTitle = readString(upTitleField, group)
                    mapped += MineSnapshotGroup(
                        title = upTitle.ifBlank { title },
                        style = style,
                        moduleType = module,
                        gwType = gw,
                        buttonText = buttonText(group),
                        items = snapshotItems(rawGroup),
                    )
                }
                continue
            }
            mapped += MineSnapshotGroup(
                title = title,
                style = style,
                moduleType = module,
                gwType = gw,
                items = snapshotItems(rawGroup),
            )
        }
        return withProtectedTail(mapped)
    }

    private fun snapshotItems(rawGroup: RawGroup): List<MineSnapshotItem> =
        rawGroup.items.orEmpty().map { item ->
            val uri = readString(uriField, item)
            val id = readLong(item)
            val iconResId = readIntOrNull(iconResIdField, item) ?: 0
            val icon = MineIcons.itemKey(readString(iconField, item), iconResId, id)
            if (MineIcons.isLocal(icon)) localIcons[icon] = iconResId
            MineSnapshotItem(
                id = id,
                title = readString(itemTitleField, item),
                uri = uri,
                protected = MineTargets.isProtectedUri(uri),
                icon = icon,
            )
        }

    private fun withProtectedTail(groups: List<MineSnapshotGroup>): List<MineSnapshotGroup> {
        if (groups.isEmpty()) return groups
        val hasEntry = groups.any { group -> group.items.any { it.uri.trim() == SettingsPoints.MINE_ENTRY_URI } }
        val hasPreference = groups.any { group -> group.items.any { it.uri.trim() == SettingsPoints.MINE_PREFERENCE_URI } }
        if (hasEntry && hasPreference) return groups
        val index = anchorIndex(groups)
        val items = groups[index].items.toMutableList()
        if (!hasEntry) {
            val entry = MineSnapshotItem(SettingsPoints.MINE_ENTRY_ID, ENTRY_TITLE, SettingsPoints.MINE_ENTRY_URI, protected = true)
            val preferenceAt = items.indexOfFirst { it.uri.trim() == SettingsPoints.MINE_PREFERENCE_URI }
            if (preferenceAt >= 0) items.add(preferenceAt, entry) else items.add(entry)
        }
        if (!hasPreference) {
            items.add(MineSnapshotItem(PREFERENCE_ID, PREFERENCE_TITLE, SettingsPoints.MINE_PREFERENCE_URI, protected = true))
        }
        return groups.toMutableList().also { it[index] = groups[index].copy(items = items) }
    }

    private fun anchorIndex(groups: List<MineSnapshotGroup>): Int {
        val preference = groups.indexOfFirst { group -> group.items.any { it.uri.trim() == SettingsPoints.MINE_PREFERENCE_URI } }
        if (preference >= 0) return preference
        val ordinary = groups.indices.filter { index ->
            val group = groups[index]
            group.moduleType != MinePurifier.MODULE_CREATOR &&
                group.moduleType != MinePurifier.MODULE_NOTICE &&
                group.gwType != MinePurifier.GW_COMPOSE
        }
        return ordinary.lastOrNull() ?: groups.lastIndex
    }

    private fun rewrite(accountMine: Any, raw: RawMineData): Boolean {
        if (!router.live(Features.MINE_PURIFY)) {
            restore(accountMine, raw)
            return false
        }
        val hidden = MineTargets.parse(minePurifySetting.value)
        val creatorBanner = readIntOrNull(showCreativeField, accountMine) == 0 && readIntOrNull(showVideoupField, accountMine) == 1
        val result = MinePurifier.filterGroups(adapter(raw, creatorBanner), raw.groups.map { it.group }, hidden)
        sectionListV2Field?.set(accountMine, ArrayList(result.groups))
        val hideTip = MineBlock.LIVE_TIP.token in hidden && raw.liveTip != null
        if (liveTipField != null) liveTipField?.set(accountMine, if (hideTip) null else raw.liveTip)
        return result.changed || hideTip
    }

    private fun restore(accountMine: Any, raw: RawMineData) {
        for (group in raw.groups) {
            if (group.items != null) writeItems(group.group, group.items)
        }
        sectionListV2Field?.set(accountMine, ArrayList(raw.groups.map { it.group }))
        liveTipField?.set(accountMine, raw.liveTip)
    }

    private fun applyOffline(groups: List<Any>): Boolean {
        if (groups.isEmpty()) return false
        val raw = resolveOffline(groups)
        return try {
            if (!router.live(Features.MINE_PURIFY)) {
                restoreOffline(groups, raw)
                false
            } else {
                val hidden = MineTargets.parse(minePurifySetting.value)
                val result = MinePurifier.filterGroups(adapter(raw), raw.groups.map { it.group }, hidden)
                replaceGroups(groups, result.groups)
                result.changed
            }
        } catch (t: Throwable) {
            router.fail(Features.MINE_PURIFY, t)
            try {
                restoreOffline(groups, raw)
            } catch (restoreError: Throwable) {
                log.warn("mine purify: could not restore offline menu", restoreError)
            }
            false
        }
    }

    private fun resolveOffline(groups: List<Any>): RawMineData {
        val stored = offlineRaw
        if (stored != null && (groups.isEmpty() || groups.all { group -> stored.groups.any { it.group === group } })) return stored
        return RawMineData(groups.map { RawGroup(it, copyItems(it)) }, null).also { offlineRaw = it }
    }

    private fun restoreOffline(groups: List<Any>, raw: RawMineData) {
        for (group in raw.groups) {
            if (group.items != null) writeItems(group.group, group.items)
        }
        replaceGroups(groups, raw.groups.map { it.group })
    }

    private fun replaceGroups(groups: List<Any>, next: List<Any>) {
        @Suppress("UNCHECKED_CAST")
        val mutable = groups as? MutableList<Any> ?: return
        mutable.clear()
        mutable.addAll(next)
    }

    private fun adapter(raw: RawMineData, creatorBanner: Boolean = false): MineGroupAdapter<Any, Any> {
        val items = IdentityHashMap<Any, List<Any>?>()
        for (group in raw.groups) items[group.group] = group.items
        return object : MineGroupAdapter<Any, Any> {
            override fun itemsOf(group: Any): List<Any>? = if (group in items) items[group] else null

            override fun setItems(group: Any, items: List<Any>) = writeItems(group, items)

            override fun uriOf(item: Any): String? = uriField?.let { readString(it, item) }

            override fun idOf(item: Any): Long = readLong(item)

            override fun moduleTypeOf(group: Any): Int = readInt(moduleTypeField, group)

            override fun gwTypeOf(group: Any): Int = readInt(gwTypeField, group)

            override fun isCreatorBanner(group: Any): Boolean =
                moduleTypeOf(group) == MinePurifier.MODULE_CREATOR && (creatorBanner || itemsOf(group).isNullOrEmpty())
        }
    }

    private fun writeItems(group: Any, items: List<Any>) {
        itemListField?.set(group, ArrayList(items))
    }

    private fun applyFixedViews(fragment: Any?): FixedEffect {
        if (fragment == null) return FixedEffect(changed = false, holding = false)
        val root = viewOf(fragment) ?: return FixedEffect(changed = false, holding = false)
        ensureGuard(root)
        return enforce(root, restore = true)
    }

    /**
     * Bilibili takes a button away by setting it GONE, which nothing can see while the button is already held GONE. Once the
     * page data no longer has [block], unhiding must not bring it back. A button Bilibili shows again is seen by [enforce].
     */
    private fun forgetWithdrawn(fragment: Any?, block: MineBlock) {
        val root = fragment?.let(viewOf) ?: return
        val view = findViewByName(root, block.viewIdName ?: return) ?: return
        synchronized(naturalVisibility) { if (view in naturalVisibility) naturalVisibility[view] = View.GONE }
    }

    private fun quizWithdrawn(accountMine: Any?): Boolean {
        val field = answerField ?: return false
        val quiz = accountMine?.let(field::get) ?: return true
        return quiz.javaClass.optionalField("activityAnswer")?.get(quiz) != null
    }

    /** Bilibili shows the button only for a `theme` entry with a link. */
    private fun themeWithdrawn(accountMine: Any?): Boolean {
        val field = topEntrancesField ?: return false
        val entries = accountMine?.let(field::get) as? List<*> ?: return true
        return entries.filterNotNull().none { entry ->
            readString(entry.javaClass.optionalField("type"), entry) == "theme" && readString(entry.javaClass.optionalField("uri"), entry).isNotEmpty()
        }
    }

    private fun rehide(root: View) {
        if (enforce(root, restore = false).changed) refreshFixedSnapshot(root)
    }

    private fun refreshFixedSnapshot(root: View) {
        val previous = latest ?: return
        val nextTopBar = topBar(root)
        val nextVip = hasVipBanner(root)
        if (nextTopBar == previous.topBar && nextVip == previous.hasVipBanner) return
        val updated = previous.copy(
            topBar = nextTopBar,
            hasVipBanner = nextVip,
            capturedAt = now().coerceAtLeast(0L),
        )
        latest = updated
        snapshotSender?.send(updated)
        publishIcons(root, updated)
    }

    private fun enforce(root: View, restore: Boolean): FixedEffect {
        val hide = router.live(Features.MINE_PURIFY)
        val hidden = if (hide) MineTargets.parse(minePurifySetting.value) else emptySet()
        var changed = false
        var holding = false
        for (block in MineBlock.entries) {
            val name = block.viewIdName ?: continue
            val view = try {
                findViewByName(root, name)
            } catch (_: Throwable) {
                null
            } ?: continue
            val shouldHide = hide && block.token in hidden
            if (shouldHide) {
                val current = view.visibility
                synchronized(naturalVisibility) {
                    if (view !in naturalVisibility || current != View.GONE) naturalVisibility[view] = current
                }
                holding = true
                if (current != View.GONE) {
                    view.visibility = View.GONE
                    changed = true
                }
            } else if (restore) {
                val previous = synchronized(naturalVisibility) { naturalVisibility.remove(view) }
                if (previous != null) view.visibility = previous
            }
        }
        return FixedEffect(changed, holding)
    }

    private fun ensureGuard(root: View) {
        val added = synchronized(guardedRoots) { guardedRoots.add(root) }
        if (!added) return
        root.addOnLayoutChangeListener(layoutListener)
    }

    private fun buttonText(group: Any): String {
        val button = buttonField?.get(group) ?: return ""
        return readString(buttonTextField, button)
    }

    private fun readString(field: Field?, target: Any): String {
        if (field == null) return ""
        return field.get(target) as? String ?: ""
    }

    private fun readInt(field: Field?, target: Any): Int = readIntOrNull(field, target) ?: 0

    private fun readIntOrNull(field: Field?, target: Any): Int? {
        if (field == null) return null
        return (field.get(target) as? Number)?.toInt()
    }

    private fun readLong(item: Any): Long {
        val field = idField ?: return 0L
        return (field.get(item) as? Number)?.toLong() ?: 0L
    }

    private fun contextOf(fragment: Any): Context? {
        val context = try {
            fragment.javaClass.getMethod("getContext").invoke(fragment) as? Context
        } catch (_: Throwable) {
            null
        }
        if (context != null) return context
        return try {
            fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Context
        } catch (_: Throwable) {
            null
        }
    }

    private fun mineButtonText(classLoader: ClassLoader): Field? =
        try {
            classLoader.load("${SettingsPoints.MENU_GROUP}\$MineButton").optionalField("text")
        } catch (_: Throwable) {
            null
        }

    private fun Class<*>.optionalField(name: String): Field? =
        try {
            getField(name)
        } catch (_: Throwable) {
            null
        }

    private class RawGroup(val group: Any, val items: List<Any>?)

    private class RawMineData(val groups: List<RawGroup>, val liveTip: Any?)

    private class RawHold(referent: Any, val data: RawMineData) {
        private val ref = WeakReference(referent)

        fun matches(key: Any): Boolean = ref.get() === key

        fun alive(): Boolean = ref.get() != null
    }

    private class FixedEffect(val changed: Boolean, val holding: Boolean)

    private companion object {
        const val MAX_RAW = 8
        val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
        const val ENTRY_TITLE = "BiliEnhancer"
        const val PREFERENCE_TITLE = "设置"
        const val PREFERENCE_ID = 10L

        fun fragmentView(fragment: Any): View? =
            try {
                fragment.javaClass.getMethod("getView").invoke(fragment) as? View
            } catch (_: Throwable) {
                null
            }

        /** [view] drawn as it shows now, or null before it has a size. */
        fun drawn(view: View): Bitmap? {
            if (view.width <= 0 || view.height <= 0) return null
            val bitmap = createBitmap(view.width, view.height)
            view.draw(Canvas(bitmap))
            return bitmap
        }

        fun namedView(view: View, name: String): View? {
            val id = view.resources.hostResourceId(name, "id", view.context?.packageName)
            if (id == 0) return null
            return view.findViewById(id)
        }
    }
}
