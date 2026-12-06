package com.bilibili.lib.homepage.mine;

import java.util.List;

public class MenuGroup {
    public List<Item> itemList;

    public MenuGroup() {}

    public MenuGroup(List<Item> itemList) {
        this.itemList = itemList;
    }

    public static class Item {
        public long id;
        public String title;
        public String uri;
        public int iconResId;
        public int visible;
        public boolean localDefault;
        public boolean localShow;

        public Item() {}

        public Item(String title, String uri) {
            this.title = title;
            this.uri = uri;
        }
    }
}
