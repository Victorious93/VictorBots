# VictorBots → DroidCommand-AI → VictorSMS: SIM-free draft acceptance

**Status:** The earlier [launch-only run](https://github.com/Victorious93/VictorBots/pull/47) opened all three apps but stopped before synthetic history import. No draft was staged or sent. The [VictorSMS receiver test](https://github.com/Victorious93/victorsms/pull/72) separately verified an encrypted-store reload, an owner-decline receipt and no delivery callback in Android CI. Neither result verifies the three-app handoff.

## 1. Pin the downloads and check identity

For acceptance, pick CI-green APKs from the minimum source commits below or verified descendants. These are source requirements, not download pins. Use the current preflight script. It checks the target ABI and minimum Android API against all three APKs.

| App | Minimum source commit | Why |
| --- | --- | --- |
| VictorBots | `2082ce373687957f2e992231af00a99749449f54` | Exact owner-decline status and current APK preflight |
| DroidCommand-AI | `bc57ad6b07f0d907eb2bce4e2f2a4dc1a2da4ae9` | Exact receipt and [current consent on cached status](https://github.com/Victorious93/droidcommand-AI/pull/409) |
| VictorSMS | `54482f7d6e64d4ebe9065583a4b7d459c9cb56c0` | Exact receipt and [synthetic receiver acceptance](https://github.com/Victorious93/victorsms/pull/72) |

Confirm ancestry and record the run ID and archive digest for each exact artifact. The historical download pins below predate these requirements and cannot pass the current gate. The [regular DroidCommand APK candidate](https://github.com/Victorious93/droidcommand-AI/actions/runs/48327852346#artifacts) exceeded the 300,000,000-byte preflight limit (407,198,466 bytes unpacked). Do not relax the limit, repack that APK, or substitute it for a compatible test build. If no compatible, CI-green set is available, mark device acceptance as not run.

### Verify feature isolation separately

An emulator APK, an x86_64 ABI, a ZIP digest and the preflight's `hosted_droidcommand_verified` flag are not evidence of draft-only feature isolation. The [standard emulator run](https://github.com/Victorious93/droidcommand-AI/actions/runs/48848763690) and [standard APK run](https://github.com/Victorious93/droidcommand-AI/actions/runs/48848763667) are examples of successful ordinary builds, not eligible fixtures.

Before accepting a DroidCommand test artifact, link its exact build definition and the reviewed package contents in the run record. Scope must be limited to pairing, synthetic archive access, draft staging and status readback. Sending, privileged device control, general automation and unrelated capabilities must be absent, not merely switched off in settings. If the contents cannot be verified, stop before download or installation and record this gate as **not run**. A standalone simulation without the real app handoff is contract evidence only.

### Historical evidence (not eligible for acceptance)

The launch-only [VictorBots](https://github.com/Victorious93/VictorBots/actions/runs/48183809965#artifacts), [DroidCommand](https://github.com/Victorious93/droidcommand-AI/actions/runs/47748726749#artifacts), and [VictorSMS](https://github.com/Victorious93/victorsms/actions/runs/47915147645#artifacts) runs are retained here only to explain prior results. Do not use those downloads for a current acceptance result. The historical DroidCommand build predates the cached-status consent fix, even if its certificate, ABI, and ZIP digest still match.

### Preflight a new eligible set

Before running the command, fill this record from the **same exact successful run** for each APK. Use the GitHub ZIP digest, not the APK digest, and retain the ZIP after extraction. If one row cannot be filled and verified, stop: device acceptance is not run.

| Role | Actions run link | Exact head SHA | ZIP SHA-256 |
| --- | --- | --- | --- |
| VictorBots | | | |
| DroidCommand-AI (isolated test variant) | | | |
| VictorSMS (standard, not VoIP) | | | |

For a verified isolated x86_64 test set, supply the matching APK and ZIP paths and the target device API. Use the DroidCommand signer SHA-256 already pinned in VictorBots; never obtain that trust pin from a candidate APK. The preflight flag named `--hosted-droidcommand` only validates the APK variant locally; it does not start a hosted service or authorize file access.

```sh
python3 scripts/verify-comms-apks.py \
  --build-tools "${ANDROID_HOME:?}/build-tools/35.0.0" \
  --acceptance-preflight \
  --device-api "${DEVICE_API:?}" \
  --hosted-droidcommand \
  --droidcommand-pin "${TRUSTED_DCA_SHA256:?}" \
  --archive-pin victorbots "${VB_ZIP_SHA256:?}" "${VB_ZIP:?}" \
  --archive-pin droidcommand "${DCA_ZIP_SHA256:?}" "${DCA_ZIP:?}" \
  --archive-pin victorsms "${VS_ZIP_SHA256:?}" "${VS_ZIP:?}" \
  --victorbots "${VB_COMMIT:?}" "${VB_APK:?}" \
  --droidcommand "${DCA_COMMIT:?}" "${DCA_APK:?}" \
  --victorsms "${VS_COMMIT:?}" "${VS_APK:?}"
```

Keep the JSON with the run record. For this x86_64 variant, require both `all_artifact_archives_verified: true` and `hosted_droidcommand_verified: true`. ZIP pins bind selected APK bytes to their archive. Commit labels are supplied by the operator, **not** extracted from or attested by the APK. Identity preflight alone cannot establish source ancestry, installation, runtime compatibility, or a successful handoff. Verify the other pairings in their owner screens instead of treating a package name as permission.

Use the target's [Android API level](https://developer.android.com/guide/topics/manifest/uses-sdk-element), not its version name. Preflight refuses a higher or ambiguous minimum API and a wrong ABI. Use only an authorized isolated test device without a SIM or live accounts; a primary phone should not change its default SMS app for this test. Neither root, Shizuku, nor a provider model is needed. An architecture label alone does not establish build isolation; do not substitute an ordinary APK or drop the isolation checks to get a passing result.

## 2. Run a no-send fixture on one isolated device

1. Do not reopen the declined hosted file picker or start a separate hosted session for this acceptance run. Use a separately authorized isolated device or emulator with an approved synthetic fixture transfer. If file access is denied or the fixture cannot be supplied, stop before pairing and record the remaining stages as not run. Do not sign into personal accounts or replace the fixture with live SMS. Install the three verified APKs together. In VictorSMS, import the [synthetic one-to-one SMS Backup XML fixture](https://github.com/Victorious93/victorsms/blob/54482f7d6e64d4ebe9065583a4b7d459c9cb56c0/app/src/test/resources/fleet-no-send-sms.xml) into **Saved conversations**. Use only an invented reserved fixture number, such as `+12025550142`, and invented conversation text. Do not insert a real message, account, or phone number.
2. Pair DroidCommand-AI with VictorSMS using the expected signatures. In VictorSMS give that app **Drafts** and **Archive read**, leave **Send** off, and enable assistant access only on the fixture conversation. In DroidCommand-AI, explicitly pair VictorBots and grant only the scopes needed to list this archive and call a review-draft flow. The **Write without AI** route does not need provider configuration or an AI grant. If testing **Generate draft** instead, use only an authorized local model and the corresponding model permissions.
3. In VictorBots **More → DroidCommand link**, check messaging discovery, choose **Draft a reply from saved history**, select the synthetic conversation, choose **Write without AI**, and type a unique test marker. Tap **Review in VictorSMS → Queue for review** once. Record whether VictorBots displayed a receipt matching this request and stated that no message was sent.
4. In VictorSMS, verify exactly one incoming review draft, the exact marker and synthetic recipient. Tap **Decline**, **never Send**. Verify the draft no longer awaits review. Return to the original receipt in VictorBots and tap **Check review status**. For the **same** draft it must show **“VictorSMS reports that the owner declined the draft. It was not sent.”** The wire receipt must correspond to the original draft ID with `state: declined`, `review_outcome: owner_declined`, and `delivery_confirmed: false` if structured test evidence is available. An expiry, the legacy **“declined or expired”** result, or a generic failure is not a pass even if the owner visibly tapped Decline. Do not queue another draft to look up a result.
5. Revoke the fixture conversation’s assistant access and verify it is no longer listable. A preexisting handoff screen must not stage another draft after revocation. Record refusal or why the check could not be attempted. Then revoke VictorSMS's test pairing and verify a read-back from the old receipt and a new staging attempt are refused. The negative staging checks must not create a second draft. Remove the fixture and clear the test device after recording results.

Record each outcome separately: APK identity; pairing/discovery; one distinct draft; decline and status; revocation; Android/ABI; and whether local inference was used. Use pass/fail/not-run per row. Record no delivery callback separately. Mark it not run unless the integration test observes an explicit zero with instrumentation; no SIM, a UI status, or the receiver-only test cannot prove the combined callback assertion. Do not enable sending or insert a SIM to collect evidence. Record synthetic IDs only; do not capture tokens, real messages, or personal accounts. An emulator result is not physical-device verification.
