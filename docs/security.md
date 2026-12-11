# Security and privacy

## What leaves the device

| Traffic | Destination | Control |
|---|---|---|
| Chain reads | the node configured in NODE (or xmrchain.net as a labelled fallback) | Transport: Direct or Orbot SOCKS5 |
| Market price | `api.coingecko.com` | PRIVACY → MARKET PRICE (off means no request) |
| Mining | the pool in SETTINGS | plaintext requires ALLOW INSECURE STRATUM; the native engine connects directly (ABI v2 has no proxy parameter) |
| Wallet sync | the same node as NODE (or the WALLET-only override), over its transport | Transport: Direct or Orbot SOCKS5; a `.onion` node forces Tor |

There is no analytics SDK, no crash reporter, no account, no ad, and no update check.

## Cleartext policy

`res/xml/network_security_config.xml` permits cleartext only for `localhost`, `127.0.0.1`
and `*.onion`. Android's network security config matches host names, not CIDR ranges, so a
private LAN range cannot be opened there for one registered host. The app therefore:

- reaches a LAN `monerod` over TLS on 18089,
- enforces the same allowlist a second time in `CleartextPolicy` (an OkHttp interceptor),
- never falls back to plaintext when TLS fails.

A `.onion` node is used through Orbot's SOCKS5 proxy with remote DNS (OkHttp's `Dns` returns
a placeholder only to keep route selection alive; the hostname is sent to Tor in the SOCKS
handshake).

## Secrets

`TinkKeyVault` stores values in a `DataStore<Preferences>` file as AES-256-GCM ciphertext.
The keyset is sealed by an Android Keystore key (`android-keystore://shadowcore_keyset_master`),
so the ciphertext cannot be decrypted off the device. `allowBackup=false` and
`dataExtractionRules` exclude everything from cloud backup and device transfer.

Stored: pool password, worker id, node TLS pin, (Phase 2) wallet seed reference.
If the Keystore invalidates its key (a lock-screen change can), old values become
unreadable; the app reports "not set" rather than inventing a value, and the user re-enters
them.

## Wallet keys

Phase 2 adds a wallet. The seed is written only by the engine, into the
password-encrypted `.keys` file under `filesDir/wallet/`; the app never stores,
prints or logs it. What the vault holds is the wallet file password, the public
metadata (name, network, address, restore height, subaddress labels) and the
local send journal — all AES-256-GCM ciphertext under the Keystore key.

The wallet file password is kept so the WALLET tab opens without a prompt, which
means an unlocked phone is enough provenance to spend. Treat the wallet like the
phone: lock the screen. `allowBackup=false` also keeps the encrypted wallet file
out of cloud backup and device transfer, so the seed is the only way to recover
after a reinstall.

`nativeSeed` is called only while the backup sheet is open; the result lives in
the view model for that sheet and is dropped when it closes.

## TLS pinning

Two pins, two shapes, both in the vault:

- **NODE (monerod RPC)** — optional SPKI pin (`sha256/<base64>`), off by default. When on, a
  changed certificate makes OkHttp refuse the connection; the user has to turn the pin off
  explicitly.
- **POOL (stratum TLS)** — the certificate's own DER SHA-256 as 64 hex, which is what XMRig's
  `tls-fingerprint` compares. A TLS pool does not start without a pin for that host, and the
  engine drops the connection before login when the digest differs.

Neither digest is kept in the settings file. 1.0.1 also wrote the node pin into DataStore;
1.0.2 moves that copy into the vault on first launch and deletes it, so there is one source
for each secret.

## Pool TLS

The engine's stratum TLS used to be encryption without authentication: XMRig verifies a pool
certificate only against `tls-fingerprint`, and ABI 2 had no field to pass one. ABI 3 does
(the eighth `nativeStart` argument), so a pinned `stratum+ssl://` pool now gives the session
an authenticated endpoint: a hostile pool or an attacker between the device and the pool
offers a certificate whose SHA-256 does not match and the engine closes before sending the
login, so it never learns which wallet the shares would be credited to.

The pin is required, not optional: SETTINGS fetches the certificate with one TLS handshake
(and asks the user to confirm the pool address first), saves the 64 hex digest in the vault,
and MINE refuses START while the pool has no pin for its current host. A pin captured for a
different host reads PIN SET · OTHER HOST rather than being reused. `ALLOW INSECURE STRATUM`
applies to plaintext pools only — it does not downgrade a TLS pool and does not excuse a
mismatch. The engine's verdict is reported per session (`VERIFIED`, `MISMATCH`, `FAILED`,
`UNVERIFIED`, `OFF`), and the screen shows PIN SET · NOT VERIFIED when no such report exists
(the simulated adapter's case) instead of claiming a verification that did not happen.

The scheme still decides TLS, once: `native/jni/pool_url.h` strips `stratum+ssl://` /
`stratum+tcp://` (and `tls://`, `ssl://`, `tcp://`) and writes `host:port` with an explicit
`tls` boolean into the engine config, refusing an unknown scheme before anything connects.
A pool URL can therefore never be sent as plaintext because a flag disagreed with it.
The engine never sends the wallet seed or signing material to a pool in any mode.

## Power and safety

The `:miner` process holds a `PARTIAL_WAKE_LOCK` only while mining, acquired for 10 minutes
and renewed every 9, and released on stop. Thermal: 40 °C raises THROTTLED, 43 °C (or a
SEVERE thermal status) stops the session. Battery: below 20 % stops only while unplugged;
CHARGING ONLY is the default. A stopped session never resumes itself.

## Logs

`LocalLog` is a 5,000-line memory buffer. Addresses, txids and base64-looking long tokens are
elided on entry. Export is an explicit `ACTION_SEND` the user triggers; nothing is uploaded.
