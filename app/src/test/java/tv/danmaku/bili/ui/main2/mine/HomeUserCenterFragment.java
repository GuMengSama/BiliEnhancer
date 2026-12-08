package tv.danmaku.bili.ui.main2.mine;

import android.content.Context;
import android.view.View;
import com.bilibili.lib.homepage.mine.MenuGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import tv.danmaku.bili.ui.main2.api.AccountMine;

public class HomeUserCenterFragment {
    public static final class FakeAdapter {
        public int notifyCount = 0;

        public void notifyDataSetChanged() {
            notifyCount++;
        }
    }

    public Context context;
    public View view;
    public List<MenuGroup> sections = new ArrayList<>();
    public final List<String> registeredUris = new ArrayList<>();
    public final FakeAdapter adapter = new FakeAdapter();

    public Context getContext() {
        return context;
    }

    public View getView() {
        return view;
    }

    public void Uf(AccountMine accountMine) {
        if (accountMine != null && accountMine.sectionListV2 != null && !accountMine.sectionListV2.isEmpty()) {
            sections = accountMine.sectionListV2;
            boolean hasPreference = false;
            MenuGroup lastGroup = null;
            for (MenuGroup group : sections) {
                if (group.itemList != null) {
                    lastGroup = group;
                    for (MenuGroup.Item item : group.itemList) {
                        if ("activity://main/preference".equals(item.uri)) {
                            hasPreference = true;
                        }
                    }
                }
            }
            if (!hasPreference && lastGroup != null) {
                lastGroup.itemList.add(new MenuGroup.Item("设置", "activity://main/preference"));
            }
            return;
        }
        sections = new ArrayList<>(Arrays.asList(
            new MenuGroup(new ArrayList<>(Arrays.asList(
                new MenuGroup.Item("历史记录", "activity://history")
            ))),
            new MenuGroup(new ArrayList<>(Arrays.asList(
                new MenuGroup.Item("联系客服", "activity://help"),
                new MenuGroup.Item("设置", "activity://main/preference")
            )))
        ));
    }

    public void Wf(MenuGroup.Item item, boolean show) {
        if (show && item != null && item.uri != null) {
            registeredUris.add(item.uri);
        }
    }
}
