package tv.danmaku.bili.ui.main2.api;

import com.bilibili.lib.homepage.mine.MenuGroup;
import java.util.List;

public class AccountMine {
    public List<MenuGroup> sectionListV2;
    public Object liveTip;
    public int showCreative;
    public int showVideoup;
    public Answer answer;

    public AccountMine() {}

    public AccountMine(List<MenuGroup> sectionListV2) {
        this.sectionListV2 = sectionListV2;
    }

    public static class Answer {
        public Object activityAnswer;
    }
}
