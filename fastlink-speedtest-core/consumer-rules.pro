# Keep public API
-keep class com.speedtest.sdk.SpeedTestClient { *; }
-keep class com.speedtest.sdk.SpeedTestConfig { *; }
-keep class com.speedtest.sdk.SpeedTestState { *; }
-keep class com.speedtest.sdk.SpeedTestState$* { *; }
-keep class com.speedtest.sdk.SpeedTestResult { *; }
-keep class com.speedtest.sdk.model.PingStats { *; }
-keep class com.speedtest.sdk.model.PhaseResult { *; }

# Keep serialization
-keepclassmembers class com.speedtest.sdk.model.TestFile { *; }

# OkHttp/Okio ship their own R8 rules in their jars; do not keep them here,
# otherwise every consumer app loses OkHttp shrinking.
