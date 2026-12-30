package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Logger
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * The entries as a group of their own at the end of the new page's 更多 panel, which Bilibili draws from a list of
 * groups of items. R8 renames the classes of that list, so they are found by what they hold.
 */
internal class NewPageMenu(private val log: Logger, private val entries: List<DescLinkEntry>) {
    fun addTo(menu: Any) {
        val shown = entries.filter { it.isEnabled() }
        if (shown.isEmpty()) return
        try {
            val panel = PanelState.of(menu) ?: return
            val groups = panel.groups
            val shape = GroupShape.of(groups) ?: return
            if (groups.any { group -> shape.items(group).any { entryOf(it) != null } }) return
            panel.groups = groups + shape.group(shown.map { shape.item(KEY + it.label, it.label, it.icon) })
        } catch (t: Throwable) {
            log.warn("video entries: the More panel has another shape", t)
        }
    }

    fun open(click: Any, item: Any): Boolean {
        val entry = entryOf(item) ?: return false
        val menu = click.javaClass.publicMethod("getBoundReceiver").invoke(click)!!
        val activity = unwrapActivity(PageVertex(menu.javaClass).context(menu))
        close(menu)
        if (activity != null && entry.isEnabled()) entry.onClick(activity)
        return true
    }

    /** The key is an item's first field. */
    private fun entryOf(item: Any): DescLinkEntry? {
        val key = item.javaClass.instanceFields().first().get(item) as? String ?: return null
        return if (key.startsWith(KEY)) entries.firstOrNull { KEY + it.label == key } else null
    }

    /** The menu's only interface with a single method, without arguments or answer, closes the panel. */
    private fun close(menu: Any) {
        val close = menu.javaClass.interfaces.mapNotNull { it.methods.singleOrNull() }
            .singleOrNull { it.parameterCount == 0 && it.returnType == Void.TYPE }
        close?.invoke(menu)
    }

    /** The Compose state holding the panel's groups in an object of their own. */
    private class PanelState(private val state: Any, private val setter: Method, private val panel: Any, private val list: Field) {
        var groups: List<Any>
            @Suppress("UNCHECKED_CAST")
            get() = list.get(panel) as List<Any>
            set(value) {
                val filled = panel.javaClass.declaredConstructor(List::class.java).newInstance(value)
                setter.invoke(state, filled)
            }

        companion object {
            fun of(menu: Any): PanelState? = menu.javaClass.instanceFields().firstNotNullOfOrNull { field ->
                if (field.type.name != "androidx.compose.runtime.MutableState") return@firstNotNullOfOrNull null
                val state = field.get(menu)!!
                val panel = field.type.publicMethod("getValue").invoke(state) ?: return@firstNotNullOfOrNull null
                val list = panel.javaClass.instanceFields().singleOrNull()?.takeIf { it.type == List::class.java }
                if (list == null) null else PanelState(state, field.type.publicMethod("setValue", Any::class.java), panel, list)
            }
        }
    }

    /** How Bilibili builds a group and an item, learnt from the ones it filled in. */
    private class GroupShape(private val group: Class<*>, item: Class<*>) {
        private val loader = group.classLoader!!
        private val itemsOf = group.instanceFields().single { it.type == List::class.java }
        private val groupStyle = group.instanceFields().single { it.type != List::class.java }.type
        private val newGroup = group.declaredConstructor(groupStyle, List::class.java)

        /** The constructor takes the fields in their order. */
        private val fields = item.instanceFields()
        private val newItem: Constructor<*> = item.declaredConstructor(*fields.map { it.type }.toTypedArray())

        fun items(group: Any): List<Any> {
            @Suppress("UNCHECKED_CAST")
            return itemsOf.get(group) as List<Any>
        }

        fun group(items: List<Any>): Any = newGroup.newInstance(constant(groupStyle, "GROUP_STYLE_DEFAULT"), items)

        /** An item with an arrow, as Bilibili makes its own local ones. */
        fun item(key: String, title: String, icon: String): Any {
            val texts = ArrayDeque(listOf(key, title, icon))
            val flags = ArrayDeque(FLAGS)
            val args = fields.map { field ->
                val type = field.type
                when {
                    type == String::class.java -> texts.removeFirstOrNull().orEmpty()
                    type == Boolean::class.javaPrimitiveType -> flags.removeFirst()
                    type == Int::class.javaPrimitiveType -> -1
                    type == Long::class.javaPrimitiveType -> 0L
                    type == Map::class.java -> emptyMap<Any, Any>()
                    type == List::class.java -> emptyList<Any>()
                    type == Set::class.java -> emptySet<Any>()
                    type.isEnum -> type.enumConstants!!.first { (it as Enum<*>).name == "InApp" }
                    type.simpleName == "KSettingItemType" -> constant(type, "SETTING_NONE")
                    type.simpleName == "KSettingItemStyle" -> constant(type, "SETTING_STYLE_MORE")
                    else -> null
                }
            }
            return newItem.newInstance(*args.toTypedArray())
        }

        private fun constant(type: Class<*>, name: String): Any = loader.load("${type.name}\$$name").getField("INSTANCE").get(null)!!

        companion object {
            /** disabled, grayed, report exposure, need login, title help icon, end icon, checked, switch enabled */
            private val FLAGS = listOf(false, false, false, false, false, true, false, true)

            fun of(groups: List<Any>): GroupShape? = groups.firstNotNullOfOrNull { group ->
                val items = group.javaClass.instanceFields().single { it.type == List::class.java }.get(group) as List<*>
                items.firstOrNull()?.let { GroupShape(group.javaClass, it.javaClass) }
            }
        }
    }

    private companion object {
        const val KEY = "bilienhancer-"
    }
}
