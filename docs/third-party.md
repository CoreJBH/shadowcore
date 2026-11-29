# Third-party notices

ShadowCore is GPL-3.0 because it links XMRig. The rest of the stack:

| Component | License | Use |
|---|---|---|
| XMRig 6.27.0 (`libxmrig.so`, engine side) | GPL-3.0 | RandomX mining engine; source and build scripts in `native/` |
| libuv 1.44.2 (static, inside `libxmrig.so`) | MIT | event loop, sockets |
| OpenSSL 3.5.4 (static, inside `libxmrig.so`) | Apache-2.0 | stratum TLS |
| RapidJSON (vendored in XMRig) | MIT / BSD-3-Clause | engine JSON |
| AndroidX / Jetpack Compose | Apache-2.0 | UI, lifecycle, DataStore |
| Kotlin, kotlinx.coroutines | Apache-2.0 | language and concurrency |
| OkHttp / Okio | Apache-2.0 | monerod JSON-RPC, price and fallback HTTP |
| Google Tink (`tink-android`) | Apache-2.0 | AES-256-GCM vault |
| ZXing core (`com.google.zxing:core`) | Apache-2.0 | QR encoding for the receive address (on-device, no network) |
| monero_c `libmonero_wallet2_api_c.so` (when shipped) | BSD-3-Clause | wallet2 C API behind our JNI shim |
| Inter | SIL Open Font License 1.1 | UI typeface (`licenses/OFL-Inter.txt`) |
| JetBrains Mono | SIL Open Font License 1.1 | numeric typeface (`licenses/OFL-JetBrainsMono.txt`) |

Data sources: a monerod node the user configures (JSON-RPC), `xmrchain.net` as the
labelled public fallback, and `api.coingecko.com` for XMR/USD. Their terms and
availability are their own; the app names each one on screen while it is in use.

Monero and the Monero logo are trademarks of the Monero Project. ShadowCore is an
independent app and is not endorsed by the Monero Project, the XMRig project, or any pool.
