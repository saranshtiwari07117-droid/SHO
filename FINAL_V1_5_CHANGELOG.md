# System Optimization SHO — V1.5 patch

## Reliability and safety fixes
- Bounded SAF InputStream reads at the configured cap, including unknown-length documents.
- Correct detection of dotfiles and text configuration files such as `.env.example`.
- Key routing now probes only known-prefix or explicitly selected providers; unknown formats require `provider:KEY`. AI/search slot families are enforced.
- Secret scanning covers the complete supported file size in bounded chunks with overlap and fails closed above the scan limit.
- Single-file GitHub uploads now use the same filename and content secret checks as folder pushes.
- Recursive GitHub trees marked `truncated` abort planning instead of being treated as complete.
- Folder pushes re-read, size/hash-check, and re-scan every changed file before blob upload.
- Added a 50 MiB aggregate changed-file push limit; existing 10 MiB per-file and 250-file limits remain.
- Search parsing reports provider-specific HTTP/JSON/empty-result errors; Jina now uses its documented `POST /search` JSON body (`q`, `num`), JSON envelope, and `no-content` result mode.
- Model IDs and provider/slot compatibility are validated while preserving model overrides and provider fallback.
- Provider requests have a 48,000-character total context budget (12,000 reserved for system instructions); older context is trimmed and reported in response metadata. Attachments remain ordinary message content and are retained preferentially when recent.
- App metadata: versionCode 5, versionName 1.5.0. applicationId/package name unchanged.

## Limits / verification
- Provider behavior still depends on each vendor's current API entitlement, model availability, and account-specific rate limits. Live provider calls were not performed as part of this patch.
- Android Gradle build status is documented in the delivery report; a static source review is not a substitute for a device build/test.
