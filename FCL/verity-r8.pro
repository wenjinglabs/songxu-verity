# The starter loads this APK independently and names its entry points in its own manifest.
-keep class com.tungsten.fcl.FCLApp { *; }
-keep class com.tungsten.** extends android.app.Activity { public <init>(); }
-keep class ** extends android.app.Service { public <init>(); }
-keep class ** extends android.content.ContentProvider { public <init>(); }
-keep class androidx.core.content.FileProvider { *; }
-keep class cn.songxu.download.PlayDownloads { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,Exceptions,SourceFile,LineNumberTable
# JNI looks up both Java callbacks and native entry points by their original names.
-keep class com.tungsten.fclauncher.** { *; }
-keep class com.tungsten.fcl.game.sdl.** { *; }
-keep class org.libsdl.** { *; }
-keep class org.lwjgl.** { *; }
-keep class com.mio.device.** { *; }
-keep class com.mio.flite.** { *; }
-keep class com.mio.touchcontroller.** { *; }
-keep class net.burningtnt.terracotta.** { *; }
-keepclasseswithmembers,includedescriptorclasses class * { native <methods>; }
-keepclassmembers,includedescriptorclasses class * { native <methods>; }
# Gson/FakeFX use Java field, enum and property names from existing saved data and game manifests.
-keep class com.tungsten.fclcore.** { *; }
-keep class com.tungsten.fcl.setting.** { *; }
-keep class com.tungsten.fcl.control.data.** { *; }
-keep class com.tungsten.fcllibrary.component.theme.** { *; }
-keep class com.mio.data.** { *; }
-keep class com.google.gson.reflect.TypeToken
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers class com.tungsten.** { <fields>; <init>(...); }
-keepclassmembers class com.mio.** { <fields>; <init>(...); }
-keepclassmembers enum com.tungsten.** { public static **[] values(); public static ** valueOf(java.lang.String); }
-keep class * implements com.google.gson.JsonSerializer { *; }
-keep class * implements com.google.gson.JsonDeserializer { *; }
-keep class * extends com.google.gson.TypeAdapter { *; }
-keep class top.fifthlight.touchcontroller.proxy.** { *; }
# SLF4J 1.7 explicitly catches the absent optional binder and falls back to its NOP logger.
-dontwarn org.slf4j.impl.StaticLoggerBinder

-keep class com.tungsten.fcl.terracotta.TerracottaNodeList$* { *; }

-keep interface cn.songxu.pages.PageProgram { *; }
