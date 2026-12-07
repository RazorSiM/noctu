# Noctu Release R8 Rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# kotlinx.serialization
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class wtf.raz.noctu.kosync.**$$serializer { *; }
-keepclassmembers class wtf.raz.noctu.kosync.** {
    *** Companion;
}

# OkHttp optional TLS providers not bundled on Android
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**

# Jsoup
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
