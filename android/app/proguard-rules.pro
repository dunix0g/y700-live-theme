# Preserve line numbers for readable stacktraces
-keepattributes SourceFile,LineNumberTable

# Keep Android entrypoints explicitly alongside aapt2-generated manifest rules
-keep class local.y700.livetheme.service.** { *; }
-keep class local.y700.livetheme.ui.SwitcherActivity
-keep class local.y700.livetheme.ui.QuickSwitchTileService
