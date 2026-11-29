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

# The wallet engine has the same contract, and one more reason to pin it: the 37
# JNI symbols in libshadowcore_wallet.so are spelled
# Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeXxx. R8 renames classes
# and members in a release build, and a renamed class finds no symbol: the
# guarded loader would then report "not loaded" and the WALLET tab would fall
# back to the simulation while both .so files sit in the APK. The default
# shrinker rules keep native *method* names; this keeps the class name and the
# object instance too, so the loader and the entry point survive as well.
-keep class com.corejbh.shadowcore.wallet.NativeWallet { *; }
-keepclasseswithmembernames class com.corejbh.shadowcore.wallet.NativeWallet {
    native <methods>;
}
