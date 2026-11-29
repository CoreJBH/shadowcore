#!/usr/bin/env python3
"""Cross-checks the PendingTransaction dispose path against the shipped engine.

Why this exists
    `nativeDisposeTransaction` used to release a `PendingTransaction` with
    `MONERO_free` (= `free`), which never runs the C++ destructor. The fix makes
    the real call, `wallet->disposeTransaction(pending)`, from our own C++
    translation unit, because monero_c 0.18.4.6 exports no wrapper for it.

    A virtual call is only correct if the class layout matches the engine's. So
    this script reads the slot the compiled shim actually calls and compares it
    with the slots the engine's *own* wrappers use, which are compiled from the
    same header the engine was built with:

        engine MONERO_Wallet_submitTransaction      0x270
        engine MONERO_Wallet_submitTransactionUR    0x278
        engine MONERO_Wallet_submitTransactionHex   0x280
        shim   MONERO_Wallet_disposeTransaction     0x288   <- must be hex + 8
        engine MONERO_Wallet_hasUnknownKeyImages    0x298

    It also proves the dispose path no longer touches MONERO_free, and that the
    engine does not export the function itself (if a later monero_c does, this
    check says so and the local wrapper can go).

Usage: verify-tx-dispose.py <shim.so> <engine.so> <llvm-tools-dir> <repo-root>
"""

import hashlib
import re
import subprocess
import sys
from pathlib import Path

SHIM, ENGINE, TOOLS, ROOT = sys.argv[1:5]
OBJDUMP = str(Path(TOOLS) / "llvm-objdump")
NM = str(Path(TOOLS) / "llvm-nm")

# Pinned sha256 of native/wallet/monero-api/wallet2_api.h (see its banner).
HEADER_SHA256 = "87c1104c41e673bb8dc0f10263bf6126085f8391dc07b34afdbe63ff97cee74b"

failures = []


def fail(message):
    failures.append(message)
    print("FAIL: " + message)


def disassemble(lib, symbol):
    out = subprocess.run(
        [OBJDUMP, "-d", "--no-show-raw-insn", f"--disassemble-symbols={symbol}", lib],
        capture_output=True, text=True,
    )
    if out.returncode != 0:
        return ""
    return out.stdout


def vtable_slot(lib, symbol):
    """The byte offset of the vtable entry a wrapper loads, or None."""
    text = disassemble(lib, symbol)
    if not text:
        return None
    # ldr x8, [x8, #0x288]  - the vtable load; the first one in the function.
    match = re.search(r"ldr\s+x\d+,\s*\[x\d+,\s*#?(0x[0-9a-f]+)\]", text)
    return int(match.group(1), 16) if match else None


def exported(lib, symbol):
    out = subprocess.run([NM, "-D", "--defined-only", lib], capture_output=True, text=True).stdout
    return any(line.split() and line.split()[-1] == symbol for line in out.splitlines())


def hexs(value):
    return "none" if value is None else hex(value)


print("### 1) vendored wallet2_api.h is the pinned one")
header = Path(ROOT) / "native/wallet/monero-api/wallet2_api.h"
digest = hashlib.sha256(header.read_bytes()).hexdigest()
if digest == HEADER_SHA256:
    print(f"wallet2_api.h sha256 {digest} -> OK")
else:
    fail(f"wallet2_api.h sha256 {digest} != pinned {HEADER_SHA256}")

print()
print("### 2) engine: no dispose export, and its neighbours' slots")
if exported(ENGINE, "MONERO_Wallet_disposeTransaction"):
    fail("the engine now exports MONERO_Wallet_disposeTransaction; the local wrapper is obsolete")
else:
    print("engine exports no MONERO_Wallet_disposeTransaction -> the shim supplies it")

anchors = {
    "MONERO_Wallet_submitTransaction": 0x270,
    "MONERO_Wallet_submitTransactionUR": 0x278,
    "MONERO_Wallet_submitTransactionHex": 0x280,
    "MONERO_Wallet_hasUnknownKeyImages": 0x298,
    "MONERO_Wallet_exportKeyImages": 0x2A0,
}
engine_slots = {}
for symbol, expected in anchors.items():
    slot = vtable_slot(ENGINE, symbol)
    engine_slots[symbol] = slot
    state = "OK" if slot == expected else "DRIFT"
    print(f"engine {symbol:42s} {hexs(slot):>6s}  (expected {hex(expected)}) {state}")
    if slot != expected:
        fail(f"engine {symbol} moved to {hexs(slot)}; the vendored header no longer matches this build")

print()
print("### 3) shim: the dispose call lands between the engine's own wrappers")
dispose = vtable_slot(SHIM, "MONERO_Wallet_disposeTransaction")
hexs_slot = engine_slots.get("MONERO_Wallet_submitTransactionHex")
unknown_slot = engine_slots.get("MONERO_Wallet_hasUnknownKeyImages")
print(f"shim   MONERO_Wallet_disposeTransaction       {hexs(dispose)}")
if dispose is None:
    fail("the shim has no compiled MONERO_Wallet_disposeTransaction")
elif hexs_slot is None or dispose != hexs_slot + 8:
    fail(f"dispose slot {hexs(dispose)} != submitTransactionHex {hexs(hexs_slot)} + 8")
elif unknown_slot is not None and dispose != unknown_slot - 0x10:
    fail(f"dispose slot {hexs(dispose)} is not estimateTransactionFee {hexs(unknown_slot - 0x10)} before hasUnknownKeyImages")
else:
    print(
        f"dispose {hex(dispose)} = submitTransactionHex {hex(hexs_slot)} + 8 and "
        f"estimateTransactionFee {hex(dispose + 8)} before hasUnknownKeyImages {hex(unknown_slot)} -> OK"
    )

print()
print("### 4) the dispose path never calls MONERO_free")
for symbol in (
    "Java_com_corejbh_shadowcore_wallet_NativeWallet_nativeDisposeTransaction",
    "MONERO_Wallet_disposeTransaction",
):
    text = disassemble(SHIM, symbol)
    if not text.strip():
        fail(f"{symbol} is missing from the shim")
        continue
    if "MONERO_free" in text:
        fail(f"{symbol} still reaches MONERO_free")
    else:
        print(f"{symbol}: no MONERO_free -> OK")

print()
if failures:
    print("RESULT: FAIL")
    sys.exit(1)
print("RESULT: PASS")
