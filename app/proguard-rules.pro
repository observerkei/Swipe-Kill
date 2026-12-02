# Keep LSPosed entry point and metadata
-keep class com.observerkei.swipekill.hook.HookEntry { *; }
-keep class * extends io.github.libxposed.api.XposedModule { *; }

# Keep META-INF/xposed
-keepattributes *
-keep class **.R$* { *; }
