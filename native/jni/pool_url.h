/*
 * Pool URL normalisation for the JNI bridge.
 *
 * XMRig accepts a pool address either as "host:port" or with a stratum scheme
 * ("stratum+tcp://", "stratum+ssl://", ...). Its own config parser reads the
 * scheme into the URL object and the "tls" key separately, which leaves two
 * places to get TLS wrong: a "stratum+ssl://" URL written next to a hard-coded
 * "tls": false reads as plaintext, and nothing makes the last "tls" key win.
 *
 * The bridge therefore decides TLS once, here: it names the scheme explicitly
 * (case-insensitive), strips it, and hands XMRig a bare "host:port" plus a
 * matching "tls" boolean. Nothing downstream has to guess.
 *
 * Header-only and free of JNI/Android dependencies so the same rules can be
 * compiled and run on the build host (see native/test/pool_url_test.cpp).
 */
#ifndef SHADOWCORE_POOL_URL_H
#define SHADOWCORE_POOL_URL_H

#include <cstdint>
#include <cstdlib>
#include <string>

namespace shadowcore {

enum class PoolUrlStatus {
    OK = 0,
    EMPTY,              /* nothing to connect to */
    UNSUPPORTED_SCHEME, /* recognized "://" but not a scheme we speak */
    BAD_HOST,           /* empty host, or a path/space/ambiguous IPv6 */
    BAD_PORT            /* missing, non-numeric or out of range */
};

struct PoolEndpoint {
    std::string hostAndPort; /* "host:port", IPv6 keeps its brackets */
    std::string host;
    uint16_t    port = 0;
    bool        tls  = false;
};

namespace detail {

inline bool isSpace(char c)
{
    return c == ' ' || c == '\t' || c == '\r' || c == '\n';
}

inline std::string trim(const std::string &value)
{
    std::size_t begin = 0;
    std::size_t end   = value.size();

    while (begin < end && isSpace(value[begin])) {
        ++begin;
    }
    while (end > begin && isSpace(value[end - 1])) {
        --end;
    }

    return value.substr(begin, end - begin);
}

inline std::string lowerAscii(const std::string &value)
{
    std::string out = value;
    for (char &c : out) {
        if (c >= 'A' && c <= 'Z') {
            c = static_cast<char>(c - 'A' + 'a');
        }
    }
    return out;
}

/* A scheme a pool URL may carry. TLS is in the scheme name, nothing else. */
inline bool schemeIsTls(const std::string &scheme)
{
    return scheme == "stratum+ssl" || scheme == "stratum+tls" ||
           scheme == "ssl"         || scheme == "tls";
}

inline bool schemeIsPlain(const std::string &scheme)
{
    return scheme == "stratum+tcp" || scheme == "stratum" || scheme == "tcp";
}

inline bool validHostCharacter(char c)
{
    return c != ' ' && c != '\t' && c != '/' && c != '?' && c != '#' && c != '@';
}

} /* namespace detail */

/*
 * Normalises `raw` into `out`. On failure returns a status other than OK and,
 * when `error` is not null, an English sentence the JNI layer can hand to
 * Kotlin as the start() error string.
 */
inline PoolUrlStatus parsePoolUrl(const std::string &raw, PoolEndpoint *out, std::string *error = nullptr)
{
    auto fail = [error](PoolUrlStatus status, const char *message) {
        if (error != nullptr) {
            *error = message;
        }
        return status;
    };

    const std::string trimmed = detail::trim(raw);
    if (trimmed.empty()) {
        return fail(PoolUrlStatus::EMPTY, "pool url is empty");
    }

    std::string scheme;
    std::string hostPort = trimmed;

    const std::size_t marker = trimmed.find("://");
    if (marker != std::string::npos) {
        scheme   = detail::lowerAscii(detail::trim(trimmed.substr(0, marker)));
        hostPort = detail::trim(trimmed.substr(marker + 3));
    }

    bool tls = false;
    if (!scheme.empty()) {
        if (detail::schemeIsTls(scheme)) {
            tls = true;
        }
        else if (!detail::schemeIsPlain(scheme)) {
            return fail(PoolUrlStatus::UNSUPPORTED_SCHEME,
                        "pool url scheme must be stratum+tcp://, stratum+ssl://, tls:// or host:port");
        }
    }

    /* A single trailing slash is a common paste artifact; anything else in the
     * path position is not a pool address. */
    if (!hostPort.empty() && hostPort.back() == '/') {
        hostPort.pop_back();
    }
    if (hostPort.empty()) {
        return fail(PoolUrlStatus::BAD_HOST, "pool url has no host");
    }

    for (char c : hostPort) {
        if (!detail::validHostCharacter(c)) {
            return fail(PoolUrlStatus::BAD_HOST, "pool url must be a bare host:port, without a path");
        }
    }

    std::string host;
    std::string portText;

    if (hostPort.front() == '[') {
        const std::size_t close = hostPort.find(']');
        if (close == std::string::npos || close + 1 >= hostPort.size() || hostPort[close + 1] != ':') {
            return fail(PoolUrlStatus::BAD_HOST, "pool url IPv6 address must be [addr]:port");
        }
        host     = hostPort.substr(0, close + 1);
        portText = hostPort.substr(close + 2);
    }
    else {
        const std::size_t colon = hostPort.rfind(':');
        if (colon == std::string::npos) {
            return fail(PoolUrlStatus::BAD_PORT, "pool url must include a port (host:port)");
        }
        host     = hostPort.substr(0, colon);
        portText = hostPort.substr(colon + 1);

        /* A bare IPv6 address has no unambiguous host:port split. */
        if (host.find(':') != std::string::npos) {
            return fail(PoolUrlStatus::BAD_HOST, "pool url IPv6 address must be [addr]:port");
        }
    }

    if (host.empty()) {
        return fail(PoolUrlStatus::BAD_HOST, "pool url has no host");
    }
    if (portText.empty()) {
        return fail(PoolUrlStatus::BAD_PORT, "pool url must include a port (host:port)");
    }

    unsigned long port = 0;
    for (char c : portText) {
        if (c < '0' || c > '9') {
            return fail(PoolUrlStatus::BAD_PORT, "pool url port must be a number");
        }
        port = port * 10 + static_cast<unsigned long>(c - '0');
        if (port > 65535) {
            return fail(PoolUrlStatus::BAD_PORT, "pool url port must be between 1 and 65535");
        }
    }
    if (port == 0) {
        return fail(PoolUrlStatus::BAD_PORT, "pool url port must be between 1 and 65535");
    }

    if (out != nullptr) {
        out->host        = host;
        out->port        = static_cast<uint16_t>(port);
        out->tls         = tls;
        out->hostAndPort = host + ":" + std::to_string(port);
    }

    return PoolUrlStatus::OK;
}

} /* namespace shadowcore */

#endif /* SHADOWCORE_POOL_URL_H */
