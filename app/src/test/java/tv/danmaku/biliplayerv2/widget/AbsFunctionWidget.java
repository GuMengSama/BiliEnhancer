package tv.danmaku.biliplayerv2.widget;

/** The base of every function widget in the host: onWidgetShow is what the sponsor-skip hook watches. */
public abstract class AbsFunctionWidget {
    public int shown;

    public void onWidgetShow() {
        shown++;
    }
}
