package com.bilibili.lib.homepage.mine;

import java.util.List;

public class MenuGroup {
    public List<Item> itemList;
    public String title;
    public int style;
    public int moduleType;
    public int gwType;
    public String upTitle;
    public String beUpTitle;
    public String tipTitle;
    public MineButton button;

    public MenuGroup() {}

    public MenuGroup(List<Item> itemList) {
        this.itemList = itemList;
    }

    public static class MineButton {
        public String text;

        public MineButton() {}

        public MineButton(String text) {
            this.text = text;
        }
    }

    public static class Item {
        public long id;
        public String title;
        public String uri;
        public String icon;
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
