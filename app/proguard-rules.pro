# LYRIX release shrinking rules (R8). Shrinking and optimising are on for release builds.
# Most libraries (Media3, Room, WorkManager, Coil, DataStore, OkHttp, kotlinx-serialization,
# Compose) ship their own rules inside their packages; only what they can't know is listed here.

# Names are kept (no renaming): crash traces copied with "Copy app info" stay readable, and
# nothing that is looked up by name can break. Unused code is still removed and optimised.
-dontobfuscate

## NewPipeExtractor (YouTube). Rules from its README and the NewPipe app.
# "3 days ago" parsing: the pattern class for each language is loaded by name.
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
# The JavaScript engine that runs YouTube's player code to unlock stream links.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.javascript.engine.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn java.beans.**
# YouTube requests built with protobuf (playlist pages, continuations, search filters): protobuf
# finds each message's fields by NAME at run time ("browseId_"), so they must keep their names.
# Without this every YouTube playlist (Trending, albums, mixes) failed in the release build.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
# Date-text helpers used by the extractor.
-keep class org.ocpsoft.prettytime.i18n.Resources* { *; }

## Our own audio processors and data sources are created in code (not by name), so R8 sees them.
## Launcher aliases and their icons are referenced from the manifest, which is always kept.

## kotlinx-serialization: keep the generated serializers of our @Serializable classes
## (backup files, settings, saved queue, update manifest).
-keepclassmembers @kotlinx.serialization.Serializable class com.aura.music.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.aura.music.**$$serializer { *; }

## OkHttp optional platform helpers that don't exist on Android.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
