package tv.danmaku.bili.ui.main2.api;

import com.bilibili.lib.homepage.mine.MenuGroup;
import java.util.List;

public class AccountMine {
    public List<MenuGroup> sectionListV2;

    public AccountMine() {}

    public AccountMine(List<MenuGroup> sectionListV2) {
        this.sectionListV2 = sectionListV2;
    }
}
