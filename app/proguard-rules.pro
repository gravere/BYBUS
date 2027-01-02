# Add project specific ProGuard rules here.
# VirtualApp/native/hidden APIs use string names and reflective fields. Shrink UI/dependencies,
# preserving the entire container boundary and bridge signatures.
-keep class com.lody.** { *; }
-keep class com.xdja.** { *; }
-keep class mirror.** { *; }
-keep class android.** { *; }
# IContentProvider is supplied by Android, never packaged from the compile-only stub module.
-dontwarn android.content.IContentProvider
# Explicit hidden overrides must retain their descriptors even if container keep rules change.
-keep class com.lody.virtual.client.hook.providers.RoutedContentResolver { *; }
-keep class com.google.** { *; }
# These four compile-only bridge types are supplied by the guest game's classloader.
# Packaging a second GMS Task implementation in the host breaks Firebase C++ bridging.
-dontwarn com.google.android.gms.tasks.OnCanceledListener
-dontwarn com.google.android.gms.tasks.OnFailureListener
-dontwarn com.google.android.gms.tasks.OnSuccessListener
-dontwarn com.google.android.gms.tasks.Task
-keep class org.lsposed.** { *; }
-keep class com.example.limbuszhcn.LauncherViewModel { public <init>(android.app.Application); }
-keep class com.example.limbuszhcn.migration.RootResourceMain { public static void main(java.lang.String[]); }
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
# apksig constructs annotated key and certificate structures reflectively.
# Keep the model, its field annotations and constructors in minified builds.
-keep @interface com.android.apksig.internal.asn1.Asn1Class { *; }
-keep @interface com.android.apksig.internal.asn1.Asn1Field { *; }
-keep @com.android.apksig.internal.asn1.Asn1Class class * { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
-keep class ** implements java.io.Serializable { *; }

# AALC YAML is decoded with SafeConstructor into maps/lists only; Android does not
# expose the desktop JavaBeans introspection API used by SnakeYAML's bean mapper.
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.FeatureDescriptor
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
-dontwarn com.github.luben.zstd.ZstdInputStream
# Commons Compress optionally references Zstd. ModStore rejects ZIP method 93
# before asking the library to instantiate a decoder; no Zstd native library ships.
