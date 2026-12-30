-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute BiliEnhancerHost

# Loaded by name from META-INF/xposed/java_init.list.
-keep class io.github.bilienhancer.hook.BiliEnhancerModule { <init>(); }

# Named in the manifest. The module app creates it from the host dex to load the UI program.
-keep class io.github.bilienhancer.app.UiComponentFactory { <init>(); }
