# Keep Room, Glance, and manifest-referenced components intact under R8 Full Mode
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class com.cadence.app.data.db.** { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
-keep class * implements androidx.glance.appwidget.action.ActionCallback { *; }
-keep class com.cadence.app.service.** { *; }
-keep class com.cadence.app.widget.** { *; }
-dontwarn androidx.room.paging.**

# Strip verbose & debug logging in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
