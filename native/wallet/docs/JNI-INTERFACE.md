# Wallet JNI interface (Phase 2)

Owner of the native side: the `monero_c` arm64-v8a PoC in `native/wallet/`.
Consumer: `com.corejbh.shadowcore.wallet.NativeWallet`.
Baseline: 2026-11-29, measured against the payload in
`app/src/main/jniLibs/arm64-v8a/`.

## 1. Loading

```kotlin
System.loadLibrary("monero_wallet2_api_c")  // SONAME as built; do not rename the file
System.loadLibrary("shadowcore_wallet")     // its DT_NEEDED names the engine
```

Both files live in `jniLibs/arm64-v8a/` under exactly those names. The shim's
`DT_NEEDED` is `libmonero_wallet2_api_c.so`, and Android resolves `DT_NEEDED` by
SONAME, so a renamed engine file loads and then fails to satisfy the shim.

## 2. The 37 calls

Handles: `manager`, `wallet` and `pending` are native pointers carried in a
`Long`. `0` is never valid. Success/failure is read from the return value
(`0` / `null` / `false`) plus the engine's error string for that stage.

### 2.1 Engine and manager

| JNI | C API | Note |
|---|---|---|
| `nativeEngineInfo(): String` | `MONERO_NetworkType_*` | diagnostic: prints the nettype values |
| `nativeCreateManager(): Long` | `WalletManagerFactory_getWalletManager` | once per process |
| `nativeManagerError(manager): String?` | `WalletManager_errorString` | reason a create/open failed |
| `nativeWalletExists(manager, path): Boolean` | `WalletManager_walletExists` | `.keys` presence only |

### 2.2 Create, recover, open

| JNI | C API | Note |
|---|---|---|
| `nativeCreateWallet(manager, path, password, language, networkType): Long` | `WalletManager_createWallet` | draws the 25-word seed; `language = "English"` |
| `nativeRecoverWallet(manager, path, password, mnemonic, networkType, restoreHeight, seedOffset): Long` | `WalletManager_recoveryWallet` | `kdfRounds = 1` (fixed) |
| `nativeOpenWallet(manager, path, password, networkType): Long` | `WalletManager_openWallet` | opens an existing file |
| `nativeCloseWallet(manager, wallet, store): Boolean` | `WalletManager_closeWallet` | `store = true` saves before closing |
| `nativeStore(wallet, path): Boolean` | `Wallet_store` | the 45 s checkpoint |
| `nativeError(wallet): String?` | `Wallet_errorString` | |

### 2.3 Network

| JNI | C API | Note |
|---|---|---|
| `nativeInitNetwork(wallet, daemonAddress, daemonUser, daemonPassword, useSsl, lightWallet, proxyAddress): Boolean` | `Wallet_init` | daemon + TLS + light mode + SOCKS5 in one call |
| `nativeSetProxy(wallet, proxyAddress): Boolean` | `Wallet_setProxy` | toggling Orbot mid-session |
| `nativeSetTrustedDaemon(wallet, trusted)` | `Wallet_setTrustedDaemon` | true for the daemon the app configured |
| `nativeSetupBackgroundSync(wallet, syncType, password, cachePassword?): Boolean` | `Wallet_setupBackgroundSync` | `syncType` 0 = off (the app always uses 0: a background sync would keep a second copy of the wallet password) |

`daemonAddress` example: `https://node.example:443`, `http://127.0.0.1:18081`.
`proxyAddress` example: Orbot SOCKS5 `127.0.0.1:9050`; an empty string is a direct
connection.

### 2.4 Sync and snapshot

| JNI | C API | Note |
|---|---|---|
| `nativeSetRefreshFromHeight(wallet, height)` | `Wallet_setRefreshFromBlockHeight` | re-set on restore |
| `nativeStartRefresh(wallet)` | `Wallet_startRefresh` | background scan thread |
| `nativePauseRefresh(wallet)` | `Wallet_pauseRefresh` | app in background / powersave |
| `nativeRefresh(wallet): Boolean` | `Wallet_refresh` | one blocking pass |
| `nativeStatus(wallet): Int` | `Wallet_status` | 0 OK, 1 ERROR, 2 CRITICAL |
| `nativeConnected(wallet): Boolean` | `Wallet_connected` | daemon reachable |
| `nativeBlockChainHeight(wallet): Long` | `Wallet_blockChainHeight` | height the wallet has scanned |
| `nativeDaemonHeight(wallet): Long` | `Wallet_daemonBlockChainHeight` | the daemon's tip |

Progress = `blockChainHeight / daemonBlockChainHeight`. Kotlin polls the seven
snapshot fields once a second and keeps no callback into the JVM.

### 2.5 Keys, address, balance, subaddresses

| JNI | C API |
|---|---|
| `nativeSeed(wallet, seedOffset): String?` | `Wallet_seed` |
| `nativeAddress(wallet, accountIndex, addressIndex): String?` | `Wallet_address` |
| `nativeAddressValid(address, networkType): Boolean` | `Wallet_addressValid` |
| `nativeBalance(wallet, accountIndex): Long` | `Wallet_balance` |
| `nativeUnlockedBalance(wallet, accountIndex): Long` | `Wallet_unlockedBalance` |
| `nativeAddSubaddress(wallet, accountIndex, label)` | `Wallet_addSubaddress` |
| `nativeSubaddressLabel(wallet, accountIndex, addressIndex): String?` | `Wallet_getSubaddressLabel` |

All amounts are atomic XMR (1e-12). Kotlin converts with `BigDecimal`; no
`Double` ever touches an amount that can be signed.

### 2.6 Sending

| JNI | C API | Note |
|---|---|---|
| `nativeCreateTransaction(wallet, dstAddress, paymentId, amount, priority, subaddrAccount): Long` | `Wallet_createTransaction` | blocking (proof construction) |
| `nativePendingStatus(pending): Int` | `PendingTransaction_status` | 0 = OK |
| `nativePendingFee(pending): Long` | `PendingTransaction_fee` | atomic |
| `nativePendingAmount(pending): Long` | `PendingTransaction_amount` | |
| `nativePendingTxid(pending): String?` | `PendingTransaction_txid` | after commit |
| `nativePendingError(pending): String?` | `PendingTransaction_errorString` | |
| `nativePendingCommit(pending): Boolean` | `PendingTransaction_commit("", false)` | empty file name = broadcast now |
| `nativeDisposeTransaction(pending)` | `MONERO_free` | see the limit in section 4 |

`priority`: 0 default, 1 low, 2 medium, 3 high.

## 3. Threading and memory rules

- wallet2 is **not thread safe**. Every native call is serialised by one `Mutex`
  in `WalletEngine` — the 1 s poll, the 45 s checkpoint, `Wallet_startRefresh`,
  the reconnect and every UI action share it. `WalletEngineTest` proves it.
- Blocking calls (`create`, `recover`, `open`, `createTransaction`, `refresh`)
  run on `Dispatchers.IO`.
- A `char*` returned by the C API comes from `strdup`, so `MONERO_free` (which is
  `free`) is the matching release; the shim copies each one into a Java string
  immediately and Kotlin owns nothing native.
- A `PendingTransaction*` is not a GC object. Every path that creates one
  disposes it exactly once (quote failure, commit success, commit failure,
  expiry, discard, wallet close), and the quote identity the UI holds is the
  engine's own quote number, never the native address.

## 4. Error model and engine limits

| Situation | Signal |
|---|---|
| open failed | return 0 + `nativeManagerError` / `nativeError` |
| wrong password | `openWallet` 0, error text mentions an invalid password |
| send failed | `nativePendingStatus != 0` + `nativePendingError` |
| daemon unreachable | `nativeConnected == false`, status ERROR |
| engine missing | `NativeWallet.available == false` with a reason; the SIM adapter runs |

Limits of this engine build, all visible in the app:

- **No `estimateTransactionFee` export.** A fee comes from a real, unsigned
  `PendingTransaction`: create it, read `fee`, and keep it until the user
  approves so the committed transaction pays the fee that was shown.
- **No `Wallet_getTransfers` export.** The ACTIVITY list is the local journal of
  payments this device signed; incoming transfers are not listed.
- **No dispose export for `PendingTransaction`.** The object is allocated with
  `new` inside wallet2 and there is no C function that destroys it, so the shim
  releases it with `MONERO_free`. Under libc++ `operator new` is malloc-backed,
  so this is memory-safe, but the C++ destructor never runs and the pending's own
  buffers (txid/hex vectors) leak a few hundred bytes per quote. The alternative
  would be a C++ translation unit and a libc++ runtime dependency in the shim,
  which the payload deliberately avoids.
- **C++ exceptions abort.** monero_c wraps each export in
  `DEBUG_START()`/`DEBUG_END()`, and `DEBUG_END()` calls `std::abort()` on an
  exception. wallet2 reports bad input through status/error strings instead,
  and the Kotlin side validates before calling, but this is why no unchecked
  value is ever passed down.
