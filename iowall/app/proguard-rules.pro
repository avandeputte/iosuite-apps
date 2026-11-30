# The app reads JSON by hand (org.json) and keeps no reflection of its own.
-keep class net.iothing.iowall.AdminReceiver
# The wake word's models run through LiteRT, whose Java side is called from native code.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**
