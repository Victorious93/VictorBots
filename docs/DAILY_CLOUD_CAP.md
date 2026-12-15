# Daily cloud cap (not enabled)

The daily readout is usage reporting, not a provider invoice or a limit. This
prototype tests the local SQLite reservation step without creating its table on
startup, exposing a setting, or changing any request path.

A future opt-in gate must run after the existing permission and destination
checks and before sending any bytes. It must reserve the full documented maximum
billable input plus output using the exact request payload and an output limit
the selected provider actually enforces. Context-window estimates, character
heuristics, and a compatibility API that ignores output limits are not sufficient.
When the adapter cannot establish an upper bound, block that capped request
with an explanation. Do not automatically retry or change providers.

The quota bucket is the bot's stable identity and the UTC date when the
reservation is made, across that installation's direct cloud profiles. All
concurrent callers using that SQLite database share one check-and-reserve
statement. Process death or an outcome with missing usage does not free the hold
within that UTC day. Settle on validated actual usage only, once; if actual
usage exceeds the bound, stop subsequent work at the cap and treat that adapter
as unsafe for capped work. A client can't undo an overage the server already
charged. Provider-side limits remain the authority for account-wide billing.
Do not describe this as a cross-device limit or protection against changing the
device clock. Keep this separate from VictorLinux, DroidCommand and PC routes.

Before activation: require a supported adapter with a verified billable bound,
define the owner-controlled per-bot setting and untracked use/start-of-day
behavior, add the schema migration and retention policy, show reserved versus
reported usage, and verify Android SQLite concurrency, cancellation, and
restart with synthetic transport. No cleanup may restore capacity in an active
bucket or allow a second settlement.
