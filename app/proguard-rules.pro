# ShadowCore release shrinking.
#
# Phase 1 has no reflection except OkHttp's platform detection and Tink's
# protobuf-lite keyset, so the default optimize rules cover almost everything.
# These keeps document the two exceptions explicitly.

# OkHttp / Okio optional platform hooks.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Tink's keyset serialization uses protobuf-lite generated classes.
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# The miner library is loaded by name and binds its natives by class and method
# name, so renaming either would make System.loadLibrary() succeed and every
# native call fail.
-keep class com.corejbh.shadowcore.miner.NativeMiner { *; }
-keepclasseswithmembernames class com.corejbh.shadowcore.miner.NativeMiner {
    native <methods>;
}
