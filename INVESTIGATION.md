# Google Home SDK NoSuchMethodError: independent investigation (v0.7.3)

Status labels: **Verified** = reproduced or measured from artefacts. **Inferred** = strongly supported, not directly observed. **Open** = needs the phone.

## 1. Root cause

**Verified.** Google Home SDK 17.12.0 (`play-services-home`, Kotlin metadata 2.4.0) calls static interface methods with `invokestatic`:

- `kotlinx.coroutines.sync.Mutex.unlock$default(Mutex, Object, int, Object)`: `zzbu.invokeSuspend` calls it twice
- `kotlinx.coroutines.Job.cancel$default(Job, CancellationException, int, Object)`: called from 16 SDK call sites

These methods exist only in coroutines builds compiled with Kotlin 2.2+ default `jvm-default` semantics:

| Coroutines | Built with | Flag | `Mutex.unlock$default` on interface |
|---|---|---|---|
| 1.10.2 | Kotlin 2.1.0 | `-Xjvm-default=disable` (buildSrc) | **No**. Lives on `Mutex$DefaultImpls` |
| 1.11.0 | Kotlin 2.2.20 | default (enable) | Yes |

The SDK POM declares `kotlinx-coroutines-core:1.7.3` (and types 1.4.3), so Gradle does not stop you resolving an incompatible version. That is a packaging defect in the SDK. Google's own sample (release-1.12.0) pins coroutines 1.11.0.

All other method calls in `zzbu.invokeSuspend` are SDK-internal or stable stdlib/coroutines APIs. None of them changed between the two versions.

## 2. Why v0.7.2 appeared to fail "the same way"

**Verified.** The reported stack trace contains `CoroutineScheduler$Worker.executeTask(CoroutineScheduler.kt:820)`.

- In coroutines **1.10.2**, line 820 is `runSafely(task)` inside `executeTask`.
- In **1.11.0**, `executeTask`'s call is at line **798**, and line 820 is `rngState = r`.

So the trace was produced by code that bundled coroutines 1.10.2, which means v0.7.1 or earlier. It is not v0.7.2.

**Inferred**, two mechanisms, both present in v0.7.2:

1. **Stale report.** `HomeDiagnostics` persisted the last failure in SharedPreferences with no version or timestamp. "Open native Google Home connection" showed it as "Previous Google Home error" on every tap until Retry was pressed, and app updates keep SharedPreferences.
2. **Update never installed.** CI annotation on every run: *"No stable signing key configured … temporary debug signing."* Each APK is signed with a new random key, and Android rejects an update signed by a different key ("App not installed / package conflicts"). Unless the app was uninstalled first, the phone kept running v0.7.1.

**Open:** check Settings → Apps → Office Climate → version on the phone.

## 3. Flaws in the previous diagnosis and implementation

- The Mutex diagnosis was **correct**, and the 1.11.0 bump was the right fix. The faulty part was the conclusion that it "didn't work", which rested on evidence that could not tell builds apart.
- `Job.cancel$default` is a second missing method of the same kind and was never mentioned. 1.11.0 fixes both.
- The diagnostics dropped exception messages. A `NoSuchMethodError` message is just a method signature, not private data. There was also no app version, build ID or timestamp, so a stale report looked identical to a new one.
- `check_sdk_dex.py` checks one method by name. It cannot find the next missing method.
- The emulator test passed without ever running the SDK:
  - it asserted only `!isFinishing` after 3 s;
  - the API 35 `google_apis` image's Play services is below the app's 26.43.32 gate, so the activity returns before `Home.getClient` is called.
- No stable signing key, so OAuth would also fail after the crash was fixed: the SHA‑1 changes with every build.

## 4. Changes on `claude/sdk-linkage-v073`

**Diagnostics** (`HomeDiagnostics`):
- Full exception class and **sanitised** message for up to 6 causes and 30 frames. Emails, credential key=values and long opaque tokens are redacted.
- Report header: UTC time, app version/code, build commit, Android/API, device model, Play services version, and a live coroutine-ABI probe.
- Reports written by an older build are discarded automatically.

**Runtime guard** (`SdkRuntimeProbe`):
- Checks the required static methods via reflection before `Home.getClient`.
- If they are missing, the screen shows a precise error and does not start the SDK, so the process doesn't crash.
- The connection screen shows the build, commit and "coroutine ABI OK/MISSING".

**CI** checks:
- `tests/check_apk_linkage.py` resolves every method reference in the final APK's DEX files through class, superclass and interface hierarchies, the same way ART does. It fails on any unresolved kotlin/kotlinx reference or duplicate class.
- **Negative control:** the same app is rebuilt with coroutines 1.10.2 and the checker **must** fail.
- The resolved runtime versions are printed as annotations.
- **Runtime A/B on emulator:** the control build must fail and the real build must pass. Tests:
  - call `Mutex.unlock$default` through ART;
  - start the real `HomeClient` with the Play-services gate bypassed and capture background exceptions for 10 s;
  - launch the activity and assert that no diagnostic was recorded.

## 5. Evidence from CI (run on commit d863a0e)

- Real APK: 31,444 classes, 223,760 method references owned by packaged classes. **0 unresolved, 0 duplicates.**
- Control APK (coroutines 1.10.2): flagged **exactly** `Mutex.unlock$default` and `Job.cancel$default`. This is the error from the phone, reproduced statically from the build alone.
- Resolved `debugRuntimeClasspath`:
  - all coroutines artifacts: 1.11.0;
  - kotlin-stdlib: 2.4.21;
  - play-services-home: 17.12.0.
- Emulator runtime (run on d29da81, AGP 8.13.2 / Kotlin 2.4.0, API 35 emulator with Play services 24.23.35):
  - Real build: all 3 runtime tests passed. This includes calling `Mutex.unlock$default` through ART.
  - Control build (1.10.2): the ABI test failed as expected, with `Mutex.unlock$default` and `Job.cancel$default` missing and `Mutex$DefaultImpls` present.
  - Control build: the SDK-init and activity tests did **not** fail. The emulator's Play services (24.23) is too old for SDK 1.12, so the SDK never reaches the mutex code path there. **The CI emulator cannot prove that real SDK initialisation works. Only the phone can.** CI flags these tests as insensitive rather than counting them as proof.

## 6. Proving it on the phone

1. Set up stable signing (below), then **uninstall** Office Climate once.
2. Install the v0.7.3 APK from the latest run's artifact.
3. Check that the native screen header shows `0.7.3 (10) · <commit> · coroutine ABI OK`.
4. Open the native connection and wait 30 s on the screen.
   - **Pass:** no crash and no diagnostic.
   - **Fail:** the new report includes the full method signature, the build ID and the ABI probe.
5. Authorise, then refresh. Expected: the sensor and plug appear with temperature, humidity and on/off state.

## 7. Stable development signing

Run this once on any machine with a JDK, and keep the `.p12` file and password private:

```
keytool -genkeypair -storetype PKCS12 -keystore officeclimate-dev.p12 -alias officeclimate \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Office Climate Development"
keytool -list -v -keystore officeclimate-dev.p12 -alias officeclimate | grep SHA1
base64 -w0 officeclimate-dev.p12 | gh secret set OFFICE_CLIMATE_KEYSTORE_B64 -R trimbaland/office-climate
gh secret set OFFICE_CLIMATE_STORE_PASSWORD -R trimbaland/office-climate
```

The `build.gradle` file uses the store password as the key password. PKCS12 keystores require these to be the same anyway.

After setting the secrets:
- Register that SHA‑1 against `com.officeclimate` in the OAuth Android client. CI also prints it as an annotation.
- Uninstall the app once. Every later build updates in place, and OAuth keeps working.

## 8. Other items checked

- **Play services dynamic modules and classloader:** not involved. `zzbu` and coroutines both load from the app's own DEX, through the app classloader.
- **D8 and desugaring:** minSdk 29 is at least 24, so D8 keeps static interface methods natively. This was confirmed in the packaged DEX by the linkage check.
- **AGP 8.12.1 vs the sample's 8.13.2, and target 35 vs 36:** no effect on linkage.
- **Kotlin 2.4.21 vs the sample's 2.4.0:** no effect on linkage.
- **Android 17 / Samsung:** no evidence of a platform-specific cause. The failure is fully explained by the bundled library ABI. This is still **open** until the phone test passes.
- **Minimal standalone app:** I don't recommend it as the next step. It needs its own OAuth client, and the static and runtime A/B tests already isolate the variable. Build it only if v0.7.3 fails on the phone with a *new* diagnostic.
