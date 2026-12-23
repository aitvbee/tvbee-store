# kotlinx.serialization: keep generated serializers
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.xingxuan.tv.data.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.xingxuan.tv.data.**$$serializer { *; }

# Crash stacks keep line numbers; build/outputs/mapping/release/mapping.txt (kept per version in dist/ by
# tools/release.sh) turns the obfuscated names back in the U-APM console.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 友盟+ SDK（官方集成文档要求的混淆规则）
-keep class com.umeng.** { *; }
-keep class com.uc.** { *; }
-keep class com.efs.** { *; }
-keep interface com.efs.** { *; }
-keep class org.repackage.** { *; }
-keep class com.uyumao.** { *; }
-keepclassmembers class * { public <init>(org.json.JSONObject); }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep public class com.xingxuan.tv.R$* { public static final int *; }

# Keep Compose SavedState Parcelable holder class name stable across releases.
-keep class androidx.compose.ui.platform.ParcelableMapHolder { *; }
