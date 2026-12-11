# Native code finds these by name (JNI FindClass/GetFieldID/GetMethodID): never rename or strip them.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Our own code stays readable in crash traces; the size win comes from libraries.
-keep class com.voicetwin.** { *; }
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# kotlinx.serialization (model manifest, pack.json)
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class * { kotlinx.serialization.KSerializer serializer(...); }

# Apache Commons Compress (pack zips/tars) references optional codecs we do not ship.
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
