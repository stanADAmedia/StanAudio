# JNI entry points are looked up by class and method name from native code:
# keep every engine class that declares native methods, with its name and those methods.
-keepclasseswithmembernames,includedescriptorclasses class com.stanaudio.engine.** {
    native <methods>;
}
