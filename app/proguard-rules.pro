-dontwarn android.app.AndroidAppHelper
-dontwarn java.lang.reflect.AnnotatedType
-dontwarn de.robv.android.xposed.**

-keep enum * { *; }

-keep class org.luckypray.dexkit.** { *; }
-keep class androidx.compose.material.icons.** { *; }
-keep class androidx.compose.material3.R$* { *; }
-keep class androidx.compose.ui.R$* { *; }
-keep class androidx.navigation.** { *; }
-keep class rex.insta.enhancer.** { *; }
-keep class kotlin.reflect.jvm.internal.ReflectionFactoryImpl { *; }
-keep class kotlin.reflect.jvm.internal.** { *; }
-keep class androidx.core.content.res.ResourcesCompat { *; }

-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

-keep class android.support.annotation.** { *; }
-dontwarn android.support.annotation.**
