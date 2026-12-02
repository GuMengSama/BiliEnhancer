-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Loaded by name from META-INF/xposed/java_init.list.
-keep class io.github.bilipure.hook.BiliPureModule { <init>(); }

# Named in the manifest. The module app creates it from the host dex to load the UI program.
-keep class io.github.bilipure.app.UiComponentFactory { <init>(); }
