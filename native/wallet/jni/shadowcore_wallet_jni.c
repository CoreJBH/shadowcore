/*
 * ShadowCore — NativeWallet JNI bridge (PoC)
 *
 * Thin C shim between Kotlin (com.corejbh.shadowcore.wallet.NativeWallet) and the
 * monero_c C API (libwallet2_api_c.so, SONAME "libwallet2_api_c.so").
 *
 * Written in plain C on purpose:
 *   - no libc++_shared.so dependency (the engine already static-links libc++)
 *   - the only DT_NEEDED entries are libwallet2_api_c.so + liblog/libdl/libm/libc
 *
 * Threading: the shim keeps no mutable state. All calls on one wallet handle must be
 * serialised by the caller (one Kotlin Mutex around every native call, as agreed in the
 * Phase 2 design). Expensive calls (create/recover/createTransaction/refresh) block and
 * belong on Dispatchers.IO.
 *
 * Strings returned by the C API are allocated with new char[]; they are freed with
 * MONERO_free(). Every helper below does that before returning to Kotlin.
 *
 * A PendingTransaction is the exception: it is a C++ object, so it is released by
 * MONERO_Wallet_disposeTransaction (wallet + pending) and never with MONERO_free.
 * That one function is not exported by the prebuilt engine; the shim supplies it
 * from monero_wallet2_api_c_dispose.cpp, which is compiled with this file.
 */

#include <jni.h>
#include <string.h>
#include <stdlib.h>
#include <stdint.h>
#include <android/log.h>

#include "monero_wallet2_api_c.h"

#define LOG_TAG "ShadowWallet"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

/* NetworkType values as exported by the engine (read at runtime to stay ABI-safe). */
static int net_mainnet(void) { return MONERO_NetworkType_MAINNET; }

/* ---------------------------------------------------------------- helpers */

static char *jstr_dup(JNIEnv *env, jstring s)
{
    if (s == NULL) return NULL;
    const char *c = (*env)->GetStringUTFChars(env, s, NULL);
    if (c == NULL) return NULL;
    size_t n = strlen(c);
    char *out = (char *)malloc(n + 1);
    if (out) memcpy(out, c, n + 1);
    (*env)->ReleaseStringUTFChars(env, s, c);
    return out;
}

static const char *safe(const char *s) { return s ? s : ""; }

/* Copy a C API string into a Java string and free the native buffer. */
static jstring take_string(JNIEnv *env, const char *native)
{
    if (native == NULL) return NULL;
    jstring out = (*env)->NewStringUTF(env, native);
    MONERO_free((void *)native);
    return out;
}

/* ---------------------------------------------------------------- manager */

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeEngineInfo(JNIEnv *env, jobject thiz)
{
    (void)thiz;
    char buf[128];
    snprintf(buf, sizeof(buf), "monero_c wallet2_api_c, nettype MAINNET=%d TESTNET=%d",
             net_mainnet(), MONERO_NetworkType_TESTNET);
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeCreateManager(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    void *wm = MONERO_WalletManagerFactory_getWalletManager();
    LOGI("wallet manager = %p", wm);
    return (jlong)(intptr_t)wm;
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeManagerError(JNIEnv *env, jobject thiz, jlong wm)
{
    (void)thiz;
    if (wm == 0) return NULL;
    return take_string(env, MONERO_WalletManager_errorString((void *)(intptr_t)wm));
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeWalletExists(JNIEnv *env, jobject thiz,
                                                                  jlong wm, jstring path)
{
    (void)thiz;
    char *p = jstr_dup(env, path);
    jboolean r = JNI_FALSE;
    if (wm && p) r = MONERO_WalletManager_walletExists((void *)(intptr_t)wm, p) ? JNI_TRUE : JNI_FALSE;
    free(p);
    return r;
}

/* ---------------------------------------------------------------- lifecycle */

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeCreateWallet(JNIEnv *env, jobject thiz,
        jlong wm, jstring path, jstring password, jstring language, jint networkType)
{
    (void)thiz;
    char *p = jstr_dup(env, path);
    char *pw = jstr_dup(env, password);
    char *lang = jstr_dup(env, language);
    void *wallet = NULL;
    if (wm && p) {
        wallet = MONERO_WalletManager_createWallet((void *)(intptr_t)wm, p,
                                                   safe(pw), safe(lang), (int)networkType);
    }
    free(p); free(pw); free(lang);
    LOGI("createWallet -> %p", wallet);
    return (jlong)(intptr_t)wallet;
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeRecoverWallet(JNIEnv *env, jobject thiz,
        jlong wm, jstring path, jstring password, jstring mnemonic, jint networkType,
        jlong restoreHeight, jstring seedOffset)
{
    (void)thiz;
    char *p = jstr_dup(env, path);
    char *pw = jstr_dup(env, password);
    char *mn = jstr_dup(env, mnemonic);
    char *off = jstr_dup(env, seedOffset);
    void *wallet = NULL;
    if (wm && p && mn) {
        wallet = MONERO_WalletManager_recoveryWallet((void *)(intptr_t)wm, p, safe(pw), mn,
                                                     (int)networkType, (uint64_t)restoreHeight,
                                                     1 /* kdfRounds */, safe(off));
    }
    free(p); free(pw); free(mn); free(off);
    LOGI("recoverWallet(restoreHeight=%lld) -> %p", (long long)restoreHeight, wallet);
    return (jlong)(intptr_t)wallet;
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeOpenWallet(JNIEnv *env, jobject thiz,
        jlong wm, jstring path, jstring password, jint networkType)
{
    (void)thiz;
    char *p = jstr_dup(env, path);
    char *pw = jstr_dup(env, password);
    void *wallet = NULL;
    if (wm && p) {
        wallet = MONERO_WalletManager_openWallet((void *)(intptr_t)wm, p, safe(pw),
                                                 (int)networkType);
    }
    free(p); free(pw);
    LOGI("openWallet -> %p", wallet);
    return (jlong)(intptr_t)wallet;
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeCloseWallet(JNIEnv *env, jobject thiz,
        jlong wm, jlong wallet, jboolean store)
{
    (void)env; (void)thiz;
    if (!wm || !wallet) return JNI_FALSE;
    return MONERO_WalletManager_closeWallet((void *)(intptr_t)wm, (void *)(intptr_t)wallet,
                                            store == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}

/* Periodic checkpoint: 30-60 s during sync, and before every background transition. */
JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeStore(JNIEnv *env, jobject thiz,
        jlong wallet, jstring path)
{
    (void)thiz;
    if (!wallet) return JNI_FALSE;
    char *p = jstr_dup(env, path);          /* NULL path = default .keys location */
    jboolean r = MONERO_Wallet_store((void *)(intptr_t)wallet, p ? p : "") ? JNI_TRUE : JNI_FALSE;
    free(p);
    return r;
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeError(JNIEnv *env, jobject thiz, jlong wallet)
{
    (void)thiz;
    if (!wallet) return NULL;
    return take_string(env, MONERO_Wallet_errorString((void *)(intptr_t)wallet));
}

/* ---------------------------------------------------------------- network */

/*
 * One call covers daemon + auth + TLS + light-wallet mode + SOCKS5 proxy
 * (Orbot: "127.0.0.1:9050" — wallet2 hands it to the curl/boost resolver).
 */
JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeInitNetwork(JNIEnv *env, jobject thiz,
        jlong wallet, jstring daemonAddress, jstring daemonUser, jstring daemonPassword,
        jboolean useSsl, jboolean lightWallet, jstring proxyAddress)
{
    (void)thiz;
    if (!wallet) return JNI_FALSE;
    char *addr = jstr_dup(env, daemonAddress);
    char *user = jstr_dup(env, daemonUser);
    char *pass = jstr_dup(env, daemonPassword);
    char *proxy = jstr_dup(env, proxyAddress);
    jboolean ok = MONERO_Wallet_init((void *)(intptr_t)wallet, safe(addr),
                                     0 /* upper tx size limit: default */,
                                     safe(user), safe(pass),
                                     useSsl == JNI_TRUE, lightWallet == JNI_TRUE,
                                     safe(proxy)) ? JNI_TRUE : JNI_FALSE;
    free(addr); free(user); free(pass); free(proxy);
    return ok;
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeSetProxy(JNIEnv *env, jobject thiz,
        jlong wallet, jstring proxyAddress)
{
    (void)thiz;
    if (!wallet) return JNI_FALSE;
    char *proxy = jstr_dup(env, proxyAddress);
    jboolean ok = MONERO_Wallet_setProxy((void *)(intptr_t)wallet, safe(proxy)) ? JNI_TRUE : JNI_FALSE;
    free(proxy);
    return ok;
}

JNIEXPORT void JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeSetTrustedDaemon(JNIEnv *env, jobject thiz,
        jlong wallet, jboolean trusted)
{
    (void)env; (void)thiz;
    if (!wallet) return;
    MONERO_Wallet_setTrustedDaemon((void *)(intptr_t)wallet, trusted == JNI_TRUE);
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeSetupBackgroundSync(JNIEnv *env, jobject thiz,
        jlong wallet, jint syncType, jstring password, jstring cachePassword)
{
    (void)thiz;
    if (!wallet) return JNI_FALSE;
    char *pw = jstr_dup(env, password);
    char *cache = jstr_dup(env, cachePassword);
    /*
     * Never NULL here. The engine's wrapper builds std::string(cache_password)
     * without checking it, so a null pointer is strlen(NULL) inside
     * libmonero_wallet2_api_c.so and takes the process down. An empty string is
     * the "no custom cache password" value the wrapper is written to accept.
     */
    jboolean ok = MONERO_Wallet_setupBackgroundSync((void *)(intptr_t)wallet, (int)syncType,
                                                    safe(pw), safe(cache)) ? JNI_TRUE : JNI_FALSE;
    free(pw); free(cache);
    return ok;
}

/* ---------------------------------------------------------------- sync */

JNIEXPORT void JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeSetRefreshFromHeight(JNIEnv *env, jobject thiz,
        jlong wallet, jlong height)
{
    (void)env; (void)thiz;
    if (!wallet) return;
    MONERO_Wallet_setRefreshFromBlockHeight((void *)(intptr_t)wallet, (uint64_t)height);
}

JNIEXPORT void JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeStartRefresh(JNIEnv *env, jobject thiz,
        jlong wallet)
{
    (void)env; (void)thiz;
    if (wallet) MONERO_Wallet_startRefresh((void *)(intptr_t)wallet);
}

JNIEXPORT void JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativePauseRefresh(JNIEnv *env, jobject thiz,
        jlong wallet)
{
    (void)env; (void)thiz;
    if (wallet) MONERO_Wallet_pauseRefresh((void *)(intptr_t)wallet);
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeRefresh(JNIEnv *env, jobject thiz, jlong wallet)
{
    (void)env; (void)thiz;
    if (!wallet) return JNI_FALSE;
    return MONERO_Wallet_refresh((void *)(intptr_t)wallet) ? JNI_TRUE : JNI_FALSE;
}

/* Snapshot read by the 1 s Kotlin pull loop. */
JNIEXPORT jint JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeStatus(JNIEnv *env, jobject thiz, jlong wallet)
{
    (void)env; (void)thiz;
    if (!wallet) return -1;
    return (jint)MONERO_Wallet_status((void *)(intptr_t)wallet);
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeConnected(JNIEnv *env, jobject thiz, jlong wallet)
{
    (void)env; (void)thiz;
    if (!wallet) return JNI_FALSE;
    return MONERO_Wallet_connected((void *)(intptr_t)wallet) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeBlockChainHeight(JNIEnv *env, jobject thiz,
        jlong wallet)
{
    (void)env; (void)thiz;
    if (!wallet) return 0;
    return (jlong)MONERO_Wallet_blockChainHeight((void *)(intptr_t)wallet);
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeDaemonHeight(JNIEnv *env, jobject thiz,
        jlong wallet)
{
    (void)env; (void)thiz;
    if (!wallet) return 0;
    return (jlong)MONERO_Wallet_daemonBlockChainHeight((void *)(intptr_t)wallet);
}

/* ---------------------------------------------------------------- keys */

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeSeed(JNIEnv *env, jobject thiz,
        jlong wallet, jstring seedOffset)
{
    (void)thiz;
    if (!wallet) return NULL;
    char *off = jstr_dup(env, seedOffset);
    const char *seed = MONERO_Wallet_seed((void *)(intptr_t)wallet, safe(off));
    free(off);
    return take_string(env, seed);
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeAddress(JNIEnv *env, jobject thiz,
        jlong wallet, jint accountIndex, jint addressIndex)
{
    (void)thiz;
    if (!wallet) return NULL;
    return take_string(env, MONERO_Wallet_address((void *)(intptr_t)wallet,
                                                  (uint64_t)accountIndex, (uint64_t)addressIndex));
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeAddressValid(JNIEnv *env, jobject thiz,
        jstring address, jint networkType)
{
    (void)thiz;
    char *a = jstr_dup(env, address);
    jboolean ok = MONERO_Wallet_addressValid(safe(a), (int)networkType) ? JNI_TRUE : JNI_FALSE;
    free(a);
    return ok;
}

/* ---------------------------------------------------------------- balance */

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeBalance(JNIEnv *env, jobject thiz,
        jlong wallet, jint accountIndex)
{
    (void)env; (void)thiz;
    if (!wallet) return 0;
    return (jlong)MONERO_Wallet_balance((void *)(intptr_t)wallet, (uint32_t)accountIndex);
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeUnlockedBalance(JNIEnv *env, jobject thiz,
        jlong wallet, jint accountIndex)
{
    (void)env; (void)thiz;
    if (!wallet) return 0;
    return (jlong)MONERO_Wallet_unlockedBalance((void *)(intptr_t)wallet, (uint32_t)accountIndex);
}

/* ---------------------------------------------------------------- subaddress */

JNIEXPORT void JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeAddSubaddress(JNIEnv *env, jobject thiz,
        jlong wallet, jint accountIndex, jstring label)
{
    (void)thiz;
    if (!wallet) return;
    char *l = jstr_dup(env, label);
    MONERO_Wallet_addSubaddress((void *)(intptr_t)wallet, (uint32_t)accountIndex, safe(l));
    free(l);
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeSubaddressLabel(JNIEnv *env, jobject thiz,
        jlong wallet, jint accountIndex, jint addressIndex)
{
    (void)thiz;
    if (!wallet) return NULL;
    return take_string(env, MONERO_Wallet_getSubaddressLabel((void *)(intptr_t)wallet,
                                                            (uint32_t)accountIndex,
                                                            (uint32_t)addressIndex));
}

/*
 * How many subaddresses the account has, the primary one included. Kotlin reads
 * this after addSubaddress instead of scanning a fixed range, so an account with
 * more subaddresses than any compiled-in limit still resolves its newest entry.
 */
JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeNumSubaddresses(JNIEnv *env, jobject thiz,
        jlong wallet, jint accountIndex)
{
    (void)env; (void)thiz;
    if (!wallet) return 0;
    return (jlong)MONERO_Wallet_numSubaddresses((void *)(intptr_t)wallet, (uint32_t)accountIndex);
}

/* ---------------------------------------------------------------- transfer */

/*
 * Fee estimation note: this engine build does NOT export estimateTransactionFee, so the
 * fee is read off a throw-away PendingTransaction (create -> fee -> dispose) or from the
 * real one before commit. See docs/JNI-INTERFACE.md §4.
 */
JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeCreateTransaction(JNIEnv *env, jobject thiz,
        jlong wallet, jstring dstAddress, jstring paymentId, jlong amount, jint priority,
        jint subaddrAccount)
{
    (void)thiz;
    if (!wallet) return 0;
    char *dst = jstr_dup(env, dstAddress);
    char *pid = jstr_dup(env, paymentId);
    void *pending = MONERO_Wallet_createTransaction((void *)(intptr_t)wallet, safe(dst), safe(pid),
                                                    (uint64_t)amount, 0 /* default mixin */,
                                                    (int)priority, (uint32_t)subaddrAccount,
                                                    "" /* preferredInputs */, ",");
    free(dst); free(pid);
    LOGI("createTransaction -> %p", pending);
    return (jlong)(intptr_t)pending;
}

JNIEXPORT jint JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativePendingStatus(JNIEnv *env, jobject thiz,
        jlong pending)
{
    (void)env; (void)thiz;
    if (!pending) return 3;
    return (jint)MONERO_PendingTransaction_status((void *)(intptr_t)pending);
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativePendingFee(JNIEnv *env, jobject thiz,
        jlong pending)
{
    (void)env; (void)thiz;
    if (!pending) return 0;
    return (jlong)MONERO_PendingTransaction_fee((void *)(intptr_t)pending);
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativePendingAmount(JNIEnv *env, jobject thiz,
        jlong pending)
{
    (void)env; (void)thiz;
    if (!pending) return 0;
    return (jlong)MONERO_PendingTransaction_amount((void *)(intptr_t)pending);
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativePendingTxid(JNIEnv *env, jobject thiz,
        jlong pending)
{
    (void)thiz;
    if (!pending) return NULL;
    return take_string(env, MONERO_PendingTransaction_txid((void *)(intptr_t)pending, ","));
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativePendingError(JNIEnv *env, jobject thiz,
        jlong pending)
{
    (void)thiz;
    if (!pending) return NULL;
    return take_string(env, MONERO_PendingTransaction_errorString((void *)(intptr_t)pending));
}

/* Broadcast: empty filename means "send to the daemon now". */
JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativePendingCommit(JNIEnv *env, jobject thiz,
        jlong pending)
{
    (void)env; (void)thiz;
    if (!pending) return JNI_FALSE;
    return MONERO_PendingTransaction_commit((void *)(intptr_t)pending, "", false) ? JNI_TRUE : JNI_FALSE;
}

/*
 * Destroys a PendingTransaction. MONERO_free() is NOT the release for it: the
 * object is allocated with `new` inside wallet2 and its destructor has to run,
 * so this calls MONERO_Wallet_disposeTransaction (wallet + pending), which the
 * shim itself provides because monero_c 0.18.4.6 has no such export - see
 * monero_wallet2_api_c_dispose.cpp.
 */
JNIEXPORT void JNICALL
Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeDisposeTransaction(JNIEnv *env, jobject thiz,
        jlong wallet, jlong pending)
{
    (void)env; (void)thiz;
    if (!wallet || !pending) return;
    MONERO_Wallet_disposeTransaction((void *)(intptr_t)wallet, (void *)(intptr_t)pending);
}
