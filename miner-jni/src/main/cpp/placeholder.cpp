// Placeholder translation unit so the CMake skeleton configures.
//
// The engine side replaces this with the JNI wrapper that implements the seven
// Java_com_corejbh_shadowcore_miner_NativeMiner_* functions and links XMRig.
// Nothing in this directory is compiled by the app yet (no externalNativeBuild),
// which is why M0 ships no libxmrig.so and runs the simulation adapter.
extern "C" int shadowcore_engine_placeholder(void) { return 0; }
