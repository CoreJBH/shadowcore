# `wallet2_api.h` — vendored, pinned, do not edit

`wallet2_api.h` in this directory is a byte-exact copy of Monero's C++ wallet API
header as the shipped engine was built from. It is here for one reason:
`monero_wallet2_api_c_dispose.cpp` has to make a virtual call
(`Monero::Wallet::disposeTransaction`), and a virtual call is only correct when
the class layout it compiles against is the engine's own.

| | |
|---|---|
| upstream | `monero-project/monero` @ `dbcc7d212c094bd1a45f7291dbb99a4b4627a96d`, `src/wallet/api/wallet2_api.h` |
| upstream sha256 | `ec13b3cb5e0056830d17d61c50ea84cd46b5e452626ba19e51fa672215abc79f` (`VERSION` 0.18.4.6) |
| patches | `MrCyjaneK/monero_c` v0.18.4.6-RC2, `patches/monero/`: `0005-UR-functions`, `0006-add-dummy-device-for-ledger`, `0007-polyseed`, `0008-coin-control`, `0009-Add-hex-encoding-and-tx-key-getter-for-PendingTransc`, `0010-Add-recoverDeterministicWalletFromSpendKey`, `0016-serialize-cache-to-JSON`, `0021-trezor-import-export-sign-functions` |
| this file sha256 | `87c1104c41e673bb8dc0f10263bf6126085f8391dc07b34afdbe63ff97cee74b` |

The patches matter: they insert virtual methods into `Monero::Wallet` (UR
`submitTransaction`, polyseed, coin control, deterministic recovery, Trezor), so
the unpatched header puts `disposeTransaction` at slot `0x260` instead of the
engine's `0x288`. `native/wallet/tools/verify-tx-dispose.py` fails the build if
the hash above changes or if the compiled slot stops matching the engine's own
`submitTransaction*` / `hasUnknownKeyImages` wrappers.

## Reproducing it

```sh
curl -o wallet2_api.h \
  https://raw.githubusercontent.com/monero-project/monero/dbcc7d212c094bd1a45f7291dbb99a4b4627a96d/src/wallet/api/wallet2_api.h
# apply the eight patches above with `git apply -p1 --include='src/wallet/api/wallet2_api.h'`
sha256sum wallet2_api.h   # 87c1104c…
```

No other monero source is vendored: the file includes only the C++ standard
headers, so it compiles on its own.
