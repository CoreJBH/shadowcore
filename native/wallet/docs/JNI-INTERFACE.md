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

## 2. The 38 calls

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
| `nativeInitNetwork(wallet, daemonAddress, daemonUser, daemonPassword, useSsl, lightWallet, proxyAddress): Boolean` | `Wallet_init` | daemon + RPC login + TLS + light mode + SOCKS5 in one call |
| `nativeSetProxy(wallet, proxyAddress): Boolean` | `Wallet_setProxy` | toggling Orbot mid-session |
| `nativeSetTrustedDaemon(wallet, trusted)` | `Wallet_setTrustedDaemon` | `true` only when the user marked the node as their own |
| `nativeSetupBackgroundSync(wallet, syncType, password, cachePassword): Boolean` | `Wallet_setupBackgroundSync` | **Do not call this to switch background sync off.** The shipped engine (monero_c 0.18.4.6-RC2) ignores `syncType` — its disassembly loads `w1` with `2` (`BackgroundSync_CustomPassword`) before the virtual call — and builds `std::string(cache_password)` without a null check, so a null there is `strlen(NULL)` inside the engine and kills the process (that is the v1.0.0 CREATE WALLET crash). `cachePassword` is non-null in Kotlin and the shim maps null to `""`; the app itself no longer calls the export, and wallet2's default (`BackgroundSync_Off`) is what it wants. |

`daemonAddress` example: `https://node.example:443`, `http://127.0.0.1:18081`.
`proxyAddress` example: Orbot SOCKS5 `127.0.0.1:9050`; an empty string is a direct
connection.

`daemonUser`/`daemonPassword` are the daemon's `--rpc-login` pair, taken from the
NODE tab (user name from the settings file, password from the Keystore vault); empty
strings mean "no login". They are passed straight to the engine: never logged, never
part of an error message, and redacted in `OpenRequest.toString()`.

`lightWallet` is always **false**: the wallet scans blocks from its restore height
like a normal remote monerod client. Light-wallet mode asks the daemon to look up the
wallet's own outputs key by key, which only a trusted node serves and which reveals
the wallet's output set to that node — not something to do against the public node the
NODE tab ships with.

`trusted` follows the user's own switch (default **off**). Telling the wallet that a
public node is trusted is what the earlier build did unconditionally; the flag now
comes from the endpoint, and the WALLET → LINKS override keeps its own.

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
| `nativeNumSubaddresses(wallet, accountIndex): Long` | `Wallet_numSubaddresses` (the primary one is included) |

The newest subaddress is `numSubaddresses - 1`; Kotlin reads that count instead of
scanning a fixed range, so a wallet with more subaddresses than any compiled-in limit
still resolves the one it just created.

All amounts are atomic XMR (1e-12). Kotlin converts with `BigDecimal`; no
`Double` ever touches an amount that can be signed.

### 2.6 Sending

| JNI | C API | Note |
|---|---|---|
| `nativeCreateTransaction(wallet, dstAddress, paymentId, amount, priority, subaddrAccount): Long` | `Wallet_createTransaction` | blocking (proof construction) |
| `nativePendingStatus(pending): Int` | `PendingTransaction_status` | 0 = OK |
| `nativePendingFee(pending): Long` | `PendingTransaction_fee` | atomic |
| `nativePendingAmount(pending): Long` | `PendingTransaction_amount` | |
| `nativePendingTxid(pending): String?` | `PendingTransaction_txid` | read before commit; empty after a successful one |
| `nativePendingError(pending): String?` | `PendingTransaction_errorString` | |
| `nativePendingCommit(pending): Boolean` | `PendingTransaction_commit("", false)` | empty file name = broadcast now |
| `nativeDisposeTransaction(wallet, pending)` | `MONERO_Wallet_disposeTransaction` | runs the C++ destructor; see section 4 |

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
- A `PendingTransaction*`, by contrast, is **not** freed with `MONERO_free`: it is a
  C++ object created with `new`, and the only correct release is
  `wallet->disposeTransaction(pending)` (`nativeDisposeTransaction(wallet, pending)`).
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
- **No dispose export for `PendingTransaction` in the engine — supplied by the shim.**
  `monero_c` 0.18.4.6 exports nothing that destroys a `PendingTransaction` (its
  export list has `createTransaction` and the read-only accessors only), and the
  shipped `libmonero_wallet2_api_c.so` is the prebuilt release artifact, so the
  engine cannot be rebuilt here. The shim therefore implements the missing wrapper
  itself, in `monero-api/monero_wallet2_api_c_dispose.cpp`:
  `MONERO_Wallet_disposeTransaction(wallet, pending)` casts to `Monero::Wallet*` and
  makes the virtual call the engine refuses to wrap, which runs
  `WalletImpl::disposeTransaction` (upstream: `delete t`) — the destructor runs and
  the transaction's own buffers are released. It is one C++ translation unit linked
  against the **static** libc++ (`-static-libstdc++`), so the payload still has no
  `libc++_shared.so` dependency, and the object is freed by the allocator that made
  it, inside the engine.

  A virtual call is only correct if the class layout matches the engine's, so the
  header is pinned (`monero-api/wallet2_api.h`, Monero `dbcc7d212` + the
  monero_c v0.18.4.6-RC2 patches; `monero-api/VENDORED.md`) and
  `tools/verify-tx-dispose.py` reads the slot the compiled shim actually loads
  (`0x288`) and checks it against the engine's own wrappers: `submitTransaction`
  `0x270`, `submitTransactionUR` `0x278`, `submitTransactionHex` `0x280`,
  `hasUnknownKeyImages` `0x298`, `exportKeyImages` `0x2a0`. The same script fails if
  the header hash changes, if the engine ever starts exporting the function (the
  local wrapper can then go), or if the dispose path reaches `MONERO_free`.
- **C++ exceptions abort.** monero_c wraps each export in
  `DEBUG_START()`/`DEBUG_END()`, and `DEBUG_END()` calls `std::abort()` on an
  exception. wallet2 reports bad input through status/error strings instead,
  and the Kotlin side validates before calling, but this is why no unchecked
  value is ever passed down.
