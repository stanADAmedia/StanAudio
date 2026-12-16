# JNI entry points are looked up by class and method name from native code:
# keep every engine class that declares native methods, with its name and those methods.
-keepclasseswithmembernames,includedescriptorclasses class com.stanaudio.engine.** {
    native <methods>;
}

# Native code calls ExportProgress.onProgress(F)Z by name.
-keep interface com.stanaudio.engine.export.ExportProgress { *; }
-keep class * implements com.stanaudio.engine.export.ExportProgress { boolean onProgress(float); }
