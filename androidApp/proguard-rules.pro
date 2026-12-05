# alpha-video builds its WebMFrame objects from native code: the C++ player
# looks the class, its constructor and its getters up by name and aborts the
# whole process with "JNI DETECTED ERROR IN APPLICATION: mid == null" when R8
# has removed one of them. Nothing in these packages may be renamed or stripped.
-keep class dev.mediacache.alphavideo.** { *; }
-keep class dev.mediacache.rangesource.** { *; }

# Native methods are resolved by name inside libalphavideo.so and libtdjson, so
# renaming them detaches the Java signature from the library that implements it.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Release crash reports are otherwise unreadable: obfuscated frames without a
# line number say nothing about where the app broke.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
