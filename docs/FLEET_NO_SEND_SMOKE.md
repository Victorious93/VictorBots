# VictorBots → DroidCommand-AI → VictorSMS: SIM-free draft acceptance

**Status:** The earlier [launch-only run](https://github.com/Victorious93/VictorBots/pull/47) opened all three apps but stopped before synthetic history import. No draft was staged or sent. The [VictorSMS receiver test](https://github.com/Victorious93/victorsms/pull/72) separately verified an encrypted-store reload, an owner-decline receipt and no delivery callback in Android CI. Neither result verifies the three-app handoff.

## 1. Pin the downloads and check identity

For acceptance, pick CI-green APKs from the minimum source commits below or verified descendants. These are source requirements, not download pins. Use the current preflight script. It checks the target ABI and minimum Android API against all three APKs.

| App | Minimum source commit | Why |
| --- | --- | --- |
| VictorBots | `2082ce373687957f2e992231af00a99749449f54` | Exact owner-decline status and current APK preflight |
| DroidCommand-AI | `bc57ad6b07f0d907eb2bce4e2f2a4dc1a2da4ae9` | Exact receipt and [current consent on cached status](https://github.com/Victorious93/droidcommand-AI/pull/409) |
| VictorSMS | `300c15fb4ed9812c0d458a297e22d0f0d871ae13` | [Late review taps stay expired](https://github.com/Victorious93/victorsms/pull/105), not owner declines |

Confirm ancestry and record the run ID and archive digest for each exact artifact. The launch-only artifacts in the historical evidence section predate these requirements and cannot pass the current gate. The [regular DroidCommand APK candidate](https://github.com/Victorious93/droidcommand-AI/actions/runs/48327852346#artifacts) exceeded the 300,000,000-byte preflight limit (407,198,466 bytes unpacked). Do not relax the limit, repack that APK, or substitute it for a compatible test build. If no compatible, CI-green set is available, mark device acceptance as not run.

### Verify feature isolation separately

An emulator APK, an x86_64 ABI, a ZIP digest and the preflight's `hosted_droidcommand_verified` flag are not evidence of draft-only feature isolation. The [standard emulator run](https://github.com/Victorious93/droidcommand-AI/actions/runs/48848763690) and [standard APK run](https://github.com/Victorious93/droidcommand-AI/actions/runs/48848763667) are examples of successful ordinary builds, not eligible fixtures.

Before accepting a DroidCommand test artifact, link its exact build definition and the reviewed package contents in the run record. Scope must be limited to pairing, synthetic archive access, draft staging and status readback. Sending, privileged device control, general automation and unrelated capabilities must be absent, not merely switched off in settings. If the contents cannot be verified, stop before download or installation and record this gate as **not run**. A standalone simulation without the real app handoff is contract evidence only.

### Separate draft-only fixture path

The [isolated DroidCommand evidence run](https://github.com/Victorious93/droidcommand-AI/actions/runs/49963785856) verifies the unsigned package at `f529b5eb368af78cf6c76708b35658fdc7714697`. Its [report ZIP](https://github.com/Victorious93/droidcommand-AI/actions/runs/49963785856/artifacts/17075431304) has GitHub-listed SHA-256 `108a0dac5638b87c5954de845afb87c8198b8ec567439c20b4325b3805819f32`. It contains **no APK**. The report and all six payload entries match the previous isolated report; the run and ZIP pins are distinct and must never be mixed. GitHub lists its expiry as **2026-12-24 03:00 UTC**. If the pinned evidence is unavailable, stop and verify a fresh exact isolated run before replacing any pin; do not use the broad app build instead. Follow the [owner signing and exact-payload verification instructions](https://github.com/Victorious93/droidcommand-AI/blob/f529b5eb368af78cf6c76708b35658fdc7714697/fleet-draft-fixture/host-checks/README.md#signer-handoff-for-an-isolated-test-device). Require the same verification result to report `ci_payload_match: true`, `signer_verified: true`, and `signature_device_api` matching the intended device. It must still report `device_tested: false`; this is not an install or handoff result.

Only after verification, use a **new local ZIP** containing the one verified signed APK for the preflight's DroidCommand archive pin. For example, choose an unused output path and run `zip -j "$DCA_ZIP" "$DCA_APK"`, then `sha256sum "$DCA_ZIP"`. Keep that digest separate from the Actions evidence ZIP. The local ZIP only binds the tested file bytes; it is not an Actions artifact, a new source attestation, or a substitute for the independent signer pin. Save the signed-fixture verifier’s JSON output locally. Preflight requires that report and matches its APK digest, signer, source commit and target API to the selected APK. It refuses duplicate JSON fields or noninteger API values before writing any acceptance evidence. A hand-edited or untrusted report is not proof; generate it with the pinned fixture verifier and the exact evidence ZIP. Keep the owner's signing key local; do not put it in either ZIP. There is currently no eligible signed kit.

These peer APK ZIPs were independently downloaded and verified on December 15, 2026. Replace a pin only with an eligible artifact from an exact successful run after checking its own bytes and signer. This is evidence for the two peers only, not a complete test kit.

| Candidate | Exact head | ZIP SHA-256 |
| --- | --- | --- |
| [VictorBots debug](https://github.com/Victorious93/VictorBots/actions/runs/49421986285/artifacts/16823453675) | `2bf32fc5541d3912cf85464a5a42130a9a07d85f` | `139345627b108630cd1982d9c35817e53725d92934c6289213510aa3804ecfeb` |
| [VictorSMS standard ARM64](https://github.com/Victorious93/victorsms/actions/runs/49503539815/artifacts/16860863796) | `aa860de627b5bcc962d51bed60ebfaa7d3c4238d` | `4c9a2d99200b6eedd5df88f130ebba45e09cf6a4186e808fc2d46d19e285c589` |

Each archive matched its listed digest and contained one ordinary APK with valid ZIP checks. Android SDK Build Tools 35.0.0 independently verified the following exact APKs and reported one signer each at API 28.

| Package | Version | Minimum API / native ABIs | APK SHA-256 | Observed signing certificate SHA-256 |
| --- | --- | --- | --- | --- |
| `com.victorious.bots` | `0.2.0` (2) | 28 / no native libraries | `c5ad75f2cc8e2cb9ac03eb643838b2cfc7c35573db32c96ebf15d69df4cc6bfb` | `23cefc35fa9b8ce1f5d3cce7b189aa340ff65051834cc8996eada08d6a0f5b82` |
| `com.victorious.sms` | `0.4.0` (400) | 26 / `arm64-v8a` | `f528a3a87a58d818bece86fabbfc418531c9f39e059e917fb0e49349362f02c6` | `ba81f5c76e2c5904e8a0e50c8067a2a16c2314862f13da7f4967948a53e7d17a` |

The [VictorBots Android CI run](https://github.com/Victorious93/VictorBots/actions/runs/49421986285), [separate exact-head emulator check](https://github.com/Victorious93/VictorBots/actions/runs/49421986513) and [VictorSMS Android CI run](https://github.com/Victorious93/victorsms/actions/runs/49503539815) passed. The certificate values above describe these exact debug artifacts, not production credentials or general approval of a package. Recheck signatures for the actual target Android API and approve pairings only through the owner screens. The VictorSMS receiver tests independently verified expiry after a late decline, encrypted-store read-back for a timely owner decline, and [retention of the original archive if the encrypted copy cannot open](https://github.com/Victorious93/victorsms/pull/118). The updated receiver is a verified descendant of the late-decline fix. The older `bda15a1` receiver candidate cannot distinguish a late tap from a real owner decline before a status poll, and is no longer eligible. No install, pairing, sending or three-app handoff was performed.

### Historical evidence (not eligible for acceptance)

The launch-only [VictorBots](https://github.com/Victorious93/VictorBots/actions/runs/48183809965#artifacts), [DroidCommand](https://github.com/Victorious93/droidcommand-AI/actions/runs/47748726749#artifacts), and [VictorSMS](https://github.com/Victorious93/victorsms/actions/runs/47915147645#artifacts) runs are retained here only to explain prior results. Do not use those downloads for a current acceptance result. The historical DroidCommand build predates the cached-status consent fix, even if its certificate, ABI, and ZIP digest still match.

### Preflight a new eligible set

For VictorBots and VictorSMS, take the source head and ZIP pin from each artifact's **exact successful run**. For the isolated DroidCommand APK, record the exact unsigned evidence run plus the **local signed ZIP** digest from the procedure above. Retain all ZIPs. If one row cannot be filled and independently checked, device acceptance is not run.

| Role | Exact Actions run or signed-fixture evidence | Exact head SHA | Input APK ZIP SHA-256 |
| --- | --- | --- | --- |
| VictorBots | | | |
| DroidCommand-AI (isolated test variant) | | | |
| VictorSMS (standard, not VoIP) | | | |

For an authorized ARM64 device, supply the matching APKs and ZIPs and the actual Android API. Preflight checks each APK's signature both across its declared range and at that exact API, and requires the same single signer. Use the independently established DroidCommand signer already pinned in VictorBots and the trusted pins for the two peer APKs. Do not populate any pin from the APK currently being verified. Acceptance preflight only accepts the isolated ARM64 fixture and rejects the historical `--hosted-droidcommand` option. That option checks legacy x86_64 identity only and cannot attest isolation.

```sh
python3 scripts/verify-comms-apks.py \
  --build-tools "${ANDROID_HOME:?}/build-tools/35.0.0" \
  --acceptance-preflight \
  --device-api "${DEVICE_API:?}" \
  --device-abi arm64-v8a \
  --isolated-droidcommand-report "${DCA_REPORT:?}" \
  --isolated-droidcommand-evidence-pin "${DCA_CI_EVIDENCE_SHA256:?}" \
  --droidcommand-pin "${TRUSTED_DCA_SHA256:?}" \
  --victorbots-pin "${TRUSTED_VB_SHA256:?}" \
  --victorsms-pin "${TRUSTED_VS_SHA256:?}" \
  --archive-pin victorbots "${VB_ZIP_SHA256:?}" "${VB_ZIP:?}" \
  --archive-pin droidcommand "${DCA_ZIP_SHA256:?}" "${DCA_ZIP:?}" \
  --archive-pin victorsms "${VS_ZIP_SHA256:?}" "${VS_ZIP:?}" \
  --victorbots "${VB_COMMIT:?}" "${VB_APK:?}" \
  --droidcommand "${DCA_COMMIT:?}" "${DCA_APK:?}" \
  --victorsms "${VS_COMMIT:?}" "${VS_APK:?}"
```

Set `DCA_CI_EVIDENCE_SHA256` from GitHub Actions for the exact unsigned evidence ZIP, not from the report or the local signed-APK ZIP. Preflight refuses a locally generated report that names a different evidence ZIP. It still relies on the pinned fixture verifier above to verify the actual evidence and APK bytes.

Keep the JSON with the run record. Require `all_artifact_archives_verified: true`, `both_peer_signer_pins_verified: true`, `selected_device_abi: arm64-v8a`, and `isolated_droidcommand_report_matched: true`; the separate fixture verifier, not a hosted flag, establishes isolation. ZIP pins bind selected APK bytes to their archive. Commit labels are supplied by the operator, **not** extracted from or attested by the APK. Identity preflight alone cannot establish source ancestry, installation, runtime compatibility, or a successful handoff. Verify the other pairings in their owner screens instead of treating a package name as permission.

Use the target's [Android API level](https://developer.android.com/guide/topics/manifest/uses-sdk-element), not its version name. Preflight refuses a higher or ambiguous minimum API and a wrong ABI. Use only an authorized isolated test device without a SIM or live accounts; a primary phone should not change its default SMS app for this test. Neither root, Shizuku, nor a provider model is needed. An architecture label alone does not establish build isolation; do not substitute an ordinary APK or drop the isolation checks to get a passing result.

### Check a spare phone without installing anything

Start with the model and Android version from **Settings → About phone**; no serial, IMEI, phone number or screenshots are needed. A model name or an ARM64 CPU alone does not prove the installed Android build supports ARM64 apps.

If the owner separately approves read-only USB debugging on this spare phone, disconnect other USB Android devices and use the trusted Android SDK `adb`:

```sh
adb -d shell getprop ro.build.version.sdk
adb -d shell getprop ro.product.cpu.abilist
```

Record only the numeric API and ABI list. Require API 28 or newer and an explicit `arm64-v8a` entry. If either value is missing or ambiguous, stop; do not change OS, default SMS settings, or root permissions for this check. These queries do not install or pair anything. Disconnect the phone and turn USB debugging off if it was enabled only for this check.

## 2. Run a no-send fixture on one isolated device

1. Do not reopen the declined hosted file picker or start a separate hosted session for this acceptance run. Use a separately authorized isolated device or emulator with an approved synthetic fixture transfer. If file access is denied or the fixture cannot be supplied, stop before pairing and record the remaining stages as not run. Do not sign into personal accounts or replace the fixture with live SMS. Install the three verified APKs together. In VictorSMS, import the [synthetic one-to-one SMS Backup XML fixture](https://github.com/Victorious93/victorsms/blob/54482f7d6e64d4ebe9065583a4b7d459c9cb56c0/app/src/test/resources/fleet-no-send-sms.xml) into **Saved conversations**. Use only an invented reserved fixture number, such as `+12025550142`, and invented conversation text. Do not insert a real message, account, or phone number.
2. In VictorSMS, turn on **Assistant access** for only the imported fixture conversation. Tap **Show assistant conversation ID** on a verified build containing [VictorSMS #97](https://github.com/Victorious93/victorsms/commit/3709dc70eed2f0fa1592e97a285d41d37f6fd3da). In the isolated DroidCommand app tap **Open local setup**. Enter and confirm the displayed 32-character ID, then tap **Save synthetic archive selection**; do not use the phone number or a local row number. Verify and pin both test peers from their independently trusted signer fingerprints. Review and then **Allow synthetic draft access** (30 minutes). In VictorBots **More → DroidCommand link**, pin the independently trusted fixture signer. Do not use **Connect DroidCommand (guided setup)** or **Send test ask** for this run: that wizard exercises the ordinary text-assist path, not the isolated synthetic archive broker, and can request inference. An unavailable guided test reply does not establish a pairing failure for this fixture. In VictorSMS approve the exact DroidCommand package and signer with **Drafts** and **Archive read** only; leave **Send** off. If the pending receiver pairing is not listed yet, make the exact synthetic preview attempt once and approve the resulting pending pairing before retrying the preview. Do not stage a draft until preview succeeds and all grants match.
3. In VictorBots choose **Draft a reply from saved history**, select the synthetic conversation, and choose **Write without AI**. Use `Fleet no-send test: ACCEPTANCE_001`, or the same prefix followed by 8–32 letters, digits, underscores or hyphens. No arbitrary draft text or local/cloud model is needed. Tap **Review in VictorSMS → Queue for review** once. Record whether VictorBots displayed a matching receipt and stated that no message was sent.
4. In VictorSMS, verify exactly one incoming review draft, the exact marker and synthetic recipient. Tap **Decline**, **never Send**. Verify the draft no longer awaits review. Return to the original receipt in VictorBots and tap **Check review status**. For the **same** draft it must show **“VictorSMS reports that the owner declined the draft. It was not sent.”** The wire receipt must correspond to the original draft ID with `state: declined`, `review_outcome: owner_declined`, and `delivery_confirmed: false` if structured test evidence is available. An expiry, the legacy **“declined or expired”** result, or a generic failure is not a pass even if the owner visibly tapped Decline. Do not queue another draft to look up a result.
5. Revoke the fixture conversation’s assistant access and verify it is no longer listable. A preexisting handoff screen must not stage another draft after revocation. Record refusal or why the check could not be attempted. Then revoke VictorSMS's test pairing and verify a read-back from the old receipt and a new staging attempt are refused. The negative staging checks must not create a second draft. Remove the fixture and clear the test device after recording results.

Record each outcome separately: APK identity; pairing/discovery; one distinct draft; decline and status; revocation; Android/ABI; and whether local inference was used. Use pass/fail/not-run per row. Record no delivery callback separately. Mark it not run unless the integration test observes an explicit zero with instrumentation; no SIM, a UI status, or the receiver-only test cannot prove the combined callback assertion. Do not enable sending or insert a SIM to collect evidence. Record synthetic IDs only; do not capture tokens, real messages, or personal accounts. An emulator result is not physical-device verification.


### Acceptance record (copy for one run)

Use **pass**, **fail**, or **not run** for each row. A blank or missing observation is not a pass. Keep the actual evidence local; this summary does not need the draft ID, recipient, message text, credentials, or conversation identifier. The APK pins belong in the table above.

| Check | Status | Minimal evidence to record |
| --- | --- | --- |
| Package identity and separate isolation | Not run | Both verifier results matched; target API, ABI and device type |
| Scoped pairing and fixture discovery | Not run | Only approved synthetic archive was listed |
| Exactly one draft staged | Not run | One distinct staged draft; negative staging did not add another |
| Owner declined and correlated read-back | Not run | Same draft matched; `declined` / `owner_declined` / `delivery_confirmed: false` |
| Conversation and pairing revocation | Not run | Expected list, stage and status refusals observed |
| No delivery callback | Not run | Instrumentation observed zero for this run; no SIM or UI text is not proof |
| No inference | Not run | Used **Write without AI**, no model involved |

Only all passing rows on the authorized setup establish the intended acceptance. Name the first blocked stage if any row is not run; never turn a partial result into a full pass.
