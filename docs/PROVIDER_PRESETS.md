# Provider presets

*More → Providers → Add a cloud provider* has an optional **Preset** picker at the top. Picking a preset fills in the **API base URL** (and the profile name, when it is still empty or still an earlier preset's name). **Example model IDs…** then lets you tap one of a few example model IDs into the model box. Everything stays editable: change the address, type any model ID, or choose **Custom** and type your own.

## What a preset does and does not do

* **Static and bundled.** The list is in the app (`ProviderPresets`). Nothing is fetched over the network to build it, and picking a preset sends nothing anywhere.
* **Never a key.** A preset has no key field, and picking one never fills in or changes the API key box. Keys stay encrypted with the Android Keystore, bound to the profile's address. If you switch an existing profile to a different host, the old key is dropped (the existing rule), never sent to the new host.
* **HTTPS only.** Every preset address is `https://` and is saved through the same checks as a typed one (no credentials, query or fragment; redirects are still not followed).
* **Cloud profiles only.** The picker is not on the PC or VictorLinux editors. There are **no local or on-device model presets**: local models are DroidCommand's job.
* **Model IDs are hints and can be out of date.** Providers rename and retire models. The examples came from each provider's documentation on 14 December 2026 (Anthropic and Google Gemini on 23 December 2026, Cerebras on 24 December 2026) and nothing keeps them current. After saving a profile, **Discover models** asks the provider for its real list.
* **No schema change.** A preset only fills text boxes; the saved profile is the same as one typed by hand.

## Presets

Addresses were checked against each provider's own documentation (the "Verified against" column) on 14 December 2026, and for Anthropic and Google Gemini on 23 December 2026 and Cerebras on 24 December 2026. The full chat endpoint is the base URL plus `/chat/completions`, as the docs show.

| Preset | Base URL | Verified against | Example model IDs (hints only) | Note |
|---|---|---|---|---|
| OpenAI | `https://api.openai.com/v1` | https://platform.openai.com/docs/api-reference/introduction | `gpt-6.3-astra`, `gpt-6.1-terra` ([models](https://platform.openai.com/docs/models), [quickstart](https://platform.openai.com/docs/quickstart)) | OpenAI documents its newest models for the Responses API; check that a model accepts Chat Completions. |
| OpenRouter | `https://openrouter.ai/api/v1` | https://openrouter.ai/docs/quickstart | `openai/gpt-6.3-astra`, `deepseek/deepseek-v4.1-flash-1214`, `~openai/gpt-sol-latest` ([public models list](https://openrouter.ai/api/v1/models), quickstart) | Model IDs look like vendor/model. OpenRouter's attribution headers are optional and not sent. |
| Groq | `https://api.groq.com/openai/v1` | https://console.groq.com/docs/openai | `openai/gpt-oss-120b`, `llama-3.3-70b-versatile`, `llama-3.1-8b-instant` ([models](https://console.groq.com/docs/models)) | Groq's page lists a few OpenAI fields it rejects (logprobs, logit_bias, n other than 1); VictorBots sends none of them. |
| Mistral | `https://api.mistral.ai/v1` | https://docs.mistral.ai/api/endpoint/chat | `mistral-large-latest`, `mistral-medium-latest`, `mistral-small-latest` ([models overview](https://docs.mistral.ai/getting-started/models/models_overview/)) | The `-latest` names are aliases that move to newer models. |
| Together AI | `https://api.together.ai/v1` | https://docs.together.ai/docs/openai-api-compatibility | `MiniMaxAI/MiniMax-M3.1-Flash`, `deepseek-ai/DeepSeek-V4.1-Flash` ([serverless models](https://docs.together.ai/docs/serverless-models)) | IDs are Organisation/Model-Name and case matters. |
| DeepSeek | `https://api.deepseek.com` | https://api-docs.deepseek.com/ | `deepseek-flash`, `deepseek-v4-pro` ([pricing and models](https://api-docs.deepseek.com/quick_start/pricing)) | DeepSeek's docs use the bare host (chat is at `/chat/completions`, no `/v1`). |
| xAI | `https://api.x.ai/v1` | https://docs.x.ai/docs/guides/chat-completions | `grok-4.7` ([models](https://docs.x.ai/docs/models)) | xAI documents Chat Completions as deprecated in favour of its Responses API, which VictorBots does not use; it may stop working with newer xAI models. |
| Anthropic | `https://api.anthropic.com/v1` | https://platform.claude.com/docs/en/api/openai-sdk | `claude-opus-5-6`, `claude-sonnet-4-6` (same page) | Anthropic's OpenAI compatibility layer, which Anthropic calls meant for testing and comparing models. Newer Claude models refuse a temperature below 1 or a top_p other than 0.99, so leave both blank in Model settings. Penalties and reasoning effort are ignored. Discover models may list nothing. Checked 23 December 2026. |
| Google Gemini | `https://generativelanguage.googleapis.com/v1beta/openai` | https://ai.google.dev/gemini-api/docs/openai | `gemini-3.8-flash` (same page) | Google's OpenAI compatibility endpoint (beta). Use a Gemini API key from Google AI Studio; the page documents streaming, image input, reasoning effort and the models list. Checked 23 December 2026. |
| Cerebras | `https://api.cerebras.ai/v1` | https://inference-docs.cerebras.ai/resources/openai | `gpt-oss-120b`, `qwen-3.8-27b` ([model catalog](https://inference-docs.cerebras.ai/models/overview)) | Use an exact Shared Inference model ID; with Dedicated Inference, type your own endpoint ID. Checked 24 December 2026. |
| Custom | *(you type it)* | | | Any HTTPS, OpenAI-compatible server. Nothing is filled in. |

## Left out

* Providers that were not asked for or that could not be verified are not included.
* A provider whose OpenAI-compatible endpoint needs a header or request parameter that VictorBots does not send would be left out rather than hacked in. None of the nine above needs one (an Anthropic key scoped to an organization workspace would need a workspace header, which VictorBots does not send; use an ordinary Console key).
* Local and on-device runtimes (use DroidCommand).

## Verification status

Unit-tested only (`tests/jvm/ProviderPresetTest.java`: the list, normalised addresses, the documented endpoints, matching, what a pick fills, the real save path, no key or model or local entries, docs). The addresses and model IDs were read from the providers' public documentation pages; the app was never run against a live provider with these presets and was not run on a device, so no provider is confirmed to answer. Adding a preset means adding its verified source URL in a code comment in `ProviderPresets` and a row here; `ProviderPresetTest` fails when they disagree.
