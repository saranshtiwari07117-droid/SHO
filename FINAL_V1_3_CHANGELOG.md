# System Optimization SHO — V1.3 update

## Changes included in this source package

- Chat history list, open existing chats, new chat, rename chat, delete current chat with confirmation.
- Chat export to JSON and save latest AI response as a text file through Android's document picker.
- Copy assistant messages to clipboard.
- Text/code attachment from Android Files/Downloads picker; bounded streaming read (up to 120,000 characters) to avoid loading very large files fully into memory.
- SAF file selection: no broad storage permission is requested. The user chooses each file.
- GitHub single-file push UI: repository, branch and destination path; user selects a file, reviews destination, and confirms before upload. Encrypted token storage retained. Upload size capped at 10 MiB; path and branch validation added; API timeout/version headers added.
- Floating button position persistence, safe screen bounds, ACTION_CANCEL position save, long-press lock/unlock, overlay-permission guard and addView error handling.
- Custom button feature registry initialized and tapped through the floating service.
- AI Code Team reviewers now review the latest draft sequentially; non-empty improved draft is retained.
- AI chat output line breaks corrected; chat response is saved to the originating chat even if user navigates while request is in progress.
- Chat history storage bounded to recent messages and 400 KB serialized per chat to reduce SharedPreferences memory risk.
- Keyboard resize configured; app version updated to 1.3.0 (versionCode 3).

## Explicitly not implemented / not verified

- No arbitrary shell/Termux command execution. Android app sandbox and permission boundaries remain; SHO does not silently run package installs or shell commands.
- No direct YouTube/Instagram OAuth connection, media generation pipeline, or automatic social publishing. Those require official provider APIs, account authorization, and separate integration implementation.
- Web Search endpoint/key settings are still settings only; search is not wired into chat.
- GitHub UI currently pushes one selected file per operation, not a whole project/multi-file atomic commit.
- No full project folder sync, Git clone/pull/push engine, or automatic GitHub Actions workflow management.
- No custom provider model/endpoint editor in UI; existing configured defaults remain.
- No APK build, install, live provider API, GitHub upload, or Vivo/OriginOS runtime test was possible in this environment. GitHub Actions build remains the required build verification.

## Verification performed

- Source ZIP extraction and source-file inspection.
- AndroidManifest and accessibility XML parsed successfully.
- `build-termux.sh` passed `bash -n`.
- Kotlin compiler syntax pass reported no parser errors; Android/Compose symbols could not be type-checked because Android SDK/Gradle dependencies were unavailable.
- ZIP integrity/CRC will be checked when final archive is packaged.
