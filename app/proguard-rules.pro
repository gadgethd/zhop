# Zhop R8 rules.
#
# Keep file/line metadata so a stack trace from a release build is still
# actionable; the source file name itself is not sensitive.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# kotlinx.serialization: generated serializers are looked up through the
# companion and the reified serializer() helper.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.hermesgadget.zhop.**$$serializer { *; }
-keepclassmembers class io.github.hermesgadget.zhop.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.hermesgadget.zhop.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp probes optional TLS providers at runtime; they are not packaged.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Widget receivers, their configuration activity and the tile service are
# manifest entry points; keep them explicit so a manifest merge cannot strip
# the classes R8 would otherwise consider unused.
-keep class io.github.hermesgadget.zhop.widget.**Receiver { *; }
-keep class io.github.hermesgadget.zhop.widget.**ConfigureActivity { *; }
-keep class io.github.hermesgadget.zhop.service.ZhopTileService { *; }
