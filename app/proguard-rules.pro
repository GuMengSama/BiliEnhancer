-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Loaded by name from META-INF/xposed/java_init.list.
-keep class io.github.bilipure.hook.BiliPureModule { <init>(); }

# The binder is fed to XposedServiceHelper by reflection (NPatch local mode).
-keep class io.github.libxposed.service.** { *; }
-dontwarn io.github.libxposed.**
