# Screens are saved and restored by class name (Navigation 3), so routes keep theirs and their serializers.
-keep,allowobfuscation @interface kotlinx.serialization.Serializable
-keepnames class * implements androidx.navigation3.runtime.NavKey
-keepclassmembers class * implements androidx.navigation3.runtime.NavKey {
    *** Companion;
    public static final ** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# The speech engine's native code finds these classes and their fields by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
