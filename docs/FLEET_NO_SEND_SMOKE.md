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

Download and extract one APK per app. The historical x86_64 set below includes VictorBots **Write without AI** and **Check review status**. The DroidCommand APK is the isolated, debug-signed Fleet build without the nested Shizuku installer; do not substitute the ordinary DroidCommand APK on a hosted installer that misidentified it. Use one isolated emulator or spare Android device on the same ABI, with no SIM or live accounts. Never switch a primary phone’s default SMS app just to run this test.

| App | Historical source commit | Historical CI download |
| --- | --- | --- |
| VictorBots | `1b969c967770760ad48a03d2929fa9754d499629` | [VictorBots debug](https://github.com/Victorious93/VictorBots/actions/runs/48183809965#artifacts) |
| DroidCommand-AI | `2fd640c7ff41c8a00b5aab57a2ae88abf69398c6` | [DroidCommand hosted QA debug](https://github.com/Victorious93/droidcommand-AI/actions/runs/47748726749#artifacts) |
| VictorSMS | `1e00aee45a0e75e74ee9adc589b2853ec11634e7` | [VictorSMS standard debug](https://github.com/Victorious93/victorsms/actions/runs/47915147645#artifacts), choose the x86_64 standard APK, not the VoIP variant |

The Actions artifacts are temporary; the table pins the run, not a promise the download is still available. For the x86_64 setup, check these SHA-256 values on the downloaded **ZIP archives** before extraction (these are GitHub's artifact digests, not APK digests):

```text
7c5b563b56228c1688e10da85e78bd3057cb6bfd04e3654784dac9a59b7080c6  VictorBots-debug-apk.zip
2c460b82fed221f88e256465f43e7bf7cb1fb569d6792917480826ee39a37f47  droidcommand-fleet-hosted-test-x86_64.zip
fe6d45fb4849584bccead5444d7ec95e83ee6b502f2818344d80c781cd44d153  victorsms-debug-x86_64.zip
```

Extract only the intended APK from each verified ZIP and keep its original filename. Set `VB_APK`, `DCA_APK`, and `VS_APK` to those file paths. Run the preflight from the VictorBots checkout with Android SDK build-tools installed. For acceptance, keep `--acceptance-preflight` enabled so an omitted ABI/API or missing archive pin cannot produce a successful identity-only report. Use the trusted DroidCommand SHA-256 signer that VictorBots is already configured to pin, **not** a pin copied from an unverified candidate artifact.

```sh
python3 scripts/verify-comms-apks.py \
  --build-tools "$ANDROID_HOME/build-tools/35.0.0" \
  --acceptance-preflight \
  --device-api "$DEVICE_API" \
  --hosted-droidcommand \
  --droidcommand-pin "$TRUSTED_DCA_SHA256" \
  --archive-pin victorbots 7c5b563b56228c1688e10da85e78bd3057cb6bfd04e3654784dac9a59b7080c6 ./VictorBots-debug-apk.zip \
  --archive-pin droidcommand 2c460b82fed221f88e256465f43e7bf7cb1fb569d6792917480826ee39a37f47 ./droidcommand-fleet-hosted-test-x86_64.zip \
  --archive-pin victorsms fe6d45fb4849584bccead5444d7ec95e83ee6b502f2818344d80c781cd44d153 ./victorsms-debug-x86_64.zip \
  --victorbots 1b969c967770760ad48a03d2929fa9754d499629 "$VB_APK" \
  --droidcommand 2fd640c7ff41c8a00b5aab57a2ae88abf69398c6 "$DCA_APK" \
  --victorsms 1e00aee45a0e75e74ee9adc589b2853ec11634e7 "$VS_APK"
```

Keep the JSON with the exact artifact run IDs. For an acceptance x86_64 set, replace the historical values above with the new verified pins and require both `all_artifact_archives_verified: true` and `hosted_droidcommand_verified: true`. The ZIP pins check the selected APK bytes match the named entry in the pinned download. The DroidCommand flag checks the isolated build marker, x86_64 packaging, size and absence of a bundled installer. The script checks app IDs, APK signing, the VictorBots→DroidCommand pin, and records version, signer, and APK SHA-256. Commit labels come from the selected published runs; they are not extracted from or attested by the APK. It does not use ADB or install, sign, modify, or run the apps. If an artifact expired or signatures differ, stop and select a known replacement run with the same approved signing contract; record its exact commit. Check the other pairings in their owner screens rather than assuming that package name is authorization.

Set `DEVICE_API` to the intended device's Android API number, not its Android marketing version (for example, read the API level on the designated test phone with `adb shell getprop ro.build.version.sdk`). If an APK's manifest reports a higher [minimum API](https://developer.android.com/guide/topics/manifest/uses-sdk-element), or its minimum is ambiguous, preflight stops. This is not proof of installation or runtime compatibility.

Hosted preflight checks x86_64 across all three APKs automatically. For a spare ARM64 phone, use separately verified ARM64-compatible APKs and replace the x86_64-only flag with `--device-abi arm64-v8a`. An APK with no packaged native libraries is ABI-neutral for this check. The reported ABI is a packaging check, not proof of installation or app behavior. The hosted DroidCommand APK above is x86_64 only. Neither option requires Shizuku, root, a default-SMS role, or a configured model for this test.

## 2. Run a no-send fixture on one isolated device

1. Do not reopen the declined hosted file picker or start a separate hosted session for this acceptance run. Use a separately authorized isolated device or emulator with an approved synthetic fixture transfer. If file access is denied or the fixture cannot be supplied, stop before pairing and record the remaining stages as not run. Do not sign into personal accounts or replace the fixture with live SMS. Install the three verified APKs together. In VictorSMS, import the [synthetic one-to-one SMS Backup XML fixture](https://github.com/Victorious93/victorsms/blob/54482f7d6e64d4ebe9065583a4b7d459c9cb56c0/app/src/test/resources/fleet-no-send-sms.xml) into **Saved conversations**. Use only an invented reserved fixture number, such as `+12025550142`, and invented conversation text. Do not insert a real message, account, or phone number.
2. Pair DroidCommand-AI with VictorSMS using the expected signatures. In VictorSMS give that app **Drafts** and **Archive read**, leave **Send** off, and enable assistant access only on the fixture conversation. In DroidCommand-AI, explicitly pair VictorBots and grant only the scopes needed to list this archive and call a review-draft flow. The **Write without AI** route does not need provider configuration or an AI grant. If testing **Generate draft** instead, use only an authorized local model and the corresponding model permissions.
3. In VictorBots **More → DroidCommand link**, check messaging discovery, choose **Draft a reply from saved history**, select the synthetic conversation, choose **Write without AI**, and type a unique test marker. Tap **Review in VictorSMS → Queue for review** once. Record whether VictorBots displayed a receipt matching this request and stated that no message was sent.
4. In VictorSMS, verify exactly one incoming review draft, the exact marker and synthetic recipient. Tap **Decline**, **never Send**. Verify the draft no longer awaits review. Return to the original receipt in VictorBots and tap **Check review status**. For the **same** draft it must show **“VictorSMS reports that the owner declined the draft. It was not sent.”** The wire receipt must correspond to the original draft ID with `state: declined`, `review_outcome: owner_declined`, and `delivery_confirmed: false` if structured test evidence is available. An expiry, the legacy **“declined or expired”** result, or a generic failure is not a pass even if the owner visibly tapped Decline. Do not queue another draft to look up a result.
5. Revoke the fixture conversation’s assistant access and verify it is no longer listable. A preexisting handoff screen must not stage another draft after revocation. Record refusal or why the check could not be attempted. Then revoke VictorSMS's test pairing and verify a read-back from the old receipt and a new staging attempt are refused. The negative staging checks must not create a second draft. Remove the fixture and clear the test device after recording results.

Record each outcome separately: APK identity; pairing/discovery; one distinct draft; decline and status; revocation; Android/ABI; and whether local inference was used. Use pass/fail/not-run per row. Record no delivery callback separately. Mark it not run unless the integration test observes an explicit zero with instrumentation; no SIM, a UI status, or the receiver-only test cannot prove the combined callback assertion. Do not enable sending or insert a SIM to collect evidence. Record synthetic IDs only; do not capture tokens, real messages, or personal accounts. An emulator result is not physical-device verification.
