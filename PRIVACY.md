# MaxTune Privacy Notice

Last updated: 2026-11-01

## Scope

This notice covers the Android MaxTune app in this repository. It explains what the app stores on your device, what it can send to external services when you use specific features, and what Android permissions it requests.

MaxTune is an unofficial, independently maintained modified version of [ArchiveTune](https://github.com/rukamori/ArchiveTune). It is not affiliated with or endorsed by the ArchiveTune maintainers, Google LLC or YouTube.

This notice is based on the current source code and build configuration. It does not replace the privacy terms of YouTube or YouTube Music, Google (Drive, Translate, Gemini, Cast), Spotify, Shazam, Last.fm or Libre.fm, ListenBrainz, Discord, GitHub, lyrics providers, canvas artwork providers (BetterLyrics, Apple Music, Tidal, Spotify), the AI providers you configure, or any Together server you choose to use.

## Privacy Summary

- Most core app data is stored locally on your device.
- MaxTune does not secretly harvest, sell, or broker your personal data.
- MaxTune does not silently send your data to unrelated third-party services.
- Optional network features send only the data needed to provide those features.
- If data leaves your device, it is because you used a specific online feature or integration that requires that transfer.
- The build configuration in this repository points to no server run by the MaxTune maintainer. App updates come from public GitHub releases, and no default data server is configured.
- Android cloud backup and device-to-device transfer are disabled for MaxTune. A copy of your app data is only made in backups that you create, schedule, or upload to Google Drive yourself.
- The error log stays on your device. It is only written to a folder you choose and is never uploaded by the app.
- The current Android build configuration does not show mobile advertising SDKs, third-party analytics SDKs, or automatic crash-reporting SDKs.
- The current Android manifests do not request location, contacts, camera, calendar, SMS, or call log permissions.

## App Variants

MaxTune is published in several builds. They share the same code, with these differences:

| Build | Differences relevant to privacy |
| --- | --- |
| FOSS (`app-foss-*`) | No Google Play Services libraries. No Google Drive backup, Google Cast, or background music recognition. |
| GMS (`app-gms-mobile-*`) | Adds Google Play Services sign-in for Google Drive backups, Google Cast, and background music recognition. Requests the extra permissions listed under [Android Permissions](#android-permissions). |
| TV (`app-gms-tv-*`) | The GMS build adapted for Android TV. |
| Nightly and debug builds | Also include LeakCanary, a developer tool that analyses memory leaks on the device. Its reports stay on the device. |

## Data the App May Store on Your Device

The app stores data locally to provide playback, library, search, lyrics, sync, and customization features.

| Category | Examples visible in the codebase | Why it is stored |
| --- | --- | --- |
| Library and playback data | Song, artist, album, playlist, like and "liked more" state, download state, total play time, audio format metadata | Library management, playback, downloads, and statistics |
| Search and lyrics data | Search queries and cached lyrics | Search history and lyrics features |
| Listening history data | Playback event records with song ID, timestamp, and play time | Listening stats, history, Top mixes, and history-related features |
| Pending sync queue | Likes, unlikes, and listening history made while offline | Sent to your YouTube account once you are back online |
| Playback errors | The last playback error of a song, with the reason, the time it happened, and YouTube's explanation | Shown on the song's details screen and used to skip songs YouTube has refused for good |
| Error log | Crash reports, stack traces, abnormal app exits reported by Android, and playback, network and Android Auto errors. Playback errors can include the song ID, its YouTube link, the audio stream URL, and the audio format | Diagnosing problems. See [Error Log](#error-log) |
| Music recognition history | Up to 50 recognised tracks | Recognition history |
| App settings | Language, country, UI settings, audio settings, proxy settings, cache settings, history pause toggles, Android Auto layout, Home and Library layout, update-check schedule, Together settings | Personalization and feature configuration |
| Optional account and session data | YouTube account name, email, channel handle, visitor data, data sync ID, cookie, PO token values | Signed-in YouTube and YouTube Music functionality |
| Optional third-party integration data | Last.fm or Libre.fm session and username, ListenBrainz token, Discord OAuth access and refresh tokens plus related profile fields, Spotify login cookies (`sp_dc`, `sp_key`), access token, account name and avatar, Paxsenix API key, Google account used for Drive backups, Together display name, client ID and last join link | External integrations you choose to enable |
| AI settings | The selected AI provider, its API key, the API keys and models remembered for each provider you configured, a custom endpoint, a custom prompt, and the last error of each provider | AI lyrics translation and Top mixes |
| Cached files | Streaming cache, download cache, next-song cache, cached release information, AI content filter lists, and other app-managed files | Faster playback, offline use, and feature performance |

## Data the App May Send Off Your Device

MaxTune does not silently forward your data to unrelated services. It only contacts external services when you use online features, and the exact payload depends on the feature you use and how you configure it.

| Service or feature | Data that may be sent | When it happens |
| --- | --- | --- |
| YouTube or YouTube Music | Search terms, voice-search queries (including from Android Auto), media playback requests, the title and artist of the current song when *Show music videos* is on (sent without your account), library or playlist requests, likes, listening history, and signed-in session values such as visitor data, sync identifiers, cookies, or token values | When you browse, stream, download, sync, or sign in, and when queued offline likes or history are sent after you reconnect |
| Lyrics providers (for example Paxsenix, SimpMusic, Unison, YouLyPlus, Megalobiz, YouTube) | Song title, artist name, duration, video ID, or similar lookup data needed to fetch lyrics | When lyrics are requested, including lyrics loaded in advance for the next songs in the queue. Each provider can be turned off |
| Google Translate (`translate.googleapis.com`) | The lyric lines to translate and the target language | When you use the standard (non-AI) lyrics translation |
| AI providers you configure (OpenAI, Google Gemini, Anthropic, Mistral, DeepSeek, Z.AI, Meta, OpenRouter, Hugging Face, Vercel AI Gateway, Opencode, OrcaRouter, or a custom endpoint) | Your API key for that provider. For lyrics translation: the lyric lines and the target language. For Top mixes: your recent listening history as a list of song IDs, titles, artists, albums and their rank. For setup: model-list and test requests | Only after you choose a provider and enter an API key. If *Auto switch on error* is on, a failed request is retried with the next provider that has a stored key |
| Canvas artwork providers (BetterLyrics `artwork.boidu.dev`, Apple Music, Tidal, Spotify) | Song and artist names, album or track IDs, or album URLs. Apple Music and Spotify requests use web tokens fetched from those services; Spotify requests can also use the access token of the app's Spotify integration | When canvas or animated artwork features are used, depending on the selected canvas source. With *Moving artist header* on, Apple Music also receives the name of the artist whose page you open and serves the clip |
| Spotify | Your Spotify login cookies or access token, plus playlist and library requests | When you sign in to Spotify, browse or import Spotify playlists, and on app start if *Sync playlists on app start* is on |
| Shazam (music recognition) | An audio signature computed on the device from a short recording (up to about 8.4 seconds) | When you start music recognition from the app or the Quick Settings tile |
| Last.fm or Libre.fm | Now playing and scrobble metadata, plus your session information | When scrobbling is enabled |
| ListenBrainz | Playback history or scrobble metadata and your ListenBrainz token | When ListenBrainz sync is enabled |
| Discord Rich Presence | Current track, artist, album, images, configured URLs or labels for presence cards, and Discord OAuth tokens required by the official Social SDK | When Discord Rich Presence is enabled |
| GitHub (`api.github.com`, release downloads) | Requests for the release list of `dineaca/MaxTune`, and the download of the update APK | On the update-check schedule you choose (optionally on Wi-Fi only), when you open the Updates screen, and when you download an update |
| GitHub-hosted configuration files (`raw.githubusercontent.com`) | Plain requests for the Together online server address (`dineaca/MaxTune`) and for the AI content filter lists (`Override92/AiSList`) | When Together checks whether online mode is available or you host or join online, and when the AI content filter refreshes its lists (at most every 4 hours) |
| Together | Display name, client ID, session code or keys, playback state, queue metadata, and room actions | When you host or join a Together session. Online mode is only offered when an online server is configured |
| Google Drive (GMS build only) | The backup archive, uploaded to the app's private app-data folder of the Google account you pick | When you back up to or restore from Google Drive, manually or on the schedule you set |
| Google Cast (GMS build only) | The media you choose to play on a Cast device | When you cast to a device on your network |

Some links in Discord presence cards point to the MaxTune repository and its icon on GitHub. Those images are loaded by Discord, not by the app.

## Android Permissions

The app declares the following Android permissions in the current manifests.

| Permission | Why the app requests it |
| --- | --- |
| `INTERNET` | Connect to YouTube, lyrics services, update endpoints, canvas services, Together, and other network-backed features |
| `ACCESS_NETWORK_STATE` | Detect connectivity, hold queued sync until you are online, and respect Wi-Fi-only settings |
| `POST_NOTIFICATIONS` | Show playback, download, backup, music-recognition, and app-restart notifications |
| `READ_MEDIA_AUDIO` | Read local audio files on supported Android versions |
| `READ_EXTERNAL_STORAGE` on Android 12 and below | Support local audio access on older Android versions |
| `RECORD_AUDIO` | Music recognition. It is requested the first time you use recognition, not during setup |
| `MODIFY_AUDIO_SETTINGS` | Adjust the music volume from the player and apply audio effects |
| `READ_PHONE_STATE` | Pause playback during a phone call and resume it afterwards (*Resume after call ends*). It is requested only when you turn on a call-related option in *Auto pause & resume*. The app only listens for changes in the call state |
| `BLUETOOTH` on Android 11 and below, `BLUETOOTH_CONNECT` | Integrate with Bluetooth audio devices and playback controls |
| `VIBRATE` | Haptic feedback |
| `RECEIVE_BOOT_COMPLETED` | Restore playback-related behavior after a device restart when supported by the app |
| `WAKE_LOCK` | Keep playback-related work running when needed |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_DATA_SYNC`, `FOREGROUND_SERVICE_MICROPHONE` | Support background playback, downloads, scheduled backups, music recognition, and related foreground work |
| `REQUEST_INSTALL_PACKAGES` | Install an update of MaxTune itself that you downloaded on the Updates screen. Android asks you to allow it after the download |

The GMS build also declares:

| Permission | Why the app requests it |
| --- | --- |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Background music recognition can capture the audio other apps are playing, after you approve Android's screen and audio capture prompt |
| `BLUETOOTH_SCAN`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `NEARBY_WIFI_DEVICES` (declared as not used for location), `ACCESS_LOCAL_NETWORK` | Find Google Cast and other playback devices on your local network |

If you deny a permission, the related feature may stop working or provide reduced functionality.

## Backups, Device Transfer, and Local Retention

Android cloud backup and device-to-device transfer are disabled for MaxTune (`android:allowBackup="false"`, and the data-extraction rules exclude every app data domain). A new install, or a new device, starts without the previous app data unless you restore one of your own backups.

The app offers these backup options. All of them are started or scheduled by you:

- **Manual backup:** a ZIP archive written to a location you choose.
- **Scheduled backup:** the same kind of archive, written regularly to a folder you choose.
- **Google Drive backup (GMS build only):** the archive is uploaded to the app's private app-data folder in the Google account you pick, manually or on a schedule, optionally on Wi-Fi only.

For a manual backup, you choose which categories it contains. Scheduled backups and Google Drive backups always contain every category, including Account details:

- **Settings:** app preferences.
- **Account details:** YouTube session values, Spotify, Last.fm and Libre.fm, ListenBrainz, Discord, Paxsenix and proxy credentials, and AI provider API keys. A manual backup leaves these secrets out unless you include this category.
- **Library:** the database and a portable playlist list.
- **Downloads:** the list of downloaded songs, so they can be downloaded again after a restore.
- **Home screen items:** Home shelves and Speed dial pins.

Backup archives are not encrypted. Anyone who can read the file can read its contents, including any credentials it contains. Keep scheduled backup folders and exported archives private.

Unless you remove it, app data can remain on your device until one of the following happens:

- you clear app data,
- you uninstall the app,
- you remove or overwrite it through app actions, such as clearing history or resetting listening stats, or
- it is removed automatically, for example error log entries older than their retention period.

For Together, Google Drive, AI providers, and other third-party services, remote retention depends on the service you use. This notice focuses on the Android app behavior in this repository.

## Error Log

The error log records crashes and playback, network and Android Auto problems so they can be diagnosed and reported.

- Entries are kept in a local database for 14 days when you have chosen an error log folder, and for 3 days otherwise.
- If you choose a folder, completed days are exported there as `.log` files.
- The app never uploads the error log. It only leaves your device if you share or upload the files yourself.
- Before you attach a log to a public issue, review it. Playback entries can include stream URLs issued by YouTube for your session and the songs you were playing.

## User Controls and Choices

You can control a significant amount of privacy-related behavior from the app and from Android itself.

- You can use many core features without enabling optional third-party integrations.
- You can choose whether to sign in to YouTube or YouTube Music, Spotify, Last.fm or Libre.fm, ListenBrainz, Discord, or Google Drive.
- On the YouTube Music login screen you can tap *Use an account on this device* to have Android's account chooser list the Google accounts on your device. The app only learns the address of the account you pick, to fill it in on Google's sign-in page. If the device has no such account, Android offers to add one instead; you can go back and type the address yourself. The chooser never opens unless you tap the button. When playback asks you to sign in again, the address the app already stores for your account is filled in the same way.
- You can enable or disable Last.fm scrobbling, ListenBrainz sync, Discord Rich Presence, each lyrics provider, canvas artwork, music videos in the player, moving artist headers, and Together features.
- AI features stay off until you choose a provider and enter an API key. You can set the provider to *none* at any time.
- In *Privacy & history* you can pause listening history and search history, set how long a song must play before it counts as listened, reset listening stats, and block screenshots of the app.
- You can choose how often the app checks for updates, limit checks and downloads to Wi-Fi, and skip a version.
- You can grant or deny Android runtime permissions such as media access, notifications, microphone access, and phone state.
- You can configure or disable proxy-related settings.
- You can choose whether and where the error log is exported, and which categories a manual backup contains.
- You can clear app data or uninstall the app to remove local app storage from your device.
- If you connected external services, you may also need to revoke access or rotate tokens and API keys with those external providers.

## Security Notes and Limitations

- The app's network security configuration blocks cleartext (HTTP) traffic, so network connections use HTTPS. A custom endpoint you enter (for example an AI or Last.fm endpoint) must also use HTTPS.
- The Android manifest enables audio playback capture. Under Android platform rules, compatible system features or authorized apps may be able to capture app audio playback.
- This repository does not document encryption at rest for the app database, preferences, cache files, or backup archives, so this notice does not promise local encryption.
- This notice is limited to what can be supported from the current repository contents. Third-party services, AI providers, and self-hosted or official Together servers may have their own logging, retention, and security practices.
- If future code changes add new integrations, SDKs, or data flows, this notice should be updated with them.

## Changes to This Notice

This file should be reviewed whenever MaxTune changes its permissions, storage model, external integrations, backup behavior, or network architecture.

## Project Contact

For questions or corrections, use the project repository and issue tracker.

- Repository: [https://github.com/dineaca/MaxTune](https://github.com/dineaca/MaxTune)
- Issues: [https://github.com/dineaca/MaxTune/issues](https://github.com/dineaca/MaxTune/issues)

## Technical Appendix

This appendix maps the main statements above to concrete implementation surfaces in the codebase.

| Topic | What the code shows | Main files |
| --- | --- | --- |
| Permissions | The main manifest declares network, media, microphone, phone-state, Bluetooth, vibration, notification, boot, wake-lock, foreground-service and package-install permissions. The GMS manifest adds local-network, Wi-Fi, Bluetooth-scan and media-projection permissions. | `app/src/main/AndroidManifest.xml`, `app/src/gms/AndroidManifest.xml` |
| Android backup and transfer | `allowBackup` is `false`, and the data-extraction rules exclude every domain from cloud backup and device transfer. | `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/data_extraction_rules.xml` |
| Cleartext traffic | The base network security configuration sets `cleartextTrafficPermitted="false"`. | `app/src/main/res/xml/network_security_config.xml` |
| Local database contents | The Room schema includes songs, artists, albums, playlists, search history, lyrics, audio format metadata, and playback event records. | `app/schemas/moe.rukamori.archivetune.db.InternalDatabase/36.json` |
| Settings and tokens stored locally | DataStore preference keys include UI settings, proxy settings, history toggles, Together values, YouTube session values, account name or email fields, Last.fm session values, ListenBrainz token values, Discord values, Spotify values, AI provider settings and keys, and update-cache keys. | `app/src/main/kotlin/moe/rukamori/archivetune/constants/PreferenceKeys.kt`, `app/src/main/kotlin/moe/rukamori/archivetune/ai/AiIntegrationSettingsRepository.kt` |
| YouTube signed-in state | The Innertube layer exposes visitor data, data sync ID, cookie, PO token values, proxy state, and login-for-browse behavior as part of the current playback auth state. | `core/src/main/kotlin/moe/rukamori/archivetune/innertube/YouTube.kt` |
| Device accounts at login | The login screen checks whether a Google account provider is installed (Google Play services or MicroG RE) and, if so, shows a button that opens Android's account chooser. The chooser is not opened automatically. No account permission is requested. The app receives only the address of the account picked there, and Android then lets the app see that one account. The address is added to the Google sign-in URL as a hint and is not saved by this step. | `app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/LoginScreen.kt`, `app/src/main/AndroidManifest.xml` |
| Backup archives | The backup writes settings, Home items, the downloads list, the playlist list and database files into a ZIP archive. Account credentials, including AI API keys, are excluded unless the Account category is chosen. Scheduled and Google Drive backups create this archive with every category. | `app/src/main/kotlin/moe/rukamori/archivetune/backup/BackupArchiveRepository.kt`, `app/src/main/kotlin/moe/rukamori/archivetune/backup/`, `app/src/gms/kotlin/moe/rukamori/archivetune/backup/drive/` |
| Error log | Errors are buffered in memory, stored in a local database, exported per day to a user-chosen folder, and trimmed after 14 days (3 days without a folder). | `app/src/main/kotlin/moe/rukamori/archivetune/errorlog/`, `app/src/main/kotlin/moe/rukamori/archivetune/playback/PlaybackErrorReport.kt` |
| AI requests | Requests go to the endpoint of the selected provider. Top mixes send recent listening history; lyrics translation sends lyric lines. | `app/src/main/kotlin/moe/rukamori/archivetune/ai/AiTextService.kt`, `app/src/main/kotlin/moe/rukamori/archivetune/library/RefreshLibraryTopMixesUseCase.kt` |
| Lyrics translation | Standard translation calls `translate.googleapis.com`. | `app/src/main/kotlin/moe/rukamori/archivetune/lyrics/translation/StandardLyricsTranslationRepository.kt` |
| Music recognition | Audio is recorded, turned into a Shazam signature on the device, and sent for matching. Background recognition is limited to the GMS build. | `app/src/main/kotlin/moe/rukamori/archivetune/musicrecognition/`, `shazamkit/` |
| Updates | The updater reads releases of `dineaca/MaxTune` from GitHub, caches them in app preferences, and downloads the APK that matches the installed build. | `app/src/main/kotlin/moe/rukamori/archivetune/utils/Updater.kt`, `app/src/main/kotlin/moe/rukamori/archivetune/utils/UpdateNotificationManager.kt` |
| Servers configured in the build | No default data server is set and the gatekeeper is disabled. The Together online server is read from a file in this repository, which is currently empty. | `app/build.gradle.kts`, `DataServer.txt`, `MaxTuneKoiverseServer.txt`, `app/src/main/kotlin/moe/rukamori/archivetune/together/TogetherOnlineEndpoint.kt` |
| External network integrations | Build configuration defines keys for Last.fm and Together. The AI content filter downloads its lists from GitHub. | `app/build.gradle.kts`, `app/src/main/kotlin/moe/rukamori/archivetune/aicontentfilter/AiContentFilterRepository.kt` |
| Canvas service requests | The canvas module sends song and artist names, album or track IDs, or album URLs to BetterLyrics (`https://artwork.boidu.dev/`), Apple Music (`amp-api.music.apple.com`), Tidal (`api.tidal.com`), or Spotify (`spclient.wg.spotify.com`, `api-partner.spotify.com`), depending on the selected canvas source. With *Moving artist header* on, it also sends the name of an opened artist page to Apple Music. | `canvas/src/main/kotlin/moe/rukamori/archivetune/canvas/` |
| Public feature claims | The repository README and store metadata describe privacy, YouTube integration, lyrics, music recognition, Last.fm, ListenBrainz, Discord Rich Presence, and other network-backed features that must stay aligned with this notice. | `README.md`, `fastlane/metadata/android/en-US/full_description.txt` |
| Current dependency posture | The Android dependency declarations show Compose, Room, Hilt, Ktor, Media3, Coil, Timber, and related libraries. The GMS build adds Media3 Cast, MediaRouter, and Play Services Auth. Debug and nightly builds add LeakCanary. They do not show Firebase, Crashlytics, Sentry, mobile ad SDKs, or mobile analytics SDKs. | `app/build.gradle.kts`, `gradle/libs.versions.toml` |

## Open Documentation Boundaries

The following areas should be documented carefully in the future if the project wants stronger privacy claims.

- Whether any self-hosted or official Together deployment logs IP addresses, user agents, or participant history outside the Android app itself.
- Whether local app storage and backup archives can be encrypted at rest on all supported devices and configurations.
- Whether canvas, lyrics, AI, or future service providers apply their own independent retention or profiling practices.
