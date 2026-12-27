# Re:Dollars — Android

Native Android client for [Bangumi Dollars](https://bgm.tv/dollars), the realtime chat room on
[Bangumi](https://bgm.tv). Kotlin + Jetpack Compose + Material 3.

Reading and realtime updates go through the [re-dollars-backend](../re-dollars-backend) service;
posting goes directly to Bangumi using your logged-in session, the same way the
[re-dollars-preact](../re-dollars-preact) userscript does. See
[ANDROID_APP_SPEC.md](../ANDROID_APP_SPEC.md) for the full technical spec this app was built from.

## Features

- Live message stream over WebSocket, with REST-backed history/scrollback and gap recovery on reconnect
- Same-origin posting with a per-request receipt and draft retention on failure
- Replies (quote), reactions, edit/delete for your own messages
- BBCode rendering: text styles, links, `[user]` mentions, `[quote]`, `[img]`/`[video]`/`[audio]`, `[code]`, `[mask]` spoilers, smilies, and BMO emoji
- Image lightbox, media gallery, in-app search
- Listen together with a shared queue, history, native audio playback and a foreground YouTube player
- Presence (online count, typing indicators), push notifications (FCM), voice message recording
- Per-user blocking, account sheet, Material 3 theming with dynamic color and light/dark support

## Requirements

- Android Studio (current stable)
- JDK 21 for Gradle (JVM target 17)
- Android SDK: minSdk 26, targetSdk 36, compileSdk 37

## Setup

1. Open the `re-dollars-Android/` directory in Android Studio and let it sync Gradle.
2. Firebase is optional. Add `app/google-services.json` for FCM delivery. Both the default
   build and the isolated test APK support mention and reply alerts without Google services.
3. Release builds are signed using `release.keystore` at the project root, with credentials from
   `local.properties` (`RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) or the
   matching environment variables. Not needed for debug builds.
4. Backend/auth endpoints are hardcoded in
   [`Config.kt`](app/src/main/java/mk/ry/redollars/net/Config.kt) — edit there to point at a
   different backend or Bangumi host.

## Build & run

```bash
./gradlew assembleDebug      # debug APK
./gradlew installDebug       # install on a connected device/emulator
./gradlew -PisolatedTest installDebug  # separate .sandbox package without Firebase config
./gradlew testDebugUnitTest
./gradlew assembleRelease    # signed release APK
```

## Background mentions and replies

After verified login, allow notifications. The default JobScheduler task requests an unread
check every 15 minutes when a network is available. Android can defer jobs. Each check
verifies the saved account and considers the five most recent unblocked unread entries.
The bell inside the app shows the longer unread list.

For lower latency, enable **外观与账号 → 后台实时提醒**. This keeps the existing socket
alive while chat is hidden and displays a persistent notification with a stop action.
It costs more battery. If the service is killed, periodic checks remain scheduled and
the live option is restored when the same verified account returns to the foreground.
Temporary login failures or unavailable notification permissions pause the service
without clearing the preference. Turning it off explicitly or signing out clears it.
Force-stopping the app interrupts delivery. The service declares a special-use foreground service subtype for distribution
review. FCM, socket events and periodic checks share a per-account deduplication list.
Logout cancels the local job, service and alerts and attempts server token removal.

## Authentication

Reading is public. Sign-in requires both a Bangumi browser session and a backend
JWT from [rymk-auth](https://auth.ry.mk). The composer unlocks only after the
Bangumi homepage and the backend identity check agree on the same positive UID.
Cancelling authorization returns to guest mode. A network error preserves the
saved credential for retry without granting access. Silent recovery retries transient
failures after 2 and 8 seconds while online in the foreground. After both retries,
choose to retry recovery or sign in again. Explicit rejection and account mismatch
do not trigger automatic retries.

The app encrypts its backend bearer token and its copy of the push registration
token with separate Android Keystore keys. Upgrading replaces each legacy plaintext
entry after successful encryption. If the keystore is temporarily unavailable,
the app retries later and does not save new credentials in plaintext. A missing
or unreadable saved token can require sign-in again.

Sticker favorites and block lists have separate caches per account. Legacy shared
entries are imported only for the last recorded reminder owner after verification.
If no owner was recorded, those entries remain local and unassigned.

The first frame does not wait for login or message history. Returning users are
verified with a background request to the Bangumi homepage using the system cookie
store. The app does not persist a second copy of the cookies or forward them on
redirects. Unrecognized pages fall back to browser verification.

Sending uses a one-shot HTTP POST to Bangumi with the verified account's formhash
and matching cookies. If the native request cannot be prepared, the app can load
a separate offscreen Bangumi page for same-origin posting. This page expires after
90 seconds of inactivity. Leaving the app before dispatch cancels preparation and
keeps the draft. The app never automatically replays an attempted POST. If the receipt is missing, the app keeps the draft and checks recent
messages for a matching sender, body, timestamp and ID. A match can be opened
for review. Retrying the last unconfirmed post requires explicit confirmation,
including after a restart. Offline drafts are never sent automatically.

## Reconnection and history

The socket follows Android's default network and checks for a heartbeat reply.
Background listening and live mentions keep it active when the chat is hidden.
The header distinguishes offline, reconnecting and history sync failures.

Room catch-up starts at the last completed REST sync. Message IDs are sparse,
so recovery fetches up to five forward pages until they overlap the recent
timeline. A failed request keeps the cache and retries with backoff. After five
successful pages without overlap, the app switches to the recent timeline,
preserves newer live arrivals and loads older messages on demand.

## Architecture

MVVM with a single-activity Compose UI:

```
app/src/main/java/mk/ry/redollars/
 ├─ net/       REST client, WebSocket client, models, config, uploads
 ├─ data/      MessageRepository — merges WS events + REST paging + Room cache
 ├─ di/        Hilt modules
 ├─ ui/
 │   ├─ chat/    ChatScreen and its sheets (account, block manager, gallery,
 │   │            notifications, reactions, search, typing indicator, ...)
 │   ├─ render/  BBCode → Compose renderer, image/video/audio, smilies
 │   └─ theme/   Material 3 theme
 ├─ bmo/       BMO emoji codec/renderer (Bangumi's custom emoji system)
 ├─ push/      FCM messaging service
 └─ voice/     Voice message recording
```

`ChatViewModel` drives `ChatScreen`; `MessageRepository` is the single source of truth, backed by
Room and kept in sync by `DollarsWs` (WebSocket) and `RestApi`.
