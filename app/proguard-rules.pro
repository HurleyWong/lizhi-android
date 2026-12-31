# Aggressive R8 optimization & APK slimming for release builds
-optimizationpasses 3
-repackageclasses 'o'
-allowaccessmodification

# Strip verbose/debug/info logs from release bytecode
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Strip Kotlin parameter / expression null-check string assertions in release DEX
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
    public static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkFieldIsNotNull(java.lang.Object, java.lang.String);
}

# Keep Android entry points & app widget providers intact
-keep public class io.github.hurleywong.lizhi.LizhiApp
-keep public class io.github.hurleywong.lizhi.MainActivity
-keep public class io.github.hurleywong.lizhi.PlayerService
-keep public class io.github.hurleywong.lizhi.VinylSmallWidgetProvider
-keep public class io.github.hurleywong.lizhi.VinylMediumWidgetProvider
-keep public class io.github.hurleywong.lizhi.VinylLargeWidgetProvider
-keep public class io.github.hurleywong.lizhi.VinylWidgetActionReceiver
