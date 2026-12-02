# Regeln übernommen aus dem NewPipe-Projekt (bewährt mit NewPipe Extractor)
-dontobfuscate

-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keep class org.mozilla.javascript.* { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.javascript.engine.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-dontwarn org.mozilla.javascript.tools.**
-keep class javax.script.** { *; }
-dontwarn javax.script.**
-keep class jdk.dynalink.** { *; }
-dontwarn jdk.dynalink.**

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.**

-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
}

-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}

# kotlinx.serialization
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class de.hutube.tv.**$$serializer { *; }
-keepclassmembers class de.hutube.tv.** {
    *** Companion;
}
-keepclasseswithmembers class de.hutube.tv.** {
    kotlinx.serialization.KSerializer serializer(...);
}
