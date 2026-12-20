# Notices

VictorBots 0.2.0 was designed after reading two MIT-licensed projects. **No source code, branding, assets or setup/injection scripts from either were copied, run, or merged.** The ideas below were re-implemented independently in Java (app) and Python (runner), against this repository's own requirements. They are credited here as a courtesy.

* **OnlyTerp/opengrok** — MIT, © 2026 OnlyTerp. Ideas: choosing a model per agent, "verified hop" (confirm a configuration end to end before claiming it works), live per-agent telemetry, a context guardian. VictorBots' equivalents are per-bot provider/model, the five-step connection diagnostics, usage ledger and token budget. opengrok is a config sidecar that injects into another application; VictorBots does nothing of the kind.
* **Z4YT0N/OpenGrokBot** — MIT, © 2026 Mahmoud Amr (FortuneCode). Ideas: @mention parsing with longest-name-first matching and word boundaries, a dispatcher that routes a message to one to three relevant members, capped rounds, per-member approvals, scheduled routines, per-member memory. VictorBots differs deliberately: memory updates never use a fixed vendor model or upload unasked (they obey the owner's inference policy), routing falls back to a local keyword match when policy forbids a model call, approvals for device work live in DroidCommand's policy service, and no webhooks are exposed.

* **cosmicstack-labs/mercury-agent** — MIT, https://github.com/cosmicstack-labs/mercury-agent. Ideas: check a daily token and cost budget before each turn, and once outside content has been read, ask the owner before actions that send data out. VictorBots' optional daily cloud budget (`CloudBudget`, direct cloud requests only) and its outside-content send confirmation guard (`OutsideContent`) are independent Java implementations. No source code was copied.

Third-party test-only libraries (never packaged in the APK), pinned by SHA-256 in `scripts/fetch-test-libs.sh`: `org.json:json:20240303` (JSON licence), `org.xerial:sqlite-jdbc:3.46.1.3` (Apache-2.0), `org.slf4j:slf4j-api:1.7.36` (MIT).

Test-only data: `tests/pack-validator/validate.py` is a verbatim copy of the pack validator from `Victorious93/victorbots-packs` (MIT, © 2026 Victorious Labs, same owner), used by `PackAvatarTest` to prove that exported packs pass the repository's CI rules. It is never packaged in the APK.
