/*
 * Host-side unit test for native/jni/pool_url.h.
 *
 * The header is JNI-free on purpose, so the TLS scheme rules that decide what
 * the engine connects to can be exercised on the build host instead of only on
 * a phone. Run with native/test/run.sh (clang++/g++ and no SDK needed).
 */
#include "../jni/pool_url.h"

#include <cstdio>
#include <string>

namespace {

int g_failures = 0;

void expectOk(const char *raw, const char *hostPort, bool tls)
{
    shadowcore::PoolEndpoint endpoint;
    std::string error;

    const auto status = shadowcore::parsePoolUrl(raw, &endpoint, &error);
    if (status != shadowcore::PoolUrlStatus::OK) {
        std::printf("FAIL %-40s rejected: %s\n", raw, error.c_str());
        ++g_failures;
        return;
    }
    if (endpoint.hostAndPort != hostPort || endpoint.tls != tls) {
        std::printf("FAIL %-40s -> %s tls=%d (want %s tls=%d)\n",
                    raw, endpoint.hostAndPort.c_str(), endpoint.tls ? 1 : 0,
                    hostPort, tls ? 1 : 0);
        ++g_failures;
        return;
    }
    std::printf("ok   %-40s -> %s tls=%d\n", raw, hostPort, tls ? 1 : 0);
}

void expectRejected(const char *raw, shadowcore::PoolUrlStatus want)
{
    shadowcore::PoolEndpoint endpoint;
    std::string error;

    const auto status = shadowcore::parsePoolUrl(raw, &endpoint, &error);
    if (status != want) {
        std::printf("FAIL %-40s status=%d (want %d)\n", raw, static_cast<int>(status), static_cast<int>(want));
        ++g_failures;
        return;
    }
    std::printf("ok   %-40s rejected: %s\n", raw, error.c_str());
}

} /* namespace */

int main()
{
    using shadowcore::PoolUrlStatus;

    /* What the Kotlin settings build today, plus the schemes a user can paste. */
    expectOk("stratum+tcp://p2pool.io:3333", "p2pool.io:3333", false);
    expectOk("stratum+ssl://pool.supportxmr.com:443", "pool.supportxmr.com:443", true);
    expectOk("stratum+tls://pool.example.org:14433", "pool.example.org:14433", true);
    expectOk("tls://pool.example.org:443", "pool.example.org:443", true);
    expectOk("ssl://pool.example.org:443", "pool.example.org:443", true);
    expectOk("tcp://10.0.0.5:3333", "10.0.0.5:3333", false);
    expectOk("stratum://pool.example.org:3333", "pool.example.org:3333", false);

    /* Case-insensitive scheme, whitespace from a paste, one trailing slash. */
    expectOk("STRATUM+SSL://POOL.EXAMPLE.ORG:443", "POOL.EXAMPLE.ORG:443", true);
    expectOk("  Stratum+Tcp://p2pool.io:3333  ", "p2pool.io:3333", false);
    expectOk("stratum+ssl://pool.example.org:443/", "pool.example.org:443", true);

    /* A bare host:port already means plaintext, and is passed through. */
    expectOk("p2pool.io:3333", "p2pool.io:3333", false);
    expectOk("127.0.0.1:18081", "127.0.0.1:18081", false);

    /* A TLS URL must never be silently downgraded, and vice versa. */
    expectOk("TLS://pool.example.org:443", "pool.example.org:443", true);
    expectOk("stratum+tcp://pool.example.org:443", "pool.example.org:443", false);

    expectRejected("", PoolUrlStatus::EMPTY);
    expectRejected("   ", PoolUrlStatus::EMPTY);
    expectRejected("https://pool.example.org:443", PoolUrlStatus::UNSUPPORTED_SCHEME);
    expectRejected("http://pool.example.org:3333", PoolUrlStatus::UNSUPPORTED_SCHEME);
    expectRejected("stratum+udp://pool.example.org:3333", PoolUrlStatus::UNSUPPORTED_SCHEME);
    expectRejected("stratum+ssl://", PoolUrlStatus::BAD_HOST);
    expectRejected("stratum+ssl://pool.example.org", PoolUrlStatus::BAD_PORT);
    expectRejected("pool.example.org", PoolUrlStatus::BAD_PORT);
    expectRejected("pool.example.org:", PoolUrlStatus::BAD_PORT);
    expectRejected("pool.example.org:0", PoolUrlStatus::BAD_PORT);
    expectRejected("pool.example.org:65536", PoolUrlStatus::BAD_PORT);
    expectRejected("pool.example.org:44a", PoolUrlStatus::BAD_PORT);
    expectRejected("stratum+ssl://pool.example.org:443/stratum", PoolUrlStatus::BAD_HOST);
    expectRejected("stratum+ssl://pool.example.org:443?tls=1", PoolUrlStatus::BAD_HOST);
    expectRejected("::1:3333", PoolUrlStatus::BAD_HOST);
    expectRejected("stratum+ssl://[::1]", PoolUrlStatus::BAD_HOST);
    expectOk("[::1]:3333", "[::1]:3333", false);
    expectOk("stratum+ssl://[2001:db8::1]:443", "[2001:db8::1]:443", true);

    if (g_failures != 0) {
        std::printf("\n%d pool url case(s) failed\n", g_failures);
        return 1;
    }

    std::printf("\npool url rules: all cases passed\n");
    return 0;
}
