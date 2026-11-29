# ShadowCore — 네이티브 엔진(XMRig/RandomX) JNI 인터페이스 초안

대상: `com.corejbh.shadowcore` (MINE 탭 담당 Kotlin/Compose 작업용)
작성: XMRig 6.27.0 arm64-v8a 크로스컴파일 PoC 결과 기준 (2026-11-29)

---

## 1. 산출물

| 파일 | 크기 | 내용 |
|---|---|---|
| `out/arm64-v8a/libxmrig.so` | 9,150,528 B (8.7 MiB) | 전체 알고리즘 + TLS(OpenSSL 정적) |
| `out/arm64-v8a-slim/libxmrig.so` | 8,294,952 B (7.9 MiB) | RandomX/Argon2만, TLS 포함 |
| `out/arm64-v8a-notls/libxmrig.so` | 2,114,080 B (2.0 MiB) | RandomX/Argon2만, TLS 없음(평문 stratum) |
| `out/arm64-v8a/xmrig` | 7,808,160 B (7.4 MiB) | CLI 실행 파일(검증·벤치용, 앱에는 미탑재) |

세 `.so` 모두 `ELF64 / AArch64 / DYN`, `LOAD` 세그먼트 `Align 0x4000`(16 KB),
`NEEDED`는 `libdl, liblog, libm, libc`뿐이며 `libc++_shared.so` 의존이 없다
(`-static-libstdc++`). APK의 `jniLibs/arm64-v8a/`에 그대로 넣으면 된다.

> 크기 결정: OpenSSL 정적 링크가 약 7 MiB를 차지한다. 모네로 풀 대부분이 평문
> stratum(3333/5555/7777 등)을 제공하므로, 앱 기본은 **notls(2.0 MiB)** 로 두고
> 사용자가 "TLS 풀" 을 켤 때만 TLS 빌드를 쓰는 2-변형 배포를 권장한다.
> (두 빌드는 ABI가 달라 한 APK에 동시에 넣을 수 없고, flavor/ABI split으로 나눈다.)

## 2. Kotlin 쪽 선언 (그대로 붙일 수 있음)

`app/NativeMiner.kt` 파일이 이 문서의 구현 예시다. JNI 심볼 이름이 클래스명에
묶여 있으므로 **`object NativeMiner`를 `com.corejbh.shadowcore.miner` 패키지에
두고 메서드 이름을 바꾸지 말 것**.

```kotlin
object NativeMiner {
    init { System.loadLibrary("xmrig") }          // libxmrig.so

    external fun nativeVersion(): String
    external fun nativeProbeExecMem(): Int        // 0 RWX, 1 W^X만, 2 실행불가
    external fun nativeStart(
        poolUrl: String, wallet: String, worker: String,
        threads: Int, lightMode: Boolean, cacheDir: String
    ): String                                     // "" = 성공, 그 외 = 오류 메시지
    external fun nativeStop(): Boolean
    external fun nativeIsMining(): Boolean
    external fun nativeGetStatsSnapshot(): String // JSON, 논블로킹
    external fun nativeLastError(): String
}
```

C 쪽 심볼: `Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStart` 등 7개
(`llvm-nm -D`로 확인 완료).

## 3. 스레드 모델 (콜백 없음, Pull 전용)

```
Kotlin (Dispatchers.Default)                네이티브
────────────────────────────                ────────────────────────────────────
nativeStart() ──────────► start 스레드 spawn
                          │ Process → Controller → init() → start()
                          │ (uv_default_loop를 이 스레드에서 only)
              ◄── start 완료(또는 오류) 통지 (condvar, 최대 15 s)
                          │
                          ├─ loop 스레드: uv_run(NOWAIT) + 20 ms sleep 반복
                          └─ sampler 스레드: 1 s 마다 /2/summary 를 in-process로
                                             읽어 POD 스냅샷에 seqlock 저장

코루틴 1 s 폴링 ─► nativeGetStatsSnapshot()  ← seqlock 읽기(뮤텍스·할당 없음)
nativeStop() ────► stop 플래그 → loop 스레드 join → controller->stop()
```

* libuv 워커/loop 스레드에서 **Kotlin을 절대 호출하지 않는다**. JNI 호출은
  Kotlin→C 방향뿐이다.
* `uv_stop()`은 다른 스레드에서 호출하지 않는다(uv 스레드 안전성 회피).
  loop은 `UV_RUN_NOWAIT` + 20 ms 슬립으로 돌리고 stop 플래그로 빠져나온다.
* `getStatsSnapshot()`은 1 s 마다 sampler가 갱신한 고정 크기 struct를
  seqlock(`g_seq` 짝수/홀수)으로 복사한다. Kotlin 쪽 1 s 폴링과 주기가 같아
  같은 값을 두 번 읽을 수 있다(정상).

## 4. 상태 머신

`IDLE → STARTING → CONNECTING → MINING → STOPPING → STOPPED`, 실패 시 `ERROR`.

| state | 의미 | UI |
|---|---|---|
| `STARTING` | config 파싱/컨트롤러 초기화 중 | 스피너 |
| `CONNECTING` | 풀 TCP 연결·로그인 대기 | "풀 연결 중" |
| `MINING` | job 수신(difficulty > 0) | H/s 표시 |
| `ERROR` | `nativeLastError()` 참조 | 오류 카드 + 재시도 |

## 5. 스냅샷 JSON

```json
{
  "state": "MINING",
  "hashrateHs": 412.3, "hashrateHs60": 398.1, "hashrateHs15m": 0.0,
  "accepted": 3, "rejected": 0, "totalShares": 3, "hashesTotal": 1048576,
  "difficulty": 60000, "activeThreads": 6,
  "jitActive": true, "execMemMode": 0,
  "algo": "rx/0", "pool": "pool.supportxmr.com:3333", "uptimeSec": 128
}
```

* `hashrateHs / 60 / 15m` = 10초·60초·15분 평균 (XMRig `Hashrate::calc`).
* `difficulty` = 현재 job difficulty(풀 raw 값).
* `activeThreads` = RandomX VM 스레드 수(요청한 `threads`와 같아야 정상).
* `jitActive` = RandomX가 JIT로 동작 중인지.
* `execMemMode` = 시작 시 exec-memory 프로브 결과(0 RWX / 1 W^X만 / 2 불가).

## 6. JIT 프로브와 Interpreter 폴백 (GrapheneOS 대응)

`nativeStart()`는 RandomX를 만들기 **전에** 아래를 실제로 실행해 본다.

1. `mmap(PROT_READ|WRITE|EXEC)` → `ret`(0xD65F03C0) 한 개 기록 → 실행 → 성공하면 `0`.
   (RandomX `allocExecutableMemory`가 쓰는 바로 그 방식)
2. 실패하면 `mmap(RW)` → `mprotect(RX)` → 실행 → 성공하면 `1`.
   (하드닝 커널이 W^X 단계만 허용하는 경우. 현재 RandomX 코드 경로로는 JIT 불가)
3. 둘 다 실패하면 `2`.

결과가 `0`이 아니면 `xmrig::RxCache::setJitAllowed(false)`로 RandomX 캐시를
JIT 컴파일러 없이 생성한다 → 모든 VM이 portable interpreter로 동작하고
크래시 대신 성능만 떨어진다(JIT 대비 수 배~수십 배 느림, 기기별 상이).

UI 배지: `execBadge`

| 조건 | 배지 |
|---|---|
| `jitActive == true` | `JIT` (녹색) |
| `execMemMode == 1` | `INTERPRETER` (노랑, "이 기기는 W^X만 허용") |
| `execMemMode == 2` | `BLOCKED` (빨강, "실행 메모리 차단") |

`nativeProbeExecMem()`은 마이닝 없이 배지만 미리 확인할 때 쓴다(설정 화면).

## 7. 메모리 옵션 (Light / Fast)

| 모드 | RandomX 메모리 | 조건 |
|---|---|---|
| `light` (JNI `lightMode=true`) | cache 256 MiB + 스레드당 2 MiB | 모든 기기 |
| `fast` (`lightMode=false` → `"auto"`) | dataset 2080 MiB + cache 256 MiB | 총 RAM ≳ 2.3 GB 일 때만 실제 fast, 아니면 자동 light |

XMRig `randomx.mode`는 `auto|fast|light`이며, `auto`는
`uv_get_total_memory() < (2080 + 256) MiB` 이면 light로 떨어진다
(`src/crypto/rx/RxDataset.cpp:212`). JNI는 `lightMode` 그대로 `light`/`auto`를 넣는다.
추가로 JNI가 고정하는 값: `randomx.1gb-pages=false`, `rdmsr=false`, `wrmsr=false`,
`numa=false`, `cpu.huge-pages=true`(Android는 대부분 미적용), `donate-level=1`.
`threads`는 `cpu.rx = [[1,0],[1,1],…]`(코어당 1 VM)으로 변환되며
`Runtime.availableProcessors() - 2`를 기본값으로 권장(발열/스로틀링).

## 8. 빌드 재현

```sh
export ANDROID_NDK_ROOT=/workspace/tmp/toolchain/sdk/ndk/30.0.16248370
sh 01-libuv.sh      # libuv 1.44.2 (API 26)
sh 02-openssl.sh    # OpenSSL 3.5.4 (TLS 변형용, 고정 prefix /opt/shadowcore/deps)
sh 03-xmrig.sh      # xmrig 6.27.0 + 패치 → xmrig, libxmrig.so
sh 05-slim.sh       # RandomX만 (TLS 포함)
sh 06-notls.sh      # RandomX만 (TLS 없음, 최소 크기)
sh 07-verify.sh     # ABI/정렬/JNI 심볼/의존성 검증
```

패치 3개(`patches/000{1,2,3}-*.patch`)는 `src/xmrig` 트리에 이미 커밋되어 있고,
새로 클론할 때는 `git am patches/*.patch`로 적용한다.

## 9. 남은 작업 (스타인/앱 쪽)

1. `jniLibs/arm64-v8a/libxmrig.so` 배치 + `abiFilters += "arm64-v8a"`.
2. `cacheDir`(앱 내부 `filesDir/miner`) 전달 — config JSON이 여기에 쓰인다.
3. 실기기 스모크 테스트: `nativeStart` → 30초 내 `state=MINING` 확인 →
   `accepted` 증가 확인 → `nativeStop`. (실기기 미연결로 이번 PoC에서는 미검증)
4. XMRig 로그가 logcat에 안 보인다(백그라운드 모드). 필요하면
   `ILogBackend`를 붙여 `__android_log_print`로 내보내는 후속 작업.
5. 배터리 최적화 예외/포그라운드 서비스(장시간 채굴 시 Doze에서 죽는다).
