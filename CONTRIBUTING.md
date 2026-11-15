# 🛠️ Contributing to MaxTune

Thanks for wanting to help make MaxTune better! This guide explains how the project is set up, which tools and versions it uses, and the few rules every contribution has to follow.

> [!NOTE]
> MaxTune is an unofficial, independently maintained modified version of [ArchiveTune](https://github.com/rukamori/ArchiveTune). Please send MaxTune issues and pull requests to [this repository](https://github.com/dineaca/MaxTune), never to the upstream project.

---

## 💡 Ways to contribute

- **Report a bug or request a feature** with the [issue templates](https://github.com/dineaca/MaxTune/issues/new/choose). Blank issues are turned off, so pick the template that fits.
- **Ask a question or share an idea** on the [Telegram channel](https://t.me/maxtune).
- **Send a pull request** with a fix, a feature, or a translation. For larger changes, open an issue first so we can agree on the approach before you spend time on it.
- **Sponsor a feature** you'd like to see built. See [Sponsor a feature](README.md#sponsor-a-feature).

> [!IMPORTANT]
> **Not every pull request will be merged.** I accept changes that clearly improve MaxTune for many of its users. A pull request may be declined, even if it is well made, when I don't think its changes have a real impact or are useful to enough users, for example a niche option that only a few people would use. To avoid wasted effort, open an issue first and ask whether the change is likely to be accepted.

Everyone taking part is expected to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

---

## 🤖 AI-assisted contributions are welcome

Unlike ArchiveTune, MaxTune accepts contributions written with the help of AI, including code and translations. AI is a central part of how MaxTune itself is built.

The same standard applies to every pull request, however it was written:

- **Use a top-tier AI model.** For the best possible quality, I recommend the most capable models available (the top tier from providers such as Anthropic, OpenAI or Google) rather than small or free ones. Weaker models tend to produce code that looks right but misses edge cases, and translations that read unnaturally.
- You are responsible for every line you submit. Review it, understand it, and be ready to explain it.
- Test the change on a real device or an emulator before you open the pull request.

---

## 🏗️ Development environment

| Tool | Version | Where it is defined |
| --- | --- | --- |
| Android Studio | **Rabbit 1 (2026.2.1)** or newer | — |
| JDK | **21** (CI uses Eclipse Temurin 21) | `kotlin { jvmToolchain(21) }` in `app/build.gradle.kts` |
| Gradle | **9.8.2**, through the wrapper | `gradle/wrapper/gradle-wrapper.properties` |
| Android Gradle Plugin | **9.4.0** | `gradle/libs.versions.toml` |
| Kotlin / KSP | **2.4.21** / **2.3.12** | `gradle/libs.versions.toml` |
| Android SDK | Compile and target SDK **37**, minimum SDK **26** (Android 8.0) | `app/build.gradle.kts` |
| Git | Any recent version, with submodule support | — |

Always build with the Gradle wrapper (`./gradlew`, or `gradlew.bat` on Windows), so everyone uses the same Gradle version.

`gradle.properties` already gives the Gradle and Kotlin daemons 4 GB of memory and turns on the configuration cache, the build cache and parallel builds. You normally don't need to change anything there.

---

## 🧱 Tech stack

- **Language:** Kotlin with Coroutines and Flow.
- **UI:** Jetpack Compose and Material 3 (the Material 3 Expressive APIs are opted in), Glance for home screen widgets, Coil 3 for images.
- **Playback:** Media3 (ExoPlayer, HLS and MediaSession), with Cast support in the GMS build. Android Auto is served through the media session, and `androidx.car.app` detects when a car is connected.
- **Dependency injection:** Hilt, with KSP.
- **Storage:** Room (schemas exported to `app/schemas`), DataStore for settings, and WorkManager for background jobs.
- **Networking:** Ktor (client and server) and OkHttp, with NewPipe Extractor from JitPack.
- **Logging and tests:** Timber, JUnit 4 and Turbine.

Every dependency version is kept in the version catalog `gradle/libs.versions.toml`. Update versions there, not in the module build scripts.

### Architecture

New code follows a unidirectional data flow: **UI → ViewModel → use case → repository**.

- Screen state is modelled explicitly, as `Loading`, `Success`, `Empty` and `Error`.
- Composables receive immutable, UI-specific models, not raw Room, network or service objects.
- Work runs in `viewModelScope` or an existing lifecycle-owned scope, never with `runBlocking`. Disk, database and network work runs off the main thread.

The full checklist is in the [pull request template](.github/pull_request_template.md).

### Modules

| Module | Contents |
| --- | --- |
| `:app` | The Android app: UI, playback service, Android Auto, widgets, settings, database |
| `:core` | YouTube Music InnerTube client: requests, response models and pages (git submodule) |
| `:lyrics:*` | Lyrics providers: `kugou`, `lrclib`, `simpmusic`, `paxsenix`, `betterlyrics`, `unison`, `youlyplus` (git submodule) |
| `:lastfm` | Last.fm scrobbling |
| `:canvas` | Looping Canvas artwork providers |
| `:shazamkit` | Music recognition |
| `:spotifycore` | Spotify client for sign-in, playlists and library |
| `:morideobfuscator` | Resolves YouTube stream URLs, using QuickJS (git submodule) |

> [!IMPORTANT]
> The Kotlin package and Android namespace are still `moe.rukamori.archivetune`, inherited from upstream, while the app ID is `com.dineaca.maxtune`. Do not rename packages: it would touch almost every file and make upstream fixes much harder to merge.

---

## 🚀 Getting the source

`core`, `lyrics` and `morideobfuscator` are git submodules, so clone them together with the app:

```bash
git clone --recurse-submodules https://github.com/dineaca/MaxTune.git
cd MaxTune
```

If you already cloned without them, run:

```bash
git submodule update --init --recursive
```

Then open the folder in Android Studio and let it finish the Gradle sync.

### Optional keys in `local.properties`

The app builds and runs without any keys: features whose key is missing are simply treated as "not configured". To test those features, add the keys to `local.properties` in the project root. Each key can also be set as an environment variable with the same name.

| Key | Used for |
| --- | --- |
| `LASTFM_API_KEY`, `LASTFM_SECRET` | Last.fm scrobbling |
| `TOGETHER_BEARER_TOKEN` | Music Together online sessions |
| `DISCORD_APPLICATION_ID` | Discord Rich Presence (a default ID is built in) |
| `GITHUB_OWNER`, `GITHUB_REPO` | Repository used by in-app updates (default `dineaca/MaxTune`), useful when testing updates from your own fork |

`local.properties` is ignored by git. Never commit it, and never paste keys into issues or pull requests.

---

## 📦 Build variants and commands

MaxTune has two flavour dimensions and three build types:

- **Distribution:** `gms` (the default; includes Cast and the other Google Play Services features) or `foss` (no Google Play Services).
- **Device:** `mobile` or `tv`.
- **Build type:** `debug` (app ID suffix `.debug`, includes LeakCanary), `release` (R8 code and resource shrinking), or `nightly` (app ID suffix `.nightly`, R8 shrinking, includes LeakCanary).

By default every build produces one APK per ABI (`armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64`) plus a `universal` APK. Pass `-Pmaxtune.abiSplits=false` to get only one universal APK. You can also set `maxtune.abiSplits=false` once in `~/.gradle/gradle.properties`.

| Command | What it does |
| --- | --- |
| `./gradlew -Pmaxtune.abiSplits=false assembleGmsMobileDebug` | Everyday development build: one universal debug APK |
| `./gradlew -Pmaxtune.abiSplits=false assembleFossMobileDebug` | The same for the FOSS flavour |
| `./gradlew assembleGmsMobileRelease` | Release APKs for every ABI. Unsigned unless signing is configured (see below) |
| `./gradlew :app:lintGmsMobileDebug` | Android lint, the same check the pull request build runs |
| `./gradlew :app:testGmsMobileDebugUnitTest` | Unit tests in `app/src/test` |
| `./gradlew spotlessApply` | Formats Kotlin with ktfmt (Google style). It covers `app/src/debug`, `app/src/nightly` and `app/src/leakcanary` and runs automatically before every debug and nightly build |

APKs are written to `app/build/outputs/apk/` and named `MaxTune-v<version>-<distribution>-<device>-<abi>-<build type>.apk`, for example `MaxTune-v16.0.0-gms-mobile-arm64-release.apk`. Releases also publish each APK under its old name, `app-<distribution>-<device>-<abi>-release.apk`, because the in-app updater of older versions only looks for that name.

### Release signing

Release builds are signed only when `app/keystore/release.keystore` exists and the `STORE_PASSWORD` (or `KEYSTORE_PASSWORD`), `KEY_ALIAS` and `KEY_PASSWORD` environment variables are set. Otherwise the release APKs are left unsigned. Use your own keystore for local release builds.

Official MaxTune releases are built and signed only by the maintainer. Never commit a keystore, a signing file or a password.

---

## ✅ Before you open a pull request

1. **Build and test.** Build `GmsMobileDebug` and try your change on a real device or an emulator. For Android Auto changes, also test in a car or with Android Auto's Desktop Head Unit.
2. **Run lint.** Run `./gradlew :app:lintGmsMobileDebug`. Lint does not fail the build here, so open the report in `app/build/reports/` and fix the new warnings your change introduces.
3. **Run the unit tests.** Run `./gradlew :app:testGmsMobileDebugUnitTest`, and add tests for logic that can be tested without a device.
4. **Check database changes.** Room entity or DAO changes need the exported schema in `app/schemas` and a migration that keeps existing user data.
5. **Fill in the pull request template.** Describe what changed, how you tested it, and include screenshots or recordings for anything visible.

---

## 📜 Project rules

These rules keep MaxTune legally sound and consistent. They apply to every pull request, whether written by hand or with AI.

### 1. GPL notice in new Kotlin files

Every **new** `.kt` file must start with this block, before the `package` line:

```kotlin
/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */
```

- Add it only to new `.kt` files. Do not add or change notices in existing files, or in files with any other extension.
- Never remove or edit an existing copyright or licence notice, including the ones from upstream.
- Your own authorship is recorded in the git history.

### 2. Translations for every language

MaxTune ships in English plus **43 other languages**. Any user-visible text you add or reword must be updated in all of them in the same pull request:

- Add English text to `app/src/main/res/values/strings.xml` or `archivetune_strings.xml`, at the end of the file.
- Add the same key, with a real translation, to the same file in every `app/src/main/res/values-*/` folder.
- Keep placeholders (`%1$s`, `%d`, `\n` and so on) exactly as they are, and give plurals every quantity the language needs.
- Don't translate `MaxTune` or brand names such as YouTube Music, Spotify, Last.fm, Discord or Android Auto.
- When you rename or remove a key, do the same in every language and update every `R.string` reference.
- Machine and AI translations are welcome, as long as they read naturally to a native speaker.

### 3. Release notes in two places

Release notes for each version exist in two files that must always match:

- `.github/release-notes/<version>.md`, which is used by the release workflow.
- `homepage/changelog-<version>.html`, the mirror on the project homepage.

If you edit one, apply the same change to the other in the same pull request. You can also just write a one-sentence user-facing summary in the **Release notes** section of the pull request template, and the maintainer will add it to both.

### 4. Licence, branding and secrets

- MaxTune is licensed under the **GNU General Public License v3.0 only**, and by contributing you agree that your contribution is released under the same licence.
- The ArchiveTune name, logo and branding are not covered by the GPL. Never present MaxTune, or your fork of it, as an official ArchiveTune release.
- Never commit secrets: API keys, tokens, keystores, signing files, private certificates or local machine paths.

---

## 🔄 How pull requests are built and released

- **Pull request builds are started by hand.** To keep the repository's Actions safe, CI does not run automatically on pull requests. After reviewing a pull request (including its build scripts), the maintainer starts the **Build Pull Request** workflow. It builds the merge result with JDK 21 into a GMS mobile universal debug APK and runs lint. It passes no API secrets. The APK and the lint report are attached to the run as artifacts for 14 days.
- **Releases are published by the maintainer** with the **Bump to new version** workflow, which takes its release notes from `.github/release-notes/<version>.md`. Users then get the new version through in-app updates.

---

## 🧯 Troubleshooting

> [!TIP]
> **`Project ':core' not found` or missing lyrics modules:** the submodules were not cloned. Run `git submodule update --init --recursive`.

> [!TIP]
> **Dependency downloads time out (usually NewPipe Extractor from JitPack):** `gradle.properties` already raises the HTTP timeouts to 180 seconds. Run the build again, as JitPack is sometimes slow.

> [!TIP]
> **Out of memory during the build:** the daemons get 4 GB by default. If you need more, raise `org.gradle.jvmargs` and `kotlin.daemon.jvmargs` in your own `~/.gradle/gradle.properties` instead of the project file.

> [!WARNING]
> **IDE sync fails with `HashMap$Node cannot be cast to HashMap$TreeNode`:** this is a race in parallel tooling-model fetching. The project sets `org.gradle.tooling.parallel=false` to prevent it, so don't turn it back on.

---

<div align="center">
<sub>MaxTune: a modified version of <a href="https://github.com/rukamori/ArchiveTune">ArchiveTune</a>, licensed under the GPLv3.</sub>
</div>
