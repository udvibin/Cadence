# R8 Full Mode aggressive shrinking + flattening for minimum APK size and fastest runtime
-repackageclasses 'c'
-allowaccessmodification

# Room discovers CadenceDatabase_Impl by reflective class name lookup
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.cadence.app.data.db.CadenceDatabase_Impl { <init>(); }
-dontwarn androidx.room.paging.**

# Strip verbose/debug logging, Kotlin null-check string literals, and Compose trace/source metadata in release
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
    public static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkFieldIsNotNull(java.lang.Object, java.lang.String);
}

-assumenosideeffects class androidx.compose.runtime.ComposerKt {
    public static void sourceInformation(androidx.compose.runtime.Composer, java.lang.String);
    public static void sourceInformationMarkerStart(androidx.compose.runtime.Composer, int, java.lang.String);
    public static void sourceInformationMarkerEnd(androidx.compose.runtime.Composer);
    public static void traceEventStart(int, int, int, java.lang.String);
    public static void traceEventEnd();
}
