# Security policy

## Supported versions

VictorBots is a development build (0.2.0). Only the current `main` branch is supported.

## Reporting a vulnerability

Please do **not** open a public issue for a security problem.

Use GitHub's private vulnerability reporting if it is available: open the repository's **Security** tab and choose **Report a vulnerability**. If that option is not shown, open a public issue that only asks the maintainer for a private contact, without any details of the problem.

Please include:
- the affected version or commit,
- what an attacker could do,
- steps to reproduce, if you have them,
- any suggested fix.

## Scope

In scope:
- the VictorBots Android app (`app/`), including provider key storage, the HTTPS provider client, redaction, backups and exports, attachments, bot packs and bot folders;
- the same-phone link to DroidCommand AI (`COMPANION_ASSIST`, `COMPANION_EXEC`, `COMPANION_COMMS`);
- the optional PC runner (`pc-runner/`);
- the build and CI scripts in this repository.

Out of scope:
- vulnerabilities in DroidCommand AI itself: report those in [Victorious93/droidcommand-AI](https://github.com/Victorious93/droidcommand-AI);
- vulnerabilities in third-party model providers or in Android;
- the bundled `signing/victorbots-debug.jks`: it is a public, development-only key by design and is not used for releases.

## Security design notes

- Provider keys are encrypted with a non-exportable Android Keystore AES-GCM key and bound to the profile and endpoint.
- Provider requests require HTTPS and do not follow redirects.
- Backups exclude API keys and tokens, and Android auto-backup is disabled.
