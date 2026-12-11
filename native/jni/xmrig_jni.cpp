/*
 * XMRig / RandomX JNI bridge for the Android app (PoC).
 *
 * Design notes (see report):
 *  - Lifecycle runs on a dedicated native loop thread; the Kotlin caller never
 *    blocks in uv_run(). startMining() waits only until init/start returned.
 *  - Stats are PULL only: a native sampler thread refreshes a POD snapshot once
 *    per second through a seqlock; getStatsSnapshot() copies it without taking a
 *    lock and without any callback into Kotlin. No JNI call ever happens on a
 *    libuv worker thread.
 *  - Before RandomX is created an exec-memory probe runs. If anonymous
 *    executable memory is unavailable (hardened kernels / no execmem), RandomX
 *    is switched to its interpreter so the miner degrades instead of crashing.
 *
 * Kotlin side: com.corejbh.shadowcore.miner.NativeMiner (ShadowCore).
 */

#include <jni.h>
#include <android/log.h>
#include <uv.h>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <thread>

#include <errno.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include "3rdparty/rapidjson/document.h"
#include "3rdparty/rapidjson/stringbuffer.h"
#include "3rdparty/rapidjson/writer.h"

#include "pool_url.h"

#include "backend/common/Hashrate.h"
#include "backend/common/interfaces/IBackend.h"
#include "base/api/interfaces/IApiRequest.h"
#include "base/crypto/Algorithm.h"
#include "base/io/log/Log.h"
#include "base/kernel/Process.h"
#include "base/kernel/interfaces/ILogBackend.h"
#include "base/net/stratum/Job.h"
#include "base/tools/String.h"
#include "core/Controller.h"
#include "core/Miner.h"
#include "crypto/rx/RxCache.h"
#include "net/Network.h"

#define LOG_TAG "XmrigJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern int optind;  /* getopt state, reset before each config parse */

namespace {

enum EngineState : int32_t {
    STATE_IDLE       = 0,
    STATE_STARTING   = 1,
    STATE_CONNECTING = 2,
    STATE_MINING     = 3,
    STATE_STOPPING   = 4,
    STATE_STOPPED    = 5,
    STATE_ERROR      = 6
};

enum ExecMemMode : int32_t {
    EXECMEM_RWX     = 0,   /* RandomX JIT works as-is */
    EXECMEM_WX      = 1,   /* only RW -> mprotect(RX); RandomX needs a JIT change */
    EXECMEM_BLOCKED = 2    /* no executable anonymous memory at all */
};

/*
 * The pool's TLS identity for this session, as reported to Kotlin. The engine
 * verifies the certificate against "tls-fingerprint" before it sends a login, so
 * VERIFIED means a pinned handshake really completed and MISMATCH means the
 * certificate differed and the connection was dropped.
 */
enum TlsStatus : int32_t {
    TLS_OFF        = 0,
    TLS_UNVERIFIED = 1,
    TLS_VERIFIED   = 2,
    TLS_MISMATCH   = 3,
    TLS_FAILED     = 4
};

/* ---- snapshot published by the sampler, read by JNI ---------------------- */

struct StatsSnapshot {
    /* When the sampler produced this, epoch milliseconds. The service copies it
     * into the snapshot file and the UI reads freshness from it, not from the
     * file's mtime (an mmap write does not reliably bump that). */
    uint64_t tsMs;
    int32_t  state;
    int32_t  jit;
    int32_t  execmem;
    uint32_t activeThreads;
    uint64_t accepted;
    uint64_t rejected;
    uint64_t totalShares;
    uint64_t hashesTotal;
    uint64_t difficulty;
    uint64_t uptimeSec;
    double   hs10;
    double   hs60;
    double   hs900;
    int32_t  tls;                 /* TlsStatus */
    char     pool[128];
    char     algo[32];
};

std::atomic<uint32_t> g_seq(0);
StatsSnapshot         g_snap;          /* written only by the sampler */

/*
 * Seqlock, with the fences spelled out because ARM64 is the only target: g_snap
 * is a plain struct, so the seq increment alone does not order its stores. The
 * release fence after the copy keeps the payload stores before the even seq,
 * and the acquire fence on the reader side keeps its copy before the re-check.
 * (The snapshot file adds a CRC32 as a second net for the Kotlin reader.)
 */
inline void publish(const StatsSnapshot &s)
{
    g_seq.fetch_add(1, std::memory_order_acq_rel);   /* odd: write in progress */
    std::atomic_thread_fence(std::memory_order_release);
    g_snap = s;
    std::atomic_thread_fence(std::memory_order_release);
    g_seq.fetch_add(1, std::memory_order_acq_rel);   /* even: consistent */
}

inline bool readSnapshot(StatsSnapshot *out)
{
    for (int attempt = 0; attempt < 8; ++attempt) {
        const uint32_t s1 = g_seq.load(std::memory_order_acquire);
        if (s1 & 1u) {
            continue;
        }

        *out = g_snap;
        std::atomic_thread_fence(std::memory_order_acquire);

        if (s1 == g_seq.load(std::memory_order_acquire)) {
            return true;
        }
    }

    return false;
}

/* ---- engine ------------------------------------------------------------- */

struct Engine
{
    std::mutex              mutex;          /* lifecycle only: start/stop */
    std::unique_ptr<xmrig::Process>    process;
    std::shared_ptr<xmrig::Controller> controller;
    std::thread             loopThread;
    std::thread             samplerThread;

    std::atomic<bool>       running{false};
    std::atomic<bool>       stopRequested{false};
    std::atomic<int32_t>    state{STATE_IDLE};
    std::atomic<int32_t>    jit{0};
    std::atomic<int32_t>    execmem{EXECMEM_BLOCKED};

    /* start hand-shake */
    std::mutex              startMutex;
    std::condition_variable startCv;
    bool                    startDone = false;
    bool                    startOk   = false;
    std::string             startError;

    std::string             lastError;
    std::string             poolUrl;
    uint64_t                startedAtMs = 0;

    /* The pool's TLS pin as configured for this session (64 hex, or empty).
     * Written under mutex in nativeStart before the loop thread exists. */
    std::string             tlsPin;
    bool                    tlsEnabled = false;
};

Engine g_engine;

/*
 * TLS verdicts that only the log knows about. XMRig's Client::Tls closes the
 * connection on a fingerprint mismatch and then reconnects with a delay, without
 * exposing the reason through /2/summary; the error line is the only signal. The
 * watcher sets these once per start and the snapshot reports them until the next
 * session, so the UI can say "blocked" instead of "connecting" forever.
 */
std::atomic<bool> g_tlsMismatch{false};
std::atomic<bool> g_tlsFailed{false};

class TlsLogWatch : public xmrig::ILogBackend
{
public:
    void print(uint64_t, int, const char *line, size_t, size_t, bool) override
    {
        if (line == nullptr) {
            return;
        }

        /* "[host:port] Failed to verify server certificate fingerprint" */
        if (std::strstr(line, "certificate fingerprint") != nullptr) {
            g_tlsMismatch.store(true, std::memory_order_release);
        }
        else if (std::strstr(line, "Failed to get server certificate") != nullptr) {
            g_tlsFailed.store(true, std::memory_order_release);
        }
    }
};

/* Log::destroy() only runs in the CLI app, so one backend lives for the process. */
bool g_tlsLogWatchAdded = false;

void ensureTlsLogWatch()
{
    if (g_tlsLogWatchAdded) {
        return;
    }

    xmrig::Log::add(new TlsLogWatch());
    g_tlsLogWatchAdded = true;
}

uint64_t nowMs()
{
    using namespace std::chrono;
    return duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count();
}

/* Wall clock, so the value in the JSON means the same thing to Kotlin. */
uint64_t epochMs()
{
    using namespace std::chrono;
    return duration_cast<milliseconds>(system_clock::now().time_since_epoch()).count();
}

std::string jstr(JNIEnv *env, jstring value)
{
    if (value == nullptr) {
        return std::string();
    }

    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string out = chars ? chars : "";
    if (chars) {
        env->ReleaseStringUTFChars(value, chars);
    }

    return out;
}

/* ---- exec-memory probe -------------------------------------------------- */

int32_t probeExecMem()
{
    const size_t page = 4096;
    const uint32_t kRet = 0xD65F03C0u;   /* aarch64: ret */

    /* (1) exactly what RandomX does today: one RWX mapping, then execute. */
    void *mem = mmap(nullptr, page, PROT_READ | PROT_WRITE | PROT_EXEC,
                     MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (mem != MAP_FAILED) {
        uint32_t *code = static_cast<uint32_t *>(mem);
        code[0] = kRet;
        __builtin___clear_cache(reinterpret_cast<char *>(mem),
                                reinterpret_cast<char *>(mem) + sizeof(uint32_t));
        int (*fn)() = reinterpret_cast<int (*)()>(mem);
        volatile int rc = fn();
        (void) rc;
        munmap(mem, page);

        return EXECMEM_RWX;
    }

    const int rwxErrno = errno;

    /* (2) W^X staged mapping: RW -> mprotect(RX). Some hardened kernels allow
     *     this while refusing RWX; the current RandomX code path still needs (1). */
    mem = mmap(nullptr, page, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (mem != MAP_FAILED) {
        uint32_t *code = static_cast<uint32_t *>(mem);
        code[0] = kRet;
        if (mprotect(mem, page, PROT_READ | PROT_EXEC) == 0) {
            __builtin___clear_cache(reinterpret_cast<char *>(mem),
                                    reinterpret_cast<char *>(mem) + sizeof(uint32_t));
            int (*fn)() = reinterpret_cast<int (*)()>(mem);
            volatile int rc = fn();
            (void) rc;
            munmap(mem, page);

            return EXECMEM_WX;
        }
        munmap(mem, page);
    }

    LOGE("execmem probe failed: RWX errno=%d, RW->RX errno=%d", rwxErrno, errno);
    return EXECMEM_BLOCKED;
}

/* ---- in-process /2/summary request -------------------------------------- */

class JniApiRequest : public xmrig::IApiRequest
{
public:
    explicit JniApiRequest(const char *url)
        : m_url(url)
    {
        m_doc.SetObject();
    }

    bool accept() override                          { m_accepted = true; return true; }
    bool hasParseError() const override             { return false; }
    bool isDone() const override                    { return m_accepted; }
    bool isNew() const override                     { return true; }
    bool isRestricted() const override              { return false; }
    const rapidjson::Value &json() const override   { return m_emptyDoc; }
    const xmrig::String &rpcMethod() const override { return m_empty; }
    const xmrig::String &url() const override       { return m_url; }
    int version() const override                    { return 2; }
    Method method() const override                  { return METHOD_GET; }
    rapidjson::Document &doc() override             { return m_doc; }
    rapidjson::Value &reply() override              { return m_doc; }
    RequestType type() const override               { return REQ_SUMMARY; }
    Source source() const override                  { return SOURCE_HTTP; }
    void done(int) override                         {}
    void setRpcError(int, const char * = nullptr) override {}
    void setRpcResult(rapidjson::Value &) override  {}

private:
    rapidjson::Document m_doc;
    rapidjson::Document m_emptyDoc;
    xmrig::String       m_url;
    xmrig::String       m_empty;
    bool                m_accepted = false;
};

/*
 * The verdict the UI reads. A live TLS session with a configured pin is VERIFIED
 * because XMRig only reaches login() after its fingerprint check passed; without
 * a pin a live session is UNVERIFIED, which is exactly what it is.
 */
int32_t tlsVerdict(bool tlsUp)
{
    if (!g_engine.tlsEnabled) {
        return TLS_OFF;
    }

    if (!tlsUp) {
        if (g_tlsMismatch.load(std::memory_order_acquire)) {
            return TLS_MISMATCH;
        }
        if (g_tlsFailed.load(std::memory_order_acquire)) {
            return TLS_FAILED;
        }

        return TLS_UNVERIFIED;
    }

    return g_engine.tlsPin.empty() ? TLS_UNVERIFIED : TLS_VERIFIED;
}

void fillSnapshot(StatsSnapshot &s)
{
    std::memset(&s, 0, sizeof(s));

    s.tsMs      = epochMs();
    s.state     = g_engine.state.load(std::memory_order_relaxed);
    s.jit       = g_engine.jit.load(std::memory_order_relaxed);
    s.execmem   = g_engine.execmem.load(std::memory_order_relaxed);
    s.tls       = tlsVerdict(false);
    s.uptimeSec = g_engine.startedAtMs
        ? (nowMs() - g_engine.startedAtMs) / 1000
        : 0;

    if (!g_engine.controller) {
        return;
    }

    xmrig::Miner   *miner   = g_engine.controller->miner();
    xmrig::Network *network = g_engine.controller->network();

    JniApiRequest req("/2/summary");
    if (miner) {
        miner->onRequest(req);
    }
    if (network) {
        network->onRequest(req);
    }

    const rapidjson::Value &doc = req.doc();

    if (doc.HasMember("hashrate")) {
        const rapidjson::Value &hr = doc["hashrate"];
        if (hr.HasMember("total") && hr["total"].IsArray() && hr["total"].Size() >= 3) {
            s.hs10  = hr["total"][0].GetDouble();
            s.hs60  = hr["total"][1].GetDouble();
            s.hs900 = hr["total"][2].GetDouble();
        }
    }

    if (doc.HasMember("results")) {
        const rapidjson::Value &r = doc["results"];
        if (r.HasMember("shares_good"))  { s.accepted    = r["shares_good"].GetUint64(); }
        if (r.HasMember("shares_total")) { s.totalShares = r["shares_total"].GetUint64(); }
        if (r.HasMember("diff_current")) { s.difficulty  = r["diff_current"].GetUint64(); }
        if (r.HasMember("hashes_total")) { s.hashesTotal = r["hashes_total"].GetUint64(); }
        s.rejected = s.totalShares > s.accepted ? s.totalShares - s.accepted : 0;
    }

    if (doc.HasMember("connection")) {
        const rapidjson::Value &c = doc["connection"];
        if (c.HasMember("pool") && c["pool"].IsString()) {
            std::snprintf(s.pool, sizeof(s.pool), "%s", c["pool"].GetString());
        }
        /* A live TLS session reports its version; null means no handshake yet. */
        const bool tlsUp = c.HasMember("tls") && c["tls"].IsString();
        s.tls = tlsVerdict(tlsUp);
    }

    if (miner) {
        const std::vector<xmrig::IBackend *> &backends = miner->backends();
        uint32_t threads = 0;
        for (xmrig::IBackend *backend : backends) {
            const xmrig::Hashrate *hr = backend->hashrate();
            if (hr) {
                threads += static_cast<uint32_t>(hr->threads());
            }
        }
        s.activeThreads = threads;

        const xmrig::Job job = miner->job();
        std::snprintf(s.algo, sizeof(s.algo), "%s", job.algorithm().name());
    }
}

void samplerLoop()
{
    while (!g_engine.stopRequested.load(std::memory_order_acquire)) {
        StatsSnapshot s;
        fillSnapshot(s);

        if (s.state == STATE_CONNECTING && s.difficulty > 0) {
            s.state = STATE_MINING;
            g_engine.state.store(STATE_MINING, std::memory_order_release);
        }

        publish(s);
        std::this_thread::sleep_for(std::chrono::milliseconds(1000));
    }
}

/* ---- config ------------------------------------------------------------- */

/*
 * `endpoint` is already normalised by parsePoolUrl(): a bare "host:port" with
 * TLS named separately, never a scheme. Writing the scheme here as well as
 * "tls" would leave two sources of truth for the same decision.
 *
 * `tlsPin` is the pool's DER SHA-256 as 64 hex, or empty. XMRig compares it
 * itself and closes the connection before login on a mismatch, so the pin never
 * becomes an app-side courtesy check.
 */
bool buildConfig(std::string &out, const shadowcore::PoolEndpoint &endpoint,
                 const std::string &user, int threads, bool lightMode,
                 const std::string &tlsPin)
{
    using namespace rapidjson;

    Document doc;
    doc.SetObject();
    Document::AllocatorType &a = doc.GetAllocator();

    doc.AddMember("background", true, a);
    doc.AddMember("colors", false, a);
    doc.AddMember("title", false, a);
    doc.AddMember("autosave", false, a);
    doc.AddMember("watch", false, a);
    doc.AddMember("syslog", false, a);
    doc.AddMember("log-file", Value(kNullType), a);
    doc.AddMember("donate-level", 1, a);

    Value http(kObjectType);
    http.AddMember("enabled", false, a);
    doc.AddMember("http", http, a);

    Value api(kObjectType);
    api.AddMember("id", Value(kNullType), a);
    doc.AddMember("api", api, a);

    Value rx(kObjectType);
    rx.AddMember("mode", Value(lightMode ? "light" : "auto", a), a);
    rx.AddMember("1gb-pages", false, a);
    rx.AddMember("rdmsr", false, a);
    rx.AddMember("wrmsr", false, a);
    rx.AddMember("numa", false, a);
    doc.AddMember("randomx", rx, a);

    Value cpu(kObjectType);
    cpu.AddMember("enabled", true, a);
    cpu.AddMember("huge-pages", true, a);
    cpu.AddMember("yield", true, a);
    cpu.AddMember("asm", true, a);
    cpu.AddMember("cn/0", false, a);
    cpu.AddMember("cn-lite/0", false, a);

    Value threadsArray(kArrayType);
    for (int i = 0; i < threads; ++i) {
        Value t(kArrayType);
        t.PushBack(1, a);
        t.PushBack(i, a);
        threadsArray.PushBack(t, a);
    }
    cpu.AddMember("rx", threadsArray, a);
    doc.AddMember("cpu", cpu, a);

    Value pools(kArrayType);
    Value pool(kObjectType);
    pool.AddMember("coin", "monero", a);
    pool.AddMember("url", Value(endpoint.hostAndPort.c_str(), a), a);
    pool.AddMember("user", Value(user.c_str(), a), a);
    pool.AddMember("pass", "x", a);
    pool.AddMember("keepalive", true, a);
    pool.AddMember("tls", endpoint.tls, a);
    if (endpoint.tls && !tlsPin.empty()) {
        pool.AddMember("tls-fingerprint", Value(tlsPin.c_str(), a), a);
    }
    pools.PushBack(pool, a);
    doc.AddMember("pools", pools, a);

    StringBuffer buffer;
    Writer<StringBuffer> writer(buffer);
    if (!doc.Accept(writer)) {
        return false;
    }

    out.assign(buffer.GetString(), buffer.GetSize());
    return true;
}

bool writeFile(const std::string &path, const std::string &data)
{
    FILE *f = std::fopen(path.c_str(), "wb");
    if (!f) {
        return false;
    }

    const size_t written = std::fwrite(data.data(), 1, data.size(), f);
    std::fclose(f);

    return written == data.size();
}

void signalStart(bool ok, const std::string &error)
{
    std::lock_guard<std::mutex> lock(g_engine.startMutex);
    g_engine.startOk    = ok;
    g_engine.startError = error;
    g_engine.startDone  = true;
    g_engine.startCv.notify_all();
}

/* ---- loop thread -------------------------------------------------------- */

void loopThreadMain(std::string configPath)
{
    /* Base reads the config through getopt_long, which is process-global;
     * reset it so a restart parses the file again. */
    optind = 0;

    static char arg0[] = "xmrig";
    static char arg1[] = "-c";
    static char arg2[512];
    static char arg3[] = "--no-color";
    static char arg4[] = "--background";
    std::snprintf(arg2, sizeof(arg2), "%s", configPath.c_str());

    char *argv[] = { arg0, arg1, arg2, arg3, arg4, nullptr };
    const int argc = 5;

    g_engine.process.reset(new xmrig::Process(argc, argv));
    g_engine.controller = std::make_shared<xmrig::Controller>(g_engine.process.get());

    if (!g_engine.controller->isReady()) {
        LOGE("config load failed: %s", configPath.c_str());
        g_engine.state.store(STATE_ERROR);
        signalStart(false, "config load failed");

        return;
    }

    g_engine.controller->init();
    g_engine.controller->start();
    g_engine.startedAtMs = nowMs();
    g_engine.state.store(STATE_CONNECTING);
    g_engine.running.store(true);

    LOGI("miner started (jit=%d, execmem=%d)",
         g_engine.jit.load(), g_engine.execmem.load());
    signalStart(true, "");

    g_engine.samplerThread = std::thread(samplerLoop);

    /* The loop is driven from this thread only; uv_stop() is never called from
     * another thread. A 20 ms tick is negligible next to RandomX work. */
    while (!g_engine.stopRequested.load(std::memory_order_acquire)) {
        uv_run(uv_default_loop(), UV_RUN_NOWAIT);
        std::this_thread::sleep_for(std::chrono::milliseconds(20));
    }

    g_engine.state.store(STATE_STOPPING);

    if (g_engine.samplerThread.joinable()) {
        g_engine.samplerThread.join();
    }

    g_engine.controller->stop();
    g_engine.controller.reset();
    g_engine.process.reset();

    g_engine.running.store(false);
    g_engine.startedAtMs = 0;
    g_engine.state.store(STATE_STOPPED);

    StatsSnapshot empty;
    std::memset(&empty, 0, sizeof(empty));
    empty.tsMs    = epochMs();
    empty.state   = STATE_STOPPED;
    empty.jit     = g_engine.jit.load();
    empty.execmem = g_engine.execmem.load();
    empty.tls     = tlsVerdict(false);
    publish(empty);

    LOGI("miner stopped");
}

} /* namespace */


extern "C" {

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeVersion(JNIEnv *env, jobject)
{
    return env->NewStringUTF("XMRig 6.27.0 / RandomX (arm64-v8a) \u00B7 ABI 3");
}

JNIEXPORT jint JNICALL
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeProbeExecMem(JNIEnv *, jobject)
{
    return probeExecMem();
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStart(JNIEnv *env, jobject,
                                                    jstring poolUrl, jstring wallet,
                                                    jstring worker, jint threads,
                                                    jboolean lightMode, jstring cacheDir,
                                                    jstring tlsFingerprintHex)
{
    std::lock_guard<std::mutex> lock(g_engine.mutex);

    /* A previous run that failed before it settled may still be joinable. */
    if (g_engine.loopThread.joinable()) {
        g_engine.stopRequested.store(true);
        g_engine.loopThread.join();
        g_engine.stopRequested.store(false);
    }

    const std::string rawUrl    = jstr(env, poolUrl);
    const std::string walletStr = jstr(env, wallet);
    const std::string workerStr = jstr(env, worker);
    const std::string dir       = jstr(env, cacheDir);
    std::string pin             = jstr(env, tlsFingerprintHex);

    if (rawUrl.empty() || walletStr.empty()) {
        return env->NewStringUTF("pool url and wallet are required");
    }
    if (dir.empty()) {
        return env->NewStringUTF("cache dir is required");
    }

    /* One place decides TLS: a stratum+tcp/ssl/tls scheme, a bare host:port,
     * or a clear error. The config then carries host:port and "tls" together. */
    shadowcore::PoolEndpoint endpoint;
    std::string urlError;
    if (shadowcore::parsePoolUrl(rawUrl, &endpoint, &urlError) != shadowcore::PoolUrlStatus::OK) {
        g_engine.lastError = urlError;
        LOGI("pool url rejected: %s", urlError.c_str());
        return env->NewStringUTF(urlError.c_str());
    }

    /* The pin is validated here, not in the config writer: a 63-character or
     * non-hex value would silently never match and look like a pool problem. */
    if (!pin.empty()) {
        if (pin.size() != 64) {
            g_engine.lastError = "tls fingerprint must be 64 hex characters";
            return env->NewStringUTF(g_engine.lastError.c_str());
        }
        for (char &c : pin) {
            if (c >= 'A' && c <= 'F') {
                c = static_cast<char>(c - 'A' + 'a');
            }
            const bool hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) {
                g_engine.lastError = "tls fingerprint must be 64 hex characters";
                return env->NewStringUTF(g_engine.lastError.c_str());
            }
        }
        if (!endpoint.tls) {
            g_engine.lastError = "a TLS fingerprint needs a TLS pool";
            return env->NewStringUTF(g_engine.lastError.c_str());
        }
    }

    const int threadCount = threads > 0 ? threads : 1;
    std::string user = walletStr;
    if (!workerStr.empty()) {
        user += ".";
        user += workerStr;
    }

    /* 1. exec memory probe -> JIT or interpreter */
    const int32_t mode = probeExecMem();
    g_engine.execmem.store(mode);
    const bool jit = (mode == EXECMEM_RWX);
    g_engine.jit.store(jit ? 1 : 0);
    xmrig::RxCache::setJitAllowed(jit);

    if (!jit) {
        LOGI("executable memory unavailable (mode=%d): RandomX interpreter", mode);
    }

    /* 2. config */
    std::string config;
    if (!buildConfig(config, endpoint, user, threadCount, lightMode == JNI_TRUE, pin)) {
        return env->NewStringUTF("config build failed");
    }

    mkdir(dir.c_str(), 0700);
    const std::string configPath = dir + "/xmrig-config.json";
    if (!writeFile(configPath, config)) {
        return env->NewStringUTF("cannot write config");
    }

    /* 3. start, wait for the loop thread to finish init/start */
    {
        std::lock_guard<std::mutex> handshake(g_engine.startMutex);
        g_engine.startDone  = false;
        g_engine.startOk    = false;
        g_engine.startError.clear();
    }

    g_engine.stopRequested.store(false);
    g_engine.state.store(STATE_STARTING);
    g_engine.poolUrl = endpoint.hostAndPort;
    g_engine.tlsPin = pin;
    g_engine.tlsEnabled = endpoint.tls;
    g_tlsMismatch.store(false, std::memory_order_release);
    g_tlsFailed.store(false, std::memory_order_release);
    ensureTlsLogWatch();
    g_engine.lastError.clear();

    g_engine.loopThread = std::thread(loopThreadMain, configPath);

    std::string error;
    {
        std::unique_lock<std::mutex> handshake(g_engine.startMutex);
        g_engine.startCv.wait_for(handshake, std::chrono::seconds(15), [] {
            return g_engine.startDone;
        });

        if (!g_engine.startDone) {
            error = "start timeout";
        }
        else if (!g_engine.startOk) {
            error = g_engine.startError;
        }
    }

    if (!error.empty()) {
        if (error == "start timeout") {
            g_engine.stopRequested.store(true);   /* loop thread unwinds itself */
        }
        else if (g_engine.loopThread.joinable()) {
            g_engine.loopThread.join();
        }

        g_engine.state.store(STATE_ERROR);
        g_engine.lastError = error;

        return env->NewStringUTF(error.c_str());
    }

    return env->NewStringUTF("");
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStop(JNIEnv *, jobject)
{
    std::lock_guard<std::mutex> lock(g_engine.mutex);

    if (g_engine.loopThread.joinable()) {
        g_engine.stopRequested.store(true);
        g_engine.loopThread.join();
        g_engine.stopRequested.store(false);
    }

    g_engine.running.store(false);
    g_engine.state.store(STATE_STOPPED);

    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeIsMining(JNIEnv *, jobject)
{
    return g_engine.running.load() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeGetStatsSnapshot(JNIEnv *env, jobject)
{
    StatsSnapshot s;
    if (!readSnapshot(&s)) {
        std::memset(&s, 0, sizeof(s));
        s.tsMs    = epochMs();
        s.state   = g_engine.state.load();
        s.jit     = g_engine.jit.load();
        s.execmem = g_engine.execmem.load();
    }

    static const char *kStates[] = {
        "IDLE", "STARTING", "CONNECTING", "MINING", "STOPPING", "STOPPED", "ERROR"
    };
    const char *stateName = (s.state >= 0 && s.state <= STATE_ERROR)
        ? kStates[s.state] : "UNKNOWN";

    static const char *kTls[] = { "OFF", "UNVERIFIED", "VERIFIED", "MISMATCH", "FAILED" };
    const char *tlsName = (s.tls >= TLS_OFF && s.tls <= TLS_FAILED) ? kTls[s.tls] : "UNVERIFIED";

    char json[960];
    std::snprintf(json, sizeof(json),
        "{\"state\":\"%s\",\"ts\":%llu,\"hashrateHs\":%.1f,\"hashrateHs60\":%.1f,\"hashrateHs15m\":%.1f,"
        "\"accepted\":%llu,\"rejected\":%llu,\"totalShares\":%llu,\"hashesTotal\":%llu,"
        "\"difficulty\":%llu,\"activeThreads\":%u,\"jitActive\":%s,\"execMemMode\":%d,"
        "\"algo\":\"%s\",\"pool\":\"%s\",\"tls\":\"%s\",\"uptimeSec\":%llu}",
        stateName,
        static_cast<unsigned long long>(s.tsMs),
        s.hs10, s.hs60, s.hs900,
        static_cast<unsigned long long>(s.accepted),
        static_cast<unsigned long long>(s.rejected),
        static_cast<unsigned long long>(s.totalShares),
        static_cast<unsigned long long>(s.hashesTotal),
        static_cast<unsigned long long>(s.difficulty),
        s.activeThreads,
        s.jit ? "true" : "false",
        s.execmem,
        s.algo,
        s.pool,
        tlsName,
        static_cast<unsigned long long>(s.uptimeSec));

    return env->NewStringUTF(json);
}

JNIEXPORT jstring JNICALL
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeLastError(JNIEnv *env, jobject)
{
    std::lock_guard<std::mutex> lock(g_engine.mutex);

    return env->NewStringUTF(g_engine.lastError.c_str());
}

} /* extern "C" */
