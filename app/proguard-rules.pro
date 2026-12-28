# Sektor R8 / ProGuard rules

# Keep native method declarations and their descriptor classes
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Keep JNI entry points & callback objects invoked from libsektor_native.so
-keep class com.awan.sektor.engine.NativeBridge { *; }
-keep class com.awan.sektor.engine.NativeBlockCallback { *; }
-keep class com.awan.sektor.engine.NativeIsoSource { *; }
-keep class com.awan.sektor.engine.NativeFsListCallback { *; }
-keep class com.awan.sektor.engine.NativeFsStreamCallback { *; }
-keep class com.awan.sektor.engine.UsbFsEntry { *; }
-keep class com.awan.sektor.engine.UsbDirListing { *; }

# Keep enum values()/valueOf() used in SharedPreferences & Intent parsing
-keepclassmembers enum com.awan.sektor.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve readable stack traces (deobfuscate with mapping.txt)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Strip verbose/debug/info log calls in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
