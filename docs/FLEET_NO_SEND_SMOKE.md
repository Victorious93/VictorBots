# VictorBots → DroidCommand-AI → VictorSMS: SIM-free draft acceptance

**Status:** the earlier [launch-only set](https://github.com/Victorious93/VictorBots/pull/47) opened all three apps on one disposable x86_64 emulator and stopped before synthetic history import. The current candidate set below updates VictorSMS to include the [Android XML import fix](https://github.com/Victorious93/victorsms/pull/67). Those candidates have CI evidence individually, but have not been installed or tested together. The handoff, decline, read-back and revocation are still unverified; no draft was staged or sent in the earlier run.

## 1. Pin the downloads and check identity

Download and extract one APK per app. This hosted x86_64 set includes VictorBots **Write without AI** and **Check review status**. The DroidCommand APK is the isolated, debug-signed Fleet build without the nested Shizuku installer; do not substitute the ordinary DroidCommand APK on a hosted installer that misidentified it. Use one isolated emulator or spare Android device on the same ABI, with no SIM or live accounts. Never switch a primary phone’s default SMS app just to run this test.

| App | Candidate source commit | Candidate CI download |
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

Extract only the intended APK from each verified ZIP and keep its original filename. Set `VB_APK`, `DCA_APK`, and `VS_APK` to those file paths. Run the preflight from the VictorBots checkout with Android SDK build-tools installed. Use the trusted DroidCommand SHA-256 signer that VictorBots is already configured to pin, **not** a pin copied from an unverified candidate artifact.

```sh
python3 scripts/verify-comms-apks.py \
  --build-tools "$ANDROID_HOME/build-tools/35.0.0" \
  --hosted-droidcommand \
  --droidcommand-pin "$TRUSTED_DCA_SHA256" \
  --archive-pin victorbots 7c5b563b56228c1688e10da85e78bd3057cb6bfd04e3654784dac9a59b7080c6 ./VictorBots-debug-apk.zip \
  --archive-pin droidcommand 2c460b82fed221f88e256465f43e7bf7cb1fb569d6792917480826ee39a37f47 ./droidcommand-fleet-hosted-test-x86_64.zip \
  --archive-pin victorsms fe6d45fb4849584bccead5444d7ec95e83ee6b502f2818344d80c781cd44d153 ./victorsms-debug-x86_64.zip \
  --victorbots 1b969c967770760ad48a03d2929fa9754d499629 "$VB_APK" \
  --droidcommand 2fd640c7ff41c8a00b5aab57a2ae88abf69398c6 "$DCA_APK" \
  --victorsms 1e00aee45a0e75e74ee9adc589b2853ec11634e7 "$VS_APK"
```

Keep the JSON with the exact artifact run IDs. For this x86_64 set require both `all_artifact_archives_verified: true` and `hosted_droidcommand_verified: true`. The ZIP pins check the selected APK bytes match the named entry in the pinned download. The DroidCommand flag checks the isolated build marker, x86_64 packaging, size and absence of a bundled installer. The script checks app IDs, APK signing, the VictorBots→DroidCommand pin, and records version, signer, and APK SHA-256. Commit labels come from the selected published runs; they are not extracted from or attested by the APK. It does not use ADB or install, sign, modify, or run the apps. If an artifact expired or signatures differ, stop and select a known replacement run with the same approved signing contract; record its exact commit. Check the other pairings in their owner screens rather than assuming that package name is authorization.

For a spare ARM64 phone, use separately verified ARM64-compatible APKs and omit the x86_64-only preflight flag. The hosted DroidCommand APK above is x86_64 only. Neither option requires Shizuku, root, a default-SMS role, or a configured model for this test.

## 2. Run a no-send fixture on one isolated device

1. Before starting a hosted session, confirm an approved way to put the synthetic fixture on the device. If file access is denied or the fixture cannot be supplied, stop before pairing and record the remaining stages as not run. Do not sign into personal accounts or replace the fixture with live SMS. For a separately authorized local emulator, use its normal file transfer and the VictorSMS file picker. Install the three verified APKs together. In VictorSMS, import the [synthetic one-to-one SMS Backup XML fixture](https://github.com/Victorious93/victorsms/blob/1e00aee45a0e75e74ee9adc589b2853ec11634e7/app/src/test/resources/fleet-no-send-sms.xml) into **Saved conversations**. Use only an invented reserved fixture number, such as `+12025550142`, and invented conversation text. Do not insert a real message, account, or phone number.
2. Pair DroidCommand-AI with VictorSMS using the expected signatures. In VictorSMS give that app **Drafts** and **Archive read**, leave **Send** off, and enable assistant access only on the fixture conversation. In DroidCommand-AI, explicitly pair VictorBots and grant only the scopes needed to list this archive and call a review-draft flow. The **Write without AI** route does not need provider configuration or an AI grant. If testing **Generate draft** instead, use only an authorized local model and the corresponding model permissions.
3. In VictorBots **More → DroidCommand link**, check messaging discovery, choose **Draft a reply from saved history**, select the synthetic conversation, choose **Write without AI**, and type a unique test marker. Tap **Review in VictorSMS → Queue for review** once. Record whether VictorBots displayed a receipt matching this request and stated that no message was sent.
4. In VictorSMS, verify exactly one incoming review draft, the exact marker and synthetic recipient. Tap **Decline**, **never Send**. Verify the draft no longer awaits review. Return to the original receipt in VictorBots and tap **Check review status**. It must show the draft was declined or expired and was not sent; the actual **Decline** tap in VictorSMS confirms which occurred. Do not queue another draft to look up a result.
5. Revoke the fixture conversation’s assistant access and verify it is no longer listable. A preexisting handoff screen must not stage another draft after revocation. Record refusal or why the check could not be attempted. Remove the fixture and revoke test pairing after recording results.

Record each outcome separately: APK identity; pairing/discovery; one distinct draft; decline and status; revocation; Android/ABI; and whether local inference was used. Use pass/fail/not-run per row. An authenticated UI decline is not a carrier-delivery test. Do not describe the apps as physically verified until this procedure has been run.
