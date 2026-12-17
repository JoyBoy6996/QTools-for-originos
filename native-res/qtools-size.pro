# First shrinking pass: remove unused dependency classes without obfuscating or optimizing
# bytecode. The shell process, Shizuku user services and RN/JNI enter Java by name.
-dontobfuscate
-dontoptimize
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions

# Entire QTools namespace is intentionally retained, including generated AIDL, private
# engine providers, manifest components, app_process entry and service constructors.
-keep class com.qtools.** { *; }
-keep class com.qtools.QToolsDaemonMain { public static void main(java.lang.String[]); }
-keep class com.qtools.DaemonActivationService { public <init>(android.content.Context); }

# Shizuku / hidden API reflection and ADB user-service loading.
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }

# Keep the existing APK parsing/rewriting/signing engines intact.
-keep class com.reandroid.** { *; }
-keep class com.android.apksig.** { *; }

# Conservative first pass for React Native's Java/native interface and linked view managers.
# Library consumer rules are still applied. Do not strip their native methods or annotations.
-keep class com.facebook.react.** { *; }
-keep class com.facebook.jni.** { *; }
-keep class com.facebook.hermes.** { *; }
-keep class com.facebook.soloader.** { *; }
-keep class com.facebook.yoga.** { *; }
-keep class com.horcrux.svg.** { *; }
-keep class com.swmansion.rnscreens.** { *; }
-keep class com.th3rdwave.safeareacontext.** { *; }
-keepclasseswithmembers,includedescriptorclasses class * {
    native <methods>;
}

# Conscrypt 2.5.3 keeps compatibility adapters for pre-KitKat/KitKat platform
# SSL internals. QTools runs on modern Android and uses the modern adapter;
# these two legacy framework classes are not in the current Android SDK stubs.
# Keep Conscrypt enabled; suppress only the two unavailable legacy class refs.
-dontwarn com.android.org.conscrypt.SSLParametersImpl
-dontwarn org.apache.harmony.xnet.provider.jsse.SSLParametersImpl
