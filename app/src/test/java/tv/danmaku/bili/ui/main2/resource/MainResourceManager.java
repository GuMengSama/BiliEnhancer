package tv.danmaku.bili.ui.main2.resource;

import java.util.ArrayList;
import java.util.List;

/** Test stub matching the host class name and signature. */
public final class MainResourceManager {
    public static final class Tab {
        public String uri;

        public Tab(String uri) {
            this.uri = uri;
        }

        public String getUri() {
            return uri;
        }
    }

    public static List<?> d(int source, List<?> tabs) {
        return tabs == null ? new ArrayList<>() : new ArrayList<>(tabs);
    }
}
