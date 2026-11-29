# Security and privacy

## What leaves the device

| Traffic | Destination | Control |
|---|---|---|
| Chain reads | the node configured in NODE (or xmrchain.net as a labelled fallback) | Transport: Direct or Orbot SOCKS5 |
| Market price | `api.coingecko.com` | PRIVACY → MARKET PRICE (off means no request) |
| Mining | the pool in SETTINGS | plaintext requires ALLOW INSECURE STRATUM; the native engine connects directly (ABI v2 has no proxy parameter) |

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

## TLS pinning

Optional SPKI pin (`sha256/<base64>`), off by default. When on, a changed certificate makes
OkHttp refuse the connection; the user has to turn the pin off explicitly. The pin is stored
in the vault.

## Power and safety

The `:miner` process holds a `PARTIAL_WAKE_LOCK` only while mining, acquired for 10 minutes
and renewed every 9, and released on stop. Thermal: 40 °C raises THROTTLED, 43 °C (or a
SEVERE thermal status) stops the session. Battery: below 20 % stops only while unplugged;
CHARGING ONLY is the default. A stopped session never resumes itself.

## Logs

`LocalLog` is a 5,000-line memory buffer. Addresses, txids and base64-looking long tokens are
elided on entry. Export is an explicit `ACTION_SEND` the user triggers; nothing is uploaded.
