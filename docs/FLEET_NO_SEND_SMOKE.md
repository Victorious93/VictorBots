# VictorBots → DroidCommand-AI → VictorSMS: SIM-free draft acceptance

**Status:** not run end to end. These are candidate CI binaries, not a compatible-release claim. Single-app CI, static APK checks, and the VictorSMS receiver tests do not prove this three-app flow.

## 1. Pin the downloads and check identity

Download and extract one APK per app. These exact green main builds include VictorBots **Write without AI** and the VictorSMS receiver-side consent regressions. Choose the x86_64 variants for an x86_64 emulator. Use one isolated emulator or spare Android device on the same ABI, with no SIM or live accounts. Never switch a primary phone’s default SMS app just to run this test.

| App | Candidate source commit | Candidate CI download |
| --- | --- | --- |
| VictorBots | `1c460ce78c6513e3dc086f106020e2c8a7dee4c2` | [VictorBots debug](https://github.com/Victorious93/VictorBots/actions/runs/47698073960#artifacts) |
| DroidCommand-AI | `794178980afbc1e4a94a30130a014c99777c1955` | [DroidCommand all-ABI debug](https://github.com/Victorious93/droidcommand-AI/actions/runs/47687153343#artifacts) or [x86_64 emulator APK](https://github.com/Victorious93/droidcommand-AI/actions/runs/47687153239#artifacts) |
| VictorSMS | `8f9975b6e89c1210a84e0ef694cb96e00d3536be` | [VictorSMS standard debug](https://github.com/Victorious93/victorsms/actions/runs/47699134697#artifacts), choose x86_64 for an x86_64 emulator or arm64-v8a for a matching phone; not the VoIP variant |

The Actions artifacts are temporary; the table pins the run, not a promise the download is still available. For the x86_64 setup, check these SHA-256 values on the downloaded **ZIP archives** before extraction (these are GitHub's artifact digests, not APK digests):

```text
313d396d5e0a6a4d8b90bc80e0d94def457d7c620d4ddcf8fd51a12b70c6e126  VictorBots-debug-apk.zip
51be2a3e26f2173503c8ed174ebe292aa514ae4739b87a545e038623b0fa40b9  app-x86_64-emulator-apk.zip
1e363a00e750ee057be6ce568399ca6391af7fdfc2dc3c85380019ff7abfeadf  victorsms-debug-x86_64.zip
```

Run the preflight from the VictorBots checkout with Android SDK build-tools installed. Use the trusted DroidCommand SHA-256 signer that VictorBots is already configured to pin, **not** a pin copied from an unverified candidate artifact.

```sh
python3 scripts/verify-comms-apks.py \
  --build-tools "$ANDROID_HOME/build-tools/35.0.0" \
  --droidcommand-pin "$TRUSTED_DCA_SHA256" \
  --victorbots 1c460ce78c6513e3dc086f106020e2c8a7dee4c2 ./VictorBots-0.2.0-debug.apk \
  --droidcommand 794178980afbc1e4a94a30130a014c99777c1955 ./app-debug.apk \
  --victorsms 8f9975b6e89c1210a84e0ef694cb96e00d3536be ./victorsms-debug.apk
```

Keep the JSON with the exact artifact run IDs. The script checks app IDs, APK signing, the VictorBots→DroidCommand pin, and records version, signer, and APK SHA-256. Commit labels come from the selected published runs; they are not extracted from or attested by the APK. It does not use ADB or install, sign, modify, or run the apps. If an artifact expired or signatures differ, stop and select a known replacement run with the same approved signing contract; record its exact commit. Check the other pairings in their owner screens rather than assuming that package name is authorization.

## 2. Run a no-send fixture on one isolated device

1. Install the three verified APKs together. In VictorSMS, import the [synthetic one-to-one SMS Backup XML fixture](https://github.com/Victorious93/victorsms/blob/c0795c86b2b0714bd40984a23717346ad3637c9a/app/src/test/resources/fleet-no-send-sms.xml) into **Saved conversations**. Use only an invented reserved fixture number, such as `+12025550142`, and invented conversation text. Do not insert a real message, account, or phone number.
2. Pair DroidCommand-AI with VictorSMS using the expected signatures. In VictorSMS give that app **Drafts** and **Archive read**, leave **Send** off, and enable assistant access only on the fixture conversation. In DroidCommand-AI, explicitly pair VictorBots and grant only the scopes needed to list this archive and call a review-draft flow. The **Write without AI** route does not need provider configuration or an AI grant. If testing **Generate draft** instead, use only an authorized local model and the corresponding model permissions.
3. In VictorBots **More → DroidCommand link**, check messaging discovery, choose **Draft a reply from saved history**, select the synthetic conversation, choose **Write without AI**, and type a unique test marker. Tap **Review in VictorSMS → Queue for review** once. Record whether VictorBots displayed a receipt matching this request and stated that no message was sent.
4. In VictorSMS, verify exactly one incoming review draft, the exact marker and synthetic recipient. Tap **Decline**, **never Send**. Verify the draft no longer awaits review. Read-only status, if available in the installed build, should report `declined`, never `submitted` or `delivery_confirmed:true`. Do not repeat a request to look up a result.
5. Revoke the fixture conversation’s assistant access and verify it is no longer listable. A preexisting handoff screen must not stage another draft after revocation. Record refusal or why the check could not be attempted. Remove the fixture and revoke test pairing after recording results.

Record each outcome separately: APK identity; pairing/discovery; one distinct draft; decline and status; revocation; Android/ABI; and whether local inference was used. Use pass/fail/not-run per row. An authenticated UI decline is not a carrier-delivery test. Do not describe the apps as physically verified until this procedure has been run.
