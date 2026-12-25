package io.github.bilienhancer.fakehost;

import androidx.compose.runtime.MutableState;
import java.util.List;
import java.util.Map;

/** The new page's menu: a state of groups of items, with R8's names. */
public class FakeMenu {
    public final Object a = new Object();
    public final MutableState<Object> r;

    public FakeMenu(MutableState<Object> state) {
        r = state;
    }

    public static class Panel {
        public final List<Object> a;

        public Panel(List<Object> groups) {
            a = groups;
        }
    }

    public static class Group {
        public final KGroupStyle a;
        public final List<Object> b;

        public Group(KGroupStyle style, List<Object> items) {
            a = style;
            b = items;
        }
    }

    public static class Item {
        public final String a;
        public final KSettingItemType b;
        public final KSettingItemStyle c;
        public final String d;
        public final String e;
        public final boolean f;
        public final Map<String, String> g;
        public final int h;
        public final Badge i;

        public Item(String key, KSettingItemType type, KSettingItemStyle style, String title, String icon, boolean disabled,
                    Map<String, String> report, int selected, Badge badge) {
            a = key;
            b = type;
            c = style;
            d = title;
            e = icon;
            f = disabled;
            g = report;
            h = selected;
            i = badge;
        }
    }

    public static class Badge {
    }

    public static class KGroupStyle {
        public static final class GROUP_STYLE_DEFAULT extends KGroupStyle {
            public static final GROUP_STYLE_DEFAULT INSTANCE = new GROUP_STYLE_DEFAULT();
        }
    }

    public static class KSettingItemType {
        public static final class SETTING_NONE extends KSettingItemType {
            public static final SETTING_NONE INSTANCE = new SETTING_NONE();
        }
    }

    public static class KSettingItemStyle {
        public static final class SETTING_STYLE_MORE extends KSettingItemStyle {
            public static final SETTING_STYLE_MORE INSTANCE = new SETTING_STYLE_MORE();
        }
    }
}
