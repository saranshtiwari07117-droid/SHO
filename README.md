# System Optimization SHO

## V1.5 (read `FINAL_V1_5_CHANGELOG.md`)

V1.5 is a reliability/security patch over the existing V1.4 app. It preserves the existing UI and feature set.

- 10 key boxes (6 AI + 4 web-search). Known key prefixes are detected automatically; unknown formats require an explicit `provider:KEY` prefix and are tested only against that provider. AI and search provider slots are kept separate. Box order = priority.
- Web search wired into chat (Web search switch). Bug-Hunt Team, stricter anti-fluff prompts, DeepSeek V4 thinking mode.
- Project folder (Android folder picker): attach files from it, save AI-generated files into it, push the whole folder to GitHub as one commit. V1.5 adds streaming caps, complete secret scanning, remote-tree truncation protection, revalidation before upload, and a 50 MiB total push cap.

Android accessibility utility with a manual floating button and NeuroNex AI chat. Built for a user-controlled, permission-based workflow.

## V1.3 features

- Floating overlay: drag, saved position, long-press lock/unlock, tap to request an upward accessibility swipe.
- Manual Color Magic: six preset colors and separate opt-in setting.
- NeuroNex chat: configured provider fallback and optional sequential AI Code Team.
- Chat history: create, list/open, rename, delete current chat, export JSON.
- Output: copy AI answer or save the latest answer to a file using Android's Save dialog.
- Files: choose a text/code file from Android Files/Downloads; text is read with a 120,000-character cap.
- GitHub: save token encrypted with Android Keystore AES-GCM; explicitly select one file, choose repo path/branch, review and confirm upload. Upload cap is 10 MiB.

## File access and large files

SHO uses Android's Storage Access Framework. It does not request broad storage access. You tap the file picker and select the file/folder yourself. This avoids copy-pasting huge code into chat. AI context is still limited, so imported text is capped; very large binary files are not sent as text. GitHub file upload is limited to 10 MiB in this UI.

## Setup

1. Open the project in a compatible Android Studio environment or place it in Termux.
2. Build with Java 17, Android SDK platform 35, Gradle 8.9, and the versions in `app/build.gradle.kts`.
3. In Termux, use `bash build-termux.sh` only after Java 17, Gradle and Android SDK are configured. Otherwise push to GitHub and use the included Actions workflow.
4. Configure one AI provider key in Settings. API keys are encrypted on-device.
5. Enable overlay and accessibility manually in Android Settings before starting the floating button.

## GitHub push

Create a fine-grained GitHub token limited to the intended repository and **Contents: Read and write**. Save it in Settings. Select a local file, enter its destination path and branch, then review and confirm. This UI pushes one file per operation; it does not push the whole Android project automatically.

## Honest limitations

SHO is not a full Termux replacement and does not execute arbitrary shell commands or silently install packages. Direct YouTube/Instagram publishing and automatic video generation are not included; they require official OAuth/API integration. Build and device tests must be completed through GitHub Actions and on the target phone.

See `FINAL_V1_3_CHANGELOG.md` for the detailed implementation and verification status.
