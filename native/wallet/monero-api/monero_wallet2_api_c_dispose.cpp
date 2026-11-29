/*
 * ShadowCore — MONERO_Wallet_disposeTransaction, the export monero_c never wrote.
 *
 * Problem
 *   `Wallet_createTransaction` returns a `Monero::PendingTransaction*` that
 *   wallet2 allocated with `new`, and monero_c 0.18.4.6 has no wrapper that
 *   destroys it (its export list stops at createTransaction and the read-only
 *   pending accessors). The shim used to call `MONERO_free(pending)`, which is
 *   `free()`: the object's destructor never ran, so every quote leaked the
 *   transaction's own buffers, unsigned bytes and txid vectors — and freeing a
 *   `new`-allocated C++ object through `free()` is undefined behaviour.
 *
 * What this file does
 *   (`MONERO_Wallet_disposeTransaction` is declared in monero_wallet2_api_c.h
 *   next to the other Wallet calls, with the same signature monero_c would
 *   have generated: `void MONERO_Wallet_disposeTransaction(void* wallet_ptr,
 *   void* pendingTx_ptr)`.)
 *
 *   The engine cannot be rebuilt here — the shipped `libmonero_wallet2_api_c.so`
 *   is the prebuilt monero_c release artifact, and building monero_c from
 *   source means building Monero's wallet for Android. So the one missing
 *   export is provided by the shim itself: this translation unit makes the
 *   virtual call the engine refuses to wrap,
 *
 *       static_cast<Monero::Wallet*>(wallet)->disposeTransaction(pending)
 *
 *   which is exactly what `WalletImpl::disposeTransaction` does upstream
 *   (`delete t`), running the derived destructor and releasing everything.
 *
 * Why that is safe
 *   - `disposeTransaction` is a virtual, so the call is a load from the wallet
 *     object's vtable plus `blr`; nothing is resolved at link time and the
 *     engine's own code does the deleting.
 *   - The slot index comes from wallet2_api.h, so the header has to match the
 *     engine's class layout. The vendored header (wallet2_api.h, monero
 *     dbcc7d212 + the monero_c v0.18.4.6-RC2 patches) is pinned for exactly
 *     that, and `native/wallet/tools/vtablecheck.py` proves at verify time that
 *     the slot this file compiles to (0x288) sits between the engine's own
 *     `submitTransactionHex` (0x280) and `hasUnknownKeyImages` (0x298)
 *     wrappers, i.e. that our layout and the engine's agree.
 *   - The destructor and `operator delete` live in the engine, so the object is
 *     released by the same allocator that made it.
 *
 * Build constraints it keeps (see build.sh / verify.sh)
 *   - no libc++_shared.so: libc++ is linked statically, and nothing here pulls
 *     in the runtime's iostream/locale code;
 *   - `-fno-exceptions -fno-rtti`: monero_c aborts on an exception inside the
 *     engine anyway (DEBUG_END), and a virtual call needs neither;
 *   - compiled with the same 16 KB page and RELRO flags as the C shim.
 */

#include "wallet2_api.h"

extern "C" void MONERO_Wallet_disposeTransaction(void *wallet_ptr, void *pendingTx_ptr)
{
    if (wallet_ptr == nullptr || pendingTx_ptr == nullptr) {
        return;
    }
    static_cast<Monero::Wallet *>(wallet_ptr)
        ->disposeTransaction(static_cast<Monero::PendingTransaction *>(pendingTx_ptr));
}
