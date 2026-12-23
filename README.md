<div align="center">

  <img src="assets/app-icon-rounded.png" width="160" height="160" alt="MaxTune Logo">

  <h1>MaxTune</h1>

  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/tagline-dark.svg">
    <img src="assets/tagline-light.svg" width="560" alt="YouTube Music, tuned to the max.">
  </picture>

  <p><em>Reliable, thoughtfully polished and built to your taste, packed with features for people who really care about how their music player works.</em></p>

  <p>
    <a href="#whats-new"><b>What's new</b></a> •
    <a href="#features"><b>Features</b></a> •
    <a href="#screenshots"><b>Screenshots</b></a> •
    <a href="PRIVACY.md"><b>Privacy</b></a> •
    <a href="#download"><b>Download</b></a> •
    <a href="#donate"><b>Donate</b></a> •
    <a href="#faq"><b>FAQ</b></a> •
    <a href="https://github.com/dineaca/MaxTune/issues/new/choose"><b>Support</b></a>
  </p>

  <img src="https://img.shields.io/github/v/release/dineaca/MaxTune?style=for-the-badge&color=b221f0&labelColor=1e1e2e&logo=github&label=Latest%20release" alt="Latest release" />
  <img src="https://img.shields.io/github/release-date/dineaca/MaxTune?style=for-the-badge&color=b221f0&labelColor=1e1e2e&label=Release%20date" alt="Release date" />
  <img src="https://img.shields.io/badge/Android_Auto-customisable-1a7f37?style=for-the-badge&labelColor=1e1e2e&logo=androidauto" alt="Android Auto: customisable" />
  <img src="https://img.shields.io/github/downloads/dineaca/MaxTune/total?style=for-the-badge&color=b221f0&labelColor=1e1e2e&logo=github&label=Downloads" alt="Downloads" />
  <img src="https://img.shields.io/github/stars/dineaca/MaxTune?style=for-the-badge&color=b221f0&labelColor=1e1e2e&logo=github" alt="Stars" />
  <a href="https://github.com/dineaca/MaxTune/issues"><img src="https://img.shields.io/github/issues/dineaca/MaxTune?style=for-the-badge&color=b221f0&labelColor=1e1e2e&logo=github&label=Open%20issues" alt="Open issues" /></a>

</div>

> [!NOTE]
> **MaxTune is an unofficial, independently maintained modified version of [ArchiveTune](https://github.com/rukamori/ArchiveTune).**
> It is not affiliated with, endorsed by, or supported by the ArchiveTune maintainers. Please report MaxTune issues to [this repository](https://github.com/dineaca/MaxTune/issues), not to the upstream project.

**MaxTune** is a YouTube Music and local music player for Android, built with Kotlin, Jetpack Compose and Material 3. It keeps everything ArchiveTune does well and adds a deeper Android Auto experience, ten more AI providers, in-app updates, safer backups and a long list of playback and library fixes.

🍴 **A heavily polished fork, built with care.** MaxTune starts from the original [ArchiveTune](https://github.com/rukamori/ArchiveTune) project and builds on everything its contributors created. Work on MaxTune began around June 2026, and it has been growing steadily ever since. The fork has two goals: to refine the experience you already know from upstream, with more polish and many more ways to customise the app to your liking, and to add new, unique features that are genuinely useful in everyday listening.

🔄 **Keeping up with upstream.** MaxTune keeps up with ArchiveTune and includes most of the changes from each of its stable releases. Not every upstream change makes it into MaxTune, though: some are left out or reworked for different reasons, for example when they clash with a MaxTune feature, change behaviour that MaxTune deliberately handles differently, or would not fit the app's direction. Each MaxTune changelog states which ArchiveTune release it includes.

---

<a name="whats-new"></a>
## 🆕 What's new in MaxTune

<details open>
<summary><b>🚗 Android Auto, rebuilt</b></summary>

- A customisable car layout: folders, sub-folders, Home shelves, playlists, artwork, ordering and visibility, with List/Tile previews and a reset button.
- The car mirrors the phone's Home feed: Quick picks, Speed dial, Keep listening, Top mixes, account playlists and recommendations.
- Albums, artists and playlists play as soon as you tap them, and mixed folders get a *Play* row that queues everything in order.
- Voice search understands artist, album and playlist requests and resumes playback on "resume".
- Audio focus recovery after connecting from a phone session, a queue that opens on the current song, and a notification that switches to the car's button layout.

</details>

<details open>
<summary><b>🎛️ Make it yours</b></summary>

<dl>
  <dt>Previous button restarts the song after</dt>
  <dd>Choose how much of a song must have played before <em>Previous</em> restarts it instead of going back to the previous song (10% by default, or Off). It works the same from the app, the notification, Bluetooth, the widget, Android Auto and Music Together, and the widget's Previous button now also works on the first song.</dd>
  <dt>Notification buttons</dt>
  <dd>Pick and reorder the buttons in the media and lock screen notification, such as Like, Repeat, Shuffle and Radio, independently from Android Auto. Like and Repeat are shown by default, changes apply right away, and while a car is connected the notification switches to the Android Auto button layout.</dd>
  <dt>Home shelves</dt>
  <dd>Show, hide and reorder the shelves on Home. The same layout is used in Android Auto, and a reset button restores the default order.</dd>
  <dt>Top bar</dt>
  <dd>Reorder or hide the History and New releases buttons at the top of Home.</dd>
  <dt>Floating button</dt>
  <dd>Turn off the floating button on Home that holds music recognition, Music Together and shuffle.</dd>
  <dt>Library tabs &amp; sections</dt>
  <dd>One screen to show, hide and reorder the Library tabs, the overview sections (Shortcuts, Recently played, Playlists, Songs, Artists, Albums) and the shortcuts. Every section can be moved freely; nothing is pinned to the top.</dd>
  <dt>Calls &amp; other apps playing sound</dt>
  <dd>Five audio focus levels decide what happens during phone calls, when another app plays sound, and for short sounds such as notifications or navigation prompts: keep playing, lower the volume, or pause. Each level explains itself, and <em>Resume after call ends</em> continues playback once a call is over.</dd>
  <dt>Auto download frequently played</dt>
  <dd>Downloads a song automatically once you have played it often enough. You set how many plays are needed and the minimum percent of the song that must be played for a play to count.</dd>
  <dt>Auto like frequently played</dt>
  <dd>Likes a song automatically once you have played it often enough, using the same play count and minimum percent settings. A song is liked this way only once, so a like you remove stays removed, and the like is synced to your account. Off by default.</dd>
  <dt>Display audio details on player / in songs lists</dt>
  <dd>Choose which audio details to show (codec, bitrate, sample rate, file size, container, loudness and source) and in which order, separately for the player and for song lists.</dd>
  <dt>Share a YouTube Music link to MaxTune</dt>
  <dd>Sharing a song from YouTube Music or another app plays it straight away at the current position in your queue and keeps the rest of the queue, instead of replacing it.</dd>
</dl>

</details>

<details>
<summary><b>⬇️ In-app updates</b></summary>

- Updates come from stable releases of [dineaca/MaxTune](https://github.com/dineaca/MaxTune/releases), and are downloaded and installed inside the app, which reopens by itself afterwards.
- Automatic checks daily, every 3 days, weekly, every 2 weeks or monthly, with an optional *Wi-Fi only* mode.
- *Skip this version* with *Undo*, release date and download size, a "New version" chip and a dismissible update banner.

</details>

<details>
<summary><b>✨ AI providers</b></summary>

AI is used for lyrics translation and Top mixes.
<img src="https://img.shields.io/badge/Added_in_MaxTune-93c5fd?style=flat-square" alt="Added in MaxTune"> <img src="https://img.shields.io/badge/Already_in_ArchiveTune-57606a?style=flat-square" alt="Already in ArchiveTune">

<p>
  <img src="https://img.shields.io/badge/Anthropic-93c5fd?style=flat-square" alt="Anthropic">
  <img src="https://img.shields.io/badge/DeepSeek-93c5fd?style=flat-square" alt="DeepSeek">
  <img src="https://img.shields.io/badge/Hugging_Face-93c5fd?style=flat-square" alt="Hugging Face">
  <img src="https://img.shields.io/badge/Meta_AI-93c5fd?style=flat-square" alt="Meta AI">
  <img src="https://img.shields.io/badge/Mistral-93c5fd?style=flat-square" alt="Mistral">
  <img src="https://img.shields.io/badge/OpenCode_Zen-93c5fd?style=flat-square" alt="OpenCode Zen">
  <img src="https://img.shields.io/badge/Opencode_Go-93c5fd?style=flat-square" alt="Opencode Go">
  <img src="https://img.shields.io/badge/OrcaRouter-93c5fd?style=flat-square" alt="OrcaRouter">
  <img src="https://img.shields.io/badge/Vercel_AI_Gateway-93c5fd?style=flat-square" alt="Vercel AI Gateway">
  <img src="https://img.shields.io/badge/Z.AI-93c5fd?style=flat-square" alt="Z.AI">
  <img src="https://img.shields.io/badge/OpenAI-57606a?style=flat-square" alt="OpenAI">
  <img src="https://img.shields.io/badge/Google-57606a?style=flat-square" alt="Google">
  <img src="https://img.shields.io/badge/OpenRouter-57606a?style=flat-square" alt="OpenRouter">
  <img src="https://img.shields.io/badge/Custom_endpoint-57606a?style=flat-square" alt="Custom endpoint">
</p>

- Custom endpoints let you browse and pick models, and models that only speak the Anthropic API format are detected automatically.
- *Auto switch providers on error* retries a failed request with the next configured provider.
- API keys and models are remembered per provider and saved in backups, and the provider list marks configured providers and those whose last request failed. Failed providers are listed with the reason and time of the error, and tapping one shows the full error.

</details>

<details>
<summary><b>❤️ "Liked more songs"</b></summary>

- A second like tier for the songs you really love, synced both ways with a YouTube playlist and available in Library, shortcuts and Android Auto.
- Likes, unlikes and play history made while offline are queued and synced once you are back online.
- Library sync no longer deletes or shortens your local songs and playlists when YouTube returns an incomplete list, and Spotify playlists can be synced automatically when the app starts.

</details>

<details>
<summary><b>🏠 Home, Library and playback</b></summary>

- Every Home shelf has its own page with *Download all* and *Play*, and "Similar to …" shelves can be saved as a playlist.
- Quick chips on Home for liked, downloaded, cached and local songs.
- Liked songs, "Mixed for you" mixes and other personal playlists now play in full instead of stopping after the first song.
- Repeat cycles off → repeat once → repeat forever.
- A next-song cache (link only or whole song) makes song changes instant and keeps playing when the connection drops.
- With YouTube Premium and maximum quality, songs cached at standard quality are upgraded to Premium quality.
- Unplayable songs are skipped right away and marked "Playback error" with the reason in song lists, playlists and the song's details screen. A playlist with such songs lists them so you can remove all of them or only the ones you choose.
- Albums get a Radio button and artists a *Download all songs* action; Home and Library songs show as compact lists with a three-dot menu.
- *Top mixes for you* live on Home and in Android Auto and can hold up to 100 songs on larger models.
- *Play videos as official audio* plays the official song version instead of a music video, and the video only when no audio version exists.
- *USB DAC bit-perfect output* sends songs to a USB DAC unchanged, at their own sample rate and bit depth, through Android's bit-perfect mixer or a direct USB driver that also sets the DAC's volume.
- Two more sources for word-by-word lyrics, Binimum and lrc.red, each with its own switch in Lyrics settings.
- The sleep timer has a new bottom sheet with a dial and presets, can stop after a chosen number of songs, and can finish the current song before pausing and fade the music out over the last 10 seconds.
- The lyrics sync offset is saved for each song, or set once for all songs with the new *Sync offset mode* in Lyrics settings, and can move lyrics by up to 5 seconds.
- The lyrics screen has a drifting artwork background, and its player controls can be hidden, shown, or hidden automatically after 5 seconds.
- Lyrics show their source above the first line; for Unison, the source and the submitter's name link to their Unison pages.
- Search results can be sorted by relevance, views, name, artist, duration or year, in either direction.
- Four new home screen widgets: *Now playing*, *Mini player*, *Up next* and *Recently played*, and every existing widget has a new design.
- A new *Kinetic* player style colors the player from the artwork, lets you swipe the artwork to change songs, and keeps queue, lyrics, like, add to playlist and the sleep timer in one toolbar.
- A song's details screen and song lists show where the song was played from: YouTube, an addon with the service it used, or a local file.
- *Skip to best part* jumps to the part of a song that listeners replay most, or to its chorus.
- Autoplay and radio skip songs you played recently, and *Keep screen on in the player* stops the screen from turning off while you listen.
- Songs played offline are scrobbled to Last.fm, Libre.fm and ListenBrainz with their original time once you are back online.
- *Current lyric line in the player* shows the line being sung above the progress bar in every player style, and a tap on it opens the full lyrics.
- *Hide status bar in the player* gives the full-screen player the whole screen.
- Friends join a Music Together session by scanning its QR code.
- *Audio path* shows how a song gets to your headphones, from its format and decoder to the output, and what changes the sound on the way.
- *Show music videos* adds a *Song | Video* switch to the player for songs with an official video, with a full-screen view.
- *Moving artist header* plays a short silent clip behind the artist's name.

</details>

<details>
<summary><b>💾 Downloads, backups and settings</b></summary>

- Multi-select delete and chained sorting by name, artist, date added, play count, play time, average played, size, duration or bitrate, with the sort value shown below each song. The sort chain is cleared when you close the page.
- A screen for cached songs with the same chained sorting.
- *Auto download on like* downloads every liked song or only your "Liked more songs".
- A notification shows when a batch of downloads finishes, and long songs and mixes download much faster.
- *Keep downloaded playlists in sync* downloads songs added to a playlist after you downloaded it, over Wi-Fi only and without deleting anything.
- Scheduled backups run as a foreground service with catch-up runs, show when the last backup succeeded or why it failed, and restores re-queue your downloaded songs with their download date, listening time and play counts. Backups also include your Home layout and playlists. You can also restore during onboarding.
- Settings are reorganised into Look &amp; feel, Listening, Content &amp; services, Data &amp; privacy and System. Settings search jumps to the setting and highlights it.
- The app is fully translated into 47 languages, including the new Assamese, Romanian and Sardinian.
- Choose the app language yourself from a searchable list, independent of the device language; notifications, widgets and Android Auto follow it.

</details>

<details>
<summary><b>🩺 Error reports and 🔒 privacy</b></summary>

- An error log records crashes and playback, network and Android Auto problems, and exports them as files to a folder you choose, with your IP address and access token hidden.
- A song's details screen shows its last playback error, including when it happened and YouTube's explanation.
- The microphone is asked for only the first time you use music recognition.
- Android's automatic cloud backup is turned off, so a reinstall no longer restores a broken app state.

</details>

<details>
<summary><b>🧩 Addons</b></summary>

- Install addons from the built-in *Default catalog*, a file, a URL or your own catalogs. ArchiveTune modules work as addons.
- Enabled addons are tried in your chosen order to play and download songs before YouTube, and can also supply lyrics, track details and canvas.
- Each addon has its own settings and connection diagnostics, is managed and updated from the addon list, and is included in backups. An addon with a problem shows what went wrong in the addon list, with *Show details* for the technical details.
- *Add addon URL* adds a single addon, including an HTTP addon by its HTTPS address, and *Add catalog URL* adds a list of addons. Those made for BitChord work too.
- Addons are searched side by side, and *Addon audio quality* sets the quality requested from addons without a quality setting of their own.

</details>

**🎨 Many more UI improvements and bug-fixes**

---

<a name="features"></a>
## ✨ Features

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>Playback</h3>
      <ul>
        <li>Ad-free playback with background listening</li>
        <li>Multiple accounts with quick switching</li>
        <li>Local file playback with folder filters</li>
        <li>Autoplay of similar songs and song radio</li>
        <li>Sleep timer with fade-out, by time, number of songs or at the end of the current song</li>
        <li>Podcast pages with episodes, a podcast search filter and saving shows</li>
        <li>Next-song cache <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Unplayable songs skipped right away and marked with the reason <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Music videos played as their official audio <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Addons for external audio, lyrics, track details and canvas <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Song source shown in song details and lists <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Autoplay and radio without recently played songs <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Audio</h3>
      <ul>
        <li>Even volume across songs and skip silence</li>
        <li>Tempo, pitch and playback speed controls</li>
        <li>Crossfade between tracks</li>
        <li>Built-in equalizer with presets, bass boost and virtualizer</li>
        <li>System equalizer and spatial audio</li>
        <li>Low data mode on mobile networks</li>
        <li>SponsorBlock segment skipping with a custom server</li>
        <li>Cached songs upgraded to Premium quality with a Premium account <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Bit-perfect output to USB DACs <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Audio path from the file to your headphones <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>Lyrics</h3>
      <ul>
        <li>Live synced and word-by-word lyrics from more than ten sources</li>
        <li>Lyrics translation, AI translation and romanisation</li>
        <li>Lyrics animations, text size and a saved sync offset for each song or for all songs</li>
        <li>Lyrics search, editing and sharing as an image</li>
        <li>Lyrics of upcoming songs loaded in advance</li>
        <li>Word-by-word lyrics from Binimum and lrc.red <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Lyrics source shown, with links to Unison pages <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Current lyric line in the player <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Discovery</h3>
      <ul>
        <li>Explore, Charts, New releases and Moods &amp; genres</li>
        <li>Music recognition with a Quick Settings tile and history</li>
        <li>Listening statistics and a Year in Music recap</li>
        <li>Playlist suggestions and artist radio</li>
        <li>AI Top mixes made from your listening history</li>
        <li>Top mixes on Home and in Android Auto <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Ten more AI providers <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Radio button on album pages <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Sort search results by views, duration or year <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>Library &amp; playlists</h3>
      <ul>
        <li>Playlist tags, hidden playlists and custom playlist covers</li>
        <li>Playlist import from M3U or CSV, export as CSV</li>
        <li>Local and YouTube Music listening history</li>
        <li>Pinned songs in Speed dial</li>
        <li>Remove a playlist's unplayable songs, all at once or one by one <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Save a "Similar to …" shelf as a playlist <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Downloads &amp; storage</h3>
      <ul>
        <li>Offline downloads, auto-download of liked songs and an external downloader</li>
        <li>Storage on internal storage or an SD card, with cache size limits</li>
        <li>Download manager with multi-select delete and chained sorting <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Cached songs screen <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Download all on Home shelves and artist pages <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Auto download on like for all or only "Liked more songs" <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Notification when a batch of downloads finishes <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Downloaded playlists kept in sync with new songs <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>Sync &amp; social</h3>
      <ul>
        <li>YouTube Music account integration</li>
        <li>Spotify playlists in your library</li>
        <li>Last.fm and Libre.fm scrobbling, ListenBrainz</li>
        <li>Discord Rich Presence</li>
        <li>Music Together: listen in sync with friends over your network or a link</li>
        <li>Chromecast and cast-device playback (Google Play Services build)</li>
        <li>Offline like and history sync, "Liked more songs" <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Automatic Spotify playlist sync on app start <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Offline scrobbles sent once you are back online <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Join Music Together by QR code <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Privacy &amp; content</h3>
      <ul>
        <li>Pause listening and search history</li>
        <li>Hide explicit songs, music videos and AI-generated content</li>
        <li>Block artists</li>
        <li>Block screenshots and the Recents preview</li>
        <li>Proxy and DNS over HTTPS</li>
        <li>Microphone requested only when needed <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>Interface</h3>
      <ul>
        <li>Material 3 with album-art dynamic colours</li>
        <li>Up to 11 player styles and 8 player backgrounds</li>
        <li>Responsive layouts for phones, tablets and TV</li>
        <li>Looping Canvas artwork from several sources</li>
        <li>Always-on-display player and screen saver</li>
        <li>Settings search that highlights the result <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Fully translated into 47 languages <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>App language picker with search <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Kinetic player style with swipeable artwork <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Screen kept on in the player <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Status bar hidden in the player <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Music videos in the player <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Moving artist header <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Themes &amp; gestures</h3>
      <ul>
        <li>Dozens of colour palettes, a theme creator and theme import/export</li>
        <li>Dark mode, pure black and custom fonts</li>
        <li>Custom player and lyrics background image</li>
        <li>Swipe the artwork or mini player to change song</li>
        <li>Swipe a song to queue it or play it next</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>Car &amp; system</h3>
      <ul>
        <li>Home screen widgets in several styles</li>
        <li>Quick Settings tiles</li>
        <li>Customisable Android Auto browse tree <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>In-app updates from GitHub releases <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Error log with export to a folder <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Up next, Recently played and Mini player widgets <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Backup</h3>
      <ul>
        <li>Backup and restore with selectable categories</li>
        <li>Google Drive backup (Google Play Services build)</li>
        <li>Reset listening stats</li>
        <li>Scheduled, self-healing backups <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Backups include Home layout, playlists and downloads <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Restore during onboarding <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>Personalisation</h3>
      <ul>
        <li>Home shelves: show, hide and reorder <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Home top bar and floating button <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Library tabs, sections and shortcuts <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Notification buttons, including Like <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Audio details on the player and in song lists <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Playback control</h3>
      <ul>
        <li>Previous restarts the song after a set percentage <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Five audio focus levels for calls and other apps <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Auto download frequently played songs <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Auto like frequently played songs <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Shared links play now and keep your queue <img src="assets/new-badge.svg" height="18" alt="New"></li>
        <li>Skip to the best part of a song <img src="assets/new-badge.svg" height="18" alt="New"></li>
      </ul>
    </td>
  </tr>
</table>

---

<a name="screenshots"></a>
## 📸 Screenshots

<table>
  <tr>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/01-home.png" width="160" alt="Home with Quick picks and mood chips"><br><sub><b>Home</b><br>Quick picks, moods and shelves</sub></td>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/02-player.png" width="160" alt="Now Playing screen"><br><sub><b>Player</b><br>Artwork, like, share, queue and sleep timer</sub></td>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/03-lyrics.png" width="160" alt="Synced lyrics"><br><sub><b>Lyrics</b><br>Synced lyrics over the artwork colours</sub></td>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/04-explore.png" width="160" alt="Search with Explore and Moods &amp; genres"><br><sub><b>Search &amp; Explore</b><br>Moods &amp; genres and suggestions</sub></td>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/06-library.png" width="160" alt="Library overview"><br><sub><b>Library</b><br>Liked, downloaded, cached and local songs</sub></td>
  </tr>
  <tr>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/07-android-auto-layout.png" width="160" alt="Android Auto Home folder customisation"><br><sub><b>Android Auto layout</b><br>Show, hide and reorder car folders and shelves</sub></td>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/08-notification-buttons.png" width="160" alt="Notification buttons"><br><sub><b>Notification buttons</b><br>Pick and reorder Like, Repeat, Shuffle, Radio</sub></td>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/09-home-and-library.png" width="160" alt="Home &amp; Library settings"><br><sub><b>Home &amp; Library</b><br>Home shelves, top bar and floating button</sub></td>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/10-audio-focus.png" width="160" alt="Calls &amp; other apps playing sound"><br><sub><b>Calls &amp; other apps</b><br>Five audio focus levels, each explained</sub></td>
    <td width="20%" align="center" valign="top"><img src="assets/screenshots/14-error-logs-audio-details.png" width="160" alt="Developer options with error logs and audio details"><br><sub><b>Error logs &amp; audio details</b><br>Exportable error logs, codec and bitrate display</sub></td>
  </tr>
</table>

---

<a name="download"></a>
## 📥 Download

<div align="center">

<a href="https://github.com/dineaca/MaxTune/releases/latest"><img src="assets/button-latest-release.svg" height="40" alt="Latest release on GitHub"></a>

<p>
  Direct APK:
  <a href="https://github.com/dineaca/MaxTune/releases/latest/download/app-foss-mobile-universal-release.apk"><b>FOSS</b></a> •
  <a href="https://github.com/dineaca/MaxTune/releases/latest/download/app-gms-mobile-universal-release.apk"><b>GMS</b></a> •
  <a href="https://github.com/dineaca/MaxTune/releases/latest/download/app-gms-tv-universal-release.apk"><b>Android TV</b></a> •
  <a href="https://github.com/dineaca/MaxTune/releases/latest"><b>All variants</b></a>
</p>

</div>

> [!WARNING]
> Only the sources listed above are trusted. I am not responsible for risks from builds downloaded elsewhere.

---

<a name="donate"></a>
## 💖 Support MaxTune

I build and maintain MaxTune on my own, in my free time and with my own money, and that includes the top-tier AI models I use to build new features. Every donation helps cover these costs and, just as importantly, keeps me motivated to keep making MaxTune better.

There are three ways to support MaxTune, from a single click to funding a whole feature. Pick whichever suits you best:

<table>
  <tr>
    <td width="33%" valign="top">
      <h3>⭐ Stargazer</h3>
      <p><sub>Free, and takes one click</sub></p>
      <p>Can't or don't want to donate? No problem at all. A star on GitHub costs nothing and helps more people find MaxTune. Telling a friend about it helps too.</p>
      <p><a href="https://github.com/dineaca/MaxTune"><b>⭐ Star on GitHub</b></a></p>
    </td>
    <td width="33%" valign="top">
      <h3>💚 Supporter</h3>
      <p><sub>Say thanks for MaxTune as it is today</sub></p>
      <p>You enjoy MaxTune and want to say thank you. A donation of any size, even the price of a coffee, means a lot to me and helps pay for what comes next.</p>
      <p><!-- GITHUB-SPONSORS-HIDDEN <a href="https://github.com/sponsors/dineaca"><b>💖 Sponsor on GitHub</b></a><br> --><a href="https://ko-fi.com/dineaca"><b>☕ Support on Ko-fi</b></a></p>
    </td>
    <td width="33%" valign="top">
      <h3>🚀 Small investor</h3>
      <p><sub>Help shape where MaxTune goes next</sub></p>
      <p>It's not a financial investment, but it pays off in a different way: an even better YouTube Music player, for you and for everyone who uses it. You can also sponsor a specific feature you'd like to see in the app.</p>
      <p><!-- GITHUB-SPONSORS-HIDDEN <a href="https://github.com/sponsors/dineaca"><b>💖 Sponsor on GitHub</b></a><br> --><a href="https://ko-fi.com/dineaca"><b>☕ Support on Ko-fi</b></a><br><a href="#sponsor-a-feature">Sponsor a feature ↓</a></p>
    </td>
  </tr>
</table>

<a name="sponsor-a-feature"></a>
### 🛠️ Sponsor a feature

Is there a feature you'd love to see in MaxTune? You can fund it. Your contribution pays for my time and the top-tier AI models I use to build it, so it gets done properly. Here is how it works:

1. **Tell me your idea.** Send me a private message on [Telegram](https://t.me/maxtune) describing the feature and how much you'd like to contribute.
2. **I check that it fits.** I only take on features that are useful for other MaxTune users too, not just for one person.
3. **You get a plan.** I send you a short description of how I'd build the feature and how it would look, and together we agree on a price and a release date.
4. **You decide.** If you like the plan, you pay the agreed price as a one-time sponsorship with a custom amount on <!-- GITHUB-SPONSORS-HIDDEN [GitHub Sponsors](https://github.com/sponsors/dineaca) or -->[Ko-fi](https://ko-fi.com/dineaca) and I build it, and the feature is released in MaxTune by the agreed date. If you don't, that's fine, and you owe nothing.

> [!TIP]
> You never pay before you've seen and agreed to the plan. Every sponsored feature ships in the public app under the GPLv3, so every MaxTune user benefits from your support.

---

<a name="faq"></a>
## 💬 Frequently asked questions

<details>
<summary><b>Why did I start MaxTune?</b></summary>

For a long time I wanted the best possible YouTube Music experience in my car, through Android Auto. I tried every option I could find, but none of them was good enough:

1. Many apps have no Android Auto support at all.
2. Some have basic support, but with playback problems that leave many songs unplayable.
3. None of them offers more than a handful of Android Auto features or settings, and most offer none.

So I started investing my own time and money in a fork of the best open-source YouTube Music player I could find, [ArchiveTune](https://github.com/rukamori/ArchiveTune), to build the Android Auto support I had always wanted. What is in the app today is only the beginning, so expect even more. 😉

</details>

<details>
<summary><b>Why a fork instead of contributing to ArchiveTune?</b></summary>

There are two main reasons:

- **AI policy.** ArchiveTune does not accept pull requests made with the help of AI, translations included. That is the maintainers' decision to make, and I respect it: it is their project, and they have built something great with it. AI is an important tool in how I build MaxTune (see below), so my work simply would not fit their rules.
- **Freedom to decide.** I had a long list of features I wanted to add, built in a specific way. I did not want to burden the maintainers with reviewing all of them, or to push their project in a direction they did not choose.

A fork lets both projects go their own way. I am grateful to the ArchiveTune developers for their work, without which MaxTune would not exist. ArchiveTune keeps its credit, and MaxTune stays under the same GPLv3 licence.

</details>

<details>
<summary><b>Will MaxTune be supported for the long term?</b></summary>

Yes. MaxTune is one of my hobby projects, I have already invested a lot of time and money in it, and I plan to keep supporting it for a long time, because I want it to give the best experience of any YouTube Music player. If you want to help with that, see [Support MaxTune](#donate).

</details>

<details>
<summary><b>Was AI used to develop MaxTune?</b></summary>

Yes, AI is one of my main tools, and I use it a lot. The ideas and the direction behind MaxTune are my own, though: I decide what to build and how it should work and feel, guide the AI step by step, and review and test the result before it ships.

As an experienced developer of mobile, web and Windows apps, I see AI as a great helper, not a replacement. It lets me turn my ideas into better-quality changes much faster than I could on my own, so I can bring you more improvements in less time and still have time for my family and life outside software. That is why I use top-tier AI models, which are not cheap, and will keep using them for MaxTune from now on.

</details>

<details>
<summary><b>About me</b></summary>

I've been building software for more than 20 years, and it's still one of my favourite hobbies. I'm lucky to have a beautiful family, I love technology (AI included) and good apps in general: finding a genuinely helpful one, or making one better, is what I enjoy most. Whenever I get the chance I enjoy travelling and a good beer. 🍺

</details>

## ❓ Need help?

Open an [issue on GitHub](https://github.com/dineaca/MaxTune/issues) or join the [Telegram channel](https://t.me/maxtune).

## 🙏 Open-source acknowledgments

- **ArchiveTune** by [Rukamori](https://github.com/rukamori/ArchiveTune), the project MaxTune is based on.
- **Metrolist** by [Mostafa Alagamy](https://github.com/mostafaalagamy/Metrolist) for the base framework.
- **SimpMusic** by [maxrave-dev](https://github.com/maxrave-dev/SimpMusic) for the lyrics API provider.
- [BetterLyrics](https://better-lyrics.boidu.dev/) for word-by-word lyrics, unison and artwork provider support.
- [Material Color Utilities](https://github.com/material-foundation/material-color-utilities), [Read You](https://github.com/Ashinch/ReadYou) and [Seal](https://github.com/JunkFood02/Seal).
- Translators, testers, contributors and the community.

## ⚖️ Legal

MaxTune is an independent third-party client. It is not affiliated with Google LLC or YouTube and does not bypass YouTube's technical protections. Please support artists through official channels.

MaxTune is a modified version of [ArchiveTune](https://github.com/rukamori/ArchiveTune) and is licensed under the **GNU General Public License v3.0**. You may copy, modify and redistribute it under the GPLv3, which includes keeping copyright and licence notices, marking modified versions and providing the corresponding source. MaxTune is provided **without any warranty**.

Copyright © Rukamori and the ArchiveTune contributors for their original contributions.
Modified by dineaca since 2026. The changes are recorded in this repository's git history.

The **ArchiveTune™** name, logo, application icon, and official branding are not licensed under the GPLv3. Unofficial forks must not present themselves as official ArchiveTune releases or imply endorsement by the ArchiveTune maintainers.

MaxTune does not present itself as an official ArchiveTune release. See the [`LICENSE`](LICENSE) file for the complete GPLv3 terms.
