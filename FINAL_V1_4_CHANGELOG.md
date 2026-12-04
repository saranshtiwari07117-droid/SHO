# System Optimization SHO - V1.4 changes

## Implemented in source (not compiled, not device-tested)
- **10 key boxes**: 6 AI + 4 web-search, no provider names. Provider is detected from the key shape (Claude, OpenAI, Gemini, DeepSeek, Groq, OpenRouter, xAI, Mistral, Together, Cerebras, NVIDIA, HuggingFace, Fireworks, Meta Llama; Tavily, Brave, Serper, Exa, Jina, SerpApi, Perplexity). A key pasted in the wrong kind of box still works.
- **Save & Verify**: AI keys are checked with a list-models call and the model is picked automatically; search keys use one 1-result test search. Pasted spaces/newlines/quotes/"Bearer " are removed. Unknown format: write `provider:KEY`.
- V1.3 keys are migrated into the new boxes once.
- **DeepSeek fix**: old default `deepseek-chat` is retired by DeepSeek (deprecated 2026-07-24); V1.4 uses discovered `deepseek-v4-*` models, thinking mode, and a DeepSeek discipline prompt.
- **Prompts** (`ai/Prompts.kt`): POSSIBLE/PARTIAL/IMPOSSIBLE gate, no-fluff rules, bug checklist, Risks/Test footer, business-plan template, `### FILE:` output format.
- **Bug-Hunt Team**: drafter + up to 3 reviewers; a rewrite is accepted only if it did not shrink or lose code blocks.
- **Web search** in chat (switch): tries search boxes in order, injects results with URLs.
- **Project folder** (SAF folder picker, no broad storage permission): attach files, save AI `### FILE:` blocks directly into it, push to GitHub.
- **Folder push**: one commit via Git Data API; unchanged files are skipped by hash; nothing is deleted remotely; `.git/build/APK` skipped; files named like secrets or containing key/token patterns are blocked.

## Not included / not verified
- No shell/Termux command execution (Android sandbox). Termux and SHO can share a folder through the folder picker.
- No Gradle/Android SDK here: source was NOT compiled. Run the GitHub Actions build first and send me the error log if it fails.
- Provider and search API calls and the empty-repository GitHub path were not run live.
- Pushing `.github/workflows/*` needs the token's Workflows permission.
