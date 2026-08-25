# Keep Gson Models
-keepclassmembers class ir.infohh.gpslogger.model.** { *; }
-keep class ir.infohh.gpslogger.model.** { *; }

# Keep OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }

# Keep Location Services
-keep class com.google.android.gms.location.** { *; }