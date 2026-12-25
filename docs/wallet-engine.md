# Wallet engine (Phase 2)

Owner of the native side: `@jeonbyeongheon3` (the `monero_c` Android `arm64-v8a`
proof of concept). Consumer: `com.corejbh.shadowcore.wallet`.

## 1. Libraries

```
jniLibs/arm64-v8a/libmonero_wallet2_api_c.so   monero_c v0.18.4.6-RC2 (SONAME)
jniLibs/arm64-v8a/libshadowcore_wallet.so      our JNI shim, DT_NEEDED on the above
```

`NativeWallet` loads the engine first, then the shim, once, inside a `try`.
When either file is missing the class is still usable: `NativeWallet.available`
is `false`, the failure text is kept, and no `native*` call is ever attempted.
The app then runs `SimulatedWalletBackend` and the WALLET tab says so
(`WALLET ENGINE PENDING` notice + `SIM`).

## 2. JNI surface — 38 calls

| Group | Calls |
|---|---|
| engine/manager | `nativeEngineInfo`, `nativeCreateManager`, `nativeManagerError`, `nativeWalletExists` |
| create/recover/open | `nativeCreateWallet`, `nativeRecoverWallet`, `nativeOpenWallet`, `nativeCloseWallet`, `nativeStore`, `nativeError` |
| network | `nativeInitNetwork`, `nativeSetProxy`, `nativeSetTrustedDaemon`, `nativeSetupBackgroundSync` |
| sync/snapshot | `nativeSetRefreshFromHeight`, `nativeStartRefresh`, `nativePauseRefresh`, `nativeRefresh`, `nativeStatus`, `nativeConnected`, `nativeBlockChainHeight`, `nativeDaemonHeight` |
| keys/address | `nativeSeed`, `nativeAddress`, `nativeAddressValid`, `nativeBalance`, `nativeUnlockedBalance`, `nativeAddSubaddress`, `nativeSubaddressLabel`, `nativeNumSubaddresses` |
| send | `nativeCreateTransaction`, `nativePendingStatus`, `nativePendingFee`, `nativePendingAmount`, `nativePendingTxid`, `nativePendingError`, `nativePendingCommit`, `nativeDisposeTransaction` |

`NativeWalletSurfaceTest` pins the count and the names: they are the C symbols.

## 3. Threading and lifetime rules

- `wallet2` is not thread safe: every call goes through one `Mutex` in
  `WalletEngine`, shared by the 1 s poll, the 45 s checkpoint and UI actions.
- Blocking calls (`create`, `recover`, `open`, `createTransaction`, `refresh`)
  run on `Dispatchers.IO`.
- One second polling reads exactly the seven snapshot fields
  (`status`, `connected`, `height`, `daemonHeight`, `balance`, `unlocked`,
  `syncing`); there are no callbacks into the JVM.
- `Wallet_store` runs every 45 s while the wallet is open.
- Every `PendingTransaction` is disposed exactly once. `WalletEngineTest` counts the
  disposals through a delegating backend, and every disposal carries the wallet
  handle that owns the pending.
- A `PendingTransaction` is released by `wallet->disposeTransaction(pending)` — the
  shim's own C++ wrapper, because monero_c 0.18.4.6 exports no such function — and
  never by `MONERO_free`. `native/wallet/tools/verify-tx-dispose.py` checks at build
  time that the call lands on the engine's own vtable slot.

## 4. Fees and sending

The engine build exports no `estimateTransactionFee`, so a fee comes from a real
but unsigned transaction:

1. `prepareSend` → `nativeCreateTransaction` → `nativePendingStatus` →
   `nativePendingFee`, and the pending handle is **kept**;
2. the SEND sheet shows amount + that fee + total;
3. `commit` → `nativePendingTxid` → `nativePendingCommit` (empty file name =
   broadcast now) → `nativeDisposeTransaction`.

The txid is read **before** the commit. wallet2 takes each transaction off the
pending list as the daemon accepts it, so after a successful commit
`nativePendingTxid` is empty. A commit that fails is reported as a failure only
when the daemon itself refused the payment. After a lost connection, or when only
some of the transactions went out, the payment may be on its way: it is kept in the
journal as not confirmed, with its txid, and the screen says to check before paying
again.

Keeping the handle is deliberate: re-creating the transaction after the user
approves could quote (and pay) a different fee than the one shown. A quote
expires after 10 minutes, and `discard`, closing the wallet or an expired quote
all dispose the handle.

`MAX` reads the fee from a quote for half the balance (a whole-balance quote
always fails, the fee is part of the spend) and subtracts it.

## 5. What the vault holds

`TinkKeyVault` (DataStore + Tink, AES-256-GCM under an Android Keystore key)
holds three wallet keys:

| Key | Content |
|---|---|
| `WALLET_PASSWORD` | the wallet file password, sealed like any other secret |
| `WALLET_META` | name, network, address, created time, restore height, passphrase flag, seed-backed-up flag, subaddress labels |
| `WALLET_JOURNAL` | the local send journal (txid, amount, fee, height, time, destination) |

The seed is **never** stored and never logged. It exists only inside the
encrypted `.keys` file the engine wrote, and is read back with `nativeSeed`
while the backup sheet is open.

## 5b. The daemon login and the trust flag

A monerod started with `--rpc-login` refuses every call without the pair, so the
wallet has to carry it: `nativeInitNetwork` takes `daemonUser`/`daemonPassword`, and
`WalletEngine.OpenRequest` (and `reconnect`) forward what NODE has.

| What | Where it lives | Default |
|---|---|---|
| RPC user name | `AppSettings.nodeRpcUser` (NODE → RPC LOGIN) | empty |
| RPC password | Keystore vault, `VaultKey.NODE_RPC_PASSWORD` | unset |
| Trusted node | `AppSettings.nodeTrusted` (NODE → TRUSTED NODE switch) | **off** |

The wallet's own node (WALLET → LINKS → EDIT) keeps its own trio
(`walletNodeRpcUser`, `VaultKey.WALLET_NODE_RPC_PASSWORD`, `walletNodeTrusted`), so
pointing the wallet at a different daemon does not silently reuse the NODE login.
`WalletLinks.Endpoint` carries the three, `WalletDaemon` reads them, and the password
only ever travels `vault → OpenRequest → JNI` — it is not logged, not shown again
after saving, and `OpenRequest.toString()` prints `<redacted>`. The NODE tab's own RPC
client (`MoneroDaemon`) answers monerod's HTTP Digest challenge with the same pair, so GET_INFO and the
lookup panel work against the same `--rpc-login` node the wallet uses; a vault write is
not a settings change, so the screen calls `WalletRepository.relink()` after saving.

A public node must stay untrusted: trust is what lets the wallet treat the daemon as
its own, and the default node is `node.moneroworld.com`. Light-wallet mode
(`initNetwork`'s `lightWallet`) is therefore always off — it needs a trusted node and
hands that node the wallet's whole output set.

## 6. Auto links and their overrides

| Link | Default | Override |
|---|---|---|
| NODE → WALLET | the wallet syncs through the NODE tab's daemon, TLS flag and Orbot proxy | `walletNodeFollow = false` with `walletNodeHost/Port/Tls/Transport`; WALLET → LINKS → EDIT, or SETTINGS |
| WALLET → MINE | the pool payout address is the wallet's primary address | type an address in SETTINGS (`poolWalletAuto = false`); MINE/SETTINGS show `USE WALLET ADDRESS` to go back to AUTO |

A change of NODE while the wallet is open re-inits the session
(`WalletEngine.reconnect`) instead of being silently ignored; the `WalletLinker`
keeps the payout address on the wallet while the mode is AUTO.

## 7. Honest limits of this engine build

- **No transfer export.** The 38 calls have no `Wallet_getTransfers`, so the
  ACTIVITY list is the local journal of payments this device signed. Incoming
  transfers are not listed; the balance still shows them, and the card says so.
  A row's confirmation state counts from the wallet height the payment was
  signed at with wallet2's ten-block rule — an estimate, labelled as one.
- **No `estimateTransactionFee`.** See section 4.
- **The engine has no `disposeTransaction` export either.** monero_c 0.18.4.6 never
  wrapped it, so the shim supplies it as one C++ translation unit
  (`native/wallet/monero-api/monero_wallet2_api_c_dispose.cpp`) against a pinned
  `wallet2_api.h`; `native/wallet/tools/verify-tx-dispose.py` proves the virtual call
  uses the engine's own slot. No `libc++_shared.so` is added.
- **No camera.** QR *encoding* is local (ZXing core, Apache-2.0); QR *scanning*
  would need a camera pipeline this APK does not ship, so `QR SCAN` reads a
  `monero:` URI from the clipboard.
- **Passphrase.** `nativeCreateWallet` has no seed-offset argument, so a
  create-with-passphrase is done in two steps: generate to a throwaway name, read
  the 24-word seed, delete that file, then `nativeRecoverWallet` the same seed
  with the passphrase as the seed offset. Restore takes the passphrase directly
  as `seedOffset`.
