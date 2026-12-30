-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute BiliEnhancerUi

# The binder is fed to XposedServiceHelper by reflection (NPatch local mode).
-keep class io.github.libxposed.service.** { *; }
-dontwarn io.github.libxposed.**
