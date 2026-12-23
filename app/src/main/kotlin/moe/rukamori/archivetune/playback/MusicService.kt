/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:Suppress("DEPRECATION")

package moe.rukamori.archivetune.playback

import android.app.ActivityManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.Manifest
import android.database.ContentObserver
import android.database.SQLException
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaCodecList
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.PowerManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.LruCache
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY
import androidx.media3.common.Player.EVENT_TIMELINE_CHANGED
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.Player.STATE_IDLE
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlaybackStats
import androidx.media3.exoplayer.analytics.PlaybackStatsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import moe.rukamori.archivetune.MainActivity
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.bestpart.BestPartRepository
import moe.rukamori.archivetune.aod.ACTION_AOD_MODE
import moe.rukamori.archivetune.constants.AodAutoStartScreenOffKey
import moe.rukamori.archivetune.constants.AodModeEnabledKey
import moe.rukamori.archivetune.cast.CastMediaItemResolver
import moe.rukamori.archivetune.cast.CastPlaybackRepository
import moe.rukamori.archivetune.cast.CastPlaybackRepositoryLocator
import moe.rukamori.archivetune.cast.CastScreenState
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.AudioOffload
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_DEFAULT
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_MAX
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_MIN
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_DEFAULT
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_MAX
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_MIN
import moe.rukamori.archivetune.constants.AutoDownloadOnLikeKey
import moe.rukamori.archivetune.constants.AutoDownloadOnLikeMode
import moe.rukamori.archivetune.constants.AutoDownloadOnLikeModeKey
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.AutoDownloadOnRepeatKey
import moe.rukamori.archivetune.constants.AutoDownloadOnRepeatPercentageKey
import moe.rukamori.archivetune.constants.AutoDownloadOnRepeatPlayCountKey
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PERCENTAGE_DEFAULT
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PERCENTAGE_MAX
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PERCENTAGE_MIN
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PLAY_COUNT_DEFAULT
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MAX
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MIN
import moe.rukamori.archivetune.constants.AutoLikeOnRepeatKey
import moe.rukamori.archivetune.constants.AutoLikeOnRepeatPercentageKey
import moe.rukamori.archivetune.constants.AutoLikeOnRepeatPlayCountKey
import moe.rukamori.archivetune.constants.AutoLoadMoreKey
import moe.rukamori.archivetune.constants.AvoidAutoplayRepeatsKey
import moe.rukamori.archivetune.constants.CacheNextTrackKey
import moe.rukamori.archivetune.constants.AutoPlaybackButton
import moe.rukamori.archivetune.constants.AutoPlaybackButtonsHiddenKey
import moe.rukamori.archivetune.constants.AutoPlaybackButtonsOrderKey
import moe.rukamori.archivetune.constants.DefaultHiddenPlaybackButtons
import moe.rukamori.archivetune.constants.MaxMediaPlaybackButtons
import moe.rukamori.archivetune.constants.PlayerPlaybackButtonsHiddenKey
import moe.rukamori.archivetune.constants.PlayerPlaybackButtonsOrderKey
import moe.rukamori.archivetune.constants.AutoSkipNextOnErrorKey
import moe.rukamori.archivetune.constants.AutoStartOnBluetoothKey
import moe.rukamori.archivetune.constants.CrossfadeDurationKey
import moe.rukamori.archivetune.constants.CrossfadeEnabledKey
import moe.rukamori.archivetune.constants.DEFAULT_USB_DAC_VOLUME_PERCENT
import moe.rukamori.archivetune.constants.CrossfadeGaplessKey
import moe.rukamori.archivetune.constants.DeviceMutePlaybackRecoveryVolumeKey
import moe.rukamori.archivetune.constants.DiscordShowWhenPausedKey
import moe.rukamori.archivetune.constants.DiscordTokenKey
import moe.rukamori.archivetune.constants.EnableDiscordRPCKey
import moe.rukamori.archivetune.constants.EnableLastFMScrobblingKey
import moe.rukamori.archivetune.constants.EqualizerAutoHeadroomEnabledKey
import moe.rukamori.archivetune.constants.EqualizerBandLevelsMbKey
import moe.rukamori.archivetune.constants.EqualizerBassBoostEnabledKey
import moe.rukamori.archivetune.constants.EqualizerBassBoostStrengthKey
import moe.rukamori.archivetune.constants.EqualizerEnabledKey
import moe.rukamori.archivetune.constants.EqualizerOutputGainEnabledKey
import moe.rukamori.archivetune.constants.EqualizerOutputGainMbKey
import moe.rukamori.archivetune.constants.EqualizerSelectedProfileIdKey
import moe.rukamori.archivetune.constants.EqualizerVirtualizerEnabledKey
import moe.rukamori.archivetune.constants.EqualizerVirtualizerStrengthKey
import moe.rukamori.archivetune.constants.HISTORY_DURATION_DEFAULT
import moe.rukamori.archivetune.constants.HISTORY_DURATION_MAX
import moe.rukamori.archivetune.constants.HISTORY_DURATION_MIN
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.constants.HistoryDuration
import moe.rukamori.archivetune.constants.LastFMSessionKey
import moe.rukamori.archivetune.constants.LastFMUseNowPlaying
import moe.rukamori.archivetune.constants.ListenBrainzEnabledKey
import moe.rukamori.archivetune.constants.ListenBrainzTokenKey
import moe.rukamori.archivetune.constants.MAX_SONG_CACHE_SIZE_DEFAULT
import moe.rukamori.archivetune.constants.MaxSongCacheSizeKey
import moe.rukamori.archivetune.constants.MediaSessionConstants.CommandToggleInfiniteQueue
import moe.rukamori.archivetune.constants.MediaSessionConstants.CommandToggleLike
import moe.rukamori.archivetune.constants.MediaSessionConstants.CommandToggleRepeatMode
import moe.rukamori.archivetune.constants.MediaSessionConstants.CommandToggleShuffle
import moe.rukamori.archivetune.constants.MediaSessionConstants.CommandToggleStartRadio
import moe.rukamori.archivetune.constants.PauseListenHistoryKey
import moe.rukamori.archivetune.constants.PauseOnDeviceMuteKey
import moe.rukamori.archivetune.constants.AUDIO_FOCUS_BEHAVIOR_DEFAULT
import moe.rukamori.archivetune.constants.AudioFocusBehaviorKey
import moe.rukamori.archivetune.constants.AudioFocusResumeAfterCallKey
import moe.rukamori.archivetune.constants.AudioFocusBehavior
import moe.rukamori.archivetune.constants.PermanentShuffleKey
import moe.rukamori.archivetune.constants.PreviousRestartThresholdPercentKey
import moe.rukamori.archivetune.constants.PersistentQueueKey
import moe.rukamori.archivetune.constants.PlayVideoAsOfficialAudioKey
import moe.rukamori.archivetune.constants.PlayerVolumeKey
import moe.rukamori.archivetune.constants.RepeatModeKey
import moe.rukamori.archivetune.constants.ScrobbleDelayPercentKey
import moe.rukamori.archivetune.constants.ScrobbleDelaySecondsKey
import moe.rukamori.archivetune.constants.ScrobbleMinSongDurationKey
import moe.rukamori.archivetune.constants.ShowLyricsKey
import moe.rukamori.archivetune.constants.SkipSilenceKey
import moe.rukamori.archivetune.constants.SmartTrimmerKey
import moe.rukamori.archivetune.constants.StopMusicOnAndroidAutoDisconnectKey
import moe.rukamori.archivetune.constants.StopMusicOnTaskClearKey
import moe.rukamori.archivetune.constants.TogetherClientIdKey
import moe.rukamori.archivetune.constants.UsbBitPerfectDriver
import moe.rukamori.archivetune.constants.UsbBitPerfectDriverKey
import moe.rukamori.archivetune.constants.UsbBitPerfectFixedVolumeKey
import moe.rukamori.archivetune.constants.UsbBitPerfectKey
import moe.rukamori.archivetune.constants.UsbDacVolumeKey
import moe.rukamori.archivetune.constants.WakelockKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.AlbumEntity
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Event
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.RelatedSongMap
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.db.entities.needsRemoteFetch
import moe.rukamori.archivetune.di.DownloadCache
import moe.rukamori.archivetune.di.PlayerCache
import moe.rukamori.archivetune.downloads.AutoDownloadTrigger
import moe.rukamori.archivetune.downloads.AutoDownloadTriggers
import moe.rukamori.archivetune.downloads.FrequentlyPlayedDownloads
import moe.rukamori.archivetune.extensions.REPEAT_MODE_SONG_INFINITE
import moe.rukamori.archivetune.extensions.SilentHandler
import moe.rukamori.archivetune.extensions.collect
import moe.rukamori.archivetune.extensions.collectLatest
import moe.rukamori.archivetune.extensions.currentMetadata
import moe.rukamori.archivetune.extensions.directorySizeBytes
import moe.rukamori.archivetune.extensions.findNextMediaItemById
import moe.rukamori.archivetune.extensions.getQueueWindows
import moe.rukamori.archivetune.extensions.mediaItems
import moe.rukamori.archivetune.extensions.metadata
import moe.rukamori.archivetune.extensions.move
import moe.rukamori.archivetune.extensions.repeatModeIconRes
import moe.rukamori.archivetune.extensions.repeatModeLabelRes
import moe.rukamori.archivetune.extensions.setOffloadEnabled
import moe.rukamori.archivetune.extensions.toContinuationQueue
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.extensions.toPersistQueue
import moe.rukamori.archivetune.extensions.toQueue
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.innertube.models.response.PlayerResponse
import moe.rukamori.archivetune.lastfm.LastFM
import moe.rukamori.archivetune.lyrics.LyricsHelper
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.modules.ModuleAudioSelection
import moe.rukamori.archivetune.modules.ModuleDownloadRepository
import moe.rukamori.archivetune.modules.ModuleMediaStorage
import moe.rukamori.archivetune.modules.ModulePlaybackFailure
import moe.rukamori.archivetune.modules.ResolveModuleAudioUseCase
import moe.rukamori.archivetune.modules.moduleMatchMetadata
import moe.rukamori.archivetune.models.PersistPlayerState
import moe.rukamori.archivetune.models.PersistQueue
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.playback.bitperfect.BitPerfectAudioSink
import moe.rukamori.archivetune.playback.bitperfect.BitPerfectEvent
import moe.rukamori.archivetune.playback.bitperfect.BitPerfectOutput
import moe.rukamori.archivetune.playback.bitperfect.BitPerfectRoutingSink
import moe.rukamori.archivetune.playback.preload.NextStreamPreloader
import moe.rukamori.archivetune.playback.preload.ObservePlaybackPreloadConfigurationUseCase
import moe.rukamori.archivetune.playback.preload.PlaybackPreloadConfiguration
import moe.rukamori.archivetune.playback.stream.AudioStreamRequest
import moe.rukamori.archivetune.playback.stream.ResolveAudioStreamUseCase
import moe.rukamori.archivetune.playback.stream.ResolvedAudioStream
import moe.rukamori.archivetune.playback.stream.StreamPurpose
import moe.rukamori.archivetune.playback.stream.StreamResolutionConsumer
import moe.rukamori.archivetune.playback.stream.withPlaybackAddressFamilyFallback
import moe.rukamori.archivetune.playback.video.MusicVideoController
import moe.rukamori.archivetune.playback.video.MusicVideoHost
import moe.rukamori.archivetune.playback.queues.EmptyQueue
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.playback.queues.Queue
import moe.rukamori.archivetune.playback.queues.YouTubeQueue
import moe.rukamori.archivetune.playback.queues.filterBlockedArtists
import moe.rukamori.archivetune.playback.queues.filterExplicit
import moe.rukamori.archivetune.playback.queues.filterVideo
import moe.rukamori.archivetune.playback.queues.hasBlockedArtist
import moe.rukamori.archivetune.scrobbling.LastFmServiceConfig
import moe.rukamori.archivetune.scrobbling.PendingScrobbleQueue
import moe.rukamori.archivetune.sponsorblock.SponsorBlockPlaybackController
import moe.rukamori.archivetune.storage.StorageFolderKind
import moe.rukamori.archivetune.storage.StorageLocationRepository
import moe.rukamori.archivetune.together.TogetherPlaybackSync
import moe.rukamori.archivetune.together.isConnectedToSession
import moe.rukamori.archivetune.ui.screens.settings.DiscordPresenceManager
import moe.rukamori.archivetune.ui.screens.settings.ListenBrainzManager
import moe.rukamori.archivetune.utils.AppToast
import moe.rukamori.archivetune.utils.AutoLikedSongs
import moe.rukamori.archivetune.utils.CoilBitmapLoader
import moe.rukamori.archivetune.utils.NetworkConnectivityObserver
import moe.rukamori.archivetune.utils.PendingYouTubeSyncStore
import moe.rukamori.archivetune.utils.StreamClientUtils
import moe.rukamori.archivetune.utils.SyncUtils
import moe.rukamori.archivetune.utils.YTPlayerUtils
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiException
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiFailureKind
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.constants.effectivePlaybackButtonsOrder
import moe.rukamori.archivetune.utils.enumPreference
import moe.rukamori.archivetune.utils.preference
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.getAsync
import moe.rukamori.archivetune.utils.isLocalMediaId
import moe.rukamori.archivetune.utils.isLowDataModeActive
import moe.rukamori.archivetune.utils.reportException
import moe.rukamori.archivetune.utils.retryWithoutPlaybackLoginContext
import moe.rukamori.archivetune.widget.LoadWidgetInsightsUseCase
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import moe.rukamori.archivetune.widget.LoadWidgetRecentSongsUseCase
import moe.rukamori.archivetune.widget.WidgetServiceActions
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.EOFException
import java.io.FileOutputStream
import java.io.IOException
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class, UnstableApi::class)
@AndroidEntryPoint
class MusicService :
    MediaLibraryService(),
    Player.Listener,
    PlaybackStatsListener.Callback {
    @Inject
    lateinit var canvasPlaybackUseCase: moe.rukamori.archivetune.canvas.CanvasPlaybackUseCase

    @Inject
    lateinit var database: MusicDatabase

    @Inject
    lateinit var lyricsHelper: LyricsHelper

    @Inject
    lateinit var syncUtils: SyncUtils

    @Inject
    lateinit var pendingYouTubeSync: PendingYouTubeSyncStore

    @Inject
    lateinit var pendingScrobbles: PendingScrobbleQueue

    @Inject
    lateinit var bestPartRepository: BestPartRepository

    @Inject
    lateinit var mediaLibrarySessionCallback: MediaLibrarySessionCallback

    @Inject
    internal lateinit var loadWidgetInsightsUseCase: LoadWidgetInsightsUseCase

    @Inject
    internal lateinit var loadWidgetRecentSongsUseCase: LoadWidgetRecentSongsUseCase

    @Inject
    lateinit var equalizerPlaybackController: EqualizerPlaybackController

    @Inject
    lateinit var resolveAudioStream: ResolveAudioStreamUseCase

    @Inject
    lateinit var moduleAudio: ResolveModuleAudioUseCase

    @Inject
    lateinit var moduleBindings: ModuleDownloadRepository

    @Inject
    lateinit var moduleStorage: ModuleMediaStorage

    /** Module audio chosen for each media item; such items skip YouTube-only recovery and history. */
    private val activeModuleAudio = ConcurrentHashMap<String, ModuleAudioSelection>()
    private val moduleSourceOutcomes = ConcurrentHashMap<String, ModuleSourceOutcome>()
    private val modulePlaybackRecoveryPolicy = ModulePlaybackRecoveryPolicy()

    @Inject
    lateinit var observePlaybackPreloadConfiguration: ObservePlaybackPreloadConfigurationUseCase

    @Inject
    lateinit var nextStreamPreloader: NextStreamPreloader

    @Inject
    lateinit var sponsorBlockPlaybackController: SponsorBlockPlaybackController

    @Inject
    lateinit var downloadUtil: DownloadUtil

    @Inject
    lateinit var playbackErrorStore: PlaybackErrorStore

    @Inject
    lateinit var bitPerfectOutput: BitPerfectOutput

    private var playbackPreloadConfiguration: PlaybackPreloadConfiguration? = null

    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var lastAudioFocusState = AudioManager.AUDIOFOCUS_NONE
    private var audioFocusRequestPending = false
    private var androidAutoDisconnectGeneration = 0L
    private var androidAutoProjectionConnected = false
    private var androidAutoBrowserConnected = false
    private var androidAutoFocusRecoveryJob: Job? = null

    // Incremented on every Android Auto connection. Any focus state whose system request was
    // issued under an older generation was never observed by the car and must not be reused
    // while the car is connected -- the car opens its media audio channel only when it sees a
    // focus request, so a stale grant means silent playback and an inert volume control.
    private var androidAutoRouteGeneration = 0L

    // Generation under which the most recent *system* audio focus request was issued.
    private var audioFocusSystemRequestGeneration = 0L
    private lateinit var carConnection: androidx.car.app.connection.CarConnection
    private val carConnectionObserver = androidx.lifecycle.Observer<Int> { type ->
        val wasConnected = androidAutoProjectionConnected
        androidAutoProjectionConnected = type == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_PROJECTION
        if (!wasConnected && androidAutoProjectionConnected) {
            handleAndroidAutoConnected()
        }
        if (wasConnected && type == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_NOT_CONNECTED) {
            androidAutoFocusRecoveryJob?.cancel()
            handleAndroidAutoDisconnected()
        }
        if (wasConnected != androidAutoProjectionConnected) {
            refreshPlaybackButtonsForAndroidAuto()
            updateSessionQueueView()
        }
    }
    private var wasPlayingBeforeAudioFocusLoss = false
    private var audioFocusLevel = AUDIO_FOCUS_BEHAVIOR_DEFAULT
    private var resumeAfterCallEnabled = true
    private var keepingPlaybackWithoutAudioFocus = false
    private var phoneCallActive = false
    private var resumeAfterPhoneCall = false
    private var callResumeJob: Job? = null
    private var telephonyListenerRegistered = false
    private var telephonyManager: TelephonyManager? = null
    private var telephonyCallback: TelephonyCallback? = null
    private var phoneStateListener: PhoneStateListener? = null
    private var audioModeListener: AudioManager.OnModeChangedListener? = null
    private var pauseOnDeviceMuteEnabled = false
    private var deviceMutePlaybackRecoveryVolumePercent = 0
    private var wasAutoPausedByDeviceMute = false
    private var muteRecoveryObserver: ContentObserver? = null
    private var lastDeviceMutePlaybackNoticeAtElapsedMs = 0L
    private var hasAudioFocus = false
    private var autoStartOnBluetoothEnabled = false
    private var bluetoothReceiverRegistered = false
    private var stopMusicOnAndroidAutoDisconnectEnabled = false
    private var preservingPlaybackResume = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakelockEnabled = false
    private var audioDeviceCallbackRegistered = false
    private var audioRouteRecoveryJob: Job? = null
    private var audiblePlaybackRecoveryJob: Job? = null
    private var lastAudioOutputDeviceSignature: String? = null
    private var lastAudioRouteRecoveryRealtimeMs = 0L
    private var aodScreenOffReceiver: BroadcastReceiver? = null

    private lateinit var audioOutputResolver: AudioOutputResolver

    val activeAudioDevice get() = audioOutputResolver.activeAudioDevice

    val bitPerfectStatus get() = bitPerfectOutput.status

    private val audioPathMonitor = AudioPathMonitor()
    val audioPath get() = audioPathMonitor.state

    fun requestBitPerfectUsbPermission() = bitPerfectOutput.requestUsbPermission()

    fun refreshActiveDevice() = audioOutputResolver.refresh()

    private val audioDeviceCallback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) {
                if (addedDevices.any { it.isSink }) onAudioOutputDeviceChanged()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) {
                if (removedDevices.any { it.isSink }) onAudioOutputDeviceChanged()
            }
        }

    private var scopeJob = SupervisorJob()
    private var scope = CoroutineScope(Dispatchers.Main + scopeJob)
    private var ioScope = CoroutineScope(Dispatchers.IO + scopeJob)
    private val binder = MusicBinder(this)
    private var hasBoundClients = false
    private var idleStopJob: Job? = null

    private lateinit var connectivityManager: ConnectivityManager
    lateinit var connectivityObserver: NetworkConnectivityObserver
    val waitingForNetworkConnection = MutableStateFlow(false)
    private val isNetworkConnected = MutableStateFlow(false)

    private var voiceSearchJob: Job? = null

    private var nextTrackCacheCoordinator: NextTrackCacheCoordinator? = null

    private class NextTrackCacheModuleTarget(
        val cacheKey: String,
        val mediaId: String,
        val metadata: moe.rukamori.archivetune.modules.ModuleMatchMetadata,
    )

    @Volatile
    private var nextTrackCacheModuleTarget: NextTrackCacheModuleTarget? = null
    private var cacheNextTrackEnabled = false
    private var maxSongCacheSizeMb = MAX_SONG_CACHE_SIZE_DEFAULT
    private var castConnectedForCaching = false

    // Songs whose stream recently could not be resolved at all; "Auto skip to next song when error
    // occurs" passes over them, so the whole-song cache prepares the song after them instead.
    private var knownUnplayableMediaIds: Set<String> = emptySet()

    private val audioQuality by enumPreference(
        this,
        AudioQualityKey,
        moe.rukamori.archivetune.constants.AudioQuality.AUTO,
    )
    private val remotePlaybackTrackingUrlCache = ConcurrentHashMap<String, String>()
    private val cacheBypassMediaIds = ConcurrentHashMap.newKeySet<String>()

    /**
     * Last stream URL resolved per media id, so a playback failure can be archived with the URL
     * that failed (the resolved URL never reaches the MediaItem, which keeps the original id URI).
     */
    private val lastResolvedStreamUrls = ConcurrentHashMap<String, String>()

    /**
     * Media IDs (scoped by auth fingerprint) for which a premium max-quality re-check has already
     * run this session, so cached low-bitrate tracks are not re-resolved on every replay.
     */
    private val premiumUpgradeCheckedKeys = ConcurrentHashMap.newKeySet<String>()
    private val castMimeTypeCache = LruCache<String, String>(128)
    private val mediaOkHttpClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .proxy(YouTube.streamOkHttpProxy)
            .withPlaybackAddressFamilyFallback(this)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val host = request.url.host
                val isYouTubeMediaHost =
                    host.endsWith("googlevideo.com") ||
                        host.endsWith("googleusercontent.com") ||
                        host.endsWith("youtube.com") ||
                        host.endsWith("youtube-nocookie.com") ||
                        host.endsWith("ytimg.com")

                if (!isYouTubeMediaHost) return@addInterceptor chain.proceed(request)

                val requestProfile = StreamClientUtils.resolveRequestProfile(request.url)
                val requestBuilder = request.newBuilder()
                if (request.header("User-Agent") == null) {
                    requestBuilder.header("User-Agent", requestProfile.userAgent)
                }
                if (request.header("Origin") == null && requestProfile.origin != null) {
                    requestBuilder.header("Origin", requestProfile.origin)
                }
                if (request.header("Referer") == null && requestProfile.referer != null) {
                    requestBuilder.header("Referer", requestProfile.referer)
                }
                chain.proceed(
                    requestBuilder.build(),
                )
            }.build()
    }

    private val mediaCallFactory: okhttp3.Call.Factory by lazy {
        moe.rukamori.archivetune.playback.stream.PlaybackAddressFamilyCallFactory(mediaOkHttpClient)
    }

    private var currentQueue: Queue = EmptyQueue
        set(value) {
            if (field !== value && value !== recapAudioQueue) {
                recapAudioQueue = null
                recapQueueActive.value = false
                setRecapMuted(false)
            }
            field = value
        }
    var queueTitle: String? = null
    private var blockedArtistIds: Set<String> = emptySet()
    private var hideMusicVideos = false

    @Inject
    lateinit var officialAudioResolver: OfficialAudioResolver

    @Inject
    lateinit var musicVideoController: MusicVideoController

    private val musicVideoHost =
        object : MusicVideoHost {
            override val player: Player get() = this@MusicService.player

            override fun playMusicVideo(video: SongItem): Boolean {
                val song = player.currentMediaItem ?: return false
                val token = java.util.UUID.randomUUID().toString()
                officialAudioSources[token] = song
                replaceCurrentItem(video.toMediaItem().withOfficialAudioSourceToken(token))
                return true
            }

            override fun playReplacedSong(): Boolean {
                val token = player.currentMediaItem?.officialAudioSourceToken ?: return false
                val song = officialAudioSources.remove(token) ?: return false
                replaceCurrentItem(song)
                return true
            }
        }

    private var playVideoAsOfficialAudio = false
    private var officialAudioSubstitutionJob: Job? = null
    private var officialAudioSubstitutionPending = false
    private val officialAudioSources =
        object : LinkedHashMap<String, MediaItem>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaItem>?): Boolean =
                size > MAX_OFFICIAL_AUDIO_SOURCES
        }
    private var infiniteQueueJob: Job? = null
    private var infiniteQueueGeneration = 0L
    private var queueAutoExtendAllowed = true
    private val autoplayHistory = AutoplayHistory()
    private var bestPartJob: Job? = null
    private var radioQueueActive = false
    private var lastPublishedCustomLayout: List<CommandButton>? = null
    private var lastPublishedAutoCustomLayout: List<CommandButton>? = null

    /**
     * Button settings as last delivered by the DataStore observers in onCreate. updateNotification
     * reads these instead of the shared PreferenceStore snapshot: that snapshot is refreshed by a
     * separate collector of the same flow, so when an observer reacted to a settings change it could
     * still hold the previous values, the rebuilt layout compared equal to the published one, and the
     * change only reached the media notification on some later, unrelated update.
     */
    @Volatile private var playbackButtonsSettings: PlaybackButtonsSettings? = null

    @Volatile private var autoLoadMoreSetting: Boolean? = null

    private data class PlaybackButtonsSettings(
        val playerOrder: String?,
        val playerHidden: Set<String>,
        val autoOrder: String?,
        val autoHidden: Set<String>,
    )
    private val persistentStateLock = Any()
    private val persistentSaveGeneration = AtomicLong(0L)

    @Volatile
    private var isRestoringPersistentState = false

    @Volatile
    private var isHydratingRestoredQueue = false
    private val restoredQueueHydrationGeneration = AtomicLong(0L)
    private var restoredQueueBackfillJob: Job? = null

    @Volatile
    private var suppressAutoPlayback = false
    private var lastPresenceToken: String? = null

    @Volatile
    private var pausedPresenceGate = PausedPresenceGate.FollowPreference

    @Volatile
    private var discordServiceStopping = false

    @Volatile
    private var lastDiscordPresenceDecision: DiscordPresenceDecision? = null

    @Volatile
    private var activeDiscordHoldState: ActiveHoldState? = null

    private var activeDiscordHoldTimeoutJob: Job? = null

    @Volatile
    private var lastAppliedVisiblePresence: LastAppliedVisiblePresence? = null

    private val discordSyncEpoch = AtomicLong(0L)
    private val discordSyncRequests = Channel<DiscordSyncRequest>(Channel.CONFLATED)
    private var discordSyncWorkerJob: Job? = null
    private val pendingDiscordRefreshWaiters = mutableListOf<CompletableDeferred<Boolean>>()
    private val discordRefreshWaitersMutex = Mutex()
    private val toggleLikeMutex = Mutex()
    private val toggleInfiniteQueueMutex = Mutex()

    @Volatile
    private var lastLoginRecoveryPrompt: Pair<String, Long>? = null
    private val playbackStreamRecoveryTracker = PlaybackStreamRecoveryTracker()
    private var playbackErrorRecoveryJob: Job? = null
    private var nextHistorySessionToken = 0L
    private var currentHistorySessionToken = 0L
    private var currentHistoryMediaId: String? = null
    private var currentHistoryAccumulatedPlayMs = 0L
    private var currentHistoryStartedAtElapsedMs: Long? = null
    private var currentHistoryEventId: Long? = null
    private var currentHistoryRemoteRegistered = false
    private var currentHistoryImmediateAttempted = false
    private var currentHistorySessionQueued = false
    private var historyThresholdJob: Job? = null
    private val pendingHistoryFinalizations = mutableMapOf<String, MutableList<PendingHistoryFinalization>>()
    private val historyRecordingJobs = ConcurrentHashMap<Long, kotlinx.coroutines.Deferred<ImmediateHistoryResult>>()

    val currentMediaMetadata = MutableStateFlow<moe.rukamori.archivetune.models.MediaMetadata?>(null)
    val queueRestoreCompleted = MutableStateFlow(false)
    val infiniteQueueLoading = MutableStateFlow(false)
    private val playerInitialized = MutableStateFlow(false)
    private val currentSong =
        currentMediaMetadata
            .flatMapLatest { mediaMetadata ->
                database.song(mediaMetadata?.id)
            }.flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Lazily, null)
    private val currentFormat =
        currentMediaMetadata
            .flatMapLatest { mediaMetadata ->
                database.format(mediaMetadata?.id)
            }.flowOn(Dispatchers.IO)

    private val normalizeFactor = MutableStateFlow(1f)
    val audioNormalizationFactor = normalizeFactor.asStateFlow()
    private val audioNormalizationFactorCache = ConcurrentHashMap<String, Float>()
    private var audioNormalizationEnabled = true
    var playerVolume = MutableStateFlow(1f)
    private val audioFocusVolumeFactor = MutableStateFlow(1f)
    private val sleepTimerVolumeFactor = MutableStateFlow(1f)
    val recapAudioMuted = MutableStateFlow(false)
    val recapQueueActive = MutableStateFlow(false)
    private var recapAudioQueue: Queue? = null
    private var effectiveVolumeRampJob: Job? = null
    private var crossfadeEnabled = false
    private var crossfadeDurationMs = 0L
    private var crossfadeGapless = false
    private var crossfadeTriggerJob: Job? = null
    private var crossfadeJob: Job? = null
    private var secondaryCrossfadePlayer: ExoPlayer? = null
    private var secondaryCrossfadeTarget: CrossfadeTarget? = null
    private var isCrossfading = false
    private var crossfadeHandoffInProgress = false
    val isCrossfadeHandoffInProgress: Boolean
        get() = crossfadeHandoffInProgress
    private var crossfadeBaseVolume = 1f
    private var crossfadeIncomingBaseVolume = 1f
    private var crossfadeProgress = 0f
    private var crossfadeHandoffProgress = 0f
    private var crossfadePlaybackRequested = false

    /**
     * Why playWhenReady last changed. The Player API does not expose it, and it is what tells the
     * pause the crossfade asks ExoPlayer for at the end of the outgoing song
     * ([Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM]) apart from a user or system pause.
     */
    private var lastPlayWhenReadyChangeReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
    private var crossfadeSuppressedMediaId: String? = null
    private val secondaryCrossfadeListener =
        object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Timber.tag(TAG).w(error, "Secondary crossfade player failed")
                scope.launch {
                    abortCrossfadeAndResumePrimary("secondary_player_error")
                }
            }
        }

    private data class CrossfadeConfig(
        val enabled: Boolean,
        val durationSeconds: Float,
        val gapless: Boolean,
    )

    private data class DiscordSyncRequest(
        val epoch: Long,
        val reason: String,
        val force: Boolean,
    )

    private data class Quadruple<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )

    private class StaleDiscordSyncException : CancellationException("Stale Discord sync request")

    private data class CrossfadeTarget(
        val index: Int,
        val mediaId: String,
    )

    private data class PlaybackRecoverySnapshot(
        val mediaId: String,
        val positionMs: Long,
        val playWhenReady: Boolean,
    )

    private data class PendingHistoryFinalization(
        val sessionToken: Long,
        val eventId: Long?,
        val remoteRegistered: Boolean,
    )

    private data class ImmediateHistoryResult(
        val eventId: Long?,
        val remoteRegistered: Boolean,
    )

    private fun PlayerResponse.PlaybackTracking.remotePlaybackTrackingUrl(): String? =
        videostatsPlaybackUrl
            ?.baseUrl
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun ResolvedAudioStream.toPlaybackData(mediaId: String): YTPlayerUtils.PlaybackData {
        val resolvedMimeType =
            if (codecs.isBlank()) {
                mimeType
            } else {
                "$mimeType; codecs=\"$codecs\""
            }
        val tracking =
            playbackTrackingUrl?.let { url ->
                PlayerResponse.PlaybackTracking(
                    videostatsPlaybackUrl = PlayerResponse.PlaybackTracking.VideostatsPlaybackUrl(url),
                    videostatsWatchtimeUrl = null,
                    atrUrl = null,
                )
            }
        return YTPlayerUtils.PlaybackData(
            audioConfig =
                PlayerResponse.PlayerConfig.AudioConfig(
                    loudnessDb = loudnessDb,
                    perceptualLoudnessDb = perceptualLoudnessDb,
                ),
            videoDetails =
                PlayerResponse.VideoDetails(
                    videoId = mediaId,
                    title = title,
                    lengthSeconds = durationSeconds?.toString(),
                ),
            playbackTracking = tracking,
            format =
                PlayerResponse.StreamingData.Format(
                    itag = formatId,
                    url = url,
                    mimeType = resolvedMimeType,
                    bitrate = bitrate,
                    width = null,
                    height = null,
                    contentLength = contentLength.takeIf { it > 0L },
                    quality = "",
                    fps = null,
                    qualityLabel = null,
                    averageBitrate = bitrate,
                    audioQuality = null,
                    approxDurationMs = durationSeconds?.times(1_000L)?.toString(),
                    audioSampleRate = sampleRate,
                    audioChannels = null,
                    loudnessDb = loudnessDb,
                    lastModified = null,
                    signatureCipher = null,
                    cipher = null,
                ),
            streamUrl = url,
            streamExpiresInSeconds =
                ((expiresAtMs - System.currentTimeMillis()) / 1_000L)
                    .coerceIn(1L, Int.MAX_VALUE.toLong())
                    .toInt(),
            authFingerprint = authFingerprint,
        )
    }

    private fun isAppInForeground(): Boolean {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val appProcesses = activityManager.runningAppProcesses ?: return false
        return appProcesses.any { processInfo ->
            processInfo.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND &&
                processInfo.processName == packageName
        }
    }

    private fun promptLoginRecovery(
        mediaId: String,
        targetUrl: String,
    ) {
        if (!isAppInForeground()) return

        val now = System.currentTimeMillis()
        val lastPrompt = lastLoginRecoveryPrompt
        if (lastPrompt?.first == mediaId && now - lastPrompt.second < 10000L) return
        lastLoginRecoveryPrompt = mediaId to now

        val deepLink = Uri.parse("maxtune://login?url=${Uri.encode(targetUrl)}")
        val intent =
            Intent(Intent.ACTION_VIEW, deepLink, this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }

        runCatching {
            startActivity(intent)
        }.onFailure {
            Timber.e(it, "Failed to open login recovery for %s", mediaId)
        }
    }

    private fun Throwable.isRequestTimeout(): Boolean {
        var current: Throwable? = this
        while (current != null) {
            if (current is SocketTimeoutException) return true
            if (current.message?.contains("Request timeout has expired", ignoreCase = true) == true) return true
            current = current.cause
        }
        return false
    }

    private fun Throwable.isNetworkConnectionFailure(): Boolean {
        var current: Throwable? = this
        while (current != null) {
            if (current is ConnectException || current is UnknownHostException) return true
            // The youtubei.js worker reports a failed fetch as a NETWORK failure without a Java
            // cause, so offline resolution used to surface as an "unknown" playback error.
            if (current is YoutubeiException && current.kind == YoutubeiFailureKind.NETWORK) return true
            current = current.cause
        }
        return false
    }

    private fun isNetworkCurrentlyConnected(): Boolean =
        isNetworkConnected.value ||
            (::connectivityObserver.isInitialized && connectivityObserver.isCurrentlyConnected())

    private fun Throwable.isTransientNetworkFailure(): Boolean =
        isRequestTimeout() || isNetworkConnectionFailure()

    /**
     * A stream connection that broke after it was opened: reset or aborted by the network or the
     * server (a Wi-Fi/mobile handover, a long-lived connection closed by the server, a socket torn
     * down while the device sleeps). Reopening the stream at the same position recovers from it;
     * treating it as a broken song skipped the rest of it, which mostly hit long songs.
     */
    private fun Throwable.isInterruptedStreamConnection(): Boolean {
        if (this is PlaybackException &&
            (
                errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            )
        ) {
            return true
        }
        return generateSequence(this) { it.cause }
            .take(16)
            .any { cause ->
                cause is java.net.SocketException ||
                    cause is javax.net.ssl.SSLException ||
                    cause is java.net.ProtocolException ||
                    cause is java.io.InterruptedIOException ||
                    cause.javaClass.name == OKHTTP_STREAM_RESET_EXCEPTION
            }
    }

    /** A failure worth queueing a remote history entry for: a lost connection or a 5xx/429 from YouTube. */
    private fun Throwable.isRetryableRemoteHistoryFailure(): Boolean =
        isTransientNetworkFailure() || with(YTPlayerUtils) { isTransientServerError() }

    lateinit var sleepTimer: SleepTimer

    @Inject
    @PlayerCache
    lateinit var playerCache: Cache

    @Inject
    @DownloadCache
    lateinit var downloadCache: Cache

    lateinit var localPlayer: ExoPlayer
        private set
    lateinit var player: Player
        private set
    private lateinit var castPlaybackRepository: CastPlaybackRepository
    private lateinit var mediaSession: MediaLibrarySession

    /**
     * The session's view of [player] while a car is connected: the queue published from the playing
     * song onwards, so Android Auto's Queue opens on the current song. Created on first use.
     */
    private var carQueuePlayer: PlayOrderQueuePlayer? = null

    /**
     * The session's view of [player] while no car is connected: identical to it except that
     * "previous" from controllers (notification, Bluetooth, Android Auto) follows the in-app rule.
     */
    private var sessionPlayer: PreviousPolicyPlayer? = null

    private val previousRestartThresholdPercent by preference(
        this,
        PreviousRestartThresholdPercentKey,
        PREVIOUS_RESTART_THRESHOLD_DEFAULT,
    )

    /** "Previous" as the in-app buttons, widgets and remote controls perform it. */
    fun seekToPreviousWithPolicy() {
        player.seekToPreviousWithRestartThreshold(previousRestartThresholdPercent)
    }

    private fun sessionPlayer(): Player =
        sessionPlayer ?: PreviousPolicyPlayer(player) { previousRestartThresholdPercent }.also { sessionPlayer = it }

    private var isAudioEffectSessionOpened = false
    private var openedAudioSessionId: Int? = null
    val eqCapabilities = MutableStateFlow<EqCapabilities?>(null)
    private val desiredEqSettings =
        MutableStateFlow(
            EqSettings(
                enabled = false,
                bandLevelsMb = emptyList(),
                outputGainEnabled = false,
                outputGainMb = 0,
                bassBoostEnabled = false,
                bassBoostStrength = 0,
                virtualizerEnabled = false,
                virtualizerStrength = 0,
                autoHeadroomEnabled = false,
            ),
        )
    val equalizerSettings = desiredEqSettings.asStateFlow()

    private var audioEffectsSessionId: Int? = null
    private var audioEffectsInitializationJob: Job? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private val audioEffectPlayerListener =
        object : Player.Listener {
            override fun onEvents(
                player: Player,
                events: Player.Events,
            ) {
                if (events.containsAny(
                        Player.EVENT_AUDIO_SESSION_ID,
                        Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_IS_PLAYING_CHANGED,
                    )
                ) {
                    reconcileAudioEffectSession()
                }
            }
        }

    private var lastDiscordUpdateTime = 0L

    private var scrobbleManager: moe.rukamori.archivetune.utils.ScrobbleManager? = null

    private lateinit var widgetUpdater: MusicServiceWidgetUpdater

    val autoAddedMediaIds: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    private var consecutivePlaybackErr = 0

    /**
     * Songs auto-skipped in a row because YouTube refuses them (private, deleted, no format). Those
     * fail at once and are never retried, so they do not feed the [consecutivePlaybackErr] runaway
     * guard, which would stop playback on the third one even with playable songs left. Auto-skip
     * instead stops once every queue item has failed in a row, which also ends a queue of only
     * unplayable songs under repeat-all.
     */
    private var consecutiveUnavailableSkips = 0

    /**
     * Media ids auto-skipped in the current run of failures, reset with the counters above. An
     * auto-skip never returns to one of them: going back to a song that just failed made two
     * unplayable neighbours bounce into each other until the runaway guard paused playback.
     */
    private val consecutiveFailedMediaIds = mutableSetOf<String>()

    /**
     * Media ids whose next stream resolution must ask YouTube again even though a recent failure
     * is recorded for them, set by the error dialog's Retry. See [throwIfKnownUnplayable].
     */
    private val forcedStreamRecheckMediaIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Direction of the last cross-track user seek. An auto-skip past an unplayable track should
     * continue the way the user was navigating: pressing "previous" onto a broken track must keep
     * going back rather than bouncing forward to the track it came from.
     */
    private var lastCrossTrackSeekWasBackward = false

    val maxSafeGainFactor = MAX_AUDIO_NORMALIZATION_FACTOR

    @Volatile
    private var hasCalledStartForeground = false

    // Set when Android refused to promote the service, e.g. Android 15 forbids a mediaPlayback
    // foreground service while the process runs on behalf of BOOT_COMPLETED (media resumption binds
    // the service at boot and the restored, paused queue asks for its notification). A paused queue
    // does not need the foreground state, so it is only retried once playback is requested.
    @Volatile
    private var foregroundStartBlocked = false

    val togetherSessionState =
        MutableStateFlow<moe.rukamori.archivetune.together.TogetherSessionState>(
            moe.rukamori.archivetune.together.TogetherSessionState.Idle,
        )
    private var togetherServer: moe.rukamori.archivetune.together.TogetherServer? = null
    private var togetherOnlineHost: moe.rukamori.archivetune.together.TogetherOnlineHost? = null
    private var togetherClient: moe.rukamori.archivetune.together.TogetherClient? = null
    private var togetherBroadcastJob: Job? = null
    private var togetherOnlineConnectJob: Job? = null
    private var togetherClientEventsJob: Job? = null
    private var togetherHeartbeatJob: Job? = null
    private var togetherHostInactivityJob: Job? = null
    private var togetherHostInactivityEndSession: (suspend () -> Unit)? = null
    private var togetherClock: moe.rukamori.archivetune.together.TogetherClock? = null
    private var togetherSelfParticipantId: String? = null
    private var togetherAuthorityParticipantId: String? = null
    private var togetherLastAppliedQueueHash: String? = null
    private var togetherIsOnlineSession: Boolean = false

    @Volatile
    private var togetherApplyingRemote: Boolean = false

    @Volatile
    private var togetherSuppressEchoUntilElapsedMs: Long = 0L

    @Volatile
    private var togetherLastAppliedRoomStateSentAtElapsedMs: Long = 0L

    @Volatile
    private var togetherLastRemoteAppliedPlayWhenReady: Boolean? = null

    @Volatile
    private var togetherLastRemoteAppliedIndex: Int = -1

    @Volatile
    private var togetherLastSentControlAtElapsedMs: Long = 0L

    @Volatile
    private var togetherLastSentControlAction: moe.rukamori.archivetune.together.ControlAction? = null

    @Volatile
    private var togetherPendingGuestControl: TogetherPendingGuestControl? = null

    private fun isTogetherApplyingRemote(): Boolean = togetherApplyingRemote

    private val togetherHostId: String = "host"
    private val togetherParticipantNames = ConcurrentHashMap<String, String>()
    private var lastTogetherNoticeAtElapsedMs: Long = 0L
    private var lastTogetherNoticeKey: String? = null

    private data class TogetherPendingGuestControl(
        val desiredIsPlaying: Boolean? = null,
        val desiredIndex: Int? = null,
        val desiredTrackId: String? = null,
        val requestedAtElapsedMs: Long,
        val expiresAtElapsedMs: Long,
    )

    private fun showTogetherNotice(
        message: String,
        key: String? = null,
    ) {
        val now = android.os.SystemClock.elapsedRealtime()
        val normalizedKey = key ?: message
        if (normalizedKey == lastTogetherNoticeKey && now - lastTogetherNoticeAtElapsedMs < 1200L) return
        lastTogetherNoticeKey = normalizedKey
        lastTogetherNoticeAtElapsedMs = now
        scope.launch(SilentHandler) {
            AppToast.show(this@MusicService, message, Toast.LENGTH_SHORT)
        }
    }

    private fun showTogetherParticipantNotification(
        participantName: String,
        joined: Boolean,
    ) {
        val normalizedName = participantName.trim().ifBlank { getString(R.string.together_unknown_participant) }
        val contentText =
            getString(
                if (joined) {
                    R.string.together_participant_joined_notification
                } else {
                    R.string.together_participant_left_notification
                },
                normalizedName,
            )
        val contentIntent =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(this, TOGETHER_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.small_icon)
                .setContentTitle(getString(R.string.music_together))
                .setContentText(contentText)
                .setContentIntent(contentIntent)
                .setCategory(Notification.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()

        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(TOGETHER_PARTICIPANT_NOTIFICATION_ID, notification)
        }.onFailure { error ->
            Timber.tag("Together").v(error, "Unable to show participant notification")
        }
    }

    private fun showTogetherInactivityNotification() {
        val contentIntent =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(this, TOGETHER_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.small_icon)
                .setContentTitle(getString(R.string.music_together))
                .setContentText(getString(R.string.together_room_closed_inactivity_notification))
                .setContentIntent(contentIntent)
                .setCategory(Notification.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()

        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(TOGETHER_INACTIVITY_NOTIFICATION_ID, notification)
        }.onFailure { error ->
            Timber.tag("Together").v(error, "Unable to show inactivity notification")
        }
    }

    private fun cancelTogetherHostInactivityTimeout() {
        togetherHostInactivityJob?.cancel()
        togetherHostInactivityJob = null
    }

    private fun scheduleTogetherHostInactivityTimeout(
        sessionId: String,
        endOnlineSession: (suspend () -> Unit)? = togetherHostInactivityEndSession,
    ) {
        cancelTogetherHostInactivityTimeout()
        togetherHostInactivityEndSession = endOnlineSession
        togetherHostInactivityJob =
            ioScope.launch(SilentHandler) {
                delay(TOGETHER_HOST_INACTIVITY_TIMEOUT_MS)

                val currentState = togetherSessionState.value
                val isCurrentHostSession =
                    when (currentState) {
                        is moe.rukamori.archivetune.together.TogetherSessionState.Hosting -> {
                            currentState.sessionId == sessionId
                        }

                        is moe.rukamori.archivetune.together.TogetherSessionState.HostingOnline -> {
                            currentState.sessionId == sessionId
                        }

                        is moe.rukamori.archivetune.together.TogetherSessionState.Joined -> {
                            currentState.sessionId == sessionId &&
                                currentState.role is moe.rukamori.archivetune.together.TogetherRole.Host
                        }

                        else -> {
                            false
                        }
                    }
                val isLocalAuthority =
                    togetherAuthorityParticipantId == null ||
                        togetherAuthorityParticipantId == togetherHostId
                val participants =
                    togetherServer?.currentParticipants()
                        ?: togetherOnlineHost?.currentParticipants()
                        ?: emptyList()
                val hasConnectedGuest =
                    participants.any { participant ->
                        participant.id != togetherHostId &&
                            participant.isConnected &&
                            !participant.isPending
                    }
                if (!isCurrentHostSession ||
                    !isLocalAuthority ||
                    togetherParticipantNames.isNotEmpty() ||
                    hasConnectedGuest
                ) {
                    togetherHostInactivityJob = null
                    return@launch
                }

                togetherHostInactivityJob = null
                runCatching { endOnlineSession?.invoke() }
                    .onFailure { error ->
                        Timber.tag("Together").w(error, "Unable to end inactive online room")
                    }
                stopTogetherInternal()
                togetherSessionState.value = moe.rukamori.archivetune.together.TogetherSessionState.Idle
                showTogetherInactivityNotification()
                scheduleStopIfIdle()
            }
    }

    private suspend fun getOrCreateTogetherClientId(): String {
        val existing = dataStore.getAsync(TogetherClientIdKey)?.trim().orEmpty()
        if (existing.isNotBlank()) return existing
        val generated =
            java.util.UUID
                .randomUUID()
                .toString()
        dataStore.edit { prefs -> prefs[TogetherClientIdKey] = generated }
        return generated
    }

    private fun ensureStartedAsForeground() {
        if (hasCalledStartForeground) return
        if (foregroundStartBlocked && !(::player.isInitialized && player.playWhenReady)) return

        val notification =
            try {
                val contentIntent =
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )

                NotificationCompat
                    .Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.small_icon)
                    .setContentTitle(getString(R.string.music_player))
                    .setContentText(getString(R.string.app_name))
                    .setContentIntent(contentIntent)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .build()
            } catch (e: Exception) {
                reportException(e)
                return
            }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            hasCalledStartForeground = true
            foregroundStartBlocked = false
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                // An expected platform restriction, not an app failure: logged once per episode
                // instead of once per player event, notification update and start command.
                if (!foregroundStartBlocked) {
                    Timber.tag(TAG).w("Foreground playback service not allowed yet: %s", e.message)
                }
                foregroundStartBlocked = true
            } else {
                reportException(e)
            }
        }
    }

    private fun promoteToStartedService() {
        runCatching { startService(Intent(this, MusicService::class.java)) }
            .onFailure { reportException(it) }
    }

    private fun cancelIdleStop() {
        idleStopJob?.cancel()
        idleStopJob = null
    }

    private fun hasResumablePlaybackNotification(): Boolean {
        val state = player.playbackState
        return player.mediaItemCount > 0 &&
            player.currentMediaItem != null &&
            state != Player.STATE_IDLE &&
            state != Player.STATE_ENDED
    }

    private fun stopForegroundAndSelf() {
        cancelIdleStop()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                stopForeground(true)
            }
        }
        hasCalledStartForeground = false
        stopSelf()
    }

    /**
     * Playback is meant to go on, but the player sits in IDLE meanwhile: a failed song is being
     * retried, re-resolved or auto-skipped, or playback waits for the network to come back.
     *
     * It only counts while playback is still wanted. Once the user pauses, a network wait could last
     * as long as the device stays offline and would keep the service in the foreground the whole
     * time, and a retry in progress gives up on its own (see [retryPlaybackAfterNetworkFailure]).
     * The pause event then arms the normal idle stop.
     */
    private fun isRecoveringPlayback(): Boolean =
        player.mediaItemCount > 0 &&
            player.currentMediaItem != null &&
            player.playWhenReady &&
            (
                waitingForNetworkConnection.value ||
                    playbackErrorRecoveryJob?.isActive == true ||
                    (player.playbackState == Player.STATE_IDLE && player.playerError != null)
            )

    /**
     * The queue still holds something to play although the player is IDLE (stopped by an error)
     * or ENDED before the last item. The notification is the way back to it, so it must not vanish
     * within seconds.
     */
    private fun hasPendingQueuedPlayback(): Boolean =
        player.mediaItemCount > 0 &&
            player.currentMediaItem != null &&
            (player.playbackState == Player.STATE_IDLE || player.hasNextMediaItem())

    private fun scheduleStopIfIdle() {
        if (hasBoundClients) return
        // Recovery runs with the player in IDLE. Stopping the service then (with the screen locked
        // no client is bound) closed the app between two songs although the queue went on, and
        // the recovery could never resume what it was retrying.
        if (hasResumablePlaybackNotification() || isRecoveringPlayback()) {
            cancelIdleStop()
            promoteToStartedService()
            ensureStartedAsForeground()
            return
        }
        val togetherIdle = togetherSessionState.value is moe.rukamori.archivetune.together.TogetherSessionState.Idle
        if (!togetherIdle) {
            cancelIdleStop()
            return
        }

        val state = player.playbackState
        val delayMs =
            when {
                hasPendingQueuedPlayback() -> QUEUED_PLAYBACK_IDLE_STOP_DELAY_MS
                state == Player.STATE_ENDED || state == Player.STATE_IDLE -> 30_000L
                else -> 60_000L
            }

        cancelIdleStop()
        idleStopJob =
            scope.launch {
                delay(delayMs)
                if (hasBoundClients) return@launch
                if (hasResumablePlaybackNotification()) return@launch
                if (isRecoveringPlayback()) return@launch
                if (togetherSessionState.value !is moe.rukamori.archivetune.together.TogetherSessionState.Idle) return@launch
                stopForegroundAndSelf()
            }
    }

    override fun onCreate() {
        super.onCreate()
        equalizerPlaybackController.attach(this)
        ensureScopesActive()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = getSystemService(NotificationManager::class.java)
                nm?.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.music_player),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
                nm?.createNotificationChannel(
                    NotificationChannel(
                        TOGETHER_NOTIFICATION_CHANNEL_ID,
                        getString(R.string.music_together),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ),
                )
            }
        } catch (e: Exception) {
            reportException(e)
        }

        bitPerfectOutput.setDeviceVolume(dataStore.get(UsbDacVolumeKey, DEFAULT_USB_DAC_VOLUME_PERCENT) / 100f)
        bitPerfectOutput.configure(
            enabled = dataStore.get(UsbBitPerfectKey, false),
            driver = dataStore[UsbBitPerfectDriverKey].toEnum(UsbBitPerfectDriver.ANDROID),
            allowFixedVolume = dataStore.get(UsbBitPerfectFixedVolumeKey, false),
        )
        localPlayer =
            ExoPlayer
                .Builder(this)
                .setMediaSourceFactory(createMediaSourceFactory())
                .setRenderersFactory(createRenderersFactory())
                .setLoadControl(createPrimaryLoadControl())
                .setTrackSelector(DefaultTrackSelector(this, SafeTrackSelectionFactory()))
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setAudioAttributes(
                    playbackAudioAttributes(),
                    false,
                ).setSeekBackIncrementMs(5000)
                .setSeekForwardIncrementMs(5000)
                .setDeviceVolumeControlEnabled(true)
                .build()
                .apply {
                    addAnalyticsListener(PlaybackStatsListener(false, this@MusicService))
                    addAnalyticsListener(audioPathMonitor)
                    addListener(audioEffectPlayerListener)
                    setOffloadEnabled(false)
                }
        castPlaybackRepository = CastPlaybackRepositoryLocator.get(this)
        player =
            castPlaybackRepository
                .createPlayer(
                    context = this,
                    localPlayer = localPlayer,
                    mediaItemResolver =
                        object : CastMediaItemResolver {
                            override fun resolveForCast(mediaItem: MediaItem): MediaItem =
                                resolveMediaItemForCast(mediaItem, blocking = false)

                            override fun resolveForCastBlocking(mediaItem: MediaItem): MediaItem =
                                resolveMediaItemForCast(mediaItem, blocking = true)

                            override fun mimeTypeForCast(mediaItem: MediaItem): String? =
                                mediaItem.localConfiguration?.mimeType
                                    ?.toCastMimeType()
                                    ?: mediaItem.localConfiguration
                                        ?.customCacheKey
                                        ?.let(castMimeTypeCache::get)
                                    ?: castMimeTypeCache.get(mediaItem.mediaId)
                        },
                ).apply {
                    addListener(this@MusicService)
                    sleepTimer = SleepTimer(scope, this, this@MusicService)
                    addListener(sleepTimer)
                }
        sponsorBlockPlaybackController.attach(player, scope)
        musicVideoController.attach(musicVideoHost)
        playerInitialized.value = true
        observePlaybackPreloadConfiguration()
            .collect(scope) { configuration ->
                playbackPreloadConfiguration = configuration
                updateNextStreamPreload()
            }
        database
            .blockedArtistIds()
            .map { ids -> ids.toSet() }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)
            .collect(scope) { updatedBlockedArtistIds ->
                blockedArtistIds = updatedBlockedArtistIds
                removeBlockedArtistItems(updatedBlockedArtistIds)
            }
        dataStore.data
            .map { preferences -> preferences[HideVideoKey] ?: false }
            .distinctUntilChanged()
            .collect(scope) { shouldHideMusicVideos ->
                hideMusicVideos = shouldHideMusicVideos
                if (shouldHideMusicVideos) {
                    removeMusicVideoItems()
                }
            }
        dataStore.data
            .map { preferences -> preferences[PlayVideoAsOfficialAudioKey] ?: false }
            .distinctUntilChanged()
            .collect(scope) { enabled ->
                playVideoAsOfficialAudio = enabled
                requestOfficialAudioSubstitution()
            }
        widgetUpdater =
            MusicServiceWidgetUpdater(
                service = this,
                player = player,
                scope = scope,
                loadWidgetInsights = loadWidgetInsightsUseCase,
                loadWidgetRecentSongs = loadWidgetRecentSongsUseCase,
            )

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioOutputResolver = AudioOutputResolver(audioManager)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            audioManager.setAllowedCapturePolicy(android.media.AudioAttributes.ALLOW_CAPTURE_BY_ALL)
        }
        wakeLock =
            (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MaxTune:Playback")
                .also { it.setReferenceCounted(false) }
        setupAudioFocusRequest()
        telephonyManager = getSystemService(TelephonyManager::class.java)
        registerTelephonyListener()
        registerAudioModeListener()
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, android.os.Handler(mainLooper))
        audioDeviceCallbackRegistered = true
        lastAudioOutputDeviceSignature = currentAudioOutputDeviceSignature()
        audioOutputResolver.refresh()
        bitPerfectOutput.refreshDevice()
        updateAudioBecomingNoisyHandling()

        val screenOffFilter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                scope.launch {
                    val preferences = dataStore.data.first()
                    val aodEnabled = preferences[AodModeEnabledKey] ?: false
                    val autoStartAod = preferences[AodAutoStartScreenOffKey] ?: true
                    if (!aodEnabled || !autoStartAod || !player.isPlaying) return@launch

                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                    val aodLaunchWl = pm?.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "MaxTune:AodAutoStart",
                    )
                    aodLaunchWl?.acquire(3000L)

                    val aodIntent = Intent(this@MusicService, MainActivity::class.java).apply {
                        action = ACTION_AOD_MODE
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    try {
                        startActivity(aodIntent)
                    } finally {
                        if (aodLaunchWl?.isHeld == true) aodLaunchWl.release()
                    }
                }
            }
        }
        aodScreenOffReceiver = screenReceiver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, screenOffFilter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(screenReceiver, screenOffFilter)
        }

        mediaLibrarySessionCallback.apply {
            toggleLike = ::toggleLike
            toggleStartRadio = ::toggleStartRadio
            toggleInfiniteQueue = ::toggleInfiniteQueue
            toggleRepeatMode = ::cycleRepeatMode
            toggleLibrary = ::toggleLibrary
            onAndroidAutoConnected = {
                androidAutoBrowserConnected = true
                handleAndroidAutoConnected()
                refreshPlaybackButtonsForAndroidAuto()
                updateSessionQueueView()
            }
            // Session-side reads of the whole queue (resumption, "add current song") need the real
            // queue, not the car's view of it that starts at the playing song.
            sessionQueuePlayer = { player }
            onAndroidAutoDisconnected = ::handleAndroidAutoBrowserDisconnected
            onAutoControllerConnected = { session, controller ->
                lastPublishedAutoCustomLayout?.let { publishAutoCustomLayout(session, controller, it) }
                // The car reads the platform session's buttons, which follow the Android Auto
                // settings only while it is connected: make sure they are the ones published.
                refreshPlaybackButtonsForAndroidAuto()
            }
            onAutoQueueStarted = ::applyAutoQueueContext
        }
        mediaSession =
            MediaLibrarySession
                .Builder(this, sessionPlayer(), mediaLibrarySessionCallback)
                .setSessionActivity(
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                ).setBitmapLoader(CoilBitmapLoader(this, scope))
                // Android Auto refreshes its Now Playing queue on every session update. With
                // periodic position updates enabled (the default), the session republishes state
                // roughly once per second, which makes Auto rebuild the queue list continuously:
                // it snaps the scroll back to the top while the user is scrolling and prevents the
                // list from anchoring on the currently playing track when opened. Disabling the
                // periodic push stops the churn; position still updates on discrete events
                // (play/pause/seek/transition) and Auto extrapolates the progress bar locally.
                // See androidx/media#2192.
                .setPeriodicPositionUpdateEnabled(false)
                .build()
        setMediaNotificationProvider(
            ArchiveTuneMediaNotificationProvider(
                context = this,
                smallIconResId = R.drawable.small_icon,
            ),
        )
        addSession(mediaSession)
        carConnection = androidx.car.app.connection.CarConnection(this)
        carConnection.type.observeForever(carConnectionObserver)

        updateNotification()
        player.repeatMode = REPEAT_MODE_OFF

        scope.launch(Dispatchers.IO) {
            val prefs = dataStore.data.first()
            val repeatMode = prefs[RepeatModeKey] ?: REPEAT_MODE_OFF
            val volume = (prefs[PlayerVolumeKey] ?: 1f).coerceIn(0f, 1f)
            val offload = prefs[AudioOffload] ?: false
            val crossfadePrefEnabled = prefs[CrossfadeEnabledKey] ?: false
            withContext(Dispatchers.Main) {
                player.repeatMode = repeatMode
                playerVolume.value = volume
                updateAudioOffload(offload && !crossfadePrefEnabled && !bitPerfectOutput.dacClaimed.value)
            }
        }

        connectivityManager = getSystemService()!!
        connectivityObserver = NetworkConnectivityObserver(this)

        scope.launch {
            connectivityObserver.networkStatus.collect { isConnected ->
                isNetworkConnected.value = isConnected
                reconcileNextTrackCaching()
                if (isConnected && waitingForNetworkConnection.value) {
                    waitingForNetworkConnection.value = false
                    if (player.currentMediaItem != null && player.playWhenReady &&
                        player.playbackState == Player.STATE_IDLE
                    ) {
                        if (!preparePlaybackFromSnapshot(capturePlaybackRecoverySnapshot())) {
                            player.prepare()
                        }
                        player.play()
                    } else {
                        // Nothing resumes, so no player event follows: re-arm the idle stop that
                        // the network wait was holding back.
                        scheduleStopIfIdle()
                    }
                }
            }
        }

        combine(playerVolume, normalizeFactor, audioFocusVolumeFactor, sleepTimerVolumeFactor, recapAudioMuted) { playerVolume, normalizeFactor, audioFocusVolumeFactor, _, _ ->
            calculateEffectivePlayerVolume(playerVolume, normalizeFactor, audioFocusVolumeFactor)
        }.collectLatest(scope) { finalVolume ->
            updateEffectiveVolume(finalVolume)
        }

        combine(
            dataStore.data.map { prefs ->
                Triple(
                    prefs[CacheNextTrackKey] ?: false,
                    prefs[MaxSongCacheSizeKey] ?: MAX_SONG_CACHE_SIZE_DEFAULT,
                    // Never read back: it is only here so the flow re-emits when Low Data Mode flips.
                    isLowDataModeActive(),
                )
            },
            castPlaybackRepository.screenState,
        ) { cacheConfig, castState ->
            cacheConfig to ((castState as? CastScreenState.Success)?.uiState?.isConnected == true)
        }.distinctUntilChanged()
            .collectLatest(scope) { (cacheConfig, connectedToCast) ->
                cacheNextTrackEnabled = cacheConfig.first
                maxSongCacheSizeMb = cacheConfig.second
                castConnectedForCaching = connectedToCast
                reconcileNextTrackCaching()
            }

        nextTrackCacheCoordinator =
            NextTrackCacheCoordinator(
                scope = ioScope,
                isFullyCached = ::isNextTrackCacheSatisfied,
                createWriter = ::createNextTrackCacheWriter,
                startDelayMs = NEXT_TRACK_CACHE_START_DELAY_MS,
            )
        reconcileNextTrackCaching()

        // A failed next-song lookup records the song here, which moves the cache on to the song
        // playback will skip to. The store is read off the main thread (observeAll uses IO).
        playbackErrorStore
            .observeAll()
            .map { records -> records.keys }
            .distinctUntilChanged()
            .collect(scope) { mediaIds ->
                knownUnplayableMediaIds = mediaIds
                reconcileNextTrackCaching()
            }

        playerVolume.debounce(1000).collect(ioScope) { volume ->
            dataStore.edit { settings ->
                settings[PlayerVolumeKey] = volume
            }
        }

        currentSong.debounce(300).collect(scope) { song ->
            updateNotification()
            requestDiscordSync(
                reason =
                    if (song == null) {
                        "current_song_cleared"
                    } else {
                        "current_song_changed"
                    },
            )
            if (song != null && player.playWhenReady && player.playbackState == Player.STATE_READY) {
                ensurePresenceManager()
            }
        }

        combine(
            currentMediaMetadata.distinctUntilChangedBy { it?.id },
            dataStore.data.map { it[ShowLyricsKey] ?: false }.distinctUntilChanged(),
        ) { mediaMetadata, showLyrics ->
            mediaMetadata to showLyrics
        }.collectLatest(ioScope) { (mediaMetadata, showLyrics) ->
            if (showLyrics && mediaMetadata != null && !mediaMetadata.isPodcast && database
                    .lyrics(mediaMetadata.id)
                    .first()
                    .needsRemoteFetch()
            ) {
                val fetched = lyricsHelper.getLyrics(mediaMetadata)
                if (fetched.isConclusive) {
                    database.query {
                        saveFetchedLyrics(
                            id = mediaMetadata.id,
                            lyrics = fetched.lyrics,
                            provider = fetched.providerName,
                            providerUrl = fetched.providerUrl,
                            providerAuthor = fetched.author,
                            providerAuthorUrl = fetched.authorUrl,
                        )
                    }
                }
            }
        }

        combine(
            dataStore.data.map { it[SkipSilenceKey] ?: false },
            bitPerfectOutput.dacClaimed,
        ) { skipSilence, dacClaimed ->
            skipSilence && !dacClaimed
        }.distinctUntilChanged()
            .collectLatest(scope) {
                localPlayer.skipSilenceEnabled = it
                secondaryCrossfadePlayer?.skipSilenceEnabled = it
            }

        dataStore.data
            .map { it[PauseOnDeviceMuteKey] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) { enabled ->
                pauseOnDeviceMuteEnabled = enabled
                if (!enabled) {
                    wasAutoPausedByDeviceMute = false
                    unregisterMuteRecoveryObserver()
                } else {
                    handleDeviceMuteStateChanged()
                }
            }

        dataStore.data
            .map {
                val stored = it[AudioFocusBehaviorKey].orEmpty()
                stored.toIntOrNull()?.coerceIn(0, 4)
                    ?: runCatching { AudioFocusBehavior.valueOf(stored).ordinal }
                        .getOrDefault(AUDIO_FOCUS_BEHAVIOR_DEFAULT)
            }
            .distinctUntilChanged()
            .collectLatest(scope) { level ->
                audioFocusLevel = level
                if (::player.isInitialized) ensureAudioFocusForActivePlayback()
            }

        dataStore.data
            .map { it[AudioFocusResumeAfterCallKey] ?: true }
            .distinctUntilChanged()
            .collectLatest(scope) { resumeAfterCallEnabled = it }

        dataStore.data
            .map { (it[DeviceMutePlaybackRecoveryVolumeKey] ?: 0).coerceIn(0, 100) }
            .distinctUntilChanged()
            .collectLatest(scope) { percent ->
                deviceMutePlaybackRecoveryVolumePercent = percent
            }

        dataStore.data
            .map { it[AutoStartOnBluetoothKey] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) { enabled ->
                autoStartOnBluetoothEnabled = enabled
                if (enabled) {
                    registerBluetoothReceiver()
                } else {
                    unregisterBluetoothReceiver()
                }
            }

        dataStore.data
            .map { it[StopMusicOnAndroidAutoDisconnectKey] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) { enabled ->
                stopMusicOnAndroidAutoDisconnectEnabled = enabled
            }

        dataStore.data
            .map { preferences ->
                PlaybackButtonsSettings(
                    playerOrder = preferences[PlayerPlaybackButtonsOrderKey],
                    playerHidden = preferences[PlayerPlaybackButtonsHiddenKey] ?: DefaultHiddenPlaybackButtons,
                    autoOrder = preferences[AutoPlaybackButtonsOrderKey],
                    autoHidden = preferences[AutoPlaybackButtonsHiddenKey] ?: DefaultHiddenPlaybackButtons,
                )
            }
            .distinctUntilChanged()
            .collectLatest(scope) { settings ->
                // Publish from the values this emission carries, so a change made in the Media
                // playback buttons settings reaches the notification right away.
                playbackButtonsSettings = settings
                updateNotification()
            }

        dataStore.data
            .map { it[AutoLoadMoreKey] ?: true }
            .distinctUntilChanged()
            .collectLatest(scope) { enabled ->
                autoLoadMoreSetting = enabled
                updateNotification()
            }

        dataStore.data
            .map { prefs ->
                Triple(
                    prefs[UsbBitPerfectKey] ?: false,
                    prefs[UsbBitPerfectDriverKey].toEnum(UsbBitPerfectDriver.ANDROID),
                    prefs[UsbBitPerfectFixedVolumeKey] ?: false,
                )
            }.distinctUntilChanged()
            .collectLatest(scope) { (enabled, driver, allowFixedVolume) ->
                if (bitPerfectOutput.configure(enabled, driver, allowFixedVolume)) {
                    updateAudioBecomingNoisyHandling()
                    reselectAudioSinkOutput()
                }
            }

        dataStore.data
            .map { (it[UsbDacVolumeKey] ?: DEFAULT_USB_DAC_VOLUME_PERCENT).coerceIn(0, 100) }
            .distinctUntilChanged()
            .collectLatest(scope) { percent ->
                bitPerfectOutput.setDeviceVolume(percent / 100f)
            }

        bitPerfectOutput.events.collect(scope) { event ->
            updateAudioBecomingNoisyHandling()
            if (event == BitPerfectEvent.DAC_DETACHED && localPlayer.playWhenReady) {
                localPlayer.pause()
            }
            reselectAudioSinkOutput()
        }

        combine(
            dataStore.data.map { it[AudioOffload] ?: false },
            dataStore.data.map { it[CrossfadeEnabledKey] ?: false },
            bitPerfectOutput.dacClaimed,
        ) { offloadEnabled, crossfadeEnabled, dacClaimed ->
            offloadEnabled && !crossfadeEnabled && !dacClaimed
        }.distinctUntilChanged()
            .collectLatest(scope) { effectiveOffload ->
                updateAudioOffload(effectiveOffload)
                if (effectiveOffload) {
                    val skipSilenceEnabled = dataStore.get(SkipSilenceKey, false)
                    if (skipSilenceEnabled) {
                        dataStore.edit { it[SkipSilenceKey] = false }
                        localPlayer.skipSilenceEnabled = false
                    }
                }
            }

        combine(dataStore.data, togetherSessionState) { prefs, togetherState ->
            val enabled = prefs[CrossfadeEnabledKey] ?: false
            val durationSeconds = prefs[CrossfadeDurationKey] ?: 5f
            val gapless = prefs[CrossfadeGaplessKey] ?: true
            CrossfadeConfig(
                enabled = enabled && togetherState is moe.rukamori.archivetune.together.TogetherSessionState.Idle,
                durationSeconds = durationSeconds,
                gapless = gapless,
            )
        }.distinctUntilChanged()
            .collectLatest(scope) { config ->
                crossfadeEnabled = config.enabled
                if (!config.enabled) {
                    crossfadeSuppressedMediaId = null
                }
                crossfadeDurationMs =
                    (config.durationSeconds.coerceIn(0f, 10f) * 1000f)
                        .roundToLong()
                        .coerceAtLeast(0L)
                crossfadeGapless = config.gapless
                if (crossfadeEnabled && crossfadeDurationMs > 0L) {
                    scheduleCrossfade()
                } else {
                    cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
                }
            }

        bitPerfectOutput.dacClaimed.collect(scope) { claimed ->
            if (claimed) {
                cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
            } else if (crossfadeEnabled && crossfadeDurationMs > 0L) {
                scheduleCrossfade()
            }
        }

        dataStore.data
            .map { it[WakelockKey] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) { enabled ->
                wakelockEnabled = enabled
                updateWakeLock()
            }

        dataStore.data
            .map(::readEqSettingsFromPrefs)
            .distinctUntilChanged()
            .collectLatest(scope) { settings ->
                desiredEqSettings.value = settings
                applyEqSettingsToEffects(settings)
            }

        combine(
            currentMediaMetadata
                .map { it?.id }
                .distinctUntilChanged(),
            currentFormat,
            dataStore.data
                .map { it[AudioNormalizationKey] ?: true }
                .distinctUntilChanged(),
        ) { mediaId, format, normalizeAudio ->
            normalizeAudio to resolveAudioNormalizationFactor(mediaId, format, normalizeAudio)
        }.distinctUntilChanged()
            .collectLatest(scope) { (normalizeAudio, factor) ->
                audioNormalizationEnabled = normalizeAudio
                normalizeFactor.value = factor
            }

        dataStore.data
            .map { it[DiscordTokenKey] to (it[EnableDiscordRPCKey] ?: true) }
            .debounce(300)
            .distinctUntilChanged()
            .collectLatest(scope) { (key, enabled) ->
                requestDiscordSync(
                    reason =
                        when {
                            !enabled -> "discord_rpc_disabled"
                            key.isNullOrBlank() -> "discord_token_missing"
                            else -> "discord_token_or_toggle_changed"
                        },
                    force = !enabled || key.isNullOrBlank(),
                )
                if (!key.isNullOrBlank() && enabled) {
                    if (player.playbackState == Player.STATE_READY && player.playWhenReady) {
                        currentSong.value?.let {
                            ensurePresenceManager()
                        }
                    }
                }
            }

        dataStore.data
            .map { prefs ->
                (prefs[SmartTrimmerKey] ?: false) to (prefs[MaxSongCacheSizeKey] ?: MAX_SONG_CACHE_SIZE_DEFAULT)
            }.debounce(300)
            .distinctUntilChanged()
            .collectLatest(ioScope) { (enabled, maxSongCacheSizeMb) ->
                if (!enabled) return@collectLatest
                if (maxSongCacheSizeMb <= 0 || maxSongCacheSizeMb == -1) return@collectLatest
                val bytesPerMb = 1024L * 1024L
                val safeSizeMb = maxSongCacheSizeMb.toLong().coerceAtMost(Long.MAX_VALUE / bytesPerMb)
                val limitBytes = safeSizeMb * bytesPerMb
                trimPlayerCacheToBytes(limitBytes)
            }

        dataStore.data
            .map { preferences ->
                val serviceConfig = LastFmServiceConfig.fromPreferences(preferences)
                val enabled = preferences[EnableLastFMScrobblingKey] ?: false
                val hasSession = !preferences[LastFMSessionKey].isNullOrBlank()
                val serviceConfigured = serviceConfig.initialized
                val historyPaused = preferences[PauseListenHistoryKey] ?: false
                enabled && hasSession && serviceConfigured && !historyPaused
            }.debounce(300)
            .distinctUntilChanged()
            .collect(scope) { shouldEnable ->
                if (shouldEnable && scrobbleManager == null) {
                    val delayPercent = dataStore.get(ScrobbleDelayPercentKey, LastFM.DEFAULT_SCROBBLE_DELAY_PERCENT)
                    val minSongDuration = dataStore.get(ScrobbleMinSongDurationKey, LastFM.DEFAULT_SCROBBLE_MIN_SONG_DURATION)
                    val delaySeconds = dataStore.get(ScrobbleDelaySecondsKey, LastFM.DEFAULT_SCROBBLE_DELAY_SECONDS)

                    scrobbleManager =
                        moe.rukamori.archivetune.utils.ScrobbleManager(
                            ioScope,
                            pendingScrobbles,
                            minSongDuration = minSongDuration,
                            scrobbleDelayPercent = delayPercent,
                            scrobbleDelaySeconds = delaySeconds,
                        )
                    scrobbleManager?.useNowPlaying = dataStore.get(LastFMUseNowPlaying, false)
                } else if (!shouldEnable && scrobbleManager != null) {
                    scrobbleManager?.destroy()
                    scrobbleManager = null
                }
            }

        dataStore.data
            .map { it[LastFMUseNowPlaying] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) {
                scrobbleManager?.useNowPlaying = it
            }

        dataStore.data
            .map { prefs ->
                Triple(
                    prefs[ScrobbleDelayPercentKey] ?: LastFM.DEFAULT_SCROBBLE_DELAY_PERCENT,
                    prefs[ScrobbleMinSongDurationKey] ?: LastFM.DEFAULT_SCROBBLE_MIN_SONG_DURATION,
                    prefs[ScrobbleDelaySecondsKey] ?: LastFM.DEFAULT_SCROBBLE_DELAY_SECONDS,
                )
            }.distinctUntilChanged()
            .collect(scope) { (delayPercent, minSongDuration, delaySeconds) ->
                scrobbleManager?.let {
                    it.scrobbleDelayPercent = delayPercent
                    it.minSongDuration = minSongDuration
                    it.scrobbleDelaySeconds = delaySeconds
                }
            }

        scope.launch(Dispatchers.IO) {
            runCatching {
                if (dataStore.get(PersistentQueueKey, true)) {
                    playerInitialized.first { it }
                    val persistedQueue = readPersistentObject<PersistQueue>(PERSISTENT_QUEUE_FILE)
                    val persistedPlayerState = readPersistentObject<PersistPlayerState>(PERSISTENT_PLAYER_STATE_FILE)

                    if (persistedQueue != null || persistedPlayerState != null) {
                        isRestoringPersistentState = true
                    }

                    var restoredQueue = false
                    try {
                        persistedQueue?.let { queue ->
                            restorePersistentQueue(queue)
                            restoredQueue = true
                        }
                        persistedPlayerState?.let { playerState ->
                            restorePersistentPlayerState(playerState, restoredQueue)
                        }
                    } finally {
                        isRestoringPersistentState = false
                    }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                Timber.tag(TAG).w(error, "Failed to restore persisted queue, clearing data")
                isRestoringPersistentState = false
                cancelRestoredQueueHydration()
                clearPersistedQueueFiles()
            }
            withContext(Dispatchers.Main) {
                queueRestoreCompleted.value = true
            }
        }

        scope.launch {
            while (isActive) {
                delay(if (player.isPlaying) 10.seconds else 30.seconds)
                val shouldSave = withContext(Dispatchers.IO) { dataStore.get(PersistentQueueKey, true) }
                if (shouldSave && player.mediaItemCount > 0) {
                    saveQueueToDisk()
                }
            }
        }
    }

    private fun ensureScopesActive() {
        if (!scopeJob.isActive) {
            scopeJob = SupervisorJob()
        }
        if (!scope.isActive) {
            scope = CoroutineScope(Dispatchers.Main + scopeJob)
        }
        if (!ioScope.isActive) {
            ioScope = CoroutineScope(Dispatchers.IO + scopeJob)
        }
        startDiscordSyncWorker()
    }

    private fun startDiscordSyncWorker() {
        if (discordSyncWorkerJob?.isActive == true) return
        discordSyncWorkerJob =
            scope.launch(Dispatchers.IO) {
                for (request in discordSyncRequests) {
                    try {
                        syncDiscordStateInternal(request)
                    } catch (_: StaleDiscordSyncException) {
                        Timber.tag(DISCORD_SYNC_TAG).d(
                            "stale sync aborted epoch=%d reason=%s",
                            request.epoch,
                            request.reason,
                        )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Timber.tag(DISCORD_SYNC_TAG).e(
                            error,
                            "sync failed epoch=%d reason=%s",
                            request.epoch,
                            request.reason,
                        )
                    }
                }
            }
    }

    private fun requestDiscordSync(
        reason: String,
        force: Boolean = false,
    ) {
        val request =
            DiscordSyncRequest(
                epoch = discordSyncEpoch.incrementAndGet(),
                reason = reason,
                force = force,
            )
        if (discordSyncRequests.trySend(request).isFailure) {
            Timber.tag(DISCORD_SYNC_TAG).w(
                "failed to enqueue sync epoch=%d reason=%s",
                request.epoch,
                request.reason,
            )
        }
    }

    fun forceDiscordSync(reason: String) {
        requestDiscordSync(
            reason = reason,
            force = true,
        )
    }

    private fun ensureDiscordSyncFresh(epoch: Long) {
        if (epoch != discordSyncEpoch.get()) {
            throw StaleDiscordSyncException()
        }
    }

    private fun updateActiveDiscordHoldState(nextHoldState: ActiveHoldState?) {
        val previousHoldState = activeDiscordHoldState
        activeDiscordHoldState = nextHoldState
        Timber.tag(DISCORD_SYNC_TAG).d(
            "hold state transition previous=%s next=%s",
            previousHoldState,
            nextHoldState,
        )
        reconcileDiscordHoldTimeoutJob(previousHoldState, nextHoldState)
    }

    private fun reconcileDiscordHoldTimeoutJob(
        previousHoldState: ActiveHoldState?,
        nextHoldState: ActiveHoldState?,
    ) {
        if (previousHoldState === nextHoldState) {
            Timber.tag(DISCORD_SYNC_TAG).v("hold timeout job unchanged for holdState=%s", nextHoldState)
            return
        }

        activeDiscordHoldTimeoutJob?.cancel()
        activeDiscordHoldTimeoutJob = null

        if (nextHoldState == null) {
            Timber.tag(DISCORD_SYNC_TAG).d("no active hold state, no timeout job scheduled")
            return
        }

        Timber.tag(DISCORD_SYNC_TAG).d(
            "scheduling hold timeout job state=%s timeoutMs=%d",
            nextHoldState,
            DISCORD_HOLD_TIMEOUT_MS,
        )
        activeDiscordHoldTimeoutJob =
            scope.launch {
                delay(DISCORD_HOLD_TIMEOUT_MS)
                Timber.tag(DISCORD_SYNC_TAG).d(
                    "hold timeout fired state=%s -> enqueue resync",
                    nextHoldState,
                )
                requestDiscordSync(
                    reason = "hold_timeout_check",
                    force = true,
                )
            }
    }

    private fun clearDiscordHoldState() {
        if (activeDiscordHoldState != null) {
            Timber.tag(DISCORD_SYNC_TAG).d("clearing active hold state=%s", activeDiscordHoldState)
        }
        updateActiveDiscordHoldState(null)
    }

    private fun markLastAppliedVisiblePresence(visibleDecision: DiscordPresenceDecision.Visible) {
        lastAppliedVisiblePresence =
            LastAppliedVisiblePresence(
                songId = visibleDecision.songId,
                mode = visibleDecision.mode,
                appliedAtMs = System.currentTimeMillis(),
            )
        Timber.tag(DISCORD_SYNC_TAG).d(
            "marked last applied visible presence songId=%s mode=%s",
            visibleDecision.songId,
            visibleDecision.mode,
        )
    }

    private suspend fun addPendingDiscordRefreshWaiter(waiter: CompletableDeferred<Boolean>) {
        discordRefreshWaitersMutex.withLock {
            pendingDiscordRefreshWaiters += waiter
        }
    }

    private suspend fun takePendingDiscordRefreshWaiters(): List<CompletableDeferred<Boolean>> =
        discordRefreshWaitersMutex.withLock {
            val snapshot = pendingDiscordRefreshWaiters.toList()
            pendingDiscordRefreshWaiters.removeAll(snapshot)
            snapshot
        }

    private suspend fun requeueDiscordRefreshWaiters(waiters: List<CompletableDeferred<Boolean>>) {
        if (waiters.isEmpty()) return
        discordRefreshWaitersMutex.withLock {
            waiters.forEach { waiter ->
                if (!waiter.isCompleted && !waiter.isCancelled) {
                    pendingDiscordRefreshWaiters += waiter
                }
            }
        }
    }

    private fun completeDiscordRefreshWaiters(
        waiters: List<CompletableDeferred<Boolean>>,
        result: Boolean,
    ) {
        waiters.forEach { waiter ->
            if (!waiter.isCompleted && !waiter.isCancelled) {
                waiter.complete(result)
            }
        }
    }

    suspend fun refreshDiscordNow(): Boolean {
        val waiter = CompletableDeferred<Boolean>()
        addPendingDiscordRefreshWaiter(waiter)
        requestDiscordSync(
            reason = "manual_refresh",
            force = true,
        )
        return try {
            withTimeout(15_000L) { waiter.await() }
        } catch (error: CancellationException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun syncDiscordStateInternal(request: DiscordSyncRequest) {
        val refreshWaiters = takePendingDiscordRefreshWaiters()
        try {
            ensureDiscordSyncFresh(request.epoch)

            val enabled = dataStore.get(EnableDiscordRPCKey, true)
            val token = dataStore.get(DiscordTokenKey, "")
            val hasToken = token.isNotBlank()
            val showWhenPaused = dataStore.get(DiscordShowWhenPausedKey, false)
            val (song, isPlaying, playWhenReady, playbackState) =
                withContext(Dispatchers.Main.immediate) {
                    Quadruple(
                        currentPresenceSong(),
                        player.isPlaying,
                        player.playWhenReady,
                        player.playbackState,
                    )
                }

            if (playWhenReady && pausedPresenceGate != PausedPresenceGate.FollowPreference) {
                pausedPresenceGate = PausedPresenceGate.FollowPreference
                Timber.tag(DISCORD_SYNC_TAG).d(
                    "sync epoch=%d reason=%s reset paused gate because playback intent resumed",
                    request.epoch,
                    request.reason,
                )
            }

            val inputs =
                DiscordPresenceInputs(
                    enabled = enabled,
                    hasToken = hasToken,
                    song = song,
                    isPlaying = isPlaying,
                    showWhenPaused = showWhenPaused,
                    pausedPresenceGate = pausedPresenceGate,
                    serviceStopping = discordServiceStopping,
                    playWhenReady = playWhenReady,
                    playbackState = playbackState,
                )
            val holdContext =
                DiscordHoldContext(
                    nowMs = System.currentTimeMillis(),
                    activeHoldState = activeDiscordHoldState,
                    lastAppliedVisiblePresence = lastAppliedVisiblePresence,
                    holdTimeoutMs = DISCORD_HOLD_TIMEOUT_MS,
                )
            val semanticState = derivePlaybackSemanticState(inputs)
            val rawDecision = deriveRawDiscordPresenceDecision(inputs, semanticState)
            val resolution = resolveDiscordPresenceDecision(rawDecision, holdContext)

            val decision = resolution.decision
            ensureDiscordSyncFresh(request.epoch)

            val effectiveForce = request.force || refreshWaiters.isNotEmpty()
            if (!effectiveForce && decision == lastDiscordPresenceDecision) {
                Timber.tag(DISCORD_SYNC_TAG).v(
                    "sync epoch=%d reason=%s unchanged decision=%s",
                    request.epoch,
                    request.reason,
                    decision,
                )
                completeDiscordRefreshWaiters(refreshWaiters, true)
                return
            }

            Timber.tag(DISCORD_SYNC_TAG).d(
                "sync epoch=%d reason=%s force=%s effectiveForce=%s songId=%s playWhenReady=%s playbackState=%d isPlaying=%s semantic=%s raw=%s decision=%s holdState=%s lastAppliedVisible=%s refreshWaiters=%d",
                request.epoch,
                request.reason,
                request.force,
                effectiveForce,
                song?.song?.id,
                playWhenReady,
                playbackState,
                isPlaying,
                semanticState,
                rawDecision,
                decision,
                resolution.nextHoldState,
                lastAppliedVisiblePresence,
                refreshWaiters.size,
            )

            val applied =
                applyDiscordPresenceDecision(
                    request = request,
                    resolution = resolution,
                    token = token,
                    song = song,
                )

            if (applied) {
                lastDiscordPresenceDecision = decision
            }
            if (decision is DiscordPresenceDecision.Hold) {
                requeueDiscordRefreshWaiters(refreshWaiters)
                Timber.tag(DISCORD_SYNC_TAG).d(
                    "refresh waiters requeued because decision is Hold count=%d",
                    refreshWaiters.size,
                )
            } else {
                completeDiscordRefreshWaiters(refreshWaiters, applied)
            }
        } catch (_: StaleDiscordSyncException) {
            requeueDiscordRefreshWaiters(refreshWaiters)
            Timber.tag(DISCORD_SYNC_TAG).d(
                "stale sync aborted epoch=%d reason=%s and refresh waiters requeued=%d",
                request.epoch,
                request.reason,
                refreshWaiters.size,
            )
        } catch (error: CancellationException) {
            completeDiscordRefreshWaiters(refreshWaiters, false)
            throw error
        } catch (error: Exception) {
            Timber.tag(DISCORD_SYNC_TAG).e(error, "syncDiscordStateInternal failed epoch=%d reason=%s", request.epoch, request.reason)
            completeDiscordRefreshWaiters(refreshWaiters, false)
            throw error
        }
    }

    private suspend fun applyDiscordPresenceDecision(
        request: DiscordSyncRequest,
        resolution: DiscordPresenceResolution,
        token: String,
        song: Song?,
    ): Boolean {
        ensureDiscordSyncFresh(request.epoch)

        val decision = resolution.decision
        Timber.tag(DISCORD_SYNC_TAG).d(
            "apply decision epoch=%d decision=%s tokenPresent=%s songId=%s",
            request.epoch,
            decision,
            token.isNotBlank() || !lastPresenceToken.isNullOrBlank(),
            song?.song?.id,
        )
        return when (decision) {
            is DiscordPresenceDecision.Hidden -> {
                clearDiscordHoldState()
                when (decision.reason) {
                    HiddenReason.NoSong,
                    HiddenReason.PausedByPreference,
                    HiddenReason.PausedByNotificationDismiss,
                    HiddenReason.NoStablePlaybackYet,
                    HiddenReason.PlaybackStalled,
                    -> {
                        ensureDiscordSyncFresh(request.epoch)
                        val cleared =
                            DiscordPresenceManager.clearNow(
                                context = this@MusicService,
                                token = token.takeIf { it.isNotBlank() } ?: lastPresenceToken,
                            )
                        if (!cleared) {
                            Timber.tag(DISCORD_SYNC_TAG).d(
                                "clear skipped or failed for hidden reason=%s",
                                decision.reason,
                            )
                        }
                        cleared
                    }

                    HiddenReason.Disabled -> {
                        ensureDiscordSyncFresh(request.epoch)
                        DiscordPresenceManager.stop(clearActivity = false)
                        lastPresenceToken = null
                        true
                    }

                    HiddenReason.ServiceStopping -> {
                        val clearToken = token.takeIf { it.isNotBlank() } ?: lastPresenceToken
                        ensureDiscordSyncFresh(request.epoch)
                        val cleared =
                            DiscordPresenceManager.clearNow(
                                context = this@MusicService,
                                token = clearToken,
                            )
                        if (!cleared) {
                            Timber.tag(DISCORD_SYNC_TAG).d(
                                "terminal clear skipped or failed for hidden reason=%s",
                                decision.reason,
                            )
                        }
                        ensureDiscordSyncFresh(request.epoch)
                        DiscordPresenceManager.stop()
                        lastPresenceToken = null
                        true
                    }

                    HiddenReason.NoToken -> {
                        val clearToken = token.takeIf { it.isNotBlank() } ?: lastPresenceToken
                        ensureDiscordSyncFresh(request.epoch)
                        if (clearToken.isNullOrBlank()) {
                            Timber.tag(DISCORD_SYNC_TAG).v(
                                "no token available for terminal clear; stopping manager only",
                            )
                        } else {
                            val cleared =
                                DiscordPresenceManager.clearNow(
                                    context = this@MusicService,
                                    token = clearToken,
                                )
                            if (!cleared) {
                                Timber.tag(DISCORD_SYNC_TAG).d(
                                    "terminal clear skipped or failed for hidden reason=%s",
                                    decision.reason,
                                )
                            }
                        }
                        ensureDiscordSyncFresh(request.epoch)
                        DiscordPresenceManager.stop()
                        lastPresenceToken = null
                        true
                    }
                }
            }

            is DiscordPresenceDecision.Visible -> {
                clearDiscordHoldState()
                ensureDiscordSyncFresh(request.epoch)
                val snapshot =
                    buildDiscordPresenceSnapshot(
                        song = song,
                        mode = decision.mode,
                    ) ?: run {
                        requestDiscordSync(
                            reason = "playback_changed_before_presence_apply",
                            force = true,
                        )
                        return false
                    }
                ensureDiscordSyncFresh(request.epoch)
                val updated =
                    DiscordPresenceManager.updateNow(
                        context = this@MusicService,
                        token = token,
                        song = snapshot.song,
                        positionMs = snapshot.positionMs,
                        isPaused = snapshot.isPaused,
                        isMusicVideo = currentMediaMetadata.value?.isMusicVideo ?: false,
                    )
                if (!updated) {
                    Timber.tag(DISCORD_SYNC_TAG).d(
                        "visible update failed songId=%s paused=%s",
                        decision.songId,
                        decision.isPaused,
                    )
                    false
                } else {
                    if (token.isNotBlank()) {
                        lastPresenceToken = token
                    }
                    markLastAppliedVisiblePresence(decision)
                    true
                }
            }

            is DiscordPresenceDecision.Hold -> {
                updateActiveDiscordHoldState(resolution.nextHoldState)
                true
            }
        }
    }

    private suspend fun buildDiscordPresenceSnapshot(
        song: Song?,
        mode: PresenceMode,
    ): DiscordPresenceSnapshot? {
        val expectedSong = song ?: return null
        return withContext(Dispatchers.Main.immediate) {
            val currentSong = currentPresenceSong() ?: return@withContext null
            if (currentSong.song.id != expectedSong.song.id) {
                return@withContext null
            }

            val isPaused =
                when {
                    !player.playWhenReady -> true
                    player.isPlaying -> false
                    else -> return@withContext null
                }
            if (isPaused != (mode == PresenceMode.Paused)) {
                return@withContext null
            }

            DiscordPresenceSnapshot(
                song = currentSong,
                positionMs = player.currentPosition,
                isPaused = isPaused,
            )
        }
    }

    private fun cancelRestoredQueueHydration() {
        restoredQueueHydrationGeneration.incrementAndGet()
        restoredQueueBackfillJob?.cancel()
        restoredQueueBackfillJob = null
        isHydratingRestoredQueue = false
    }

    private suspend fun Queue.Status.filterPlaybackContent(
        hideExplicit: Boolean,
        hideVideo: Boolean,
    ): Queue.Status =
        filterExplicit(hideExplicit)
            .filterVideo(hideVideo)
            .filterBlockedArtists(loadBlockedArtistIds())

    private suspend fun List<MediaItem>.filterPlaybackContent(
        hideExplicit: Boolean,
        hideVideo: Boolean,
    ): List<MediaItem> =
        filterExplicit(hideExplicit)
            .filterVideo(hideVideo)
            .filterBlockedArtists(loadBlockedArtistIds())

    private suspend fun loadBlockedArtistIds(): Set<String> =
        withContext(Dispatchers.IO) {
            database.getBlockedArtistIds().toSet()
        }

    private fun removeBlockedArtistItems(updatedBlockedArtistIds: Set<String>) {
        if (updatedBlockedArtistIds.isEmpty() || player.mediaItemCount == 0) return

        removeQueueItems { item -> item.hasBlockedArtist(updatedBlockedArtistIds) }
    }

    private fun removeMusicVideoItems() {
        removeQueueItems { item -> item.metadata?.isMusicVideo == true }
    }

    private fun canSubstituteOfficialAudio(): Boolean =
        playVideoAsOfficialAudio && !togetherSessionState.value.isConnectedToSession

    private fun requestOfficialAudioSubstitution() {
        if (!canSubstituteOfficialAudio()) return
        officialAudioSubstitutionPending = true
        if (officialAudioSubstitutionJob?.isActive == true) return
        officialAudioSubstitutionJob =
            scope.launch {
                while (officialAudioSubstitutionPending) {
                    officialAudioSubstitutionPending = false
                    try {
                        substituteUpcomingOfficialAudio()
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (failure: Exception) {
                        Timber.tag("OfficialAudio").w(failure, "Failed to substitute official audio")
                    }
                }
            }
    }

    private suspend fun substituteUpcomingOfficialAudio() {
        val indices =
            listOf(player.currentMediaItemIndex, player.nextMediaItemIndex)
                .filter { it in 0 until player.mediaItemCount }
                .distinct()
        for (hintIndex in indices) {
            if (!canSubstituteOfficialAudio() || hintIndex !in 0 until player.mediaItemCount) return
            val video = player.getMediaItemAt(hintIndex)
            val substitute = officialAudioFor(video) ?: continue
            val index = findQueueItemIndex(video.mediaId, hintIndex) ?: continue
            if (index == player.currentMediaItemIndex &&
                player.currentPosition > OFFICIAL_AUDIO_CURRENT_ITEM_SWAP_WINDOW_MS
            ) {
                continue
            }
            player.replaceMediaItem(index, substitute)
        }
    }

    private suspend fun officialAudioFor(video: MediaItem): MediaItem? {
        if (!canSubstituteOfficialAudio()) return null
        val metadata = video.metadata?.takeIf { it.isMusicVideo && !it.isPodcast } ?: return null
        if (musicVideoController.keepsVideo(video.mediaId)) return null
        val uri = video.localConfiguration?.uri
        if (video.mediaId.isLocalMediaId() || uri == null || uri.shouldBypassYouTubeResolver()) return null
        if (withContext(Dispatchers.IO) { downloadCache.isFullyCached(video.mediaId) }) return null
        val song =
            (officialAudioResolver.resolve(metadata) as? OfficialAudioResolver.Resolution.Available)?.song
                ?: return null
        if (!canSubstituteOfficialAudio() || musicVideoController.keepsVideo(video.mediaId)) return null
        val token = java.util.UUID.randomUUID().toString()
        officialAudioSources[token] = video
        return song.toMediaItem().withOfficialAudioSourceToken(token)
    }

    private fun replaceCurrentItem(item: MediaItem) {
        val index = player.currentMediaItemIndex
        val durationMs = (item.metadata?.duration ?: 0) * 1000L
        val positionMs = player.currentPosition.takeIf { durationMs <= 0L || it < durationMs - 5_000L } ?: 0L
        player.replaceMediaItem(index, item)
        player.seekTo(index, positionMs)
        player.prepare()
    }

    private fun MediaItem.withOfficialAudioSourceToken(token: String): MediaItem {
        val extras = android.os.Bundle(mediaMetadata.extras ?: android.os.Bundle.EMPTY)
        extras.putString(EXTRA_OFFICIAL_AUDIO_SOURCE_TOKEN, token)
        return buildUpon()
            .setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    private val MediaItem.officialAudioSourceToken: String?
        get() = mediaMetadata.extras?.getString(EXTRA_OFFICIAL_AUDIO_SOURCE_TOKEN)

    private fun findQueueItemIndex(
        mediaId: String,
        hintIndex: Int,
    ): Int? {
        if (hintIndex in 0 until player.mediaItemCount && player.getMediaItemAt(hintIndex).mediaId == mediaId) {
            return hintIndex
        }
        return (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == mediaId }
    }

    private fun restoreOfficialAudioSource(): Boolean {
        if (!restoreOfficialAudioSourceAt(player.currentMediaItemIndex)) return false
        player.prepare()
        return true
    }

    private fun restoreOfficialAudioSourceAt(index: Int): Boolean {
        if (index !in 0 until player.mediaItemCount) return false
        val item = player.getMediaItemAt(index)
        val token = item.officialAudioSourceToken ?: return false
        val video = officialAudioSources.remove(token) ?: return false
        if (video.mediaId == item.mediaId) return false
        officialAudioResolver.markUnavailable(video.mediaId)
        Timber.tag("OfficialAudio").i("Falling back to %s after %s failed to play", video.mediaId, item.mediaId)
        player.replaceMediaItem(index, video)
        return true
    }

    private inline fun removeQueueItems(shouldRemove: (MediaItem) -> Boolean) {
        if (player.mediaItemCount == 0) return

        var blockedRangeEnd = C.INDEX_UNSET
        for (index in player.mediaItemCount - 1 downTo 0) {
            val item = player.getMediaItemAt(index)
            if (shouldRemove(item)) {
                autoAddedMediaIds.remove(item.mediaId)
                if (blockedRangeEnd == C.INDEX_UNSET) {
                    blockedRangeEnd = index + 1
                }
            } else if (blockedRangeEnd != C.INDEX_UNSET) {
                player.removeMediaItems(index + 1, blockedRangeEnd)
                blockedRangeEnd = C.INDEX_UNSET
            }
        }
        if (blockedRangeEnd != C.INDEX_UNSET) {
            player.removeMediaItems(0, blockedRangeEnd)
        }
        if (player.mediaItemCount == 0) {
            cancelInfiniteQueueBootstrap()
            currentQueue = EmptyQueue
            queueTitle = null
        }
    }

    private suspend fun restorePersistentQueue(persistedQueue: PersistQueue) {
        cancelRestoredQueueHydration()
        val hydrationGeneration = restoredQueueHydrationGeneration.incrementAndGet()
        isHydratingRestoredQueue = true

        val itemQueue = persistedQueue.toQueue()
        val continuationQueue = persistedQueue.toContinuationQueue()
        val hideExplicit = dataStore.get(HideExplicitKey, false)
        val hideVideo = dataStore.get(HideVideoKey, false)
        val initialStatus =
            itemQueue
                .getInitialStatus()
                .filterPlaybackContent(hideExplicit, hideVideo)

        withContext(Dispatchers.Main) {
            currentQueue = continuationQueue
            queueTitle = initialStatus.title

            val items = initialStatus.items
            if (items.isEmpty()) {
                if (hydrationGeneration == restoredQueueHydrationGeneration.get()) {
                    isHydratingRestoredQueue = false
                }
                return@withContext
            }

            val fullIndex = initialStatus.mediaItemIndex.coerceIn(0, items.lastIndex)

            // For reasonably sized queues, restore the whole timeline at once so the current track
            // sits at its final index immediately. This keeps the Android Auto Now Playing queue
            // stable (no mid-playback index shift) and lets it anchor on the current track on open.
            if (items.size <= FULL_RESTORE_MAX_ITEMS) {
                player.setMediaItems(
                    items,
                    fullIndex,
                    initialStatus.position,
                )
                player.prepare()
                player.playWhenReady = false
                currentMediaMetadata.value = player.currentMetadata
                updateNotification()

                if (hydrationGeneration == restoredQueueHydrationGeneration.get()) {
                    isHydratingRestoredQueue = false
                    if (dataStore.get(PersistentQueueKey, true) && player.mediaItemCount > 0) {
                        saveQueueToDisk()
                    }
                }
                return@withContext
            }

            val windowStart = (fullIndex - 20).coerceAtLeast(0)
            val windowEnd = (fullIndex + 50).coerceAtMost(items.size)

            val initialChunk = items.subList(windowStart, windowEnd)
            val relativeIndex = (fullIndex - windowStart).coerceIn(0, initialChunk.lastIndex)

            player.setMediaItems(
                initialChunk,
                relativeIndex,
                initialStatus.position,
            )
            player.prepare()
            player.playWhenReady = false
            currentMediaMetadata.value = player.currentMetadata
            updateNotification()

            if (items.size > initialChunk.size) {
                restoredQueueBackfillJob =
                    scope.launch(SilentHandler) {
                        try {
                            delay(2000)
                            if (!isActive || player.mediaItemCount == 0) return@launch
                            if (windowStart > 0) {
                                player.addMediaItems(0, items.subList(0, windowStart))
                            }
                            if (windowEnd < items.size) {
                                player.addMediaItems(items.subList(windowEnd, items.size))
                            }
                        } finally {
                            if (hydrationGeneration == restoredQueueHydrationGeneration.get()) {
                                isHydratingRestoredQueue = false
                                restoredQueueBackfillJob = null
                                if (isActive && dataStore.get(PersistentQueueKey, true) && player.mediaItemCount > 0) {
                                    saveQueueToDisk()
                                }
                            }
                        }
                    }
            } else {
                if (hydrationGeneration == restoredQueueHydrationGeneration.get()) {
                    isHydratingRestoredQueue = false
                }
            }
        }
    }

    private suspend fun restorePersistentPlayerState(
        playerState: PersistPlayerState,
        restoredQueue: Boolean,
    ) {
        withContext(Dispatchers.Main) {
            player.repeatMode = playerState.repeatMode
            player.shuffleModeEnabled = playerState.shuffleModeEnabled
            playerVolume.value = playerState.volume.coerceIn(0f, 1f)

            if (player.mediaItemCount > 0) {
                val index =
                    when {
                        restoredQueue -> {
                            player.currentMediaItemIndex.coerceIn(0, player.mediaItemCount - 1)
                        }

                        playerState.currentMediaItemIndex in 0 until player.mediaItemCount -> {
                            playerState.currentMediaItemIndex
                        }

                        else -> {
                            player.currentMediaItemIndex.coerceIn(0, player.mediaItemCount - 1)
                        }
                    }
                player.seekTo(index, playerState.currentPosition.coerceAtLeast(0L))
            }

            player.playWhenReady = false
            abandonAudioFocus()

            currentMediaMetadata.value = player.currentMetadata.takeIf { player.mediaItemCount > 0 }
            updateNotification()
        }
    }

    private fun ensurePresenceManager() {
        if (currentMediaMetadata.value?.isPodcast == true) {
            requestDiscordSync(reason = "podcast_playback", force = true)
            return
        }
        if (DiscordPresenceManager.isRunning() && lastPresenceToken != null) return

        // Launch in scope to avoid blocking
        scope.launch {
            // Don't start if Discord RPC is disabled in settings
            if (!dataStore.get(EnableDiscordRPCKey, true)) {
                if (DiscordPresenceManager.isRunning()) {
                    Timber.tag("MusicService").d("Discord RPC disabled → stopping presence manager")
                    try {
                        DiscordPresenceManager.stop()
                    } catch (_: Exception) {
                    }
                    lastPresenceToken = null
                }
                return@launch
            }

            val key: String = dataStore.get(DiscordTokenKey, "")
            if (key.isNullOrBlank()) {
                if (DiscordPresenceManager.isRunning()) {
                    Timber.tag("MusicService").d("No Discord OAuth session -> stopping presence manager")
                    try {
                        DiscordPresenceManager.stop()
                    } catch (_: Exception) {
                    }
                    lastPresenceToken = null
                }
                return@launch
            }

            if (DiscordPresenceManager.isRunning() && lastPresenceToken == key) {
                return@launch
            }

            try {
                DiscordPresenceManager.stop()
                DiscordPresenceManager.start(
                    context = this@MusicService,
                    token = key,
                )
                DiscordPresenceManager.setOnTransportInvalidated { reason ->
                    Timber.tag(DISCORD_SYNC_TAG).w(
                        "transport invalidated reason=%s; requesting forced sync",
                        reason,
                    )
                    requestDiscordSync(
                        reason = "transport_invalidated:$reason",
                        force = true,
                    )
                }
                Timber.tag("MusicService").d("Presence manager started")
                lastPresenceToken = key
                requestDiscordSync(
                    reason = "presence_manager_started",
                    force = true,
                )
            } catch (ex: Exception) {
                Timber.tag("MusicService").e(ex, "Failed to start presence manager")
            }
        }
    }

    private fun setupAudioFocusRequest() {
        audioFocusRequest =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    android.media.AudioAttributes
                        .Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                ).setOnAudioFocusChangeListener { focusChange ->
                    handleAudioFocusChange(focusChange)
                }.setAcceptsDelayedFocusGain(true)
                .setWillPauseWhenDucked(true)
                .build()
    }

    private fun onAudioOutputDeviceChanged() {
        if (!::player.isInitialized) return
        val outputSignature = currentAudioOutputDeviceSignature()
        if (outputSignature == lastAudioOutputDeviceSignature) return
        lastAudioOutputDeviceSignature = outputSignature
        audioOutputResolver.refresh()
        bitPerfectOutput.refreshDevice()
        updateAudioBecomingNoisyHandling()
        if (bitPerfectOutput.ownsUsbDisconnectHandling) return
        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
        player.setAudioAttributes(playbackAudioAttributes(), false)
        refreshAudioFocusForActivePlayback()
        audioRouteRecoveryJob?.cancel()
        audioRouteRecoveryJob =
            scope.launch {
                delay(AUDIO_ROUTE_CHANGE_DEBOUNCE_MS)
                recoverAudioRouteAfterDeviceChange()
            }
    }

    private suspend fun recoverAudioRouteAfterDeviceChange() {
        if (!::player.isInitialized) return

        val recoveryGeneration = androidAutoDisconnectGeneration

        rebindAudioEffectsAfterRouteChange()
        if (recoveryGeneration != androidAutoDisconnectGeneration) return

        val shouldResumePlayback =
            player.playWhenReady ||
                wasPlayingBeforeAudioFocusLoss ||
                audioFocusRequestPending
        if (!shouldRebuildPlaybackForAudioRouteChange()) {
            if (bitPerfectOutput.enabled) reselectAudioSinkOutput()
            if (shouldResumePlayback) {
                if (requestAudioFocus()) {
                    player.play()
                    wasPlayingBeforeAudioFocusLoss = false
                } else {
                    wasPlayingBeforeAudioFocusLoss = true
                    pausePreservingPlaybackResume()
                }
            }
            return
        }

        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastAudioRouteRecoveryRealtimeMs < AUDIO_ROUTE_RECOVERY_MIN_INTERVAL_MS) return
        lastAudioRouteRecoveryRealtimeMs = now

        val mediaItemIndex = player.currentMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: return
        val playbackPosition = player.currentPosition.coerceAtLeast(0L)

        Timber.tag("MusicService").i(
            "Recovering audio route after output change at index=$mediaItemIndex position=$playbackPosition resume=$shouldResumePlayback",
        )

        if (shouldResumePlayback && !requestAudioFocus()) {
            wasPlayingBeforeAudioFocusLoss = true
            pausePreservingPlaybackResume()
            return
        }

        player.playWhenReady = false
        player.prepare()
        player.seekTo(mediaItemIndex, playbackPosition)
        delay(AUDIO_ROUTE_RECOVERY_RESUME_DELAY_MS)

        if (recoveryGeneration != androidAutoDisconnectGeneration) return

        if (
            shouldResumePlayback &&
            player.currentMediaItem != null &&
            player.playbackState != Player.STATE_ENDED
        ) {
            if (requestAudioFocus()) {
                player.playWhenReady = true
                wasPlayingBeforeAudioFocusLoss = false
            } else {
                wasPlayingBeforeAudioFocusLoss = true
                pausePreservingPlaybackResume()
            }
        }
    }

    private suspend fun rebindAudioEffectsAfterRouteChange() {
        if (!isAudioEffectSessionOpened) return
        closeAudioEffectSession()
        if (!player.playWhenReady) return
        delay(AUDIO_EFFECT_ROUTE_REBIND_DELAY_MS)
        openAudioEffectSession()
    }

    private fun updateAudioBecomingNoisyHandling() {
        if (!::localPlayer.isInitialized) return
        localPlayer.setHandleAudioBecomingNoisy(!bitPerfectOutput.ownsUsbDisconnectHandling)
    }

    private fun reselectAudioSinkOutput() {
        if (!::localPlayer.isInitialized || localPlayer.currentMediaItem == null) return
        val state = localPlayer.playbackState
        if (state == Player.STATE_IDLE || state == Player.STATE_ENDED) return
        localPlayer.seekTo(localPlayer.currentPosition.coerceAtLeast(0L))
    }

    private fun shouldRebuildPlaybackForAudioRouteChange(): Boolean {
        if (player.currentMediaItem == null) return false
        if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) return false
        return player.playWhenReady || player.playbackState == Player.STATE_BUFFERING
    }

    private fun currentAudioOutputDeviceSignature(): String =
        runCatching {
            audioManager
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .asSequence()
                .filter { it.isSink }
                .sortedWith(
                    compareBy<AudioDeviceInfo>(
                        { it.type },
                        { it.id },
                        { it.productName?.toString().orEmpty() },
                    ),
                ).joinToString(separator = "|") { device ->
                    "${device.type}:${device.id}:${device.productName?.toString().orEmpty()}"
                }
        }.getOrDefault("")

    private fun playbackAudioAttributes(): AudioAttributes =
        AudioAttributes
            .Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setAllowedCapturePolicy(C.ALLOW_CAPTURE_BY_ALL)
            .build()

    private fun calculateEffectivePlayerVolume(
        playerVolume: Float,
        normalizeFactor: Float,
        audioFocusVolumeFactor: Float,
    ): Float {
        val safePlayerVolume = playerVolume.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        val safeNormalizeFactor =
            normalizeFactor.takeIf { it.isFinite() }?.coerceIn(MIN_AUDIO_NORMALIZATION_FACTOR, MAX_AUDIO_NORMALIZATION_FACTOR) ?: 1f
        val safeAudioFocusVolumeFactor =
            audioFocusVolumeFactor.takeIf { it.isFinite() }?.coerceIn(MIN_AUDIO_FOCUS_VOLUME_FACTOR, 1f) ?: 1f
        val safeSleepTimerVolumeFactor = sleepTimerVolumeFactor.value.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        if (recapAudioMuted.value) return 0f
        return (safePlayerVolume * safeNormalizeFactor * safeAudioFocusVolumeFactor * safeSleepTimerVolumeFactor)
            .coerceIn(0f, maxSafeGainFactor)
    }

    fun setRecapMuted(muted: Boolean) {
        val nextMuted = muted && recapAudioQueue === currentQueue && recapQueueActive.value
        if (recapAudioMuted.value == nextMuted) return
        recapAudioMuted.value = nextMuted
        if (::player.isInitialized) applyEffectiveVolumeImmediately()
    }

    fun playRecapQueue(queue: ListQueue): Boolean {
        setRecapMuted(false)
        recapAudioQueue = queue
        playQueue(queue)
        if (currentQueue !== queue) {
            recapAudioQueue = null
            recapQueueActive.value = false
            return false
        }
        recapQueueActive.value = true
        return true
    }

    fun setSleepTimerVolumeFactor(factor: Float) {
        val safeFactor = factor.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        if (sleepTimerVolumeFactor.value == safeFactor) return
        sleepTimerVolumeFactor.value = safeFactor
        if (::player.isInitialized) applyEffectiveVolumeImmediately()
    }

    private fun currentEffectivePlayerVolume(): Float =
        calculateEffectivePlayerVolume(playerVolume.value, normalizeFactor.value, audioFocusVolumeFactor.value)

    private fun currentEffectivePlayerVolumeForMediaId(mediaId: String): Float {
        val targetNormalizeFactor =
            if (audioNormalizationEnabled) {
                audioNormalizationFactorCache[mediaId] ?: 1f
            } else {
                1f
            }
        return calculateEffectivePlayerVolume(playerVolume.value, targetNormalizeFactor, audioFocusVolumeFactor.value)
    }

    private fun updateEffectiveVolume(finalVolume: Float) {
        if (!::player.isInitialized || !shouldRampEffectiveVolume(finalVolume)) {
            applyEffectiveVolumeImmediately(finalVolume)
            return
        }

        val startVolume = player.volume.takeIf { it.isFinite() }?.coerceIn(0f, maxSafeGainFactor) ?: finalVolume
        val targetVolume = finalVolume.coerceIn(0f, maxSafeGainFactor)
        if (abs(targetVolume - startVolume) <= EFFECTIVE_VOLUME_RAMP_MIN_DELTA) {
            applyEffectiveVolumeImmediately(targetVolume)
            return
        }

        effectiveVolumeRampJob?.cancel()
        effectiveVolumeRampJob =
            scope.launch {
                val durationMs =
                    if (targetVolume > startVolume) {
                        EFFECTIVE_VOLUME_RAMP_UP_MS
                    } else {
                        EFFECTIVE_VOLUME_RAMP_DOWN_MS
                    }
                val startedAtMs = android.os.SystemClock.elapsedRealtime()
                while (isActive) {
                    val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedAtMs
                    val progress = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    val easedProgress = progress * progress * (3f - (2f * progress))
                    val interpolatedVolume = startVolume + ((targetVolume - startVolume) * easedProgress)
                    applyEffectiveVolume(interpolatedVolume)
                    if (progress >= 1f) break
                    delay(EFFECTIVE_VOLUME_RAMP_FRAME_MS)
                }
                applyEffectiveVolume(targetVolume)
                effectiveVolumeRampJob = null
            }
    }

    private fun shouldRampEffectiveVolume(finalVolume: Float): Boolean {
        if (isCrossfading || crossfadeHandoffInProgress) return false
        if (!shouldKeepPlaybackAudible()) return false
        if (!finalVolume.isFinite()) return false
        if (player.volume <= STUCK_MUTED_VOLUME_EPSILON) return false
        return true
    }

    private fun applyEffectiveVolumeImmediately(finalVolume: Float = currentEffectivePlayerVolume()) {
        effectiveVolumeRampJob?.cancel()
        effectiveVolumeRampJob = null
        applyEffectiveVolume(finalVolume)
    }

    private fun applyEffectiveVolume(finalVolume: Float = currentEffectivePlayerVolume()) {
        crossfadeBaseVolume = finalVolume
        val incomingPlayer = secondaryCrossfadePlayer
        if (crossfadeHandoffInProgress && incomingPlayer != null) {
            val handoffBaseVolume =
                secondaryCrossfadeTarget?.let { currentEffectivePlayerVolumeForMediaId(it.mediaId) }
                    ?: finalVolume
            crossfadeIncomingBaseVolume = handoffBaseVolume
            applyCrossfadeVolumes(
                crossfadeHandoffProgress,
                handoffBaseVolume,
                handoffBaseVolume,
                incomingPlayer,
                localPlayer,
            )
            return
        }
        if (isCrossfading && incomingPlayer != null) {
            val incomingBaseVolume =
                secondaryCrossfadeTarget?.let { currentEffectivePlayerVolumeForMediaId(it.mediaId) }
                    ?: finalVolume
            crossfadeIncomingBaseVolume = incomingBaseVolume
            applyCrossfadeVolumes(crossfadeProgress, finalVolume, incomingBaseVolume, localPlayer, incomingPlayer)
            return
        }
        if (::player.isInitialized) {
            player.volume = finalVolume
        }
        incomingPlayer?.volume = 0f
    }

    private fun ensureAudiblePlaybackVolume(reason: String) {
        if (!::player.isInitialized) return
        if (isCrossfading || crossfadeHandoffInProgress) return
        if (!shouldKeepPlaybackAudible()) return
        if (playerVolume.value <= 0f) return

        val expectedVolume = currentEffectivePlayerVolume()
        if (expectedVolume <= MIN_AUDIBLE_EFFECTIVE_VOLUME) return
        if (player.volume > STUCK_MUTED_VOLUME_EPSILON) return

        Timber.tag(TAG).w(
            "Restoring muted primary player volume during active playback: reason=%s expected=%s actual=%s",
            reason,
            expectedVolume,
            player.volume,
        )
        applyEffectiveVolumeImmediately(expectedVolume)
    }

    private fun updateAudiblePlaybackRecovery() {
        if (!::player.isInitialized || !shouldKeepPlaybackAudible()) {
            audiblePlaybackRecoveryJob?.cancel()
            audiblePlaybackRecoveryJob = null
            return
        }

        if (audiblePlaybackRecoveryJob?.isActive == true) return
        audiblePlaybackRecoveryJob =
            scope.launch {
                while (isActive && shouldKeepPlaybackAudible()) {
                    ensureAudiblePlaybackVolume("watchdog")
                    delay(AUDIBLE_PLAYBACK_VOLUME_CHECK_MS)
                }
                audiblePlaybackRecoveryJob = null
            }
    }

    private fun applyCrossfadeVolumes(
        progress: Float,
        outgoingBaseVolume: Float,
        incomingBaseVolume: Float,
        outgoingPlayer: ExoPlayer,
        incomingPlayer: ExoPlayer,
    ) {
        val gains = equalPowerGains(progress)
        outgoingPlayer.volume = (outgoingBaseVolume * gains.outgoing).coerceIn(0f, maxSafeGainFactor)
        incomingPlayer.volume = (incomingBaseVolume * gains.incoming).coerceIn(0f, maxSafeGainFactor)
    }

    fun pauseFromSleepTimer() {
        player.pause()
        localPlayer.pause()
        sleepTimer.clear()
        crossfadeTriggerJob?.cancel()
        crossfadeTriggerJob = null
        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true, resumeEndOfItemPause = false)
        releaseSecondaryCrossfadePlayer()
        player.pause()
        player.playWhenReady = false
        localPlayer.pause()
        localPlayer.playWhenReady = false
    }

    private fun scheduleCrossfade() {
        if (!::player.isInitialized) return
        crossfadeTriggerJob?.cancel()
        crossfadeTriggerJob = null

        if (player.currentMetadata?.isPodcast == true) {
            localPlayer.pauseAtEndOfMediaItems = false
            releaseSecondaryCrossfadePlayer()
            return
        }

        if (isCrossfading) return
        if (!player.playWhenReady || sleepTimer.pauseWhenSongEnd) {
            localPlayer.pauseAtEndOfMediaItems = false
            releaseSecondaryCrossfadePlayer()
            return
        }

        val currentMediaId = player.currentMediaItem?.mediaId ?: return
        if (crossfadeSuppressedMediaId == currentMediaId) {
            localPlayer.pauseAtEndOfMediaItems = false
            releaseSecondaryCrossfadePlayer()
            return
        }
        if (crossfadeSuppressedMediaId != null) {
            crossfadeSuppressedMediaId = null
        }

        val target = resolveCrossfadeTarget()
        val duration = player.duration
        val effectiveDuration = effectiveCrossfadeDuration(duration)
        if (target == null || effectiveDuration == null) {
            localPlayer.pauseAtEndOfMediaItems = false
            releaseSecondaryCrossfadePlayer()
            return
        }

        val currentIndex = player.currentMediaItemIndex

        crossfadeTriggerJob =
            scope.launch {
                var hasPreparedSecondaryPlayer = false
                while (isActive) {
                    if (!crossfadeEnabled || isCrossfading) return@launch
                    if (player.currentMediaItem?.mediaId != currentMediaId || player.currentMediaItemIndex != currentIndex) {
                        return@launch
                    }
                    if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                        return@launch
                    }
                    if (sleepTimer.pauseWhenSongEnd) {
                        localPlayer.pauseAtEndOfMediaItems = false
                        releaseSecondaryCrossfadePlayer()
                        return@launch
                    }

                    // The duration is read on every pass instead of once when the song became ready.
                    // It can still change afterwards (a length first estimated, then corrected), and
                    // a stale, shorter value started the fade, and so the next song, before the
                    // current one had ended.
                    val liveDuration = player.duration
                    val liveEffectiveDuration = effectiveCrossfadeDuration(liveDuration)
                    if (liveEffectiveDuration == null) {
                        delay(1_000L)
                        continue
                    }
                    val triggerAt = liveDuration - liveEffectiveDuration - CROSSFADE_END_GUARD_MS

                    val remainingToTrigger = triggerAt - player.currentPosition
                    if (!hasPreparedSecondaryPlayer && remainingToTrigger <= CROSSFADE_PREPARE_AHEAD_MS) {
                        prepareSecondaryCrossfadePlayer(target)
                        hasPreparedSecondaryPlayer = true
                    }
                    if (remainingToTrigger <= 0L) {
                        val adjustedDuration =
                            (liveDuration - player.currentPosition - CROSSFADE_END_GUARD_MS)
                                .coerceAtMost(liveEffectiveDuration)
                        if (adjustedDuration >= MIN_CROSSFADE_DURATION_MS) {
                            startCrossfade(target, adjustedDuration)
                        }
                        return@launch
                    }

                    val sleepMs =
                        when {
                            remainingToTrigger > 5_000L -> 1_000L
                            remainingToTrigger > 1_000L -> 250L
                            else -> 50L
                        }.coerceAtMost(remainingToTrigger).coerceAtLeast(1L)
                    delay(sleepMs)
                }
            }
    }

    private fun resolveCrossfadeTarget(): CrossfadeTarget? {
        if (!crossfadeEnabled || crossfadeDurationMs <= 0L) return null
        if (bitPerfectOutput.dacClaimed.value || bitPerfectOutput.status.value.active) return null
        if (player.mediaItemCount == 0 || player.currentTimeline.isEmpty) return null
        if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) return null

        val currentIndex = player.currentMediaItemIndex
        if (currentIndex !in 0 until player.mediaItemCount) return null

        val repeatCurrent = player.repeatMode == REPEAT_MODE_ONE
        val targetIndex = if (repeatCurrent) currentIndex else player.nextMediaItemIndex
        if (targetIndex == C.INDEX_UNSET || targetIndex !in 0 until player.mediaItemCount) return null
        if (!repeatCurrent && targetIndex == currentIndex) return null

        val currentItem = player.getMediaItemAt(currentIndex)
        val targetItem = player.getMediaItemAt(targetIndex)
        if (currentItem.metadata?.isPodcast == true || targetItem.metadata?.isPodcast == true) return null
        if (!repeatCurrent && crossfadeGapless && isGaplessAlbumTransition(currentItem, targetItem)) return null

        return CrossfadeTarget(
            index = targetIndex,
            mediaId = targetItem.mediaId,
        )
    }

    private fun effectiveCrossfadeDuration(duration: Long): Long? {
        if (duration == C.TIME_UNSET || duration <= 0L) return null
        val maxDuration = duration - CROSSFADE_END_GUARD_MS
        if (maxDuration < MIN_CROSSFADE_DURATION_MS) return null
        return crossfadeDurationMs
            .coerceAtLeast(MIN_CROSSFADE_DURATION_MS)
            .coerceAtMost(maxDuration)
    }

    private fun isGaplessAlbumTransition(
        currentItem: MediaItem,
        targetItem: MediaItem,
    ): Boolean {
        val currentAlbum =
            currentItem.metadata
                ?.album
                ?.id
                ?.takeIf { it.isNotBlank() }
                ?: currentItem.metadata
                    ?.album
                    ?.title
                    ?.takeIf { it.isNotBlank() }
                ?: currentItem.mediaMetadata.albumTitle
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
        val targetAlbum =
            targetItem.metadata
                ?.album
                ?.id
                ?.takeIf { it.isNotBlank() }
                ?: targetItem.metadata
                    ?.album
                    ?.title
                    ?.takeIf { it.isNotBlank() }
                ?: targetItem.mediaMetadata.albumTitle
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
        return currentAlbum != null && currentAlbum == targetAlbum
    }

    private fun prepareSecondaryCrossfadePlayer(target: CrossfadeTarget): ExoPlayer? {
        val existingPlayer = secondaryCrossfadePlayer
        if (existingPlayer != null && secondaryCrossfadeTarget == target) {
            return existingPlayer
        }

        releaseSecondaryCrossfadePlayer()

        val targetItem =
            runCatching { player.getMediaItemAt(target.index) }
                .getOrNull()
                ?.takeIf { it.mediaId == target.mediaId }
                ?: return null

        return runCatching {
            createSecondaryCrossfadePlayer().also { secondaryPlayer ->
                secondaryCrossfadePlayer = secondaryPlayer
                secondaryCrossfadeTarget = target
                secondaryPlayer.setMediaItem(targetItem)
                secondaryPlayer.playbackParameters = player.playbackParameters
                secondaryPlayer.volume = 0f
                secondaryPlayer.prepare()
            }
        }.onFailure { error ->
            Timber.tag(TAG).w(error, "Failed to prepare crossfade player")
            releaseSecondaryCrossfadePlayer()
        }.getOrNull()
    }

    private fun createSecondaryCrossfadePlayer(): ExoPlayer =
        ExoPlayer
            .Builder(this)
            .setMediaSourceFactory(createMediaSourceFactory())
            .setRenderersFactory(createRenderersFactory())
            .setLoadControl(createCrossfadeLoadControl())
            .setTrackSelector(DefaultTrackSelector(this, SafeTrackSelectionFactory()))
            .setHandleAudioBecomingNoisy(false)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(playbackAudioAttributes(), false)
            .setSeekBackIncrementMs(5000)
            .setSeekForwardIncrementMs(5000)
            .build()
            .apply {
                addListener(secondaryCrossfadeListener)
                setOffloadEnabled(false)
                skipSilenceEnabled = localPlayer.skipSilenceEnabled
            }

    private fun startCrossfade(
        target: CrossfadeTarget,
        durationMs: Long,
    ) {
        if (isCrossfading || !crossfadeEnabled) return

        val incomingPlayer = prepareSecondaryCrossfadePlayer(target) ?: return
        val outgoingMediaId = player.currentMediaItem?.mediaId ?: return

        crossfadeTriggerJob?.cancel()
        crossfadeTriggerJob = null
        crossfadeJob?.cancel()
        crossfadeJob =
            scope.launch {
                isCrossfading = true
                crossfadeProgress = 0f
                crossfadeBaseVolume = currentEffectivePlayerVolume()
                crossfadeIncomingBaseVolume = currentEffectivePlayerVolumeForMediaId(target.mediaId)
                crossfadePlaybackRequested = player.playWhenReady

                try {
                    val requiredBufferedMs = requiredCrossfadeStartBufferMs(durationMs)
                    if (!awaitCrossfadePlayerReady(incomingPlayer, CROSSFADE_READY_TIMEOUT_MS, requiredBufferedMs)) {
                        abortCrossfadeAndResumePrimary("secondary_player_not_ready")
                        return@launch
                    }

                    val hasMovedToAnotherMediaItem = player.currentMediaItem?.mediaId != outgoingMediaId
                    if (!crossfadePlaybackRequested) {
                        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
                        return@launch
                    }
                    if (hasMovedToAnotherMediaItem) {
                        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
                        scheduleCrossfade()
                        return@launch
                    }
                    if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                        abortCrossfadeAndResumePrimary("primary_ended_before_crossfade_start")
                        return@launch
                    }

                    val currentDuration = player.duration
                    val remainingDurationMs =
                        (
                            if (currentDuration != C.TIME_UNSET) {
                                (currentDuration - player.currentPosition).coerceAtLeast(0L)
                            } else {
                                durationMs
                            }
                        ).coerceAtMost(durationMs)
                    if (remainingDurationMs < MIN_CROSSFADE_DURATION_MS) {
                        abortCrossfadeAndResumePrimary("secondary_player_ready_too_late")
                        return@launch
                    }

                    localPlayer.pauseAtEndOfMediaItems = true

                    incomingPlayer.playbackParameters = player.playbackParameters
                    incomingPlayer.playWhenReady = crossfadePlaybackRequested
                    if (crossfadePlaybackRequested) {
                        incomingPlayer.play()
                    }

                    var elapsedMs = 0L
                    var lastTickMs = android.os.SystemClock.elapsedRealtime()
                    while (isActive && elapsedMs < remainingDurationMs) {
                        if (player.currentMediaItem?.mediaId != outgoingMediaId) {
                            cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
                            scheduleCrossfade()
                            return@launch
                        }

                        val nowMs = android.os.SystemClock.elapsedRealtime()
                        if (crossfadePlaybackRequested) {
                            incomingPlayer.playWhenReady = true
                            elapsedMs = (elapsedMs + (nowMs - lastTickMs)).coerceAtMost(remainingDurationMs)
                            crossfadeProgress =
                                (elapsedMs.toFloat() / remainingDurationMs.toFloat()).coerceIn(0f, 1f)
                            applyCrossfadeVolumes(
                                crossfadeProgress,
                                crossfadeBaseVolume,
                                crossfadeIncomingBaseVolume,
                                localPlayer,
                                incomingPlayer,
                            )
                        } else {
                            incomingPlayer.pause()
                        }
                        lastTickMs = nowMs
                        delay(CROSSFADE_FRAME_MS)
                    }

                    finishCrossfade(target, incomingPlayer)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Timber.tag(TAG).w(error, "Crossfade failed")
                    abortCrossfadeAndResumePrimary("crossfade_exception")
                }
            }
    }

    private suspend fun awaitCrossfadePlayerReady(
        crossfadePlayer: ExoPlayer,
        timeoutMs: Long,
        minimumBufferedMs: Long,
    ): Boolean {
        val deadlineMs = android.os.SystemClock.elapsedRealtime() + timeoutMs
        while (kotlinx.coroutines.currentCoroutineContext().isActive && android.os.SystemClock.elapsedRealtime() < deadlineMs) {
            when (crossfadePlayer.playbackState) {
                Player.STATE_READY -> {
                    if (hasBufferedForSmoothStart(crossfadePlayer, minimumBufferedMs)) {
                        return true
                    }
                }

                Player.STATE_IDLE -> {
                    crossfadePlayer.prepare()
                }

                Player.STATE_ENDED -> {
                    return false
                }
            }
            delay(50L)
        }
        return crossfadePlayer.playbackState == Player.STATE_READY &&
            hasBufferedForSmoothStart(crossfadePlayer, minimumBufferedMs)
    }

    private suspend fun finishCrossfade(
        target: CrossfadeTarget,
        incomingPlayer: ExoPlayer,
    ) {
        val targetIndex = resolveCrossfadeTargetIndex(target)
        if (targetIndex == C.INDEX_UNSET) {
            cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
            return
        }

        val incomingPosition = incomingPlayer.currentPosition.coerceAtLeast(0L)
        val shouldContinuePlayback = crossfadePlaybackRequested
        // A crossfade into the same item is the "repeat one" replay. It is a seek within the same
        // item, so no MEDIA_ITEM_TRANSITION_REASON_REPEAT is emitted for it.
        val isSingleRepeatHandoff = player.currentMediaItemIndex == targetIndex

        var handoffCompleted = false
        try {
            crossfadeHandoffInProgress = true
            crossfadeHandoffProgress = 0f
            localPlayer.pauseAtEndOfMediaItems = false
            player.volume = 0f
            player.seekTo(targetIndex, incomingPosition)
            player.playWhenReady = shouldContinuePlayback
            if (shouldContinuePlayback) {
                if (!awaitPrimaryCrossfadeHandoffReady(incomingPlayer)) {
                    abortCrossfadeAndResumePrimary("primary_handoff_not_ready")
                    handoffCompleted = true
                    return
                }

                val primaryPosition = player.currentPosition.coerceAtLeast(0L)
                val secondaryPosition = incomingPlayer.currentPosition.coerceAtLeast(0L)
                if (needsCorrectiveCrossfadeSeek(
                        primaryPositionMs = primaryPosition,
                        secondaryPositionMs = secondaryPosition,
                        maximumDriftMs = CROSSFADE_HANDOFF_MAX_DRIFT_MS,
                    )
                ) {
                    player.seekTo(targetIndex, secondaryPosition)
                }

                if (!performCrossfadeHandoff(targetIndex, incomingPlayer)) {
                    if (crossfadePlaybackRequested && player.currentMediaItemIndex == targetIndex) {
                        abortCrossfadeAndResumePrimary("primary_handoff_failed")
                    } else {
                        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
                    }
                    handoffCompleted = true
                    return
                }
            } else {
                incomingPlayer.pause()
            }
            currentMediaMetadata.value = player.getMediaItemAt(targetIndex).metadata
            handoffCompleted = true
            if (isSingleRepeatHandoff) {
                consumeSingleRepeat()
                sleepTimer.countFinishedSong()
            }
        } finally {
            if (!handoffCompleted) {
                crossfadeHandoffInProgress = false
                crossfadeHandoffProgress = 0f
                isCrossfading = false
                crossfadeProgress = 0f
                crossfadePlaybackRequested = false
                releaseSecondaryCrossfadePlayer()
                applyEffectiveVolumeImmediately()
            }
        }

        isCrossfading = false
        crossfadeHandoffInProgress = false
        crossfadeHandoffProgress = 0f
        crossfadeProgress = 0f
        crossfadeIncomingBaseVolume = 1f
        crossfadePlaybackRequested = false
        releaseSecondaryCrossfadePlayer()
        applyEffectiveVolumeImmediately()
        updateAudiblePlaybackRecovery()
        scheduleCrossfade()
    }

    private suspend fun awaitPrimaryCrossfadeHandoffReady(incomingPlayer: ExoPlayer): Boolean {
        val deadlineMs = android.os.SystemClock.elapsedRealtime() + CROSSFADE_HANDOFF_READY_TIMEOUT_MS
        while (kotlinx.coroutines.currentCoroutineContext().isActive && android.os.SystemClock.elapsedRealtime() < deadlineMs) {
            if (player.playbackState == Player.STATE_READY && canHandoffWithoutRebuffer(incomingPlayer)) {
                return true
            }
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                return false
            }
            delay(25L)
        }
        return player.playbackState == Player.STATE_READY && canHandoffWithoutRebuffer(incomingPlayer)
    }

    private suspend fun awaitPrimaryPositionAdvance(
        targetIndex: Int,
        positionAfterSeekMs: Long,
    ): Boolean {
        val deadlineMs = android.os.SystemClock.elapsedRealtime() + CROSSFADE_HANDOFF_READY_TIMEOUT_MS
        while (kotlinx.coroutines.currentCoroutineContext().isActive && android.os.SystemClock.elapsedRealtime() < deadlineMs) {
            if (!crossfadePlaybackRequested || !player.playWhenReady) return false
            if (player.currentMediaItemIndex != targetIndex) return false
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) return false
            if (player.playbackState == Player.STATE_READY &&
                player.isPlaying &&
                hasPlaybackPositionAdvanced(positionAfterSeekMs, player.currentPosition)
            ) {
                return true
            }
            delay(CROSSFADE_HANDOFF_POLL_MS)
        }
        return player.currentMediaItemIndex == targetIndex &&
            player.playbackState == Player.STATE_READY &&
            player.isPlaying &&
            hasPlaybackPositionAdvanced(positionAfterSeekMs, player.currentPosition)
    }

    private suspend fun performCrossfadeHandoff(
        targetIndex: Int,
        incomingPlayer: ExoPlayer,
    ): Boolean {
        var startedAtMs = android.os.SystemClock.elapsedRealtime()
        var lastConfirmedPrimaryPositionMs = player.currentPosition.coerceAtLeast(0L)
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            if (!crossfadePlaybackRequested || !player.playWhenReady) {
                incomingPlayer.pause()
                return false
            }
            if (player.currentMediaItemIndex != targetIndex) return false
            if (player.playbackState != Player.STATE_READY || !player.isPlaying) {
                crossfadeHandoffProgress = 0f
                applyEffectiveVolume()
                if (!awaitPrimaryPositionAdvance(targetIndex, lastConfirmedPrimaryPositionMs)) return false
                lastConfirmedPrimaryPositionMs = player.currentPosition.coerceAtLeast(0L)
                startedAtMs = android.os.SystemClock.elapsedRealtime()
                continue
            }

            val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedAtMs
            crossfadeHandoffProgress =
                (elapsedMs.toFloat() / CROSSFADE_HANDOFF_DURATION_MS.toFloat()).coerceIn(0f, 1f)
            val handoffBaseVolume =
                secondaryCrossfadeTarget?.let { currentEffectivePlayerVolumeForMediaId(it.mediaId) }
                    ?: crossfadeIncomingBaseVolume
            applyCrossfadeVolumes(
                crossfadeHandoffProgress,
                handoffBaseVolume,
                handoffBaseVolume,
                incomingPlayer,
                localPlayer,
            )
            if (crossfadeHandoffProgress >= 1f) return true
            delay(CROSSFADE_HANDOFF_FRAME_MS)
        }
        return false
    }

    private fun canHandoffWithoutRebuffer(incomingPlayer: ExoPlayer): Boolean {
        if (player.currentMediaItem
                ?.localConfiguration
                ?.uri
                ?.shouldBypassPlayerCache() == true
        ) {
            return true
        }
        if (hasBufferedForSmoothStart(localPlayer, CROSSFADE_HANDOFF_BUFFER_MS)) {
            val bufferedPosition = localPlayer.bufferedPosition
            val incomingPosition = incomingPlayer.currentPosition.coerceAtLeast(0L)
            return bufferedPosition == C.TIME_UNSET ||
                incomingPosition + CROSSFADE_HANDOFF_SEEK_GUARD_MS <= bufferedPosition
        }
        return false
    }

    private fun requiredCrossfadeStartBufferMs(durationMs: Long): Long =
        (durationMs + CROSSFADE_HANDOFF_BUFFER_MS)
            .coerceAtLeast(CROSSFADE_MIN_BUFFER_BEFORE_START_MS)
            .coerceAtMost(CROSSFADE_MAX_BUFFER_BEFORE_START_MS)

    private fun hasBufferedForSmoothStart(
        targetPlayer: ExoPlayer,
        minimumBufferedMs: Long,
    ): Boolean {
        if (minimumBufferedMs <= 0L) return true
        if (targetPlayer.currentMediaItem
                ?.localConfiguration
                ?.uri
                ?.shouldBypassPlayerCache() == true
        ) {
            return true
        }

        val duration = targetPlayer.duration
        val currentPosition = targetPlayer.currentPosition.coerceAtLeast(0L)
        val remainingDuration =
            if (duration != C.TIME_UNSET && duration > currentPosition) {
                duration - currentPosition
            } else {
                Long.MAX_VALUE
            }
        val requiredBufferedMs = minimumBufferedMs.coerceAtMost(remainingDuration)
        if (requiredBufferedMs <= 0L) return true

        val bufferedDuration = targetPlayer.totalBufferedDuration.coerceAtLeast(0L)
        if (bufferedDuration >= requiredBufferedMs) return true

        return duration != C.TIME_UNSET &&
            targetPlayer.bufferedPosition >= duration - CROSSFADE_END_GUARD_MS
    }

    private fun resolveCrossfadeTargetIndex(target: CrossfadeTarget): Int {
        if (target.index in 0 until player.mediaItemCount &&
            player.getMediaItemAt(target.index).mediaId == target.mediaId
        ) {
            return target.index
        }

        for (index in 0 until player.mediaItemCount) {
            if (player.getMediaItemAt(index).mediaId == target.mediaId) {
                return index
            }
        }
        return C.INDEX_UNSET
    }

    /**
     * @param resumeEndOfItemPause resume the song when the crossfade being cancelled had already
     *   paused it at the end of the outgoing song. Callers that stop or replace playback anyway pass
     *   `false`; for every other caller the cancelled crossfade was the only thing meant to resume it.
     */
    private fun cancelCrossfade(
        resetVolume: Boolean,
        resetPauseAtEnd: Boolean,
        resumeEndOfItemPause: Boolean = true,
    ) {
        val wasCrossfadePlaying =
            (isCrossfading || crossfadeHandoffInProgress) && crossfadePlaybackRequested
        crossfadeTriggerJob?.cancel()
        crossfadeTriggerJob = null
        crossfadeJob?.cancel()
        crossfadeJob = null
        isCrossfading = false
        crossfadeHandoffInProgress = false
        crossfadeHandoffProgress = 0f
        crossfadeProgress = 0f
        crossfadeIncomingBaseVolume = 1f
        crossfadePlaybackRequested = false
        if (::player.isInitialized && resetPauseAtEnd) {
            localPlayer.pauseAtEndOfMediaItems = false
        }
        releaseSecondaryCrossfadePlayer()
        if (resetVolume && ::player.isInitialized) {
            applyEffectiveVolumeImmediately()
        }
        if (resumeEndOfItemPause && wasCrossfadePlaying) {
            resumeIfPausedAtCrossfadeEnd("crossfade_cancelled")
        }
    }

    /**
     * Resumes a song that is paused only because a crossfade asked ExoPlayer to stop at the end of
     * the outgoing song ([ExoPlayer.setPauseAtEndOfMediaItems]) and then never took over: it was
     * cancelled (an audio route change, a seek, a queue change), or its own resume was swallowed
     * because ExoPlayer had paused on the playback thread before the app thread learned of it.
     * Nothing else in the app pauses with [Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM].
     *
     * Left alone, the queue stopped at a song change with the screen locked, and once Media3's
     * foreground timeout ran out the system stopped the service and the app looked closed.
     */
    private fun resumeIfPausedAtCrossfadeEnd(source: String) {
        if (!::player.isInitialized || !::sleepTimer.isInitialized) return
        if (player.playWhenReady) return
        if (lastPlayWhenReadyChangeReason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) return
        if (isCrossfading || crossfadeHandoffInProgress) return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val duration = player.duration
        val atEndOfItem =
            player.playbackState == Player.STATE_ENDED ||
                (duration != C.TIME_UNSET && duration > 0L && player.currentPosition >= duration - CROSSFADE_END_GUARD_MS)
        // "Pause at the end of the song" from the sleep timer is a pause the user asked for.
        if (atEndOfItem && sleepTimer.pauseWhenSongEnd) return
        val nextIndex = player.nextMediaItemIndex
        // The last song of the queue ends here like it would without a crossfade.
        if (atEndOfItem && nextIndex == C.INDEX_UNSET) return

        // Logged as an error so it reaches the error log archive: it marks a crossfade path that
        // failed to hand over, which is otherwise invisible.
        Timber.tag(TAG).e(
            "Playback paused itself at the end of %s after a crossfade (%s); resuming%s",
            mediaId,
            source,
            if (atEndOfItem) " with the next song" else "",
        )
        if (atEndOfItem) {
            sleepTimer.countFinishedSong()
            player.seekTo(nextIndex, 0L)
        }
        player.play()
    }

    private fun abortCrossfadeAndResumePrimary(reason: String) {
        if (!::player.isInitialized) return

        val currentMediaId = player.currentMediaItem?.mediaId
        val targetIndex = secondaryCrossfadeTarget?.let(::resolveCrossfadeTargetIndex) ?: C.INDEX_UNSET
        val shouldResumePlayback = crossfadePlaybackRequested || player.playWhenReady
        val primaryAtEnd =
            player.playbackState == Player.STATE_ENDED ||
                (player.duration != C.TIME_UNSET && player.currentPosition >= player.duration)

        crossfadeSuppressedMediaId = currentMediaId

        Timber.tag(TAG).w("Falling back to primary playback after crossfade failure: reason=%s", reason)
        // Resumes below on its own, moving to the next song when the outgoing one already ended.
        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true, resumeEndOfItemPause = false)

        if (!shouldResumePlayback || player.currentMediaItem == null) return

        if (primaryAtEnd && targetIndex != C.INDEX_UNSET) {
            sleepTimer.countFinishedSong()
            player.seekTo(targetIndex, 0L)
        }
        player.play()
    }

    private fun releaseSecondaryCrossfadePlayer() {
        val playerToRelease = secondaryCrossfadePlayer ?: return
        secondaryCrossfadePlayer = null
        secondaryCrossfadeTarget = null
        runCatching { playerToRelease.removeListener(secondaryCrossfadeListener) }
        runCatching { playerToRelease.stop() }
        runCatching { playerToRelease.clearMediaItems() }
        runCatching { playerToRelease.release() }
    }

    private fun calculateAudioNormalizationFactor(
        format: FormatEntity?,
        normalizeAudio: Boolean,
    ): Float {
        Timber.tag("AudioNormalization").d("Audio normalization enabled: $normalizeAudio")
        Timber
            .tag(
                "AudioNormalization",
            ).d("Format loudnessDb: ${format?.loudnessDb}, perceptualLoudnessDb: ${format?.perceptualLoudnessDb}")

        if (!normalizeAudio) {
            Timber.tag("AudioNormalization").d("Normalization disabled - using factor 1.0")
            return 1f
        }

        val loudnessDb = format?.normalizationLoudnessDb()
        if (loudnessDb == null || !loudnessDb.isFinite()) {
            Timber.tag("AudioNormalization").w("Normalization enabled but no valid loudness data available - no normalization applied")
            return 1f
        }

        val rawFactor = 10f.pow(-loudnessDb / 20)
        val factor =
            if (rawFactor.isFinite()) {
                rawFactor.coerceIn(MIN_AUDIO_NORMALIZATION_FACTOR, MAX_AUDIO_NORMALIZATION_FACTOR)
            } else {
                1f
            }

        if (factor != rawFactor) {
            Timber.tag("AudioNormalization").d("Normalization factor clamped from $rawFactor to $factor")
        }
        Timber.tag("AudioNormalization").i("Applying normalization factor: $factor")
        return factor
    }

    private fun resolveAudioNormalizationFactor(
        mediaId: String?,
        format: FormatEntity?,
        normalizeAudio: Boolean,
    ): Float {
        val currentMediaId = mediaId?.takeIf { it.isNotBlank() } ?: return 1f
        if (!normalizeAudio) {
            return 1f
        }

        if (format?.id == currentMediaId) {
            val factor = calculateAudioNormalizationFactor(format, normalizeAudio = true)
            audioNormalizationFactorCache[currentMediaId] = factor
            return factor
        }

        return audioNormalizationFactorCache[currentMediaId] ?: 1f
    }

    private fun FormatEntity.normalizationLoudnessDb(): Float? =
        sequenceOf(perceptualLoudnessDb, loudnessDb)
            .mapNotNull { it?.toFloat() }
            .firstOrNull { it.isFinite() }

    private fun shouldKeepPlaybackAudible(): Boolean {
        if (!::player.isInitialized) return false
        if (player.currentMediaItem == null || !player.playWhenReady) return false
        return player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
    }

    private fun restoreAudioFocusVolume() {
        audioFocusVolumeFactor.value = 1f
        hasAudioFocus = true
        lastAudioFocusState = AudioManager.AUDIOFOCUS_GAIN
    }

    private fun pauseForAudioFocusLoss(resumeWhenFocusReturns: Boolean) {
        audioFocusVolumeFactor.value = 1f
        wasPlayingBeforeAudioFocusLoss =
            resumeWhenFocusReturns && (player.playWhenReady || wasPlayingBeforeAudioFocusLoss)
        pausePreservingPlaybackResume()
    }

    private fun pausePreservingPlaybackResume() {
        preservingPlaybackResume = true
        try {
            if (player.playWhenReady) player.pause()
        } finally {
            preservingPlaybackResume = false
        }
    }

    private fun cancelPendingPlaybackResumes() {
        wasPlayingBeforeAudioFocusLoss = false
        resumeAfterPhoneCall = false
        callResumeJob?.cancel()
        callResumeJob = null
        if (audioFocusRequestPending) {
            abandonAudioFocus()
        }
    }

    private fun pauseForPhoneCall() {
        resumeAfterPhoneCall = resumeAfterCallEnabled && (player.playWhenReady || resumeAfterPhoneCall)
        pauseForAudioFocusLoss(resumeWhenFocusReturns = false)
        if (!resumeAfterPhoneCall || callResumeJob?.isActive == true) return
        callResumeJob = scope.launch {
            while (resumeAfterPhoneCall) {
                delay(500L)
                if (isInPhoneCall()) continue
                if (requestAudioFocus()) {
                    resumeAfterPhoneCall = false
                    player.play()
                    break
                }
            }
        }
    }

    /**
     * Pauses playback that is still running once a call is known. The focus loss can arrive before the
     * call state does, in which case Level 1 takes it for another app's and keeps playing.
     */
    private fun pauseIfPlayingDuringCall() {
        if (!::player.isInitialized || !player.playWhenReady) return
        if (audioFocusLevel < AudioFocusBehavior.LEVEL_1.ordinal || !isInPhoneCall()) return
        keepingPlaybackWithoutAudioFocus = false
        pauseForPhoneCall()
    }

    private fun refreshAudioFocusForActivePlayback() {
        if (!::player.isInitialized || !player.playWhenReady) return
        // A grant on the previous route may not have opened Android Auto's media channel.
        // Leave transient losses and delayed requests alone so we do not steal focus.
        if (!hasAudioFocus || lastAudioFocusState != AudioManager.AUDIOFOCUS_GAIN) return
        abandonAudioFocus()
        ensureAudioFocusForActivePlayback()
    }

    private fun handleAndroidAutoConnected() {
        // Invalidate every focus grant issued before this car connection so the next
        // requestAudioFocus() call performs a real system request the car can observe, instead of
        // short-circuiting on state carried over from phone playback.
        androidAutoRouteGeneration++
        // Fast path: some head units only need the focus re-grabbed on the new route.
        refreshAudioFocusForActivePlayback()
        scheduleAndroidAutoFocusRecovery()
    }

    private fun scheduleAndroidAutoFocusRecovery() {
        // A focus request issued the moment the connection is reported can settle before the car
        // has finished opening its media audio channel and never become audible; playback then
        // runs silently until something forces a fresh focus transition on the ready route -- the
        // reason starting another car app "unlocks" the sound. Re-issue a genuine focus request a
        // few times after the route settles so at least one grant lands on the established car
        // channel.
        if (!::player.isInitialized) return
        androidAutoFocusRecoveryJob?.cancel()
        androidAutoFocusRecoveryJob =
            scope.launch {
                for (stepDelay in ANDROID_AUTO_FOCUS_REACQUIRE_DELAYS_MS) {
                    delay(stepDelay)
                    if (!androidAutoProjectionConnected && !androidAutoBrowserConnected) return@launch
                    if (!::player.isInitialized) return@launch
                    // Playback may begin mid-window (the user picks the song after connecting),
                    // so a paused step is skipped instead of ending the recovery early.
                    if (!player.playWhenReady) continue
                    reacquireAudioFocusForAndroidAuto()
                }
            }
    }

    private fun reacquireAudioFocusForAndroidAuto() {
        if (audioFocusLevel >= AudioFocusBehavior.LEVEL_1.ordinal && isInPhoneCall()) return
        ensureStartedAsForeground()
        // requestAudioFocus() short-circuits while we already hold focus, so drop it first to
        // guarantee the system sees a brand-new request on the current (now car) route.
        keepingPlaybackWithoutAudioFocus = false
        abandonAudioFocus()
        if (!requestAudioFocus()) {
            if (audioFocusRequestPending) {
                // Delayed grant: pause and let the delayed AUDIOFOCUS_GAIN callback resume
                // playback once the car's channel is ready.
                pauseForAudioFocusLoss(resumeWhenFocusReturns = true)
            } else if (audioFocusLevel <= AudioFocusBehavior.LEVEL_1.ordinal) {
                // The user opted to keep playing without audio focus; honour that in the car too.
                keepingPlaybackWithoutAudioFocus = true
            } else {
                pauseForAudioFocusLoss(resumeWhenFocusReturns = true)
            }
        }
    }

    private fun handleAndroidAutoBrowserDisconnected() {
        androidAutoBrowserConnected = false
        androidAutoFocusRecoveryJob?.cancel()
        if (!androidAutoProjectionConnected) handleAndroidAutoDisconnected()
        refreshPlaybackButtonsForAndroidAuto()
        updateSessionQueueView()
    }

    /**
     * Publishes the queue to session controllers from the playing song onwards while a car is
     * connected, and as it is otherwise.
     *
     * Android Auto opens its Queue at the top of the list and does not scroll to the playing song,
     * so with the plain queue the current song was out of view whenever earlier songs had played,
     * and stayed so after moving on to the next one. The reordered view is limited to the time a
     * car is connected, so the phone-only session keeps publishing the player unchanged.
     */
    private fun updateSessionQueueView() {
        if (!::mediaSession.isInitialized || !::player.isInitialized) return
        val carConnected = androidAutoProjectionConnected || androidAutoBrowserConnected
        val target: Player =
            if (carConnected) {
                carQueuePlayer ?: PlayOrderQueuePlayer(sessionPlayer()).also { carQueuePlayer = it }
            } else {
                sessionPlayer()
            }
        if (mediaSession.player === target) return
        try {
            mediaSession.player = target
        } catch (error: RuntimeException) {
            // Keep the session on whatever player it has rather than failing the connection.
            reportException(error)
        }
    }

    private fun ensureAudioFocusForActivePlayback(): Boolean {
        if (!player.playWhenReady) return true
        if (audioFocusLevel >= AudioFocusBehavior.LEVEL_1.ordinal && isInPhoneCall()) {
            pauseForPhoneCall()
            return false
        }
        ensureStartedAsForeground()
        if (requestAudioFocus()) return true
        pauseForAudioFocusLoss(resumeWhenFocusReturns = true)
        return false
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        // The system invokes this from its own callback, so an exception escaping here would take
        // the process down with a stack trace that never names audio focus. It is archived under
        // the AudioFocus tag instead, and the focus state is left for the next transition to fix.
        try {
            dispatchAudioFocusChange(focusChange)
        } catch (error: Exception) {
            Timber.tag(AUDIO_FOCUS_TAG).e(error, "Audio focus change %d failed", focusChange)
        }
    }

    private fun dispatchAudioFocusChange(focusChange: Int) {
        audioFocusRequestPending = false
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                keepingPlaybackWithoutAudioFocus = false
                hasAudioFocus = true
                audioFocusVolumeFactor.value = 1f

                if (wasPlayingBeforeAudioFocusLoss && !isInPhoneCall()) {
                    player.play()
                    wasPlayingBeforeAudioFocusLoss = false
                }

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                if (isInPhoneCall() && audioFocusLevel >= AudioFocusBehavior.LEVEL_1.ordinal) {
                    pauseForPhoneCall()
                    abandonAudioFocus()
                } else if (audioFocusLevel >= AudioFocusBehavior.LEVEL_2.ordinal) {
                    pauseForAudioFocusLoss(resumeWhenFocusReturns = false)
                    abandonAudioFocus()
                } else {
                    keepingPlaybackWithoutAudioFocus = true
                }

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                if (isInPhoneCall() && audioFocusLevel >= AudioFocusBehavior.LEVEL_1.ordinal) {
                    pauseForPhoneCall()
                } else if (audioFocusLevel >= AudioFocusBehavior.LEVEL_2.ordinal) {
                    pauseForAudioFocusLoss(resumeWhenFocusReturns = resumeAfterCallEnabled)
                } else {
                    keepingPlaybackWithoutAudioFocus = true
                }

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (isInPhoneCall() && audioFocusLevel >= AudioFocusBehavior.LEVEL_1.ordinal) {
                    pauseForPhoneCall()
                } else if (audioFocusLevel >= AudioFocusBehavior.LEVEL_4.ordinal) {
                    hasAudioFocus = false
                    pauseForAudioFocusLoss(resumeWhenFocusReturns = true)
                } else if (audioFocusLevel == 3) {
                    audioFocusVolumeFactor.value = MIN_AUDIO_FOCUS_VOLUME_FACTOR
                } else {
                    keepingPlaybackWithoutAudioFocus = true
                }

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT -> {
                keepingPlaybackWithoutAudioFocus = false
                hasAudioFocus = true
                audioFocusVolumeFactor.value = 1f

                if (wasPlayingBeforeAudioFocusLoss && !isInPhoneCall()) {
                    player.play()
                    wasPlayingBeforeAudioFocusLoss = false
                }

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK -> {
                keepingPlaybackWithoutAudioFocus = false
                hasAudioFocus = true
                audioFocusVolumeFactor.value = 1f

                lastAudioFocusState = focusChange
            }
        }
    }

    private fun isAndroidAutoFocusGrantStale(): Boolean {
        if (!androidAutoProjectionConnected && !androidAutoBrowserConnected) return false
        if (audioFocusSystemRequestGeneration == androidAutoRouteGeneration) return false
        return hasAudioFocus ||
            keepingPlaybackWithoutAudioFocus ||
            audioFocusRequestPending ||
            lastAudioFocusState != AudioManager.AUDIOFOCUS_NONE
    }

    private fun requestAudioFocus(): Boolean {
        if (isAndroidAutoFocusGrantStale()) {
            // Every part of this focus state comes from a system request issued before the car
            // connected (e.g. earlier phone playback that was paused but never abandoned focus).
            // Android Auto opens the car's media audio channel only when it observes a focus
            // request, so reusing the old grant leaves playback running yet inaudible in the car
            // and the volume control inert because no media stream is considered active. Drop the
            // stale state and fall through to a brand-new system request the car can see.
            abandonAudioFocus()
        }
        if (keepingPlaybackWithoutAudioFocus) return audioFocusLevel <= 1
        if (hasAudioFocus) {
            if (audioFocusVolumeFactor.value != 1f || lastAudioFocusState == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                restoreAudioFocusVolume()
            }
            return true
        }
        if (audioFocusRequestPending) return false

        val request = audioFocusRequest
        if (request == null) {
            // Playback cannot legally start without a focus request, so a missing one is a defect
            // here rather than another app holding focus.
            Timber.tag(AUDIO_FOCUS_TAG).e("Audio focus requested before the focus request was built")
            return false
        }

        ensureStartedAsForeground()
        val result =
            try {
                audioManager.requestAudioFocus(request)
            } catch (error: Exception) {
                Timber.tag(AUDIO_FOCUS_TAG).e(error, "Requesting audio focus failed")
                hasAudioFocus = false
                audioFocusRequestPending = false
                return false
            }
        if ((androidAutoProjectionConnected || androidAutoBrowserConnected) &&
            audioFocusSystemRequestGeneration != androidAutoRouteGeneration
        ) {
            // First real request of this car connection: follow up with spaced re-requests in
            // case the car's media channel opens a moment after this grant settles.
            scheduleAndroidAutoFocusRecovery()
        }
        audioFocusSystemRequestGeneration = androidAutoRouteGeneration
        if (result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED) {
            hasAudioFocus = false
            audioFocusRequestPending = true
            Timber.tag(AUDIO_FOCUS_TAG).i("Audio focus request delayed")
            return false
        }
        audioFocusRequestPending = false
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (hasAudioFocus) {
            restoreAudioFocusVolume()
        } else {
            // A denied request is why playback pauses or never starts, and nothing else reports it.
            Timber.tag(AUDIO_FOCUS_TAG).e("Audio focus request denied (result %d)", result)
        }
        return hasAudioFocus
    }

    private fun abandonAudioFocus() {
        keepingPlaybackWithoutAudioFocus = false
        audioFocusRequest?.let { request ->
            if (hasAudioFocus || audioFocusRequestPending || lastAudioFocusState != AudioManager.AUDIOFOCUS_NONE) {
                try {
                    audioManager.abandonAudioFocusRequest(request)
                } catch (error: Exception) {
                    Timber.tag(AUDIO_FOCUS_TAG).e(error, "Abandoning audio focus failed")
                }
                // Focus is dropped either way: leaving the flag set would stop the next request
                // from ever reaching the system.
                hasAudioFocus = false
                audioFocusRequestPending = false
            }
        }
        lastAudioFocusState = AudioManager.AUDIOFOCUS_NONE
    }

    fun hasAudioFocusForPlayback(): Boolean = hasAudioFocus

    private fun isInPhoneCall(): Boolean =
        phoneCallActive || runCatching {
            audioManager.mode == AudioManager.MODE_IN_CALL ||
                audioManager.mode == AudioManager.MODE_IN_COMMUNICATION ||
                audioManager.mode == AudioManager.MODE_RINGTONE
        }.getOrDefault(false)

    private fun registerTelephonyListener() {
        if (telephonyListenerRegistered) return
        val manager = telephonyManager ?: return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        phoneCallActive = state != TelephonyManager.CALL_STATE_IDLE
                        pauseIfPlayingDuringCall()
                        updateNotification()
                    }
                }
                manager.registerTelephonyCallback(mainExecutor, callback)
                telephonyCallback = callback
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        phoneCallActive = state != TelephonyManager.CALL_STATE_IDLE
                        pauseIfPlayingDuringCall()
                        updateNotification()
                    }
                }
                @Suppress("DEPRECATION")
                manager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                phoneStateListener = listener
            }
            telephonyListenerRegistered = true
        }
    }

    /** Reports calls without READ_PHONE_STATE too, which the telephony listener needs. */
    private fun registerAudioModeListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || audioModeListener != null) return
        val listener = AudioManager.OnModeChangedListener { pauseIfPlayingDuringCall() }
        runCatching {
            audioManager.addOnModeChangedListener(mainExecutor, listener)
            audioModeListener = listener
        }
    }

    private fun unregisterAudioModeListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        audioModeListener?.let { listener -> runCatching { audioManager.removeOnModeChangedListener(listener) } }
        audioModeListener = null
    }

    private fun unregisterTelephonyListener() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                telephonyCallback?.let { telephonyManager?.unregisterTelephonyCallback(it) }
            } else {
                @Suppress("DEPRECATION")
                phoneStateListener?.let {
                    telephonyManager?.listen(it, PhoneStateListener.LISTEN_NONE)
                }
            }
        }
        telephonyCallback = null
        phoneStateListener = null
        telephonyListenerRegistered = false
        phoneCallActive = false
    }

    private fun isDeviceMutedNow(): Boolean {
        val streamVolume =
            runCatching {
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            }.getOrElse { error ->
                reportException(error)
                return player.isDeviceMuted || player.deviceVolume <= 0
            }
        val isStreamMuted =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                runCatching {
                    audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
                }.getOrElse { error ->
                    reportException(error)
                    false
                }

        return isStreamMuted || streamVolume <= 0
    }

    private fun isTogetherGuestSession(): Boolean {
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        return joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest
    }

    private fun registerMuteRecoveryObserver() {
        if (muteRecoveryObserver != null) return
        val observer =
            object : ContentObserver(Handler(mainLooper)) {
                override fun onChange(selfChange: Boolean) {
                    if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) {
                        handleDeviceMuteStateChanged()
                    }
                }
            }
        contentResolver.registerContentObserver(
            android.provider.Settings.System.CONTENT_URI,
            true,
            observer,
        )
        muteRecoveryObserver = observer
    }

    private fun unregisterMuteRecoveryObserver() {
        muteRecoveryObserver?.let { contentResolver.unregisterContentObserver(it) }
        muteRecoveryObserver = null
    }

    private fun handleDeviceMuteStateChanged(playbackRequestedWhileMuted: Boolean = false) {
        if (!pauseOnDeviceMuteEnabled || isTogetherGuestSession()) {
            wasAutoPausedByDeviceMute = false
            unregisterMuteRecoveryObserver()
            return
        }

        if (isDeviceMutedNow()) {
            if (playbackRequestedWhileMuted && restoreDeviceMusicVolumeForPlayback()) {
                wasAutoPausedByDeviceMute = false
                unregisterMuteRecoveryObserver()
                return
            }

            val canPauseNow =
                player.currentMediaItem != null &&
                    player.playWhenReady &&
                    player.playbackState != Player.STATE_IDLE &&
                    player.playbackState != Player.STATE_ENDED

            if (canPauseNow) {
                player.pause()
                wasAutoPausedByDeviceMute = true
                registerMuteRecoveryObserver()
                if (playbackRequestedWhileMuted) {
                    showDeviceMutePlaybackNotice()
                }
            }
            return
        }

        unregisterMuteRecoveryObserver()

        if (!wasAutoPausedByDeviceMute) return

        wasAutoPausedByDeviceMute = false
        val canResumeNow =
            player.currentMediaItem != null &&
                player.playbackState != Player.STATE_IDLE &&
                player.playbackState != Player.STATE_ENDED
        if (canResumeNow) {
            player.play()
        }
    }

    private fun restoreDeviceMusicVolumeForPlayback(): Boolean {
        val recoveryPercent = deviceMutePlaybackRecoveryVolumePercent.coerceIn(0, 100)
        if (recoveryPercent <= 0) return false

        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (maxVolume <= 0) return false

        val targetVolume =
            ceil(maxVolume * (recoveryPercent / 100.0))
                .toInt()
                .coerceIn(1, maxVolume)

        return runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, 0)
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
        }.getOrElse {
            reportException(it)
            false
        }
    }

    private fun showDeviceMutePlaybackNotice() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastDeviceMutePlaybackNoticeAtElapsedMs < DEVICE_MUTE_PLAYBACK_NOTICE_INTERVAL_MS) return
        lastDeviceMutePlaybackNoticeAtElapsedMs = now
        scope.launch(SilentHandler) {
            Toast
                .makeText(
                    this@MusicService,
                    R.string.device_volume_zero_playback_paused,
                    Toast.LENGTH_SHORT,
                ).show()
        }
    }

    private val bluetoothReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
                if (!autoStartOnBluetoothEnabled) return

                val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return

                val isAudioDevice =
                    try {
                        val majorClass = device.bluetoothClass?.majorDeviceClass
                        majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
                            majorClass == BluetoothClass.Device.Major.WEARABLE
                    } catch (_: SecurityException) {
                        true
                    }

                if (!isAudioDevice) return

                val generation = androidAutoDisconnectGeneration
                scope.launch {
                    delay(1500)
                    if (generation != androidAutoDisconnectGeneration) return@launch
                    handleBluetoothAutoStart()
                }
            }
        }

    private fun handleBluetoothAutoStart() {
        if (isTogetherGuestSession()) return

        if (!requestAudioFocus()) {
            wasPlayingBeforeAudioFocusLoss = true
            pausePreservingPlaybackResume()
            return
        }

        if (player.currentMediaItem != null &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        ) {
            if (!player.playWhenReady) {
                player.play()
            }
            return
        }

        if (player.mediaItemCount > 0) {
            player.prepare()
            player.play()
        }
    }

    @Suppress("DEPRECATION")
    private fun registerBluetoothReceiver() {
        if (bluetoothReceiverRegistered) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val filter = IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(bluetoothReceiver, filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(bluetoothReceiver, filter)
        }
        bluetoothReceiverRegistered = true
    }

    private fun unregisterBluetoothReceiver() {
        if (!bluetoothReceiverRegistered) return
        try {
            unregisterReceiver(bluetoothReceiver)
        } catch (_: Exception) {
        }
        bluetoothReceiverRegistered = false
    }

    private fun waitOnNetworkError() {
        waitingForNetworkConnection.value = true
    }

    private fun skipOnError(contentUnavailable: Boolean = false) {
        /**
         * Auto skip past the unplayable media item on error.
         *
         * The skip follows the direction the user was last navigating so that skipping past a track
         * reached with "previous" keeps moving backward instead of jumping forward to the origin. It
         * falls back to the other direction when the preferred one has no target (e.g. the first or
         * last item of a non-repeating queue), and it never goes to a song that already failed in
         * the same run ([consecutiveFailedMediaIds]).
         *
         * To prevent a "runaway diesel engine" scenario, force the user to take action after too many
         * errors come up too quickly. Pause to show player "stopped" state.
         *
         * [contentUnavailable] marks a song YouTube refuses outright. Those fail without retries, so
         * they are counted by [consecutiveUnavailableSkips] and stop auto-skip only after every
         * queue item failed in a row, instead of after the third one.
         */
        if (restoreOfficialAudioSource()) return
        val withinLimit =
            if (contentUnavailable) {
                consecutiveUnavailableSkips += 1
                consecutiveUnavailableSkips < player.mediaItemCount
            } else {
                consecutivePlaybackErr += 2
                consecutivePlaybackErr <= MAX_CONSECUTIVE_ERR
            }

        player.currentMediaItem?.mediaId?.let(consecutiveFailedMediaIds::add)
        // A song that already failed in this run would only fail again, so each direction is
        // walked in play order past such songs to the first untried one. The skip takes the other
        // direction when the preferred one has none, and stops only when neither has any.
        val timeline = player.currentTimeline
        val stepRepeatMode = if (player.repeatMode == REPEAT_MODE_ALL) REPEAT_MODE_ALL else REPEAT_MODE_OFF
        val shuffle = player.shuffleModeEnabled

        fun firstUntried(
            start: Int,
            step: (Int) -> Int,
        ): Int {
            var index = start
            var steps = 0
            while (index != C.INDEX_UNSET && index in 0 until player.mediaItemCount && steps < player.mediaItemCount) {
                if (player.getMediaItemAt(index).mediaId !in consecutiveFailedMediaIds) return index
                index = step(index)
                steps++
            }
            return C.INDEX_UNSET
        }

        val forwardIndex =
            firstUntried(player.nextMediaItemIndex) { timeline.getNextWindowIndex(it, stepRepeatMode, shuffle) }
        val backwardIndex =
            firstUntried(player.previousMediaItemIndex) { timeline.getPreviousWindowIndex(it, stepRepeatMode, shuffle) }
        val targetIndex =
            if (lastCrossTrackSeekWasBackward) {
                backwardIndex.takeIf { it != C.INDEX_UNSET } ?: forwardIndex
            } else {
                forwardIndex.takeIf { it != C.INDEX_UNSET } ?: backwardIndex
            }

        if (withinLimit && targetIndex != C.INDEX_UNSET) {
            player.seekTo(targetIndex, C.TIME_UNSET)
            player.prepare()
            player.play()
            return
        }

        // Logged as an error so it reaches the error log: playback stops here and waits for the
        // listener, which is otherwise invisible in the log.
        Timber.tag("MusicService").e(
            "Auto skip stopped on %s after %d failed songs in a row (%s)",
            player.currentMediaItem?.mediaId ?: "unknown",
            consecutiveFailedMediaIds.size,
            if (withinLimit) "no untried song left in the queue" else "too many errors in a row",
        )
        player.pause()
        resetConsecutivePlaybackErrors()
    }

    private fun resetConsecutivePlaybackErrors() {
        consecutivePlaybackErr = 0
        consecutiveUnavailableSkips = 0
        consecutiveFailedMediaIds.clear()
    }

    private fun stopOnError() {
        if (restoreOfficialAudioSource()) return
        player.pause()
    }

    /**
     * Drops a song YouTube refuses from a queue that is prepared but not playing, then prepares the
     * next song without starting it. When nothing is left the queue is cleared, including its saved
     * copy, so the next start does not restore the same song again.
     */
    private suspend fun removeUnavailablePreparedItem(mediaId: String) {
        val indices = (0 until player.mediaItemCount).filter { index -> player.getMediaItemAt(index).mediaId == mediaId }
        if (indices.isEmpty()) return
        Timber.tag("MusicService").i("Removing unavailable %s from the paused queue", mediaId)
        indices.sortedDescending().forEach { index -> player.removeMediaItem(index) }
        if (player.mediaItemCount == 0) {
            stopAndClearPlayback(clearPersistentState = true)
        }
        // Prepare clears the player error; with songs left it loads the next one, still paused.
        player.prepare()
        if (player.mediaItemCount > 0 && dataStore.get(PersistentQueueKey, true)) {
            saveQueueToDisk()
        }
    }

    /**
     * Retries the current item after a playback error, asking YouTube again even when the song is
     * recorded as recently unplayable, since the user explicitly asked for another attempt.
     */
    fun retryCurrentPlayback() {
        player.currentMediaItem?.mediaId?.let(forcedStreamRecheckMediaIds::add)
        player.prepare()
        player.play()
    }

    private fun findStreamHttpFailure(
        error: PlaybackException,
    ): androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException? {
        var throwable: Throwable? = error.cause
        while (throwable != null) {
            if (throwable is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                return throwable
            }
            throwable = throwable.cause
        }
        return null
    }

    private fun isRetryableRemoteParserFailure(error: PlaybackException): Boolean {
        if (
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        ) {
            return true
        }

        var throwable: Throwable? = error.cause
        while (throwable != null) {
            if (
                throwable.message?.contains("Skipping atom with length", ignoreCase = true) == true ||
                    throwable.isMedia3ExtractorBoundsFailure()
            ) {
                return true
            }
            throwable = throwable.cause
        }
        return false
    }

    private fun isCacheCorruptionError(
        error: PlaybackException,
        isContentCached: Boolean,
    ): Boolean {
        val isContainerParseError =
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        if (error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
            (isContentCached && error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        ) {
            return true
        }

        var throwable: Throwable? = error.cause
        while (throwable != null) {
            when {
                throwable is EOFException || throwable is Cache.CacheException -> {
                    return true
                }

                throwable is IOException &&
                    throwable.message?.contains("unexpected end of stream", ignoreCase = true) == true -> {
                    return true
                }

                throwable is IllegalStateException || throwable is IllegalArgumentException -> {
                    if (throwable.stackTrace.any { it.className.startsWith("androidx.media3.extractor") }) {
                        return true
                    }
                }

                isContentCached && throwable.isMedia3ExtractorBoundsFailure() -> {
                    return true
                }

                isContainerParseError && isContentCached && throwable is ParserException -> {
                    return true
                }

                isContainerParseError && isContentCached &&
                    throwable.message?.let {
                        it.contains("Invalid integer size", ignoreCase = true) ||
                            it.contains("Skipping atom with length", ignoreCase = true) ||
                            it.contains("contentIsMalformed=true", ignoreCase = true)
                    } == true -> {
                    return true
                }
            }
            throwable = throwable.cause
        }
        return false
    }

    private fun Throwable.isMedia3ExtractorBoundsFailure(): Boolean =
        this is ArrayIndexOutOfBoundsException &&
            stackTrace.any { it.className.startsWith("androidx.media3.extractor") }

    private fun retryPlaybackAfterStreamFailure(
        mediaId: String,
        isFullyDownloadedMedia: Boolean,
        responseException: androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException,
    ): Boolean {
        if (isFullyDownloadedMedia) return false

        val recoverySnapshot = capturePlaybackRecoverySnapshot()

        val failedUrl = responseException.dataSpec.uri.toString()
        val requestProfile = StreamClientUtils.resolveRequestProfile(failedUrl)
        val failedExpiredUrl = YTPlayerUtils.isExpiredOrNearExpiredStreamUrl(failedUrl)

        if (!failedExpiredUrl) {
            resolveAudioStream.reportStreamRejected(mediaId, failedUrl, responseException.responseCode)
        }
        resolveAudioStream.invalidate(mediaId)
        YTPlayerUtils.invalidateCachedStreamUrls(mediaId)
        if (!failedExpiredUrl && requestProfile.clientKey.isNotEmpty()) {
            YTPlayerUtils.markStreamClientFailed(mediaId, requestProfile.clientKey, responseException.responseCode)
        }

        if (!playbackStreamRecoveryTracker.registerRetryAttempt(mediaId)) {
            return false
        }

        Timber.tag("MusicService").i(
            "Retrying playback for %s after stream HTTP %d from %s failed",
            mediaId,
            responseException.responseCode,
            requestProfile.variantLabel,
        )
        return preparePlaybackFromSnapshot(recoverySnapshot)
    }

    private suspend fun retryPlaybackAfterNetworkFailure(
        mediaId: String,
        isFullyDownloadedMedia: Boolean,
        error: PlaybackException,
    ): Boolean {
        if (isFullyDownloadedMedia) return false

        val recoverySnapshot = capturePlaybackRecoverySnapshot()

        resolveAudioStream.invalidate(mediaId)
        YTPlayerUtils.invalidateCachedStreamUrls(mediaId)

        if (!playbackStreamRecoveryTracker.registerRetryAttempt(mediaId, MAX_NETWORK_RETRY_ATTEMPTS)) {
            return false
        }

        // A connection that just dropped often fails again right away (the handover is still in
        // progress), so later attempts wait a little before reopening the stream.
        val attempt = playbackStreamRecoveryTracker.attemptsFor(mediaId)
        val retryDelayMs = NETWORK_RETRY_DELAYS_MS.getOrElse(attempt - 1) { NETWORK_RETRY_DELAYS_MS.last() }
        var retrySnapshot = recoverySnapshot
        if (retryDelayMs > 0L) {
            delay(retryDelayMs)
            // A skip, a new error or the user took over meanwhile: there is nothing left to retry.
            if (player.currentMediaItem?.mediaId != mediaId || player.playerError !== error) return true
            // Pausing an errored player keeps its error, so a pause during the wait is only seen
            // here. Retrying would otherwise start playback again against the user's wish.
            if (!player.playWhenReady) return true
            if (!isNetworkCurrentlyConnected()) {
                waitOnNetworkError()
                return true
            }
            // Taken again so a seek made during the wait is kept instead of replaying the old spot.
            retrySnapshot = capturePlaybackRecoverySnapshot()
        }

        Timber.tag("MusicService").i(
            "Retrying playback for %s after a transient network failure (attempt %d)",
            mediaId,
            attempt,
        )
        return preparePlaybackFromSnapshot(retrySnapshot)
    }

    private fun capturePlaybackRecoverySnapshot(): PlaybackRecoverySnapshot? {
        val mediaItem = player.currentMediaItem ?: return null
        val mediaItemIndex = player.currentMediaItemIndex
        if (mediaItemIndex == C.INDEX_UNSET) return null

        val duration = player.duration
        val positionMs =
            player.currentPosition
                .coerceAtLeast(0L)
                .let { position ->
                    if (duration > 0L && duration != C.TIME_UNSET) {
                        position.coerceAtMost(duration)
                    } else {
                        position
                    }
                }

        return PlaybackRecoverySnapshot(
            mediaId = mediaItem.mediaId,
            positionMs = positionMs,
            playWhenReady = player.playWhenReady,
        )
    }

    private fun preparePlaybackFromSnapshot(snapshot: PlaybackRecoverySnapshot?): Boolean {
        if (snapshot == null) {
            player.prepare()
            return true
        }
        if (player.currentMediaItem?.mediaId != snapshot.mediaId) return false

        val currentIndex = player.currentMediaItemIndex
        val targetIndex =
            if (currentIndex in 0 until player.mediaItemCount &&
                player.getMediaItemAt(currentIndex).mediaId == snapshot.mediaId
            ) {
                currentIndex
            } else {
                (0 until player.mediaItemCount)
                    .firstOrNull { index -> player.getMediaItemAt(index).mediaId == snapshot.mediaId }
                    ?: return false
            }
        player.seekTo(targetIndex, snapshot.positionMs)
        player.prepare()
        player.playWhenReady = snapshot.playWhenReady
        return true
    }

    private fun updateNotification() {
        try {
            val likeStateSong = currentSong.value?.song
            val likeState = likeStateSong?.liked == true
            val likeMoreState = likeStateSong?.likedMore == true

            fun configurableButton(button: AutoPlaybackButton): CommandButton =
                when (button) {
                    // Every button carries a Media3 icon constant next to its custom drawable.
                    // A custom icon reaches the car only as a numeric resource ID, which the host
                    // may resolve against a stale copy of this app's resource table (IDs shift
                    // between builds), e.g. showing the "restore" glyph for the repeat button.
                    // Hosts that understand the constant draw their own icon for it instead.
                    AutoPlaybackButton.LIKE ->
                        CommandButton
                            .Builder(
                                if (likeState || likeMoreState) {
                                    CommandButton.ICON_HEART_FILLED
                                } else {
                                    CommandButton.ICON_HEART_UNFILLED
                                },
                            ).setDisplayName(
                                getString(
                                    when {
                                        likeMoreState -> R.string.action_remove_like_more
                                        likeState -> R.string.action_remove_like
                                        else -> R.string.action_like
                                    },
                                ),
                            ).setCustomIconResId(
                                when {
                                    likeMoreState -> R.drawable.favorite_add
                                    likeState -> R.drawable.favorite
                                    else -> R.drawable.favorite_border
                                },
                            ).setSessionCommand(CommandToggleLike)
                            // Always enabled: Media3 leaves disabled buttons out of the platform
                            // session's custom actions. The song's database row is briefly missing
                            // after every skip (currentSong is null until it is read or inserted),
                            // so a disabled Like dropped out and the other buttons shifted into its
                            // place and back on each Next/Previous. toggleLike() works from the
                            // current media item and inserts the song when needed.
                            .setEnabled(true)
                            .build()

                    AutoPlaybackButton.REPEAT -> {
                        val repeatState = displayRepeatMode()
                        CommandButton
                            .Builder(
                                when (repeatState) {
                                    REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
                                    REPEAT_MODE_ALL, REPEAT_MODE_SONG_INFINITE -> CommandButton.ICON_REPEAT_ALL
                                    else -> CommandButton.ICON_REPEAT_OFF
                                },
                            ).setDisplayName(getString(repeatModeLabelRes(repeatState)))
                            .setCustomIconResId(repeatModeIconRes(repeatState))
                            .setSessionCommand(CommandToggleRepeatMode)
                            .build()
                    }

                    AutoPlaybackButton.SHUFFLE ->
                        CommandButton
                            .Builder(
                                if (player.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
                            ).setDisplayName(
                                getString(if (player.shuffleModeEnabled) R.string.action_shuffle_off else R.string.action_shuffle_on),
                            ).setCustomIconResId(if (player.shuffleModeEnabled) R.drawable.shuffle_on else R.drawable.shuffle)
                            .setSessionCommand(CommandToggleShuffle)
                            .build()

                    AutoPlaybackButton.RADIO ->
                        CommandButton
                            .Builder(CommandButton.ICON_RADIO)
                            .setDisplayName(getString(R.string.start_radio))
                            .setCustomIconResId(if (radioQueueActive) R.drawable.radio_on else R.drawable.radio)
                            .setSessionCommand(CommandToggleStartRadio)
                            .build()

                    AutoPlaybackButton.CONTINUOUS ->
                        CommandButton
                            .Builder()
                            .setDisplayName(getString(R.string.similar_content))
                            .setIconResId(
                                if (autoLoadMoreSetting ?: dataStore.get(AutoLoadMoreKey, true)) {
                                    R.drawable.all_inclusive_on
                                } else {
                                    R.drawable.all_inclusive
                                },
                            )
                            .setSessionCommand(CommandToggleInfiniteQueue)
                            .build()
                }

            fun buttonsFor(
                orderStr: String?,
                hidden: Set<String>,
            ): List<CommandButton> =
                effectivePlaybackButtonsOrder(orderStr, hidden)
                    .filter(::isPlaybackButtonApplicable)
                    .map(::configurableButton)

            // The session-wide layout drives the media (and lock screen) notification; Android Auto
            // controllers get their own layout from the Android Auto playback-buttons settings.
            // The observed settings are authoritative once delivered; before that (early in onCreate)
            // the shared preference snapshot is the best available source.
            val buttonsSettings =
                playbackButtonsSettings ?: PlaybackButtonsSettings(
                    playerOrder = dataStore.get(PlayerPlaybackButtonsOrderKey),
                    playerHidden = dataStore.get(PlayerPlaybackButtonsHiddenKey, DefaultHiddenPlaybackButtons),
                    autoOrder = dataStore.get(AutoPlaybackButtonsOrderKey),
                    autoHidden = dataStore.get(AutoPlaybackButtonsHiddenKey, DefaultHiddenPlaybackButtons),
                )
            val customLayout =
                buttonsFor(
                    orderStr = buttonsSettings.playerOrder,
                    hidden = buttonsSettings.playerHidden,
                    // Also enforced here: a layout saved before the cap existed may enable more.
                ).take(MaxMediaPlaybackButtons)
            val autoLayout =
                buttonsFor(
                    orderStr = buttonsSettings.autoOrder,
                    hidden = buttonsSettings.autoHidden,
                )
            // Android Auto reads its buttons from the platform media session, the same session the
            // system media controls read. Media3 only applies per-controller layouts to Media3
            // controllers; for Android Auto's legacy controller setCustomLayout/
            // setMediaButtonPreferences(controller, ...) are no-ops, so the car kept showing the
            // phone's Media playback buttons. While the car is connected it is the main playback UI
            // (Media3 makes the same assumption for its slot workaround), so the session-wide layout
            // switches to the Android Auto buttons, and back to the phone's when the car disconnects.
            val sessionLayout = if (isAndroidAutoConnected()) autoLayout else customLayout
            if (sessionLayout == lastPublishedCustomLayout && autoLayout == lastPublishedAutoCustomLayout) return
            lastPublishedCustomLayout = sessionLayout
            lastPublishedAutoCustomLayout = autoLayout
            mediaSession.setCustomLayout(sessionLayout)
            mediaSession.setMediaButtonPreferences(sessionLayout)
            // Android Auto controllers speaking the Media3 protocol do honour a per-controller layout.
            mediaSession.connectedControllers
                .filter { MediaLibrarySessionCallback.isAndroidAutoPackage(it.packageName) }
                .forEach { controller -> publishAutoCustomLayout(mediaSession, controller, autoLayout) }
        } catch (e: Exception) {
            reportException(e)
        }
    }

    private fun publishAutoCustomLayout(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        layout: List<CommandButton>,
    ) {
        session.setCustomLayout(controller, layout)
        session.setMediaButtonPreferences(controller, layout)
    }

    /** Whether Android Auto is showing this app: the phone is projecting, or the car browses it. */
    private fun isAndroidAutoConnected(): Boolean = androidAutoProjectionConnected || androidAutoBrowserConnected

    /** Re-publishes the playback buttons after Android Auto connected or disconnected. */
    private fun refreshPlaybackButtonsForAndroidAuto() {
        if (!::mediaSession.isInitialized) return
        updateNotification()
    }

    private fun isPlaybackButtonApplicable(button: AutoPlaybackButton): Boolean =
        when (button) {
            AutoPlaybackButton.LIKE,
            AutoPlaybackButton.REPEAT,
            AutoPlaybackButton.SHUFFLE,
            -> true

            AutoPlaybackButton.RADIO,
            AutoPlaybackButton.CONTINUOUS,
            -> currentMediaMetadata.value?.let { !isCurrentPlaybackItemLocal(it) } ?: true
        }

    private fun applyAutoQueueContext(autoQueue: MediaLibrarySessionCallback.AutoQueueContext) {
        cancelInfiniteQueueBootstrap()
        clearAutomix()
        currentQueue = EmptyQueue
        radioQueueActive = false
        queueAutoExtendAllowed = !autoQueue.finite
        queueTitle = autoQueue.title?.trim()?.takeIf(String::isNotBlank)
        updateNotification()
    }

    private fun handleAndroidAutoDisconnected() {
        if (!stopMusicOnAndroidAutoDisconnectEnabled) return
        androidAutoDisconnectGeneration++
        audioRouteRecoveryJob?.cancel()
        cancelPendingPlaybackResumes()
        wasAutoPausedByDeviceMute = false
        unregisterMuteRecoveryObserver()
        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true, resumeEndOfItemPause = false)
        player.playWhenReady = false
        player.pause()
        abandonAudioFocus()
    }

    fun refreshPlaybackNotification() {
        updateNotification()
        onUpdateNotification(mediaSession, hasResumablePlaybackNotification())
    }

    private suspend fun recoverSong(
        mediaId: String,
        playbackData: YTPlayerUtils.PlaybackData? = null,
    ) {
        val song = database.song(mediaId).first()
        val mediaMetadata =
            withContext(Dispatchers.Main) {
                player.findNextMediaItemById(mediaId)?.metadata
            } ?: return
        val duration =
            song?.song?.duration?.takeIf { it != -1 }
                ?: mediaMetadata.duration.takeIf { it != -1 }
                ?: (
                    playbackData?.videoDetails ?: YTPlayerUtils
                        .playerResponseForMetadata(mediaId)
                        .getOrNull()
                        ?.videoDetails
                )?.lengthSeconds?.toInt()
                ?: -1
        database.query {
            if (song == null) {
                insert(mediaMetadata.copy(duration = duration))
            } else if (song.song.duration == -1) {
                update(song.song.copy(duration = duration))
            }
        }
        if (mediaMetadata.isPodcast) return
        if (!database.hasRelatedSongs(mediaId)) {
            val relatedEndpoint =
                YouTube.next(WatchEndpoint(videoId = mediaId)).getOrNull()?.relatedEndpoint
                    ?: return
            val relatedPage = YouTube.related(relatedEndpoint).getOrNull() ?: return
            database.query {
                relatedPage.songs
                    .map(SongItem::toMediaMetadata)
                    .onEach(::insert)
                    .map {
                        RelatedSongMap(
                            songId = mediaId,
                            relatedSongId = it.id,
                        )
                    }.forEach(::insert)
            }
        }
    }

    fun playQueue(
        queue: Queue,
        playWhenReady: Boolean = true,
    ) {
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (!isTogetherApplyingRemote() && joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest) {
            if (!joined.roomState.settings.allowGuestsToControlPlayback) {
                showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_PLAYQUEUE_DISABLED")
                return
            }
            ensureScopesActive()
            scope.launch(SilentHandler) {
                val initialStatus =
                    withContext(Dispatchers.IO) {
                        queue
                            .getInitialStatus()
                            .filterPlaybackContent(
                                hideExplicit = dataStore.get(HideExplicitKey, false),
                                hideVideo = dataStore.get(HideVideoKey, false),
                            )
                    }

                val targetItem =
                    initialStatus.items.getOrNull(initialStatus.mediaItemIndex)
                        ?: queue.preloadItem
                            ?.toMediaItem()
                            ?.takeUnless { item ->
                                item.hasBlockedArtist(loadBlockedArtistIds())
                            }

                val meta = targetItem?.metadata
                val trackId =
                    meta?.id?.trim().orEmpty().ifBlank {
                        targetItem?.mediaId?.trim().orEmpty()
                    }
                if (trackId.isBlank()) {
                    showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_PLAYQUEUE_NO_TRACK")
                    return@launch
                }

                val track =
                    moe.rukamori.archivetune.together.TogetherTrack(
                        id = trackId,
                        title = meta?.title ?: trackId,
                        artists = meta?.artists?.map { it.name }.orEmpty(),
                        durationSec = meta?.duration ?: -1,
                        thumbnailUrl = meta?.thumbnailUrl,
                    )

                val ops =
                    moe.rukamori.archivetune.together.TogetherGuestPlaybackPlanner.planPlayTrackNow(
                        roomState = joined.roomState,
                        track = track,
                        positionMs = initialStatus.position,
                        playWhenReady = playWhenReady,
                    )

                if (ops.isEmpty()) {
                    showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_PLAYQUEUE_BLOCKED")
                    return@launch
                }

                showTogetherNotice(getString(R.string.together_requesting_song_change), key = "GUEST_PLAYQUEUE_REQUEST")
                ops.forEach { op ->
                    when (op) {
                        is moe.rukamori.archivetune.together.TogetherGuestOp.Control -> requestTogetherControl(op.action)
                        is moe.rukamori.archivetune.together.TogetherGuestOp.AddTrack -> requestTogetherAddTrack(op.track, op.mode)
                    }
                }
            }
            return
        }
        if (playWhenReady) {
            cancelIdleStop()
            promoteToStartedService()
            ensureStartedAsForeground()
        }
        cancelRestoredQueueHydration()
        ensureScopesActive()
        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true, resumeEndOfItemPause = false)
        cancelInfiniteQueueBootstrap()
        suppressAutoPlayback = false
        currentQueue = queue
        queueTitle = null
        radioQueueActive = false
        queueAutoExtendAllowed = true
        val permanentShuffle = dataStore.get(PermanentShuffleKey, false) && queue !== recapAudioQueue
        // Permanent shuffle forces shuffle on for every newly started queue (playlists, albums, ...);
        // otherwise a new queue always starts in order.
        player.shuffleModeEnabled = permanentShuffle

        clearAutomix()
        autoAddedMediaIds.clear()
        scope.launch(SilentHandler) {
            val hideExplicit = dataStore.get(HideExplicitKey, false)
            val hideVideo = dataStore.get(HideVideoKey, false)
            val autoLoadMoreEnabled = dataStore.get(AutoLoadMoreKey, true)
            val preloadVideo =
                queue.preloadItem
                    ?.toMediaItem()
                    ?.takeUnless { item ->
                        item.hasBlockedArtist(loadBlockedArtistIds())
                    }
            val preloadItem = preloadVideo?.let { video -> officialAudioFor(video) ?: video }
            if (preloadItem != null) {
                player.setMediaItem(preloadItem)
                player.prepare()
                player.playWhenReady = playWhenReady
            }
            var initialStatus =
                withContext(Dispatchers.IO) {
                    queue
                        .getInitialStatus()
                        .filterPlaybackContent(hideExplicit, hideVideo)
                }
            if (!autoLoadMoreEnabled && queue.shouldExpandToFullQueueWhenAutoLoadMoreDisabled() && queue.hasNextPage()) {
                val expandedItems = initialStatus.items.toMutableList()
                var pagesLoaded = 0
                while (queue.hasNextPage() && pagesLoaded < 200) {
                    pagesLoaded++
                    val nextItems =
                        withContext(Dispatchers.IO) {
                            queue
                                .nextPage()
                                .filterPlaybackContent(hideExplicit, hideVideo)
                        }
                    if (nextItems.isNotEmpty()) {
                        expandedItems += nextItems
                    }
                }
                initialStatus = initialStatus.copy(items = expandedItems)
            }
            if (initialStatus.title != null) {
                queueTitle = initialStatus.title
            }
            if (initialStatus.items.isEmpty()) return@launch
            if (preloadItem != null) {
                val preloadMediaIds =
                    listOfNotNull(preloadVideo?.mediaId, preloadItem.mediaId)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .toSet()
                val insertionIndex =
                    initialStatus.mediaItemIndex.coerceIn(0, initialStatus.items.size)
                val itemsBeforeCurrent =
                    initialStatus.items
                        .subList(0, insertionIndex)
                        .filterNot { it.mediaId.trim() in preloadMediaIds }
                val itemsAfterCurrent =
                    initialStatus.items
                        .subList(insertionIndex, initialStatus.items.size)
                        .filterNot { it.mediaId.trim() in preloadMediaIds }

                player.addMediaItems(0, itemsBeforeCurrent)
                player.addMediaItems(itemsAfterCurrent)
                if (player.shuffleModeEnabled) {
                    applyCurrentFirstShuffleOrder()
                }
            } else {
                val index = initialStatus.mediaItemIndex
                val items =
                    initialStatus.items.toMutableList().apply {
                        getOrNull(index)
                            ?.let { video -> officialAudioFor(video) }
                            ?.let { substitute -> set(index, substitute) }
                    }

                player.setMediaItems(items, index, initialStatus.position)
                player.prepare()
                player.playWhenReady = playWhenReady
                if (player.shuffleModeEnabled) {
                    applyCurrentFirstShuffleOrder()
                }
            }

            if (
                autoLoadMoreEnabled &&
                queueAutoExtendAllowed &&
                player.currentMetadata?.isPodcast != true &&
                !queue.hasNextPage() &&
                player.mediaItemCount - player.currentMediaItemIndex <= 3
            ) {
                onInfiniteQueueEnabled()
            }
        }
    }

    private fun applyCurrentFirstShuffleOrder() {
        val count = player.mediaItemCount
        if (count <= 1) return
        val currentIndex = player.currentMediaItemIndex.coerceIn(0, count - 1)
        val shuffledIndices = IntArray(count) { it }
        shuffledIndices.shuffle()
        val currentPos = shuffledIndices.indexOf(currentIndex)
        if (currentPos >= 0) {
            shuffledIndices[currentPos] = shuffledIndices[0]
        }
        shuffledIndices[0] = currentIndex
        localPlayer.setShuffleOrder(DefaultShuffleOrder(shuffledIndices, System.currentTimeMillis()))
    }

    private fun buildPlayNextShuffleOrder(
        currentIndex: Int,
        insertionIndex: Int,
        insertionCount: Int,
    ): DefaultShuffleOrder? {
        if (insertionCount <= 0 || player.currentTimeline.isEmpty) return null

        fun adjustedIndex(index: Int): Int =
            if (index >= insertionIndex) {
                index + insertionCount
            } else {
                index
            }

        val timeline = player.currentTimeline
        val previousIndices = ArrayDeque<Int>()
        var traversalIndex = currentIndex
        while (true) {
            traversalIndex = timeline.getPreviousWindowIndex(traversalIndex, REPEAT_MODE_OFF, true)
            if (traversalIndex == C.INDEX_UNSET) {
                break
            }
            previousIndices.addFirst(adjustedIndex(traversalIndex))
        }

        val nextIndices = mutableListOf<Int>()
        traversalIndex = currentIndex
        while (true) {
            traversalIndex = timeline.getNextWindowIndex(traversalIndex, REPEAT_MODE_OFF, true)
            if (traversalIndex == C.INDEX_UNSET) {
                break
            }
            nextIndices += adjustedIndex(traversalIndex)
        }

        val shuffledIndices =
            buildList(player.mediaItemCount + insertionCount) {
                addAll(previousIndices)
                add(currentIndex)
                repeat(insertionCount) { offset ->
                    add(insertionIndex + offset)
                }
                addAll(nextIndices)
            }.toIntArray()

        return DefaultShuffleOrder(shuffledIndices, System.currentTimeMillis())
    }

    fun startRadioSeamlessly() {
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (!isTogetherApplyingRemote() && joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest) {
            if (!joined.roomState.settings.allowGuestsToControlPlayback) {
                showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_RADIO_DISABLED")
                return
            }
            showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_RADIO_UNSUPPORTED")
            return
        }
        cancelInfiniteQueueBootstrap()
        suppressAutoPlayback = false
        val currentMediaMetadata = player.currentMetadata ?: return

        val currentIndex = player.currentMediaItemIndex
        val currentMediaId = currentMediaMetadata.id
        if (currentSong.value?.song?.isLocal == true || currentMediaId.isLocalMediaId()) {
            return
        }

        scope.launch(SilentHandler) {
            val radioQueue =
                YouTubeQueue(
                    endpoint = WatchEndpoint(videoId = currentMediaId),
                    followAutomixPreview = true,
                )
            val initialStatus =
                withContext(Dispatchers.IO) {
                    radioQueue
                        .getInitialStatus()
                        .filterPlaybackContent(
                            hideExplicit = dataStore.get(HideExplicitKey, false),
                            hideVideo = dataStore.get(HideVideoKey, false),
                        )
                }

            if (initialStatus.title != null) {
                queueTitle = initialStatus.title
            }

            val radioItems =
                initialStatus.items.filter { item ->
                    item.mediaId != currentMediaId
                }

            if (radioItems.isNotEmpty()) {
                val itemCount = player.mediaItemCount

                if (itemCount > currentIndex + 1) {
                    player.removeMediaItems(currentIndex + 1, itemCount)
                }

                player.addMediaItems(currentIndex + 1, radioItems)
            }

            currentQueue = radioQueue
            radioQueueActive = true
            queueAutoExtendAllowed = true
            updateNotification()
        }
    }

    /** Jumps to the part of the current song listeners replay most, or to its chorus. */
    fun skipToBestPart() {
        if (bestPartJob?.isActive == true) return
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest &&
            !joined.roomState.settings.allowGuestsToControlPlayback
        ) {
            showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_BEST_PART_DISABLED")
            return
        }
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: return

        bestPartJob =
            scope.launch(SilentHandler) {
                val positionMs = bestPartRepository.findBestPart(mediaId, durationMs)
                // The song may have ended while the data was loading.
                if (player.currentMediaItem?.mediaId != mediaId) return@launch
                if (positionMs == null) {
                    AppToast.show(this@MusicService, R.string.best_part_not_found, Toast.LENGTH_SHORT)
                } else {
                    player.seekTo(positionMs)
                }
            }
    }

    fun clearAutomix() {
        autoAddedMediaIds.clear()
    }

    fun onInfiniteQueueDisabled() {
        cancelInfiniteQueueBootstrap()
        radioQueueActive = false
        updateNotification()
        val currentIndex = player.currentMediaItemIndex
        val idsToRemove = synchronized(autoAddedMediaIds) { autoAddedMediaIds.toSet() }
        if (idsToRemove.isEmpty()) {
            return
        }
        for (i in player.mediaItemCount - 1 downTo 0) {
            if (i == currentIndex) continue
            val item = player.getMediaItemAt(i)
            if (item.mediaId in idsToRemove) {
                player.removeMediaItem(i)
            }
        }
        autoAddedMediaIds.clear()
        currentQueue = EmptyQueue
    }

    fun onInfiniteQueueEnabled() {
        val currentMeta = player.currentMetadata ?: return
        if (currentMeta.isPodcast) return
        if (isCurrentPlaybackItemLocal(currentMeta)) return
        if (infiniteQueueJob?.isActive == true) return

        val seedMediaId = currentMeta.id.trim().ifBlank { return }
        val generation = ++infiniteQueueGeneration
        infiniteQueueLoading.value = true

        infiniteQueueJob =
            scope.launch(SilentHandler) {
                try {
                    val hideExplicit = dataStore.get(HideExplicitKey, false)
                    val hideVideo = dataStore.get(HideVideoKey, false)
                    val radioQueue = YouTubeQueue(WatchEndpoint(videoId = seedMediaId), followAutomixPreview = true)
                    val status =
                        withContext(Dispatchers.IO) {
                            radioQueue
                                .getInitialStatus()
                                .filterPlaybackContent(hideExplicit, hideVideo)
                        }
                    val knownIds =
                        (0 until player.mediaItemCount)
                            .mapTo(mutableSetOf()) { player.getMediaItemAt(it).mediaId }
                    val avoidRepeats = dataStore.get(AvoidAutoplayRepeatsKey, true)
                    val newItems = mutableListOf<MediaItem>()
                    val repeatedItems = mutableListOf<MediaItem>()

                    fun collectNewItems(items: List<MediaItem>) {
                        val unknownItems = items.filter { knownIds.add(it.mediaId) }
                        if (avoidRepeats) {
                            val (fresh, repeated) = autoplayHistory.partition(unknownItems, player.mediaItems)
                            newItems += fresh
                            repeatedItems += repeated
                        } else {
                            newItems += unknownItems
                        }
                    }

                    collectNewItems(status.items)
                    var loadedPageCount = 1

                    while (
                        newItems.isEmpty() &&
                        radioQueue.hasNextPage() &&
                        loadedPageCount < INFINITE_QUEUE_MAX_BOOTSTRAP_PAGES
                    ) {
                        loadedPageCount++
                        val page =
                            withContext(Dispatchers.IO) {
                                radioQueue
                                    .nextPage()
                                    .filterPlaybackContent(hideExplicit, hideVideo)
                            }
                        collectNewItems(page)
                    }
                    // A song heard before is still better than silence.
                    if (newItems.isEmpty()) newItems += repeatedItems

                    if (generation != infiniteQueueGeneration) return@launch

                    if (newItems.isNotEmpty()) {
                        player.addMediaItems(newItems)
                        newItems.forEach { autoAddedMediaIds.add(it.mediaId) }
                    }

                    currentQueue = radioQueue
                    queueAutoExtendAllowed = true

                    if (player.playWhenReady &&
                        (player.playbackState == Player.STATE_ENDED ||
                        player.mediaItemCount == player.currentMediaItemIndex + 1
                        )
                    ) {
                        player.seekToNext()
                        player.play()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed to bootstrap auto-queue")
                } finally {
                    if (generation == infiniteQueueGeneration) {
                        infiniteQueueJob = null
                        infiniteQueueLoading.value = false
                    }
                }
            }
    }

    /**
     * The next songs of an autoplay or radio [queue], without the ones played lately. Further pages
     * are loaded when [firstPage] holds nothing new; if they do not either, the repeated songs are
     * used so the music does not stop.
     */
    private suspend fun withoutAutoplayRepeats(
        queue: Queue,
        firstPage: List<MediaItem>,
        hideExplicit: Boolean,
        hideVideo: Boolean,
    ): List<MediaItem> {
        var (newItems, repeatedItems) = autoplayHistory.partition(firstPage, player.mediaItems)
        var loadedPageCount = 1
        while (newItems.isEmpty() && queue.hasNextPage() && loadedPageCount < INFINITE_QUEUE_MAX_BOOTSTRAP_PAGES) {
            loadedPageCount++
            val page = queue.nextPage().filterPlaybackContent(hideExplicit, hideVideo)
            val nextItems = if (queue.nextPageRepeatsLastItem()) page.drop(1) else page
            val (fresh, repeated) = autoplayHistory.partition(nextItems, player.mediaItems)
            newItems = fresh
            repeatedItems = repeatedItems + repeated
        }
        return newItems.ifEmpty { repeatedItems.distinctBy { it.mediaId } }
    }

    private fun cancelInfiniteQueueBootstrap() {
        infiniteQueueGeneration++
        infiniteQueueJob?.cancel()
        infiniteQueueJob = null
        infiniteQueueLoading.value = false
    }

    fun toggleInfiniteQueue() {
        val metadata = player.currentMetadata ?: return
        if (isCurrentPlaybackItemLocal(metadata)) return

        scope.launch(SilentHandler) {
            val enabled: Boolean? = toggleInfiniteQueueMutex.withLock {
                val latestMetadata = player.currentMetadata ?: return@withLock null
                if (isCurrentPlaybackItemLocal(latestMetadata)) return@withLock null

                var nextValue = false
                dataStore.edit { preferences ->
                    nextValue = !(preferences[AutoLoadMoreKey] ?: true)
                    preferences[AutoLoadMoreKey] = nextValue
                }
                nextValue
            }
            updateNotification()
            if (enabled == true) onInfiniteQueueEnabled() else if (enabled == false) onInfiniteQueueDisabled()
        }
    }

    fun stopAndClearPlayback(clearPersistentState: Boolean = false) {
        nextTrackCacheCoordinator?.cancel()
        cancelRestoredQueueHydration()
        cancelInfiniteQueueBootstrap()
        suppressAutoPlayback = true
        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true, resumeEndOfItemPause = false)
        clearAutomix()
        currentQueue = EmptyQueue
        queueTitle = null
        radioQueueActive = false
        waitingForNetworkConnection.value = false
        currentMediaMetadata.value = null
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()
        abandonAudioFocus()
        closeAudioEffectSession()
        resetConsecutivePlaybackErrors()
        if (clearPersistentState) {
            clearPersistedQueueFiles()
        }
    }

    fun playNext(items: List<MediaItem>) {
        val allowedItems =
            items
                .filterBlockedArtists(blockedArtistIds)
                .filterVideo(hideMusicVideos)
        if (allowedItems.isEmpty()) return
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest) {
            if (!joined.roomState.settings.allowGuestsToAddTracks) {
                return
            }
            val tracks =
                allowedItems.mapNotNull { it.metadata }.map { meta ->
                    moe.rukamori.archivetune.together.TogetherTrack(
                        id = meta.id,
                        title = meta.title,
                        artists = meta.artists.map { it.name },
                        durationSec = meta.duration,
                        thumbnailUrl = meta.thumbnailUrl,
                    )
                }
            tracks.asReversed().forEach { track ->
                requestTogetherAddTrack(track, moe.rukamori.archivetune.together.AddTrackMode.PLAY_NEXT)
            }
            return
        }
        suppressAutoPlayback = false
        val insertionIndex = if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1
        val playNextShuffleOrder =
            if (player.shuffleModeEnabled && player.mediaItemCount > 0) {
                buildPlayNextShuffleOrder(
                    currentIndex = player.currentMediaItemIndex,
                    insertionIndex = insertionIndex,
                    insertionCount = allowedItems.size,
                )
            } else {
                null
            }

        player.addMediaItems(insertionIndex, allowedItems)
        playNextShuffleOrder?.let(localPlayer::setShuffleOrder)
        player.prepare()
    }

    /**
     * Plays [item] right away while keeping the queue: it is inserted at the playing position (right
     * after the current song, which stays in the history) and started, and the rest of the queue
     * follows it. Used for songs shared to the app from other apps.
     *
     * @return false when there is no queue to keep or a Together session is joined, in which case
     * the caller should start a queue of its own instead.
     */
    fun playNowKeepingQueue(item: MediaItem): Boolean {
        if (togetherSessionState.value is moe.rukamori.archivetune.together.TogetherSessionState.Joined) return false
        if (player.mediaItemCount == 0 || player.currentMediaItemIndex == C.INDEX_UNSET) return false
        val allowedItems =
            listOf(item)
                .filterBlockedArtists(blockedArtistIds)
                .filterVideo(hideMusicVideos)
        // A blocked or hidden song is not played, exactly as when it is added with "Play next".
        if (allowedItems.isEmpty()) return true
        suppressAutoPlayback = false
        cancelCrossfade(resetVolume = true, resetPauseAtEnd = true, resumeEndOfItemPause = false)
        val insertionIndex = player.currentMediaItemIndex + 1
        val playNextShuffleOrder =
            if (player.shuffleModeEnabled) {
                buildPlayNextShuffleOrder(
                    currentIndex = player.currentMediaItemIndex,
                    insertionIndex = insertionIndex,
                    insertionCount = allowedItems.size,
                )
            } else {
                null
            }

        player.addMediaItems(insertionIndex, allowedItems)
        playNextShuffleOrder?.let(localPlayer::setShuffleOrder)
        player.seekToDefaultPosition(insertionIndex)
        player.prepare()
        player.play()
        return true
    }

    fun moveQueueItemToNext(mediaItemIndex: Int) {
        val currentIndex = player.currentMediaItemIndex
        if (
            player.mediaItemCount < 2 ||
            currentIndex == C.INDEX_UNSET ||
            mediaItemIndex !in 0 until player.mediaItemCount ||
            mediaItemIndex == currentIndex
        ) {
            return
        }

        if (player.shuffleModeEnabled) {
            val shuffledIndices = player.getQueueWindows().map { it.firstPeriodIndex }.toMutableList()
            val sourcePosition = shuffledIndices.indexOf(mediaItemIndex)
            val currentPosition = shuffledIndices.indexOf(currentIndex)
            if (sourcePosition == -1 || currentPosition == -1) return

            val destinationPosition = (currentPosition + 1).coerceAtMost(shuffledIndices.lastIndex)
            if (sourcePosition == destinationPosition) return

            shuffledIndices.move(sourcePosition, destinationPosition)
            localPlayer.setShuffleOrder(
                DefaultShuffleOrder(
                    shuffledIndices.toIntArray(),
                    System.currentTimeMillis(),
                ),
            )
            return
        }

        val destinationIndex = (currentIndex + 1).coerceAtMost(player.mediaItemCount - 1)
        if (mediaItemIndex != destinationIndex) {
            player.moveMediaItem(mediaItemIndex, destinationIndex)
        }
    }

    fun addToQueue(items: List<MediaItem>) {
        val allowedItems =
            items
                .filterBlockedArtists(blockedArtistIds)
                .filterVideo(hideMusicVideos)
        if (allowedItems.isEmpty()) return
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest) {
            if (!joined.roomState.settings.allowGuestsToAddTracks) {
                return
            }
            val tracks =
                allowedItems.mapNotNull { it.metadata }.map { meta ->
                    moe.rukamori.archivetune.together.TogetherTrack(
                        id = meta.id,
                        title = meta.title,
                        artists = meta.artists.map { it.name },
                        durationSec = meta.duration,
                        thumbnailUrl = meta.thumbnailUrl,
                    )
                }
            tracks.forEach { track ->
                requestTogetherAddTrack(track, moe.rukamori.archivetune.together.AddTrackMode.ADD_TO_QUEUE)
            }
            return
        }
        suppressAutoPlayback = false
        player.addMediaItems(allowedItems)
        player.prepare()
    }

    /**
     * Plays what a voice assistant asked for, or resumes when it asked for nothing in particular.
     *
     * The persisted queue is awaited first, because a resume that arrives before the restore has
     * finished would otherwise find an empty player and do nothing at all.
     */
    fun playFromVoiceSearch(
        query: String,
        extras: Bundle? = null,
    ) {
        val trimmed = query.trim()
        val voiceExtras = extras?.let { Bundle(it) }
        ensureScopesActive()
        voiceSearchJob?.cancel()
        voiceSearchJob =
            scope.launch(SilentHandler) {
                queueRestoreCompleted.first { it }
                if (VoiceSearchRequest.from(trimmed, voiceExtras).isResume) {
                    if (player.mediaItemCount > 0) {
                        suppressAutoPlayback = false
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.play()
                    }
                    return@launch
                }
                val mediaItems =
                    withContext(Dispatchers.IO) {
                        mediaLibrarySessionCallback.resolveVoiceMediaItems(trimmed, extras = voiceExtras)
                    }
                if (mediaItems.isEmpty()) return@launch
                playQueue(ListQueue(items = mediaItems))
            }
    }

    fun startTogetherHost(
        port: Int,
        displayName: String,
        settings: moe.rukamori.archivetune.together.TogetherRoomSettings,
    ) {
        ensureScopesActive()
        scope.launch(SilentHandler) {
            togetherSessionState.value = moe.rukamori.archivetune.together.TogetherSessionState.Idle
        }

        ioScope.launch(SilentHandler) {
            stopTogetherInternal()
            togetherIsOnlineSession = false

            val localIp = getLocalIpv4Address()
            val sessionId =
                java.util.UUID
                    .randomUUID()
                    .toString()
            val sessionKey =
                java.util.UUID
                    .randomUUID()
                    .toString()
            val joinInfo =
                moe.rukamori.archivetune.together.TogetherJoinInfo(
                    host = localIp ?: "127.0.0.1",
                    port = port,
                    sessionId = sessionId,
                    sessionKey = sessionKey,
                )
            val joinLink =
                moe.rukamori.archivetune.together.TogetherLink
                    .encode(joinInfo)

            val server =
                moe.rukamori.archivetune.together.TogetherServer(
                    scope = ioScope,
                    sessionId = sessionId,
                    sessionKey = sessionKey,
                    hostDisplayName = displayName.trim().ifBlank { getString(R.string.app_name) },
                    initialSettings = settings,
                    hostParticipantId = togetherHostId,
                )

            server.onEvent = { event ->
                ioScope.launch(SilentHandler) {
                    handleTogetherHostEvent(event) { server.currentSettings() }
                }
            }

            server.start(port)
            togetherServer = server
            scheduleTogetherHostInactivityTimeout(sessionId)

            scope.launch(SilentHandler) {
                togetherSessionState.value =
                    moe.rukamori.archivetune.together.TogetherSessionState.Hosting(
                        sessionId = sessionId,
                        joinLink = joinLink,
                        localAddressHint = localIp,
                        port = port,
                        settings = settings,
                        roomState = null,
                    )
            }

            togetherBroadcastJob =
                ioScope.launch(SilentHandler) {
                    while (togetherServer === server) {
                        if (togetherAuthorityParticipantId == null || togetherAuthorityParticipantId == togetherHostId) {
                            val state = buildTogetherRoomState(sessionId = sessionId, hostId = togetherHostId)
                            server.broadcastRoomState(state)
                            scope.launch(SilentHandler) {
                                val hosting = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Hosting
                                if (hosting?.sessionId == sessionId) {
                                    togetherSessionState.value =
                                        hosting.copy(
                                            settings = server.currentSettings(),
                                            roomState =
                                                state.copy(
                                                    participants = server.currentParticipants(),
                                                    settings = server.currentSettings(),
                                                ),
                                        )
                                }
                            }
                        }
                        kotlinx.coroutines.delay(TogetherPlaybackSync.BroadcastIntervalMs)
                    }
                }
        }
    }

    private fun togetherOnlineErrorMessage(t: Throwable): String {
        if (t is moe.rukamori.archivetune.together.TogetherOnlineApiException) {
            val code = t.statusCode
            return when {
                code == 404 -> getString(R.string.together_session_not_found)
                code != null && code in 500..599 -> getString(R.string.together_server_error)
                else -> t.message ?: getString(R.string.network_unavailable)
            }
        }
        val root = generateSequence(t) { it.cause }.lastOrNull() ?: t
        return when (root) {
            is UnknownHostException -> getString(R.string.together_server_unreachable)
            is ConnectException -> getString(R.string.together_server_unreachable)
            is SocketTimeoutException -> getString(R.string.together_connection_timed_out)
            is javax.net.ssl.SSLHandshakeException -> getString(R.string.together_server_unreachable)
            else -> getString(R.string.network_unavailable)
        }
    }

    fun startTogetherOnlineHost(
        displayName: String,
        settings: moe.rukamori.archivetune.together.TogetherRoomSettings,
    ) {
        ensureScopesActive()
        scope.launch(SilentHandler) {
            togetherSessionState.value = moe.rukamori.archivetune.together.TogetherSessionState.Idle
        }

        ioScope.launch(SilentHandler) {
            stopTogetherInternal()
            togetherIsOnlineSession = true

            val baseUrl =
                moe.rukamori.archivetune.together.TogetherOnlineEndpoint
                    .baseUrlOrNull(dataStore)
            if (baseUrl == null) {
                scope.launch(SilentHandler) {
                    togetherSessionState.value =
                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                            message = getString(R.string.together_online_not_configured),
                            recoverable = true,
                        )
                }
                return@launch
            }

            val togetherToken =
                moe.rukamori.archivetune.BuildConfig.TOGETHER_BEARER_TOKEN
                    .trim()
                    .takeIf { it.isNotBlank() }
            if (togetherToken == null) {
                scope.launch(SilentHandler) {
                    togetherSessionState.value =
                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                            message = getString(R.string.together_token_missing),
                            recoverable = true,
                        )
                }
                return@launch
            }

            val api =
                moe.rukamori.archivetune.together
                    .TogetherOnlineApi(baseUrl = baseUrl, bearerToken = togetherToken)
            val hostName = displayName.trim().ifBlank { getString(R.string.app_name) }

            val created =
                runCatching {
                    api.createSession(
                        hostDisplayName = hostName,
                        settings = settings,
                    )
                }.getOrElse { t ->
                    scope.launch(SilentHandler) {
                        togetherSessionState.value =
                            moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                message = togetherOnlineErrorMessage(t),
                                recoverable = true,
                            )
                    }
                    reportException(t)
                    return@launch
                }

            val onlineHost =
                moe.rukamori.archivetune.together.TogetherOnlineHost(
                    externalScope = ioScope,
                    sessionId = created.sessionId,
                    sessionKey = created.hostKey,
                    hostId = togetherHostId,
                    hostDisplayName = hostName,
                    initialSettings = created.settings,
                    clientId = getOrCreateTogetherClientId(),
                    bearerToken = togetherToken,
                )

            onlineHost.onEvent = { event ->
                ioScope.launch(SilentHandler) {
                    handleTogetherHostEvent(event) { onlineHost.currentSettings() }
                }
            }

            togetherOnlineHost = onlineHost
            scheduleTogetherHostInactivityTimeout(created.sessionId) {
                api.endSession(
                    sessionId = created.sessionId,
                    hostKey = created.hostKey,
                )
            }

            scope.launch(SilentHandler) {
                togetherSessionState.value =
                    moe.rukamori.archivetune.together.TogetherSessionState.HostingOnline(
                        sessionId = created.sessionId,
                        code = created.code,
                        settings = created.settings,
                        roomState = null,
                    )
            }

            val wsUrl =
                moe.rukamori.archivetune.together.TogetherOnlineEndpoint.onlineWebSocketUrlOrNull(
                    rawWsUrl = created.wsUrl,
                    baseUrl = baseUrl,
                )
            if (wsUrl == null) {
                scope.launch(SilentHandler) {
                    togetherSessionState.value =
                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                            message = "Connection failed: Invalid server websocket URL",
                            recoverable = true,
                        )
                }
                ioScope.launch(SilentHandler) { stopTogetherInternal() }
                return@launch
            }

            togetherOnlineConnectJob?.cancel()
            togetherOnlineConnectJob =
                ioScope.launch(SilentHandler) {
                    onlineHost.connect(wsUrl)
                }

            togetherBroadcastJob =
                ioScope.launch(SilentHandler) {
                    while (togetherOnlineHost === onlineHost) {
                        val state =
                            if (togetherAuthorityParticipantId == null || togetherAuthorityParticipantId == togetherHostId) {
                                buildTogetherRoomState(
                                    sessionId = created.sessionId,
                                    hostId = togetherHostId,
                                )
                            } else {
                                null
                            }
                        if (state != null) {
                            onlineHost.broadcastRoomState(state)
                            scope.launch(SilentHandler) {
                                val hosting =
                                    togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.HostingOnline
                                if (hosting?.sessionId == created.sessionId) {
                                    val currentSettings = onlineHost.currentSettings()
                                    togetherSessionState.value =
                                        hosting.copy(
                                            settings = currentSettings,
                                            roomState =
                                                state.copy(
                                                    participants = onlineHost.currentParticipants(),
                                                    settings = currentSettings,
                                                ),
                                        )
                                }
                            }
                        }
                        kotlinx.coroutines.delay(TogetherPlaybackSync.BroadcastIntervalMs)
                    }
                }
        }
    }

    fun joinTogether(
        rawLink: String,
        displayName: String,
    ) {
        ensureScopesActive()
        val joinInfo =
            moe.rukamori.archivetune.together.TogetherLink
                .decode(rawLink)
        if (joinInfo == null) {
            scope.launch(SilentHandler) {
                togetherSessionState.value =
                    moe.rukamori.archivetune.together.TogetherSessionState.Error(
                        message = getString(R.string.invalid_link),
                        recoverable = true,
                    )
            }
            return
        }

        scope.launch(SilentHandler) {
            togetherSessionState.value =
                moe.rukamori.archivetune.together.TogetherSessionState
                    .Joining(joinInfo.toDeepLink())
        }

        ioScope.launch(SilentHandler) {
            stopTogetherInternal()
            togetherIsOnlineSession = false
            val client =
                moe.rukamori.archivetune.together.TogetherClient(
                    ioScope,
                    clientId = getOrCreateTogetherClientId(),
                )
            togetherClient = client
            togetherClock =
                moe.rukamori.archivetune.together
                    .TogetherClock()
            togetherSelfParticipantId = null
            togetherLastAppliedQueueHash = null

            togetherClientEventsJob?.cancel()
            togetherClientEventsJob =
                ioScope.launch(SilentHandler) {
                    client.events.collect { event ->
                        when (event) {
                            is moe.rukamori.archivetune.together.TogetherClientEvent.Welcome -> {
                                togetherSelfParticipantId = event.welcome.participantId
                                scope.launch(SilentHandler) {
                                    val state = togetherSessionState.value
                                    if (state is moe.rukamori.archivetune.together.TogetherSessionState.Joining) {
                                        val selfName = displayName.trim().ifBlank { getString(R.string.together_role_guest) }
                                        val initial =
                                            moe.rukamori.archivetune.together.TogetherRoomState(
                                                sessionId = joinInfo.sessionId,
                                                hostId = togetherHostId,
                                                participants =
                                                    listOf(
                                                        moe.rukamori.archivetune.together.TogetherParticipant(
                                                            id = event.welcome.participantId,
                                                            name = selfName,
                                                            isHost = false,
                                                            isPending = event.welcome.isPending,
                                                            isConnected = true,
                                                        ),
                                                    ),
                                                settings = event.welcome.settings,
                                                queue = emptyList(),
                                                queueHash = "",
                                                currentIndex = 0,
                                                isPlaying = false,
                                                positionMs = 0L,
                                                repeatMode = 0,
                                                shuffleEnabled = false,
                                                sentAtElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                                            )
                                        togetherSessionState.value =
                                            moe.rukamori.archivetune.together.TogetherSessionState.Joined(
                                                role = moe.rukamori.archivetune.together.TogetherRole.Guest,
                                                sessionId = joinInfo.sessionId,
                                                selfParticipantId = event.welcome.participantId,
                                                roomState = initial,
                                            )
                                    }
                                }
                                startTogetherHeartbeat(joinInfo.sessionId, client)
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.RoomState -> {
                                applyRemoteRoomState(event.state)
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.HostTransferred -> {
                                handleTogetherClientHostTransferred(event.transfer)
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.ControlRequested -> {
                                val joined =
                                    togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
                                if (togetherAuthorityParticipantId == togetherSelfParticipantId &&
                                    joined?.roomState?.settings?.allowGuestsToControlPlayback == true
                                ) {
                                    applyHostControl(event.request.action)
                                }
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.AddTrackRequested -> {
                                val joined =
                                    togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
                                if (togetherAuthorityParticipantId == togetherSelfParticipantId &&
                                    joined?.roomState?.settings?.allowGuestsToAddTracks == true
                                ) {
                                    applyHostAddTrack(event.request.track, event.request.mode)
                                }
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.JoinDecision -> {
                                if (!event.decision.approved) {
                                    scope.launch(SilentHandler) {
                                        togetherSessionState.value =
                                            moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                                message = getString(R.string.not_allowed),
                                                recoverable = true,
                                            )
                                    }
                                    ioScope.launch(SilentHandler) { stopTogetherInternal() }
                                }
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.ServerIssue -> {
                                Timber.tag("Together").w("server issue (lan) code=${event.code.orEmpty()} message=${event.message}")
                                when (event.code) {
                                    "GUEST_CONTROL_DISABLED" -> {
                                        showTogetherNotice(event.message, key = "GUEST_CONTROL_DISABLED")
                                        val joined =
                                            togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
                                        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest) {
                                            togetherPendingGuestControl = null
                                            togetherLastSentControlAction = null
                                            scope.launch(SilentHandler) { applyRemoteRoomState(joined.roomState, force = true) }
                                        }
                                    }

                                    "GUEST_ADD_DISABLED" -> {
                                        showTogetherNotice(event.message, key = "GUEST_ADD_DISABLED")
                                    }

                                    "HOST_OFFLINE" -> {
                                        showTogetherNotice(event.message, key = "HOST_OFFLINE")
                                    }

                                    else -> {
                                        scope.launch(SilentHandler) {
                                            togetherSessionState.value =
                                                moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                                    message = event.message,
                                                    recoverable = true,
                                                )
                                        }
                                        ioScope.launch(SilentHandler) { stopTogetherInternal() }
                                    }
                                }
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.HeartbeatPong -> {
                                val clock = togetherClock ?: return@collect
                                clock.onPong(
                                    sentAtElapsedMs = event.pong.clientElapsedRealtimeMs,
                                    receivedAtElapsedMs = event.receivedAtElapsedRealtimeMs,
                                    serverElapsedMs = event.pong.serverElapsedRealtimeMs,
                                )
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.Error -> {
                                scope.launch(SilentHandler) {
                                    togetherSessionState.value =
                                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                            message = event.message,
                                            recoverable = true,
                                        )
                                }
                                ioScope.launch(SilentHandler) { stopTogetherInternal() }
                            }

                            moe.rukamori.archivetune.together.TogetherClientEvent.Disconnected -> {
                                val current = togetherSessionState.value
                                if (current is moe.rukamori.archivetune.together.TogetherSessionState.Idle) return@collect
                                scope.launch(SilentHandler) {
                                    val currentState = togetherSessionState.value
                                    togetherSessionState.value =
                                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                            message =
                                                if (currentState is moe.rukamori.archivetune.together.TogetherSessionState.Joined &&
                                                    currentState.role is moe.rukamori.archivetune.together.TogetherRole.Guest
                                                ) {
                                                    getString(R.string.together_host_left_session)
                                                } else {
                                                    getString(R.string.network_unavailable)
                                                },
                                            recoverable = true,
                                        )
                                }
                                ioScope.launch(SilentHandler) { stopTogetherInternal() }
                            }
                        }
                    }
                }

            client.connect(joinInfo, displayName.trim().ifBlank { getString(R.string.together_role_guest) })
        }
    }

    fun joinTogetherOnline(
        code: String,
        displayName: String,
    ) {
        ensureScopesActive()
        val trimmedCode = code.trim()
        if (trimmedCode.isBlank()) {
            scope.launch(SilentHandler) {
                togetherSessionState.value =
                    moe.rukamori.archivetune.together.TogetherSessionState.Error(
                        message = getString(R.string.invalid_code),
                        recoverable = true,
                    )
            }
            return
        }

        scope.launch(SilentHandler) {
            togetherSessionState.value =
                moe.rukamori.archivetune.together.TogetherSessionState
                    .JoiningOnline(trimmedCode)
        }

        ioScope.launch(SilentHandler) {
            stopTogetherInternal()
            togetherIsOnlineSession = true

            val baseUrl =
                moe.rukamori.archivetune.together.TogetherOnlineEndpoint
                    .baseUrlOrNull(dataStore)
            if (baseUrl == null) {
                scope.launch(SilentHandler) {
                    togetherSessionState.value =
                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                            message = getString(R.string.together_online_not_configured),
                            recoverable = true,
                        )
                }
                return@launch
            }

            val togetherToken =
                moe.rukamori.archivetune.BuildConfig.TOGETHER_BEARER_TOKEN
                    .trim()
                    .takeIf { it.isNotBlank() }
            if (togetherToken == null) {
                scope.launch(SilentHandler) {
                    togetherSessionState.value =
                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                            message = getString(R.string.together_token_missing),
                            recoverable = true,
                        )
                }
                return@launch
            }

            val api =
                moe.rukamori.archivetune.together
                    .TogetherOnlineApi(baseUrl = baseUrl, bearerToken = togetherToken)
            val resolved =
                runCatching { api.resolveCode(trimmedCode) }
                    .getOrElse { t ->
                        scope.launch(SilentHandler) {
                            togetherSessionState.value =
                                moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                    message = togetherOnlineErrorMessage(t),
                                    recoverable = true,
                                )
                        }
                        reportException(t)
                        return@launch
                    }

            val client =
                moe.rukamori.archivetune.together.TogetherClient(
                    ioScope,
                    clientId = getOrCreateTogetherClientId(),
                    bearerToken = togetherToken,
                )
            togetherClient = client
            togetherClock =
                moe.rukamori.archivetune.together
                    .TogetherClock()
            togetherSelfParticipantId = null
            togetherLastAppliedQueueHash = null

            togetherClientEventsJob?.cancel()
            togetherClientEventsJob =
                ioScope.launch(SilentHandler) {
                    client.events.collect { event ->
                        when (event) {
                            is moe.rukamori.archivetune.together.TogetherClientEvent.Welcome -> {
                                togetherSelfParticipantId = event.welcome.participantId
                                scope.launch(SilentHandler) {
                                    val state = togetherSessionState.value
                                    if (state is moe.rukamori.archivetune.together.TogetherSessionState.JoiningOnline) {
                                        val selfName = displayName.trim().ifBlank { getString(R.string.together_role_guest) }
                                        val initial =
                                            moe.rukamori.archivetune.together.TogetherRoomState(
                                                sessionId = resolved.sessionId,
                                                hostId = togetherHostId,
                                                participants =
                                                    listOf(
                                                        moe.rukamori.archivetune.together.TogetherParticipant(
                                                            id = event.welcome.participantId,
                                                            name = selfName,
                                                            isHost = false,
                                                            isPending = event.welcome.isPending,
                                                            isConnected = true,
                                                        ),
                                                    ),
                                                settings = event.welcome.settings,
                                                queue = emptyList(),
                                                queueHash = "",
                                                currentIndex = 0,
                                                isPlaying = false,
                                                positionMs = 0L,
                                                repeatMode = 0,
                                                shuffleEnabled = false,
                                                sentAtElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                                            )
                                        togetherSessionState.value =
                                            moe.rukamori.archivetune.together.TogetherSessionState.Joined(
                                                role = moe.rukamori.archivetune.together.TogetherRole.Guest,
                                                sessionId = resolved.sessionId,
                                                selfParticipantId = event.welcome.participantId,
                                                roomState = initial,
                                            )
                                    }
                                }
                                startTogetherHeartbeat(resolved.sessionId, client)
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.RoomState -> {
                                applyRemoteRoomState(event.state)
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.HostTransferred -> {
                                handleTogetherClientHostTransferred(event.transfer)
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.ControlRequested -> {
                                val joined =
                                    togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
                                if (togetherAuthorityParticipantId == togetherSelfParticipantId &&
                                    joined?.roomState?.settings?.allowGuestsToControlPlayback == true
                                ) {
                                    applyHostControl(event.request.action)
                                }
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.AddTrackRequested -> {
                                val joined =
                                    togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
                                if (togetherAuthorityParticipantId == togetherSelfParticipantId &&
                                    joined?.roomState?.settings?.allowGuestsToAddTracks == true
                                ) {
                                    applyHostAddTrack(event.request.track, event.request.mode)
                                }
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.JoinDecision -> {
                                if (!event.decision.approved) {
                                    scope.launch(SilentHandler) {
                                        togetherSessionState.value =
                                            moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                                message = getString(R.string.not_allowed),
                                                recoverable = true,
                                            )
                                    }
                                    ioScope.launch(SilentHandler) { stopTogetherInternal() }
                                }
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.ServerIssue -> {
                                Timber.tag("Together").w("server issue (online) code=${event.code.orEmpty()} message=${event.message}")
                                when (event.code) {
                                    "GUEST_CONTROL_DISABLED" -> {
                                        showTogetherNotice(event.message, key = "GUEST_CONTROL_DISABLED")
                                        val joined =
                                            togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
                                        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest) {
                                            togetherPendingGuestControl = null
                                            togetherLastSentControlAction = null
                                            scope.launch(SilentHandler) { applyRemoteRoomState(joined.roomState, force = true) }
                                        }
                                    }

                                    "GUEST_ADD_DISABLED" -> {
                                        showTogetherNotice(event.message, key = "GUEST_ADD_DISABLED")
                                    }

                                    "HOST_OFFLINE" -> {
                                        showTogetherNotice(event.message, key = "HOST_OFFLINE")
                                    }

                                    else -> {
                                        scope.launch(SilentHandler) {
                                            togetherSessionState.value =
                                                moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                                    message = event.message,
                                                    recoverable = true,
                                                )
                                        }
                                        ioScope.launch(SilentHandler) { stopTogetherInternal() }
                                    }
                                }
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.HeartbeatPong -> {
                                val clock = togetherClock ?: return@collect
                                clock.onPong(
                                    sentAtElapsedMs = event.pong.clientElapsedRealtimeMs,
                                    receivedAtElapsedMs = event.receivedAtElapsedRealtimeMs,
                                    serverElapsedMs = event.pong.serverElapsedRealtimeMs,
                                )
                            }

                            is moe.rukamori.archivetune.together.TogetherClientEvent.Error -> {
                                scope.launch(SilentHandler) {
                                    togetherSessionState.value =
                                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                            message = event.message,
                                            recoverable = true,
                                        )
                                }
                                ioScope.launch(SilentHandler) { stopTogetherInternal() }
                            }

                            moe.rukamori.archivetune.together.TogetherClientEvent.Disconnected -> {
                                val current = togetherSessionState.value
                                if (current is moe.rukamori.archivetune.together.TogetherSessionState.Idle) return@collect
                                scope.launch(SilentHandler) {
                                    val currentState = togetherSessionState.value
                                    togetherSessionState.value =
                                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                                            message =
                                                if (currentState is moe.rukamori.archivetune.together.TogetherSessionState.Joined &&
                                                    currentState.role is moe.rukamori.archivetune.together.TogetherRole.Guest
                                                ) {
                                                    getString(R.string.together_host_left_session)
                                                } else {
                                                    getString(R.string.network_unavailable)
                                                },
                                            recoverable = true,
                                        )
                                }
                                ioScope.launch(SilentHandler) { stopTogetherInternal() }
                            }
                        }
                    }
                }

            val wsUrl =
                moe.rukamori.archivetune.together.TogetherOnlineEndpoint.onlineWebSocketUrlOrNull(
                    rawWsUrl = resolved.wsUrl,
                    baseUrl = baseUrl,
                )
            if (wsUrl == null) {
                scope.launch(SilentHandler) {
                    togetherSessionState.value =
                        moe.rukamori.archivetune.together.TogetherSessionState.Error(
                            message = "Connection failed: Invalid server websocket URL",
                            recoverable = true,
                        )
                }
                ioScope.launch(SilentHandler) { stopTogetherInternal() }
                return@launch
            }

            client.connect(
                wsUrl = wsUrl,
                sessionId = resolved.sessionId,
                sessionKey = resolved.guestKey,
                displayName = displayName.trim().ifBlank { getString(R.string.together_role_guest) },
            )
        }
    }

    fun leaveTogether() {
        ensureScopesActive()
        scope.launch(SilentHandler) {
            togetherSessionState.value = moe.rukamori.archivetune.together.TogetherSessionState.Idle
        }
        ioScope.launch(SilentHandler) { stopTogetherInternal() }
    }

    fun updateTogetherSettings(settings: moe.rukamori.archivetune.together.TogetherRoomSettings) {
        val server = togetherServer
        val onlineHost = togetherOnlineHost
        if (server == null && onlineHost == null) return
        ioScope.launch(SilentHandler) {
            server?.updateSettings(settings)
            onlineHost?.updateSettings(settings)
        }
    }

    fun approveTogetherParticipant(
        participantId: String,
        approved: Boolean,
    ) {
        val server = togetherServer
        val onlineHost = togetherOnlineHost
        if (server == null && onlineHost == null) return
        ioScope.launch(SilentHandler) {
            server?.approveParticipant(participantId, approved)
            onlineHost?.approveParticipant(participantId, approved)
        }
    }

    fun kickTogetherParticipant(
        participantId: String,
        reason: String? = null,
    ) {
        val onlineHost = togetherOnlineHost ?: return
        ioScope.launch(SilentHandler) {
            onlineHost.kickParticipant(participantId, reason)
        }
    }

    fun banTogetherParticipant(
        participantId: String,
        reason: String? = null,
    ) {
        val onlineHost = togetherOnlineHost ?: return
        ioScope.launch(SilentHandler) {
            onlineHost.banParticipant(participantId, reason)
        }
    }

    fun transferTogetherHostOwnership(participantId: String) {
        val targetId = participantId.trim()
        if (targetId.isBlank() || targetId == togetherHostId || targetId == togetherSelfParticipantId) return
        val server = togetherServer
        val onlineHost = togetherOnlineHost
        val client = togetherClient
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        ioScope.launch(SilentHandler) {
            when {
                server != null -> {
                    server.transferHostOwnership(targetId)
                }

                onlineHost != null -> {
                    onlineHost.transferHostOwnership(targetId)
                }

                joined?.role is moe.rukamori.archivetune.together.TogetherRole.Host && client != null -> {
                    client.transferHostOwnership(joined.sessionId, targetId)
                }
            }
        }
    }

    fun requestTogetherControl(action: moe.rukamori.archivetune.together.ControlAction) {
        val client =
            togetherClient ?: run {
                showTogetherNotice(getString(R.string.network_unavailable), key = "TOGETHER_CLIENT_MISSING")
                return
            }
        val state = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined ?: return
        if (state.role !is moe.rukamori.archivetune.together.TogetherRole.Guest) return
        if (!state.roomState.settings.allowGuestsToControlPlayback) {
            Timber.tag("Together").i("control blocked locally (disabled) action=${action::class.java.simpleName}")
            showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_CONTROL_DISABLED_LOCAL")
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val lastAction = togetherLastSentControlAction
        val lastAt = togetherLastSentControlAtElapsedMs
        if (lastAction == action && now - lastAt < 350L) return
        togetherLastSentControlAction = action
        togetherLastSentControlAtElapsedMs = now

        val timeout = if (togetherIsOnlineSession) 5000L else 2000L
        togetherPendingGuestControl =
            when (action) {
                moe.rukamori.archivetune.together.ControlAction.Play -> {
                    TogetherPendingGuestControl(desiredIsPlaying = true, requestedAtElapsedMs = now, expiresAtElapsedMs = now + timeout)
                }

                moe.rukamori.archivetune.together.ControlAction.Pause -> {
                    TogetherPendingGuestControl(desiredIsPlaying = false, requestedAtElapsedMs = now, expiresAtElapsedMs = now + timeout)
                }

                is moe.rukamori.archivetune.together.ControlAction.SeekToIndex -> {
                    TogetherPendingGuestControl(
                        desiredIndex = action.index.coerceAtLeast(0),
                        requestedAtElapsedMs = now,
                        expiresAtElapsedMs =
                            now + timeout,
                    )
                }

                is moe.rukamori.archivetune.together.ControlAction.SeekToTrack -> {
                    TogetherPendingGuestControl(
                        desiredTrackId = action.trackId.trim().ifBlank { null },
                        requestedAtElapsedMs = now,
                        expiresAtElapsedMs = now + timeout,
                    )
                }

                else -> {
                    togetherPendingGuestControl
                }
            }
        client.requestControl(state.sessionId, action)
    }

    fun requestTogetherAddTrack(
        track: moe.rukamori.archivetune.together.TogetherTrack,
        mode: moe.rukamori.archivetune.together.AddTrackMode,
    ) {
        val client = togetherClient ?: return
        val state = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined ?: return
        if (state.role !is moe.rukamori.archivetune.together.TogetherRole.Guest) return
        if (!state.roomState.settings.allowGuestsToAddTracks) {
            Timber.tag("Together").i("add blocked locally (disabled) mode=$mode trackId=${track.id}")
            showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_ADD_DISABLED_LOCAL")
            return
        }
        client.requestAddTrack(state.sessionId, track, mode)
    }

    private suspend fun handleTogetherHostEvent(
        event: moe.rukamori.archivetune.together.TogetherServerEvent,
        currentSettings: suspend () -> moe.rukamori.archivetune.together.TogetherRoomSettings,
    ) {
        when (event) {
            is moe.rukamori.archivetune.together.TogetherServerEvent.ControlRequested -> {
                val settings = currentSettings()
                if (!settings.allowGuestsToControlPlayback) return
                applyHostControl(event.request.action)
            }

            is moe.rukamori.archivetune.together.TogetherServerEvent.AddTrackRequested -> {
                val settings = currentSettings()
                if (!settings.allowGuestsToAddTracks) return
                applyHostAddTrack(event.request.track, event.request.mode)
            }

            is moe.rukamori.archivetune.together.TogetherServerEvent.ParticipantJoined -> {
                val participant = event.participant
                if (!participant.isHost && !participant.isPending) {
                    togetherParticipantNames[participant.id] = participant.name
                    cancelTogetherHostInactivityTimeout()
                    showTogetherParticipantNotification(participant.name, joined = true)
                }
            }

            is moe.rukamori.archivetune.together.TogetherServerEvent.ParticipantLeft -> {
                val participantName =
                    togetherParticipantNames.remove(event.participantId)
                        ?: return
                showTogetherParticipantNotification(participantName, joined = false)
                if (togetherParticipantNames.isEmpty()) {
                    val sessionId =
                        when (val state = togetherSessionState.value) {
                            is moe.rukamori.archivetune.together.TogetherSessionState.Hosting -> {
                                state.sessionId
                            }

                            is moe.rukamori.archivetune.together.TogetherSessionState.HostingOnline -> {
                                state.sessionId
                            }

                            is moe.rukamori.archivetune.together.TogetherSessionState.Joined -> {
                                state.sessionId.takeIf {
                                    state.role is moe.rukamori.archivetune.together.TogetherRole.Host
                                }
                            }

                            else -> {
                                null
                            }
                        }
                    if (sessionId != null) {
                        scheduleTogetherHostInactivityTimeout(sessionId)
                    }
                }
            }

            is moe.rukamori.archivetune.together.TogetherServerEvent.HostTransferred -> {
                val currentState = togetherSessionState.value
                val sessionId =
                    when (currentState) {
                        is moe.rukamori.archivetune.together.TogetherSessionState.Hosting -> currentState.sessionId
                        is moe.rukamori.archivetune.together.TogetherSessionState.HostingOnline -> currentState.sessionId
                        is moe.rukamori.archivetune.together.TogetherSessionState.Joined -> currentState.sessionId
                        else -> null
                    }
                if (event.participantId == togetherHostId &&
                    togetherParticipantNames.isEmpty() &&
                    sessionId != null
                ) {
                    scheduleTogetherHostInactivityTimeout(sessionId)
                } else {
                    cancelTogetherHostInactivityTimeout()
                    togetherHostInactivityEndSession = null
                }
                handleTogetherHostTransferred(event.participantId)
            }

            is moe.rukamori.archivetune.together.TogetherServerEvent.RoomStateReceived -> {
                if (event.state.hostId != togetherHostId) {
                    togetherSelfParticipantId = togetherHostId
                    applyRemoteRoomState(event.state, force = true)
                }
            }

            is moe.rukamori.archivetune.together.TogetherServerEvent.Error -> {
                val current = togetherSessionState.value
                if (current is moe.rukamori.archivetune.together.TogetherSessionState.Idle) return
                togetherSessionState.value =
                    moe.rukamori.archivetune.together.TogetherSessionState.Error(
                        message = event.message,
                        recoverable = true,
                    )
                ioScope.launch(SilentHandler) { stopTogetherInternal() }
            }

            else -> {
                Unit
            }
        }
    }

    private suspend fun applyHostControl(action: moe.rukamori.archivetune.together.ControlAction) {
        withContext(Dispatchers.Main) {
            when (action) {
                moe.rukamori.archivetune.together.ControlAction.Play -> {
                    if (!player.playWhenReady) {
                        player.prepare()
                        player.playWhenReady = true
                    }
                }

                moe.rukamori.archivetune.together.ControlAction.Pause -> {
                    if (player.playWhenReady) {
                        player.playWhenReady = false
                    }
                }

                is moe.rukamori.archivetune.together.ControlAction.SeekTo -> {
                    player.seekTo(action.positionMs.coerceAtLeast(0L))
                    player.prepare()
                }

                moe.rukamori.archivetune.together.ControlAction.SkipNext -> {
                    if (player.hasNextMediaItem()) {
                        player.seekToNext()
                        player.prepare()
                        player.playWhenReady = true
                    }
                }

                moe.rukamori.archivetune.together.ControlAction.SkipPrevious -> {
                    if (player.hasPreviousMediaItem()) {
                        seekToPreviousWithPolicy()
                        player.prepare()
                        player.playWhenReady = true
                    }
                }

                is moe.rukamori.archivetune.together.ControlAction.SeekToTrack -> {
                    val trackId = action.trackId.trim()
                    if (trackId.isNotBlank()) {
                        val idx =
                            player.mediaItems.indexOfFirst {
                                val metaId = it.metadata?.id
                                it.mediaId == trackId || metaId == trackId
                            }
                        if (idx >= 0 && idx < player.mediaItemCount) {
                            player.seekTo(idx, action.positionMs.coerceAtLeast(0L))
                            player.prepare()
                        }
                    }
                }

                is moe.rukamori.archivetune.together.ControlAction.SeekToIndex -> {
                    val idx = action.index.coerceAtLeast(0)
                    if (idx < player.mediaItemCount) {
                        player.seekTo(idx, action.positionMs.coerceAtLeast(0L))
                        player.prepare()
                    }
                }

                is moe.rukamori.archivetune.together.ControlAction.SetRepeatMode -> {
                    if (player.repeatMode != action.repeatMode) {
                        player.repeatMode = action.repeatMode
                    }
                }

                is moe.rukamori.archivetune.together.ControlAction.SetShuffleEnabled -> {
                    if (player.shuffleModeEnabled != action.shuffleEnabled) {
                        player.shuffleModeEnabled = action.shuffleEnabled
                    }
                }
            }
        }
    }

    private suspend fun applyHostAddTrack(
        track: moe.rukamori.archivetune.together.TogetherTrack,
        mode: moe.rukamori.archivetune.together.AddTrackMode,
    ) {
        val mediaItem = track.toMediaMetadata().toMediaItem()
        withContext(Dispatchers.Main) {
            when (mode) {
                moe.rukamori.archivetune.together.AddTrackMode.PLAY_NEXT -> playNext(listOf(mediaItem))
                moe.rukamori.archivetune.together.AddTrackMode.ADD_TO_QUEUE -> addToQueue(listOf(mediaItem))
            }
        }
    }

    private suspend fun buildTogetherRoomState(
        sessionId: String,
        hostId: String,
    ): moe.rukamori.archivetune.together.TogetherRoomState =
        withContext(Dispatchers.Main) {
            val tracks =
                player.mediaItems.mapNotNull { it.metadata }.map { meta ->
                    moe.rukamori.archivetune.together.TogetherTrack(
                        id = meta.id,
                        title = meta.title,
                        artists = meta.artists.map { it.name },
                        durationSec = meta.duration,
                        thumbnailUrl = meta.thumbnailUrl,
                    )
                }

            val queueHash =
                moe.rukamori.archivetune.utils
                    .md5(tracks.joinToString(separator = "|") { it.id })

            moe.rukamori.archivetune.together.TogetherRoomState(
                sessionId = sessionId,
                hostId = hostId,
                settings =
                    moe.rukamori.archivetune.together
                        .TogetherRoomSettings(),
                participants = emptyList(),
                queue = tracks,
                queueHash = queueHash,
                currentIndex = player.currentMediaItemIndex.coerceAtLeast(0),
                isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                repeatMode = player.repeatMode,
                shuffleEnabled = player.shuffleModeEnabled,
                sentAtElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
            )
        }

    private fun markTogetherHostParticipant(
        state: moe.rukamori.archivetune.together.TogetherRoomState,
        hostId: String,
    ): moe.rukamori.archivetune.together.TogetherRoomState =
        state.copy(
            hostId = hostId,
            participants =
                state.participants.map { participant ->
                    participant.copy(isHost = participant.id == hostId)
                },
        )

    private fun handleTogetherHostTransferred(participantId: String) {
        togetherAuthorityParticipantId = participantId
        if (participantId != togetherHostId) {
            togetherSelfParticipantId = togetherHostId
        }
        scope.launch(SilentHandler) {
            when (val current = togetherSessionState.value) {
                is moe.rukamori.archivetune.together.TogetherSessionState.Hosting -> {
                    val roomState = current.roomState?.let { markTogetherHostParticipant(it, participantId) }
                    togetherSessionState.value =
                        moe.rukamori.archivetune.together.TogetherSessionState.Joined(
                            role =
                                if (participantId == togetherHostId) {
                                    moe.rukamori.archivetune.together.TogetherRole.Host
                                } else {
                                    moe.rukamori.archivetune.together.TogetherRole.Guest
                                },
                            sessionId = current.sessionId,
                            selfParticipantId = togetherHostId,
                            roomState =
                                roomState
                                    ?: moe.rukamori.archivetune.together.TogetherRoomState(
                                        sessionId = current.sessionId,
                                        hostId = participantId,
                                    ),
                        )
                }

                is moe.rukamori.archivetune.together.TogetherSessionState.HostingOnline -> {
                    val roomState = current.roomState?.let { markTogetherHostParticipant(it, participantId) }
                    togetherSessionState.value =
                        moe.rukamori.archivetune.together.TogetherSessionState.Joined(
                            role =
                                if (participantId == togetherHostId) {
                                    moe.rukamori.archivetune.together.TogetherRole.Host
                                } else {
                                    moe.rukamori.archivetune.together.TogetherRole.Guest
                                },
                            sessionId = current.sessionId,
                            selfParticipantId = togetherHostId,
                            roomState =
                                roomState
                                    ?: moe.rukamori.archivetune.together.TogetherRoomState(
                                        sessionId = current.sessionId,
                                        hostId = participantId,
                                    ),
                        )
                }

                is moe.rukamori.archivetune.together.TogetherSessionState.Joined -> {
                    togetherSessionState.value =
                        current.copy(
                            role =
                                if (current.selfParticipantId == participantId) {
                                    moe.rukamori.archivetune.together.TogetherRole.Host
                                } else {
                                    moe.rukamori.archivetune.together.TogetherRole.Guest
                                },
                            roomState = markTogetherHostParticipant(current.roomState, participantId),
                        )
                }

                else -> {
                    Unit
                }
            }
        }
    }

    private fun handleTogetherClientHostTransferred(transfer: moe.rukamori.archivetune.together.HostTransferred) {
        val participantId = transfer.participantId
        handleTogetherHostTransferred(participantId)
        val client = togetherClient ?: return
        if (participantId != togetherSelfParticipantId) return
        startTogetherAuthorityBroadcast(transfer.sessionId, participantId, client)
    }

    private fun startTogetherAuthorityBroadcast(
        sessionId: String,
        participantId: String,
        client: moe.rukamori.archivetune.together.TogetherClient,
    ) {
        togetherBroadcastJob?.cancel()
        togetherBroadcastJob =
            ioScope.launch(SilentHandler) {
                while (togetherClient === client && togetherAuthorityParticipantId == participantId) {
                    val state = buildTogetherRoomState(sessionId = sessionId, hostId = participantId)
                    client.sendRoomState(state)
                    kotlinx.coroutines.delay(TogetherPlaybackSync.BroadcastIntervalMs)
                }
            }
    }

    private suspend fun applyRemoteRoomState(
        state: moe.rukamori.archivetune.together.TogetherRoomState,
        force: Boolean = false,
    ) {
        val pid = togetherSelfParticipantId ?: return
        val now = android.os.SystemClock.elapsedRealtime()

        val pending = togetherPendingGuestControl
        if (force) {
            togetherPendingGuestControl = null
        } else if (pending != null) {
            val currentTrackId = state.queue.getOrNull(state.currentIndex.coerceAtLeast(0))?.id
            val mismatch =
                (pending.desiredIsPlaying != null && state.isPlaying != pending.desiredIsPlaying) ||
                    (pending.desiredIndex != null && state.currentIndex != pending.desiredIndex) ||
                    (pending.desiredTrackId != null && currentTrackId != pending.desiredTrackId)
            if (now >= pending.expiresAtElapsedMs) {
                if ((pending.desiredIndex != null || pending.desiredTrackId != null) &&
                    now - pending.requestedAtElapsedMs >= 1200L &&
                    mismatch
                ) {
                    showTogetherNotice(getString(R.string.together_song_change_failed), key = "GUEST_SEEK_TIMEOUT")
                }
                togetherPendingGuestControl = null
            } else {
                if (mismatch) return
                togetherPendingGuestControl = null
            }
        }

        val sentAt = state.sentAtElapsedRealtimeMs
        if (TogetherPlaybackSync.isStaleRoomState(
                sentAtElapsedRealtimeMs = sentAt,
                lastAppliedSentAtElapsedRealtimeMs = togetherLastAppliedRoomStateSentAtElapsedMs,
                force = force,
            )
        ) {
            return
        }

        val targetPos =
            TogetherPlaybackSync.targetPositionMs(
                state = state,
                isOnlineSession = togetherIsOnlineSession,
                clockSnapshot = if (togetherIsOnlineSession) null else togetherClock?.snapshot(),
                nowElapsedRealtimeMs = now,
            )

        withContext(Dispatchers.Main) {
            togetherApplyingRemote = true
            togetherSuppressEchoUntilElapsedMs =
                TogetherPlaybackSync.echoSuppressionUntil(
                    android.os.SystemClock.elapsedRealtime(),
                )
            try {
                val desiredItems = state.queue.map { it.toMediaMetadata().toMediaItem() }
                val desiredIds = state.queue.map { it.id }
                val desiredHash = state.queueHash
                val localIds = player.mediaItems.mapNotNull { it.metadata?.id ?: it.mediaId }.filter { it.isNotBlank() }
                val localHash =
                    if (localIds.isEmpty()) {
                        ""
                    } else {
                        moe.rukamori.archivetune.utils
                            .md5(localIds.joinToString(separator = "|"))
                    }
                val needsRebuild =
                    TogetherPlaybackSync.needsQueueRebuild(
                        desiredHash = desiredHash,
                        desiredIds = desiredIds,
                        localHash = localHash,
                        localIds = localIds,
                    )

                if (desiredItems.isNotEmpty() && needsRebuild) {
                    togetherLastAppliedQueueHash = desiredHash.ifBlank { localHash }
                    val startIndex = state.currentIndex.coerceIn(0, desiredItems.lastIndex)
                    suppressAutoPlayback = false
                    currentQueue =
                        moe.rukamori.archivetune.playback.queues.ListQueue(
                            title = getString(R.string.music_player),
                            items = desiredItems,
                            startIndex = startIndex,
                            position = targetPos,
                        )
                    queueTitle = null
                    player.setMediaItems(desiredItems, startIndex, targetPos)
                    player.prepare()
                    player.repeatMode = state.repeatMode
                    player.shuffleModeEnabled = state.shuffleEnabled
                    player.playWhenReady = state.isPlaying
                    togetherLastRemoteAppliedIndex = startIndex
                } else {
                    val index =
                        if (player.mediaItemCount > 0) {
                            state.currentIndex.coerceIn(0, player.mediaItemCount - 1)
                        } else {
                            0
                        }
                    val indexChanged = player.mediaItemCount > 0 && index != player.currentMediaItemIndex

                    if (indexChanged) {
                        if (player.repeatMode != state.repeatMode) player.repeatMode = state.repeatMode
                        if (player.shuffleModeEnabled != state.shuffleEnabled) player.shuffleModeEnabled = state.shuffleEnabled
                        player.seekTo(index, targetPos)
                        player.prepare()
                        player.playWhenReady = state.isPlaying
                    } else {
                        val playbackStateChanged = player.playWhenReady != state.isPlaying
                        if (player.repeatMode != state.repeatMode) player.repeatMode = state.repeatMode
                        if (player.shuffleModeEnabled != state.shuffleEnabled) player.shuffleModeEnabled = state.shuffleEnabled
                        if (playbackStateChanged) player.playWhenReady = state.isPlaying
                        val shouldSeekForDrift =
                            TogetherPlaybackSync.shouldSeekForDrift(
                                currentPositionMs = player.currentPosition,
                                targetPositionMs = targetPos,
                                isPlaying = state.isPlaying,
                                isOnlineSession = togetherIsOnlineSession,
                            )
                        if (shouldSeekForDrift || (playbackStateChanged && !state.isPlaying)) {
                            player.seekTo(targetPos)
                            player.prepare()
                        }
                    }
                    togetherLastRemoteAppliedIndex = index
                }
                togetherLastRemoteAppliedPlayWhenReady = state.isPlaying
                togetherLastAppliedRoomStateSentAtElapsedMs = sentAt

                togetherSessionState.value =
                    moe.rukamori.archivetune.together.TogetherSessionState.Joined(
                        role = moe.rukamori.archivetune.together.TogetherRole.Guest,
                        sessionId = state.sessionId,
                        selfParticipantId = pid,
                        roomState = state,
                    )
            } finally {
                togetherApplyingRemote = false
            }
        }
    }

    private fun startTogetherHeartbeat(
        sessionId: String,
        client: moe.rukamori.archivetune.together.TogetherClient,
    ) {
        togetherHeartbeatJob?.cancel()
        togetherHeartbeatJob =
            ioScope.launch(SilentHandler) {
                var pingId = 0L
                while (togetherClient === client) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    client.sendHeartbeat(sessionId = sessionId, pingId = pingId++, clientElapsedRealtimeMs = now)
                    kotlinx.coroutines.delay(2000)
                }
            }
    }

    private suspend fun stopTogetherInternal() {
        cancelTogetherHostInactivityTimeout()
        togetherHostInactivityEndSession = null

        togetherBroadcastJob?.cancel()
        togetherBroadcastJob = null

        togetherOnlineConnectJob?.cancel()
        togetherOnlineConnectJob = null

        togetherClientEventsJob?.cancel()
        togetherClientEventsJob = null

        togetherHeartbeatJob?.cancel()
        togetherHeartbeatJob = null

        togetherClock = null
        togetherSelfParticipantId = null
        togetherAuthorityParticipantId = null
        togetherParticipantNames.clear()
        togetherLastAppliedQueueHash = null
        togetherIsOnlineSession = false
        togetherApplyingRemote = false
        togetherSuppressEchoUntilElapsedMs = 0L
        togetherLastAppliedRoomStateSentAtElapsedMs = 0L
        togetherLastRemoteAppliedPlayWhenReady = null
        togetherLastRemoteAppliedIndex = -1
        togetherLastSentControlAtElapsedMs = 0L
        togetherLastSentControlAction = null
        togetherPendingGuestControl = null

        try {
            togetherClient?.disconnect()
        } catch (_: Exception) {
        }
        togetherClient = null

        try {
            togetherOnlineHost?.disconnect()
        } catch (_: Exception) {
        }
        togetherOnlineHost = null

        try {
            togetherServer?.stop()
        } catch (_: Exception) {
        }
        togetherServer = null
    }

    private fun moe.rukamori.archivetune.together.TogetherTrack.toMediaMetadata(): moe.rukamori.archivetune.models.MediaMetadata =
        moe.rukamori.archivetune.models.MediaMetadata(
            id = id,
            title = title,
            artists =
                artists.map { name ->
                    moe.rukamori.archivetune.models.MediaMetadata
                        .Artist(id = null, name = name)
                },
            duration = durationSec,
            thumbnailUrl = thumbnailUrl,
            album = null,
            setVideoId = null,
            explicit = false,
            liked = false,
            likedDate = null,
            inLibrary = null,
        )

    private fun getLocalIpv4Address(): String? =
        runCatching {
            java.net.NetworkInterface
                .getNetworkInterfaces()
                .toList()
                .asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList().asSequence() }
                .filterIsInstance<java.net.Inet4Address>()
                .map { it.hostAddress }
                .firstOrNull { it.isNotBlank() && it != "127.0.0.1" }
        }.getOrNull()

    private fun toggleLibrary() {
        database.query {
            currentSong.value?.let {
                update(it.song.toggleLibrary())
            }
        }
    }

    fun toggleLike() {
        val mediaMetadata = currentMediaMetadata.value ?: return
        ioScope.launch {
            try {
                val likedMoreEnabled = dataStore.get(LikedMoreSongsKey, false)
                // Captured across the transaction so the "Liked more songs" YouTube playlist can be
                // updated after the local like state has been committed.
                var likedMoreSyncSong: SongEntity? = null
                var previousSong: SongEntity? = null
                val result =
                    toggleLikeMutex.withLock {
                        val requestedSong =
                            database.withTransaction {
                                val currentSongEntity =
                                    getSongById(mediaMetadata.id)
                                        ?: run {
                                            insert(mediaMetadata) {
                                                it.copy(isLocal = mediaMetadata.id.isLocalMediaId())
                                            }
                                            getSongById(mediaMetadata.id)
                                        }
                                        ?: return@withTransaction null
                                previousSong = currentSongEntity.song
                                val wasLikedMore = currentSongEntity.song.likedMore
                                val newSong =
                                    if (likedMoreEnabled) {
                                        currentSongEntity.song.cycleLikeMore()
                                    } else {
                                        currentSongEntity.song.toggleLike()
                                    }
                                // The "liked more" column is not handled by syncUtils.likeSong, so
                                // persist it here. The liked/YouTube dimension is left to likeSong.
                                updateSongLikedMore(newSong.id, newSong.likedMore, newSong.likedMoreDate)
                                if (wasLikedMore != newSong.likedMore) {
                                    likedMoreSyncSong = newSong
                                }
                                newSong
                            } ?: return@withLock null
                        syncUtils.likeSong(requestedSong)
                    } ?: return@launch

                if (result.isFailure) {
                    // likeSong already rolled the liked state back; undo the "liked more" part too
                    // so the heart returns to exactly where it was.
                    previousSong?.let { previous ->
                        database.updateSongLikedMore(previous.id, previous.likedMore, previous.likedMoreDate)
                    }
                    likedMoreSyncSong = null
                }

                // Mirror the change to the account's "Liked more songs" playlist off the like path.
                likedMoreSyncSong?.let { syncSong ->
                    ioScope.launch {
                        try {
                            // A full two-way reconcile: it uploads the new song or removes the dropped
                            // one using the playlist's own set-video ids.
                            if (!syncSong.isLocal) syncUtils.syncLikedMoreSongs()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            reportException(error)
                        }
                    }
                }
                val song =
                    result.getOrElse { error ->
                        reportException(error)
                        withContext(Dispatchers.Main) {
                            AppToast.show(this@MusicService, R.string.error_unknown, Toast.LENGTH_SHORT)
                        }
                        return@launch
                    }

                maybeAutoDownloadLikedSong(song)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                reportException(error)
            }
        }
    }

    /**
     * Starts the "Auto download on like" download for [song] when that option is enabled and the
     * song now has the like state the chosen mode reacts to. A download that is completed or still
     * in progress is left alone: re-adding it would move a completed download back to QUEUED (e.g.
     * liked -> liked more). Failed or stopped downloads are re-added so liking retries them.
     */
    private fun maybeAutoDownloadLikedSong(song: SongEntity) {
        val autoDownloadOnLikeMode =
            dataStore[AutoDownloadOnLikeModeKey].toEnum(AutoDownloadOnLikeMode.LIKED)
        val likeTriggersDownload =
            when (autoDownloadOnLikeMode) {
                AutoDownloadOnLikeMode.LIKED -> song.liked
                AutoDownloadOnLikeMode.LIKED_MORE -> song.likedMore
            }
        val existingDownloadState = downloadUtil.downloads.value[song.id]?.state
        val alreadyDownloading =
            existingDownloadState == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED ||
                existingDownloadState == androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING ||
                existingDownloadState == androidx.media3.exoplayer.offline.Download.STATE_QUEUED ||
                existingDownloadState == androidx.media3.exoplayer.offline.Download.STATE_RESTARTING
        if (!song.isLocal &&
            dataStore.get(AutoDownloadOnLikeKey, false) &&
            likeTriggersDownload &&
            !alreadyDownloading
        ) {
            // Trigger download for the liked song
            AutoDownloadTriggers.mark(song.id, AutoDownloadTrigger.ON_LIKE, downloadUtil.downloads.value)
            val downloadRequest =
                androidx.media3.exoplayer.offline.DownloadRequest
                    .Builder(song.id, song.id.toUri())
                    .setCustomCacheKey(song.id)
                    .setData(song.title.toByteArray())
                    .build()
            androidx.media3.exoplayer.offline.DownloadService.sendAddDownload(
                this,
                ExoDownloadService::class.java,
                downloadRequest,
                false,
            )
        }
    }

    fun toggleStartRadio() {
        startRadioSeamlessly()
    }

    private fun decodeBandLevelsMb(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { EqualizerJson.json.decodeFromString<List<Int>>(raw) }.getOrNull() ?: emptyList()
    }

    private fun encodeBandLevelsMb(levelsMb: List<Int>): String =
        runCatching {
            EqualizerJson.json.encodeToString(levelsMb)
        }.getOrNull().orEmpty()

    private fun readEqSettingsFromPrefs(prefs: Preferences): EqSettings {
        val levels = decodeBandLevelsMb(prefs[EqualizerBandLevelsMbKey])
        return EqSettings(
            enabled = prefs[EqualizerEnabledKey] ?: false,
            bandLevelsMb = levels,
            outputGainEnabled = prefs[EqualizerOutputGainEnabledKey] ?: false,
            outputGainMb = prefs[EqualizerOutputGainMbKey] ?: 0,
            bassBoostEnabled = prefs[EqualizerBassBoostEnabledKey] ?: false,
            bassBoostStrength = (prefs[EqualizerBassBoostStrengthKey] ?: 0).coerceIn(0, 1000),
            virtualizerEnabled = prefs[EqualizerVirtualizerEnabledKey] ?: false,
            virtualizerStrength = (prefs[EqualizerVirtualizerStrengthKey] ?: 0).coerceIn(0, 1000),
            autoHeadroomEnabled = prefs[EqualizerAutoHeadroomEnabledKey] ?: false,
        )
    }

    fun applyEqFlatPreset() {
        ioScope.launch {
            val caps = eqCapabilities.value
            val bandCount =
                caps?.bandCount ?: equalizer?.let { readAudioEffectValue("equalizer band count") { it.numberOfBands.toInt() } } ?: 0
            val encoded = encodeBandLevelsMb(List(bandCount.coerceAtLeast(0)) { 0 })
            dataStore.edit { prefs ->
                prefs[EqualizerEnabledKey] = true
                prefs[EqualizerBandLevelsMbKey] = encoded
                prefs[EqualizerSelectedProfileIdKey] = "flat"
            }
        }
    }

    fun applySystemEqPreset(presetIndex: Int) {
        scope.launch {
            ensureAudioEffects(localPlayer.audioSessionId)
            val eq = equalizer ?: return@launch
            val maxPreset = readAudioEffectValue("equalizer preset count") { eq.numberOfPresets.toInt() } ?: 0
            if (presetIndex !in 0 until maxPreset) return@launch

            runCatching { eq.usePreset(presetIndex.toShort()) }.getOrNull() ?: return@launch

            val bandCount = readAudioEffectValue("equalizer band count") { eq.numberOfBands.toInt() } ?: 0
            val levels =
                (0 until bandCount).map { band ->
                    readAudioEffectValue("equalizer band level for band $band") {
                        eq.getBandLevel(band.toShort()).toInt()
                    } ?: 0
                }

            val encoded = encodeBandLevelsMb(levels)
            if (encoded.isBlank()) return@launch

            ioScope.launch {
                dataStore.edit { prefs ->
                    prefs[EqualizerEnabledKey] = true
                    prefs[EqualizerBandLevelsMbKey] = encoded
                    prefs[EqualizerSelectedProfileIdKey] = "system:$presetIndex"
                }
            }
        }
    }

    private fun resampleLevelsByIndex(
        levelsMb: List<Int>,
        targetCount: Int,
    ): List<Int> {
        if (targetCount <= 0) return emptyList()
        if (levelsMb.isEmpty()) return List(targetCount) { 0 }
        if (levelsMb.size == targetCount) return levelsMb
        if (targetCount == 1) return listOf(levelsMb.sum() / levelsMb.size)

        val lastIndex = levelsMb.lastIndex.toFloat().coerceAtLeast(1f)
        return List(targetCount) { i ->
            val pos = i.toFloat() * lastIndex / (targetCount - 1).toFloat()
            val lo =
                kotlin.math
                    .floor(pos)
                    .toInt()
                    .coerceIn(0, levelsMb.lastIndex)
            val hi =
                kotlin.math
                    .ceil(pos)
                    .toInt()
                    .coerceIn(0, levelsMb.lastIndex)
            val t = (pos - lo.toFloat()).coerceIn(0f, 1f)
            val a = levelsMb[lo]
            val b = levelsMb[hi]
            (a + ((b - a) * t)).toInt()
        }
    }

    private inline fun <T> readAudioEffectValue(
        operation: String,
        block: () -> T,
    ): T? =
        runCatching(block)
            .onFailure { error ->
                Timber.tag("MusicService").w(error, "Audio effect query failed: %s", operation)
            }.getOrNull()

    private fun updateEqCapabilitiesFromEffect(eq: Equalizer) {
        val bandCount = readAudioEffectValue("equalizer band count") { eq.numberOfBands.toInt().coerceAtLeast(0) } ?: 0
        val range = readAudioEffectValue("equalizer band range") { eq.bandLevelRange }
        val minMb = range?.getOrNull(0)?.toInt() ?: -1500
        val maxMb = range?.getOrNull(1)?.toInt() ?: 1500
        val center =
            (0 until bandCount).map { band ->
                (
                    readAudioEffectValue("equalizer center frequency for band $band") {
                        eq.getCenterFreq(band.toShort())
                    } ?: 0
                ) / 1000
            }
        val presetCount = readAudioEffectValue("equalizer preset count") { eq.numberOfPresets.toInt().coerceAtLeast(0) } ?: 0
        val presets =
            (0 until presetCount).map { idx ->
                readAudioEffectValue("equalizer preset name for preset $idx") {
                    eq.getPresetName(idx.toShort()).toString()
                } ?: "Preset ${idx + 1}"
            }
        val capabilities =
            EqCapabilities(
                bandCount = bandCount,
                minBandLevelMb = minMb,
                maxBandLevelMb = maxMb,
                centerFreqHz = center,
                systemPresets = presets,
            )
        eqCapabilities.value = capabilities
        equalizerPlaybackController.updateCapabilities(capabilities)
    }

    private fun releaseAudioEffectInstances() {
        audioEffectsSessionId = null
        try {
            equalizer?.release()
        } catch (_: Exception) {
        }
        try {
            bassBoost?.release()
        } catch (_: Exception) {
        }
        try {
            virtualizer?.release()
        } catch (_: Exception) {
        }
        try {
            loudnessEnhancer?.release()
        } catch (_: Exception) {
        }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
        eqCapabilities.value = null
        equalizerPlaybackController.updateCapabilities(null)
    }

    private fun releaseAudioEffects() {
        audioEffectsInitializationJob?.cancel()
        audioEffectsInitializationJob = null
        releaseAudioEffectInstances()
    }

    private fun ensureAudioEffects(sessionId: Int) {
        if (sessionId <= 0) return
        if (audioEffectsSessionId == sessionId && equalizer != null) return

        audioEffectsInitializationJob?.cancel()
        audioEffectsInitializationJob = null
        if (initializeAudioEffects(sessionId)) return

        audioEffectsInitializationJob =
            scope.launch {
                repeat(AUDIO_EFFECT_INITIALIZATION_MAX_ATTEMPTS - 1) {
                    delay(AUDIO_EFFECT_INITIALIZATION_RETRY_DELAY_MS)
                    if (localPlayer.audioSessionId != sessionId || !shouldKeepAudioEffectSessionOpen()) {
                        return@launch
                    }
                    if (initializeAudioEffects(sessionId)) return@launch
                }
            }
    }

    private fun initializeAudioEffects(sessionId: Int): Boolean {
        releaseAudioEffectInstances()
        audioEffectsSessionId = sessionId

        equalizer = createAudioEffect("Equalizer", sessionId) { Equalizer(0, sessionId) }
        bassBoost = createAudioEffect("BassBoost", sessionId) { BassBoost(0, sessionId) }
        virtualizer = createAudioEffect("Virtualizer", sessionId) { Virtualizer(0, sessionId) }
        loudnessEnhancer = createAudioEffect("LoudnessEnhancer", sessionId) { LoudnessEnhancer(sessionId) }

        equalizer?.let(::updateEqCapabilitiesFromEffect)
        applyEqSettingsToEffects(desiredEqSettings.value)
        return equalizer != null
    }

    private inline fun <T> createAudioEffect(
        name: String,
        sessionId: Int,
        factory: () -> T,
    ): T? =
        runCatching(factory)
            .onFailure { error ->
                Timber.tag(TAG).w(error, "%s initialization failed for audio session %d", name, sessionId)
            }.getOrNull()

    private fun applyEqSettingsToEffects(settings: EqSettings) {
        val eq = equalizer ?: return
        val caps = eqCapabilities.value
        val bandCount = caps?.bandCount ?: readAudioEffectValue("equalizer band count") { eq.numberOfBands.toInt() } ?: 0
        val minMb =
            caps?.minBandLevelMb ?: readAudioEffectValue("equalizer minimum band level") { eq.bandLevelRange.getOrNull(0)?.toInt() }
                ?: -1500
        val maxMb =
            caps?.maxBandLevelMb ?: readAudioEffectValue("equalizer maximum band level") { eq.bandLevelRange.getOrNull(1)?.toInt() } ?: 1500

        val levels = resampleLevelsByIndex(settings.bandLevelsMb, bandCount)
        runCatching { eq.enabled = settings.enabled }

        for (band in 0 until bandCount) {
            val levelMb = levels.getOrNull(band)?.coerceIn(minMb, maxMb) ?: 0
            runCatching { eq.setBandLevel(band.toShort(), levelMb.toShort()) }
        }

        bassBoost?.let { bb ->
            runCatching { bb.enabled = settings.enabled && settings.bassBoostEnabled }
            runCatching { bb.setStrength(settings.bassBoostStrength.toShort()) }
        }

        virtualizer?.let { v ->
            runCatching { v.enabled = settings.enabled && settings.virtualizerEnabled }
            runCatching { v.setStrength(settings.virtualizerStrength.toShort()) }
        }

        loudnessEnhancer?.let { le ->
            val automaticHeadroomMb = -(levels.maxOrNull()?.coerceAtLeast(0) ?: 0)
            val gainMb =
                when {
                    settings.autoHeadroomEnabled -> automaticHeadroomMb
                    settings.outputGainEnabled -> settings.outputGainMb.coerceIn(-1500, 1500)
                    else -> 0
                }
            runCatching { le.setTargetGain(gainMb) }
            runCatching { le.enabled = settings.enabled && (settings.autoHeadroomEnabled || settings.outputGainEnabled) }
        }
    }

    private fun shouldKeepAudioEffectSessionOpen(): Boolean {
        val playbackState = localPlayer.playbackState
        return playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY
    }

    private fun reconcileAudioEffectSession() {
        if (!shouldKeepAudioEffectSessionOpen()) {
            closeAudioEffectSession()
            return
        }

        val sessionId = localPlayer.audioSessionId
        if (sessionId > 0) {
            rebindAudioEffectSession(sessionId)
        }
    }

    private fun openAudioEffectSession() {
        if (isAudioEffectSessionOpened) return
        val sessionId = localPlayer.audioSessionId
        if (sessionId <= 0) return
        isAudioEffectSessionOpened = true
        openedAudioSessionId = sessionId
        ensureAudioEffects(sessionId)
        sendOpenAudioEffectSessionBroadcast(sessionId)
    }

    private fun closeAudioEffectSession() {
        if (!isAudioEffectSessionOpened) return
        isAudioEffectSessionOpened = false
        val sessionId = openedAudioSessionId ?: localPlayer.audioSessionId
        openedAudioSessionId = null
        releaseAudioEffects()
        if (sessionId <= 0) return
        sendCloseAudioEffectSessionBroadcast(sessionId)
    }

    private fun rebindAudioEffectSession(newSessionId: Int) {
        if (newSessionId <= 0 || !shouldKeepAudioEffectSessionOpen()) return
        val oldSessionId = openedAudioSessionId
        if (!isAudioEffectSessionOpened) {
            openAudioEffectSession()
            return
        }
        if (oldSessionId == newSessionId) {
            ensureAudioEffects(newSessionId)
            return
        }

        if (oldSessionId != null && oldSessionId > 0) {
            sendCloseAudioEffectSessionBroadcast(oldSessionId)
        }
        openedAudioSessionId = newSessionId
        ensureAudioEffects(newSessionId)
        sendOpenAudioEffectSessionBroadcast(newSessionId)
    }

    private fun sendOpenAudioEffectSessionBroadcast(sessionId: Int) {
        sendBroadcast(
            Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            },
        )
    }

    private fun sendCloseAudioEffectSessionBroadcast(sessionId: Int) {
        sendBroadcast(
            Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            },
        )
    }

    private fun historyThresholdMs(): Long =
        (runCatching { dataStore[HistoryDuration] }.getOrNull() ?: HISTORY_DURATION_DEFAULT)
            .coerceIn(HISTORY_DURATION_MIN, HISTORY_DURATION_MAX)
            .toLong() * 1000L

    private fun currentHistoryPlayedMs(nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime()): Long {
        val runningPlayMs =
            currentHistoryStartedAtElapsedMs
                ?.let { (nowElapsedMs - it).coerceAtLeast(0L) }
                ?: 0L
        return currentHistoryAccumulatedPlayMs + runningPlayMs
    }

    private fun flushCurrentHistoryPlayedTime(nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime()) {
        currentHistoryAccumulatedPlayMs = currentHistoryPlayedMs(nowElapsedMs)
        currentHistoryStartedAtElapsedMs = null
    }

    private fun updatePendingHistoryFinalization(
        mediaId: String,
        sessionToken: Long,
        result: ImmediateHistoryResult,
    ) {
        val pendingSessions = pendingHistoryFinalizations[mediaId] ?: return
        val index = pendingSessions.indexOfFirst { it.sessionToken == sessionToken }
        if (index == -1) return

        val existing = pendingSessions[index]
        pendingSessions[index] =
            existing.copy(
                eventId = result.eventId ?: existing.eventId,
                remoteRegistered = existing.remoteRegistered || result.remoteRegistered,
            )
    }

    private fun enqueueCurrentHistorySessionForFinalization() {
        val mediaId = currentHistoryMediaId ?: return
        if (currentHistorySessionQueued) return

        pendingHistoryFinalizations
            .getOrPut(mediaId) { mutableListOf() }
            .add(
                PendingHistoryFinalization(
                    sessionToken = currentHistorySessionToken,
                    eventId = currentHistoryEventId,
                    remoteRegistered = currentHistoryRemoteRegistered,
                ),
            )
        currentHistorySessionQueued = true
    }

    private fun popPendingHistoryFinalization(mediaId: String): PendingHistoryFinalization? {
        val pendingSessions = pendingHistoryFinalizations[mediaId] ?: return null
        val pending = pendingSessions.firstOrNull() ?: return null
        pendingSessions.removeAt(0)
        if (pendingSessions.isEmpty()) {
            pendingHistoryFinalizations.remove(mediaId)
        }
        return pending
    }

    private fun beginHistorySession(
        mediaId: String?,
        forceNew: Boolean = false,
    ) {
        val normalizedMediaId = mediaId?.trim()?.takeIf { it.isNotEmpty() }
        if (!forceNew && currentHistoryMediaId == normalizedMediaId && currentHistorySessionToken != 0L) {
            updateHistoryTrackingPlaybackState()
            return
        }

        historyThresholdJob?.cancel()
        historyThresholdJob = null
        flushCurrentHistoryPlayedTime()
        enqueueCurrentHistorySessionForFinalization()

        currentHistorySessionToken = ++nextHistorySessionToken
        currentHistoryMediaId = normalizedMediaId
        currentHistoryAccumulatedPlayMs = 0L
        currentHistoryStartedAtElapsedMs = null
        currentHistoryEventId = null
        currentHistoryRemoteRegistered = false
        currentHistoryImmediateAttempted = false
        currentHistorySessionQueued = false

        updateHistoryTrackingPlaybackState()
    }

    private fun updateHistoryTrackingPlaybackState() {
        val mediaId = currentHistoryMediaId
        if (mediaId == null || currentHistorySessionQueued) {
            historyThresholdJob?.cancel()
            historyThresholdJob = null
            currentHistoryStartedAtElapsedMs = null
            return
        }

        if (player.isPlaying) {
            if (currentHistoryStartedAtElapsedMs == null) {
                currentHistoryStartedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
            }
        } else {
            flushCurrentHistoryPlayedTime()
        }

        syncHistoryThresholdJob()
    }

    private fun syncHistoryThresholdJob() {
        historyThresholdJob?.cancel()
        historyThresholdJob = null

        val mediaId = currentHistoryMediaId ?: return
        if (currentHistorySessionQueued) return
        if (dataStore.get(PauseListenHistoryKey, false)) return
        if (currentHistoryEventId != null && currentHistoryRemoteRegistered) return

        val thresholdMs = historyThresholdMs()
        val playedMs = currentHistoryPlayedMs()
        if (playedMs >= thresholdMs) {
            if (!currentHistoryImmediateAttempted) {
                maybeRecordCurrentPlaybackHistory()
            }
            return
        }
        if (!player.isPlaying) return

        historyThresholdJob =
            scope.launch {
                delay((thresholdMs - playedMs).coerceAtLeast(0L))
                maybeRecordCurrentPlaybackHistory()
            }
    }

    private fun maybeRecordCurrentPlaybackHistory() {
        val mediaId = currentHistoryMediaId ?: return
        if (currentHistorySessionQueued) return
        if (dataStore.get(PauseListenHistoryKey, false)) return

        val thresholdMs = historyThresholdMs()
        val playedMs = currentHistoryPlayedMs()
        if (playedMs < thresholdMs) {
            syncHistoryThresholdJob()
            return
        }

        val sessionToken = currentHistorySessionToken
        if (historyRecordingJobs.containsKey(sessionToken)) return
        currentHistoryImmediateAttempted = true

        val eventIdSnapshot = currentHistoryEventId
        val remoteRegisteredSnapshot = currentHistoryRemoteRegistered
        val mediaMetadataSnapshot = player.currentMetadata?.takeIf { it.id == mediaId }

        val deferred =
            scope.async {
                withContext(Dispatchers.IO) {
                    val resolvedEventId =
                        eventIdSnapshot
                            ?: insertPlaybackHistoryEvent(
                                mediaId = mediaId,
                                playTimeMs = playedMs,
                                mediaMetadata = mediaMetadataSnapshot,
                            )
                    val remoteRegistered = remoteRegisteredSnapshot || registerRemotePlaybackHistory(mediaId)
                    ImmediateHistoryResult(
                        eventId = resolvedEventId,
                        remoteRegistered = remoteRegistered,
                    )
                }
            }

        historyRecordingJobs[sessionToken] = deferred
        scope.launch {
            val result =
                runCatching { deferred.await() }
                    .onFailure(::reportException)
                    .getOrNull()

            historyRecordingJobs.remove(sessionToken)

            if (result != null) {
                if (currentHistorySessionToken == sessionToken &&
                    !currentHistorySessionQueued &&
                    currentHistoryMediaId == mediaId
                ) {
                    currentHistoryEventId = result.eventId ?: currentHistoryEventId
                    currentHistoryRemoteRegistered = currentHistoryRemoteRegistered || result.remoteRegistered
                } else {
                    updatePendingHistoryFinalization(mediaId, sessionToken, result)
                }
            }

            syncHistoryThresholdJob()
        }
    }

    /**
     * Downloads a song the listener keeps coming back to.
     *
     * A play qualifies once it covered at least [AutoDownloadOnRepeatPercentageKey] percent of the
     * track, and the download starts as soon as [AutoDownloadOnRepeatPlayCountKey] such plays are on
     * record. The tally is read from the listen history, so a song only makes progress towards the
     * threshold while history recording is enabled.
     *
     * Called after the current session's event has been written, so this play is already counted.
     */
    private suspend fun maybeAutoDownloadFrequentlyPlayedSong(mediaId: String) {
        try {
            if (!dataStore.get(AutoDownloadOnRepeatKey, false)) return

            // An entry of any state means Media3 already knows this song: re-adding the request
            // would move a completed download back to QUEUED and download it all over again.
            if (downloadUtil.downloads.value.containsKey(mediaId)) return

            val song = database.song(mediaId).first() ?: return
            if (song.song.isLocal) return

            val percentage =
                dataStore
                    .get(AutoDownloadOnRepeatPercentageKey, AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_DEFAULT)
                    .coerceIn(
                        AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_MIN,
                        AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_MAX,
                    )
            val requiredPlays =
                dataStore
                    .get(AutoDownloadOnRepeatPlayCountKey, AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_DEFAULT)
                    .coerceIn(
                        AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_MIN,
                        AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_MAX,
                    )

            val qualifyingPlays = database.countPlaysReachingDurationPercentage(mediaId, percentage)
            if (qualifyingPlays < requiredPlays) return

            // Recorded so a backup restore downloads it again even when "Auto download on like" skips it.
            FrequentlyPlayedDownloads.mark(this, mediaId)
            AutoDownloadTriggers.mark(mediaId, AutoDownloadTrigger.FREQUENTLY_PLAYED, downloadUtil.downloads.value)
            val downloadRequest =
                androidx.media3.exoplayer.offline.DownloadRequest
                    .Builder(mediaId, mediaId.toUri())
                    .setCustomCacheKey(mediaId)
                    .setData(song.song.title.toByteArray())
                    .build()
            androidx.media3.exoplayer.offline.DownloadService.sendAddDownload(
                this,
                ExoDownloadService::class.java,
                downloadRequest,
                false,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            reportException(error)
        }
    }

    /**
     * Likes a song the listener keeps coming back to.
     *
     * A play qualifies once it covered at least [AutoLikeOnRepeatPercentageKey] percent of the track,
     * and the song is liked as soon as [AutoLikeOnRepeatPlayCountKey] such plays are on record. The
     * tally is read from the listen history, so a song only makes progress towards the threshold
     * while history recording is enabled.
     *
     * Only ever adds a like, and at most once per song: songs that are already liked (or liked more)
     * are left untouched, and a song whose auto-like the listener removed is never liked again by
     * this option ([AutoLikedSongs]). The like goes through [SyncUtils.likeSong] like a tap on the
     * heart, so it reaches YouTube Music when sync is enabled, and it can start an "Auto download on
     * like" download.
     *
     * Called after the current session's event has been written, so this play is already counted.
     */
    private suspend fun maybeAutoLikeFrequentlyPlayedSong(mediaId: String) {
        try {
            if (!dataStore.get(AutoLikeOnRepeatKey, false)) return
            if (AutoLikedSongs.contains(this, mediaId)) return

            val song = database.song(mediaId).first() ?: return
            if (song.song.liked || song.song.isPodcast) return

            val percentage =
                dataStore
                    .get(AutoLikeOnRepeatPercentageKey, AUTO_LIKE_ON_REPEAT_PERCENTAGE_DEFAULT)
                    .coerceIn(
                        AUTO_LIKE_ON_REPEAT_PERCENTAGE_MIN,
                        AUTO_LIKE_ON_REPEAT_PERCENTAGE_MAX,
                    )
            val requiredPlays =
                dataStore
                    .get(AutoLikeOnRepeatPlayCountKey, AUTO_LIKE_ON_REPEAT_PLAY_COUNT_DEFAULT)
                    .coerceIn(
                        AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MIN,
                        AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MAX,
                    )

            val qualifyingPlays = database.countPlaysReachingDurationPercentage(mediaId, percentage)
            if (qualifyingPlays < requiredPlays) return

            val result =
                toggleLikeMutex.withLock {
                    // Re-read under the lock: the listener may have liked the song in the meantime,
                    // and toggling that state would unlike it.
                    val currentSong = database.getSongById(mediaId)?.song ?: return@withLock null
                    if (currentSong.liked) return@withLock null
                    syncUtils.likeSong(currentSong.toggleLike())
                } ?: return

            val likedSong =
                result.getOrElse { error ->
                    reportException(error)
                    return
                }
            AutoLikedSongs.mark(this, mediaId)
            maybeAutoDownloadLikedSong(likedSong)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            reportException(error)
        }
    }

    private suspend fun insertPlaybackHistoryEvent(
        mediaId: String,
        playTimeMs: Long,
        mediaMetadata: moe.rukamori.archivetune.models.MediaMetadata?,
    ): Long? =
        try {
            database.withTransaction {
                if (song(mediaId).first() == null && mediaMetadata != null) {
                    insert(mediaMetadata)
                }

                insert(
                    Event(
                        songId = mediaId,
                        timestamp = LocalDateTime.now(),
                        playTime = playTimeMs,
                    ),
                ).takeIf { it > 0L }
            }.also { eventId ->
                if (eventId != null) {
                    scope.launch { if (::widgetUpdater.isInitialized) widgetUpdater.update() }
                }
            }
        } catch (_: SQLException) {
            null
        } catch (throwable: Throwable) {
            reportException(throwable)
            null
        }

    private suspend fun registerRemotePlaybackHistory(mediaId: String): Boolean {
        if (activeModuleAudio.containsKey(mediaId)) return false
        if (database
                .song(mediaId)
                .first()
                ?.song
                ?.isLocal == true
        ) {
            return false
        }
        // Offline, every step below (signature timestamp, PoToken minting in the BotGuard WebView,
        // the player request, the tracking ping) fails on DNS. It used to run twice per played
        // song, waking the WebView each time for nothing. The play is queued instead and sent to the
        // account history once a connection is back.
        if (!isNetworkCurrentlyConnected()) {
            return queueRemotePlaybackHistory(mediaId)
        }

        var failedOnConnection = false

        suspend fun registerTracking(playbackTrackingUrl: String): Boolean =
            YouTube
                .registerPlayback(
                    playlistId = null,
                    playbackTracking = playbackTrackingUrl,
                ).onFailure { throwable ->
                    if (throwable is CancellationException) {
                        throw throwable
                    }
                    if (throwable.isRetryableRemoteHistoryFailure()) {
                        failedOnConnection = true
                    }
                    Timber.tag("MusicService").w(
                        throwable,
                        "Failed to register remote playback history for %s",
                        mediaId,
                    )
                }.onSuccess {
                    YouTube.notifyHistorySynced()
                }.isSuccess

        remotePlaybackTrackingUrlCache[mediaId]?.let { cachedPlaybackTrackingUrl ->
            if (registerTracking(cachedPlaybackTrackingUrl)) {
                return true
            }
            remotePlaybackTrackingUrlCache.remove(mediaId, cachedPlaybackTrackingUrl)
        }

        val remotePlaybackTracking =
            retryWithoutPlaybackLoginContext {
                YTPlayerUtils.playerResponseForMetadata(mediaId)
            }.onFailure { throwable ->
                if (throwable is CancellationException) {
                    throw throwable
                }
                when (throwable) {
                    is YTPlayerUtils.InvalidPlaybackLoginContextException -> {
                        promptLoginRecovery(mediaId, throwable.targetUrl)
                    }

                    is YTPlayerUtils.LoginRequiredForPlaybackException -> {
                        Timber.tag("MusicService").w(
                            throwable,
                            "Playback confirmation is required before refreshing remote playback tracking for %s",
                            mediaId,
                        )
                    }

                    else -> {
                        if (throwable.isRetryableRemoteHistoryFailure()) {
                            failedOnConnection = true
                        }
                        Timber.tag("MusicService").w(
                            throwable,
                            "Failed to refresh remote playback tracking for %s",
                            mediaId,
                        )
                    }
                }
            }.getOrNull()
                ?.playbackTracking

        val refreshedPlaybackTrackingUrl = remotePlaybackTracking?.remotePlaybackTrackingUrl()
        if (refreshedPlaybackTrackingUrl != null) {
            remotePlaybackTrackingUrlCache[mediaId] = refreshedPlaybackTrackingUrl
            if (registerTracking(refreshedPlaybackTrackingUrl)) {
                return true
            }
        }

        // The connection dropped during the attempt: queue the play rather than losing it.
        if (failedOnConnection || !isNetworkCurrentlyConnected()) {
            return queueRemotePlaybackHistory(mediaId)
        }

        return false
    }

    /**
     * Keeps a play that could not reach YouTube for later; see [PendingYouTubeSyncStore]. Returns
     * true once it is queued, so the play counts as handed over and is not attempted (and queued) a
     * second time when the playback stats arrive.
     */
    private suspend fun queueRemotePlaybackHistory(mediaId: String): Boolean {
        return try {
            // Without an account there is no history to add the play to.
            if (!pendingYouTubeSync.isLoggedIn()) {
                Timber.tag("MusicService").d("Signed out; not queueing remote playback history for %s", mediaId)
                return false
            }
            pendingYouTubeSync.enqueuePlaybackHistory(mediaId)
            Timber.tag("MusicService").d("No connection; queued remote playback history for %s", mediaId)
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            reportException(throwable)
            false
        }
    }

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int,
    ) {
        super.onMediaItemTransition(mediaItem, reason)

        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            // A natural end-of-track advance is always forward, so clear any stale "user pressed
            // previous" flag; otherwise a later auto-skip on error could wrongly run backward.
            lastCrossTrackSeekWasBackward = false
        }

        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
            consumeSingleRepeat()
        }

        if (sleepTimer.pausesOnTransition(reason)) {
            pauseFromSleepTimer()
            return
        }

        crossfadeSuppressedMediaId = null

        beginHistorySession(mediaItem?.mediaId, forceNew = true)
        mediaItem?.let(autoplayHistory::record)

        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest &&
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
        ) {
            if (!joined.roomState.settings.allowGuestsToControlPlayback) {
                scope.launch(SilentHandler) { applyRemoteRoomState(joined.roomState, force = true) }
                return
            }
            val now = android.os.SystemClock.elapsedRealtime()
            val index = player.currentMediaItemIndex.coerceAtLeast(0)
            val isEcho =
                isTogetherApplyingRemote() ||
                    (now < togetherSuppressEchoUntilElapsedMs && togetherLastRemoteAppliedIndex == index)
            if (!isEcho) {
                val trackId = (mediaItem?.metadata ?: player.currentMetadata)?.id?.trim().orEmpty()
                requestTogetherControl(
                    if (trackId.isBlank()) {
                        moe.rukamori.archivetune.together.ControlAction.SeekToIndex(
                            index = index,
                            positionMs = player.currentPosition.coerceAtLeast(0L),
                        )
                    } else {
                        moe.rukamori.archivetune.together.ControlAction.SeekToTrack(
                            trackId = trackId,
                            positionMs = player.currentPosition.coerceAtLeast(0L),
                        )
                    },
                )
            }
        }

        val timelineEmpty = player.currentTimeline.isEmpty || player.mediaItemCount == 0 || player.currentMediaItem == null
        currentMediaMetadata.value = if (timelineEmpty) null else (mediaItem?.metadata ?: player.currentMetadata)

        widgetUpdater.update()

        scrobbleManager?.onSongStop()

        if (!timelineEmpty &&
            dataStore.get(AutoLoadMoreKey, true) &&
            reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
            player.repeatMode == REPEAT_MODE_OFF
        ) {
            // No redundant seeding update check.
        }

        // Auto-load more from queue if available
        if (!suppressAutoPlayback &&
            !timelineEmpty &&
            queueAutoExtendAllowed &&
            currentMediaMetadata.value?.isPodcast != true &&
            dataStore.get(AutoLoadMoreKey, true) &&
            reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
            player.mediaItemCount - player.currentMediaItemIndex <= 5 &&
            currentQueue.hasNextPage() &&
            player.repeatMode == REPEAT_MODE_OFF
        ) {
            scope.launch(SilentHandler) {
                val queue = currentQueue
                val hideExplicit = dataStore.get(HideExplicitKey, false)
                val hideVideo = dataStore.get(HideVideoKey, false)
                val page = queue.nextPage().filterPlaybackContent(hideExplicit, hideVideo)
                val nextItems = if (queue.nextPageRepeatsLastItem()) page.drop(1) else page
                val mediaItems =
                    if (queue is YouTubeQueue &&
                        queue.followAutomixPreview &&
                        dataStore.get(AvoidAutoplayRepeatsKey, true)
                    ) {
                        withoutAutoplayRepeats(queue, nextItems, hideExplicit, hideVideo)
                    } else {
                        nextItems
                    }
                // Another queue was started while the songs were loading.
                if (currentQueue !== queue) return@launch
                if (player.playbackState != STATE_IDLE) {
                    player.addMediaItems(mediaItems)
                } else {
                    requestDiscordSync(
                        reason = "player_idle_after_queue_extension",
                        force = true,
                    )
                }
            }
        }

        if (!suppressAutoPlayback &&
            !timelineEmpty &&
            queueAutoExtendAllowed &&
            dataStore.get(AutoLoadMoreKey, true) &&
            reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
            player.repeatMode == REPEAT_MODE_OFF &&
            player.mediaItemCount - player.currentMediaItemIndex <= 3 &&
            !currentQueue.hasNextPage()
        ) {
            onInfiniteQueueEnabled()
        }

        if (player.playWhenReady && player.playbackState == Player.STATE_READY && player.currentMetadata?.isPodcast != true) {
            scrobbleManager?.onSongStart(player.currentMetadata, duration = player.duration)
        }

        scope.launch {
            val shouldSave = withContext(Dispatchers.IO) { dataStore.get(PersistentQueueKey, true) }
            if (shouldSave) {
                saveQueueToDisk()
            }
        }
        ensurePresenceManager()
        if (!isCrossfading) {
            scheduleCrossfade()
        }
    }

    private fun isCurrentPlaybackItemLocal(currentMediaMetadata: MediaMetadata): Boolean =
        currentSong.value?.song?.isLocal == true ||
            currentMediaMetadata.id.trim().isLocalMediaId() ||
            player.currentMediaItem
                ?.localConfiguration
                ?.uri
                ?.shouldBypassPlayerCache() == true

    override fun onTracksChanged(tracks: Tracks) {
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val selection = activeModuleAudio[mediaId] ?: return
        val sampleRate =
            tracks.groups
                .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                ?.takeIf { it.length > 0 }
                ?.getTrackFormat(0)
                ?.sampleRate
                ?.takeIf { it > 0 }
        ioScope.launch {
            val stored = database.getFormatByIdBlocking(mediaId) ?: return@launch
            if (sampleRate != null && stored.sampleRate == null) {
                database.updateLocalAudioMetadata(mediaId, stored.bitrate, sampleRate)
            }
            if (stored.contentLength <= 0) {
                val size = moduleStreamSize(selection)
                if (size > 0) database.updateFormatContentLength(mediaId, size)
            }
        }
    }

    private fun moduleStreamSize(selection: ModuleAudioSelection): Long {
        ContentMetadata
            .getContentLength(playerCache.getContentMetadata(selection.cacheKey))
            .takeIf { it > 0 }
            ?.let { return it }
        val completed =
            downloadUtil.downloadManager.downloadIndex
                .getDownload(selection.originalId)
                ?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
        if (!completed) return 0
        return downloadCache.getCachedSpans(selection.cacheKey).sumOf { span -> span.length.coerceAtLeast(0L) }
    }

    override fun onPlaybackStateChanged(
        @Player.State playbackState: Int,
    ) {
        super.onPlaybackStateChanged(playbackState)

        updateHistoryTrackingPlaybackState()
        if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
            enqueueCurrentHistorySessionForFinalization()
            if (!isCrossfading || playbackState == Player.STATE_IDLE) {
                // ENDED is the end of the queue and IDLE a failure that error recovery handles.
                cancelCrossfade(resetVolume = true, resetPauseAtEnd = true, resumeEndOfItemPause = false)
            }
            if (playbackState == Player.STATE_ENDED &&
                !suppressAutoPlayback &&
                queueAutoExtendAllowed &&
                player.currentMetadata?.isPodcast != true &&
                dataStore.get(AutoLoadMoreKey, true) &&
                player.repeatMode == REPEAT_MODE_OFF &&
                player.currentMediaItem != null
            ) {
                onInfiniteQueueEnabled()
            }
        } else if (playbackState == Player.STATE_READY) {
            // Reaching READY means the current track loaded successfully, which breaks any run of
            // consecutive playback errors. Without this reset the auto-skip runaway guard keeps
            // counting failures across the whole session, so after a few scattered bad tracks it
            // stops skipping and leaves the error on screen (notably on Android Auto) even while
            // playable songs remain in the queue.
            resetConsecutivePlaybackErrors()
            scheduleCrossfade()
        }

        widgetUpdater.update()
        widgetUpdater.updateProgressTracking()

        scope.launch {
            val shouldSave = withContext(Dispatchers.IO) { dataStore.get(PersistentQueueKey, true) }
            if (shouldSave) {
                saveQueueToDisk()
            }
        }
    }

    override fun onPlayWhenReadyChanged(
        playWhenReady: Boolean,
        reason: Int,
    ) {
        super.onPlayWhenReadyChanged(playWhenReady, reason)
        lastPlayWhenReadyChangeReason = reason
        if (!playWhenReady && !preservingPlaybackResume) {
            cancelPendingPlaybackResumes()
        }
        secondaryCrossfadePlayer?.let { secondaryPlayer ->
            if (isCrossfading) {
                val isEndOfOutgoingItemPause =
                    !playWhenReady &&
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                        crossfadePlaybackRequested &&
                        (localPlayer.pauseAtEndOfMediaItems || crossfadeHandoffInProgress)
                if (!isEndOfOutgoingItemPause) {
                    crossfadePlaybackRequested = playWhenReady
                    secondaryPlayer.playWhenReady = crossfadePlaybackRequested
                    if (crossfadePlaybackRequested) {
                        secondaryPlayer.play()
                    } else {
                        secondaryPlayer.pause()
                    }
                } else if (!crossfadeHandoffInProgress) {
                    secondaryPlayer.playWhenReady = crossfadePlaybackRequested
                    if (crossfadePlaybackRequested) {
                        secondaryPlayer.play()
                    }
                }
            }
        }
        if (playWhenReady && !isCrossfading) {
            scheduleCrossfade()
        } else if (!playWhenReady && !isCrossfading) {
            crossfadeTriggerJob?.cancel()
            crossfadeTriggerJob = null
            localPlayer.pauseAtEndOfMediaItems = false
            releaseSecondaryCrossfadePlayer()
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                // ExoPlayer paused at the end of the outgoing song on its playback thread, but the
                // pause reached this thread only after the crossfade had already finished or been
                // cancelled, so nothing is left to take over. This used to be read as a user pause.
                // Resumed from a fresh main-loop pass, outside the player's listener dispatch.
                scope.launch { resumeIfPausedAtCrossfadeEnd("late_end_of_item_pause") }
            }
        }
    }

    override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
        super.onPlaybackParametersChanged(playbackParameters)
        secondaryCrossfadePlayer?.playbackParameters = playbackParameters
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        super.onIsPlayingChanged(isPlaying)
        secondaryCrossfadePlayer?.let { secondaryPlayer ->
            if (isCrossfading && !crossfadeHandoffInProgress) {
                val isEndOfOutgoingItemPause =
                    !isPlaying &&
                        !player.playWhenReady &&
                        crossfadePlaybackRequested &&
                        localPlayer.pauseAtEndOfMediaItems
                if (isPlaying || isEndOfOutgoingItemPause) {
                    secondaryPlayer.play()
                } else {
                    secondaryPlayer.pause()
                }
            }
        }
        if (isPlaying && !isCrossfading) {
            scheduleCrossfade()
        }
        updateAudiblePlaybackRecovery()

        widgetUpdater.update()
        widgetUpdater.updateProgressTracking()
    }

    private fun updateNextStreamPreload() {
        val configuration = playbackPreloadConfiguration
        if (configuration == null || !configuration.enabled || player.playbackState != Player.STATE_READY) {
            nextStreamPreloader.cancel()
            return
        }

        val nextMediaItemIndex = player.nextMediaItemIndex
        if (nextMediaItemIndex == C.INDEX_UNSET ||
            nextMediaItemIndex == player.currentMediaItemIndex ||
            nextMediaItemIndex !in 0 until player.mediaItemCount
        ) {
            nextStreamPreloader.cancel()
            return
        }

        val nextMediaItem = player.getMediaItemAt(nextMediaItemIndex)
        val nextMediaId =
            (nextMediaItem.localConfiguration?.customCacheKey ?: nextMediaItem.mediaId)
                .trim()
                .takeIf(String::isNotEmpty)
        val currentMediaId =
            player.currentMediaItem
                ?.let { mediaItem -> mediaItem.localConfiguration?.customCacheKey ?: mediaItem.mediaId }
                ?.trim()
                ?.takeIf(String::isNotEmpty)
        val nextUri = nextMediaItem.localConfiguration?.uri
        if (nextMediaId == null ||
            nextMediaId == currentMediaId ||
            nextMediaId.isLocalMediaId() ||
            nextUri == null ||
            nextUri.shouldBypassYouTubeResolver()
        ) {
            nextStreamPreloader.cancel()
            return
        }

        nextStreamPreloader.updateTarget(
            request =
                AudioStreamRequest(
                    mediaId = nextMediaId,
                    playlistId = null,
                    quality = configuration.quality,
                    networkMetered = false,
                    purpose = StreamPurpose.PLAYBACK,
                    authState = configuration.authState,
                    pinnedFormatId = null,
                    moduleMetadata = nextMediaItem.metadata?.moduleMatchMetadata(),
                ),
        )
    }

    override fun onEvents(
        player: Player,
        events: Player.Events,
    ) {
        if (events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED,
            )
        ) {
            updateNextStreamPreload()
            reconcileNextTrackCaching()
        }
        if (events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED,
            )
        ) {
            requestOfficialAudioSubstitution()
        }
        if (events.containsAny(
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED,
            ) && !events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) && ::widgetUpdater.isInitialized
        ) {
            widgetUpdater.update()
        }
        if (events.containsAny(
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
            )
        ) {
            reconcileNextTrackCaching()
        }
        val currentMediaId = player.currentMediaItem?.mediaId
        if (currentMediaId == null && currentHistoryMediaId != null) {
            beginHistorySession(null, forceNew = true)
        } else if (currentHistoryMediaId == null && currentMediaId != null) {
            beginHistorySession(currentMediaId)
        }
        if (player.playerError == null &&
            events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY)
        ) {
            playbackErrorRecoveryJob?.cancel()
            playbackErrorRecoveryJob = null
        }
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            playbackStreamRecoveryTracker.onMediaItemChanged(currentMediaId)
            modulePlaybackRecoveryPolicy.onMediaItemChanged(currentMediaId)
        }
        if (
            (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_READY) ||
            (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && player.isPlaying)
        ) {
            if (player.isPlaying || (player.playbackState == Player.STATE_READY && !player.playWhenReady)) {
                playbackStreamRecoveryTracker.onPlaybackRecovered(currentMediaId)
                modulePlaybackRecoveryPolicy.onPlaybackRecovered(currentMediaId)
            }
            ensureAudiblePlaybackVolume("player_event")
        }
        if (events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
            )
        ) {
            updateAudiblePlaybackRecovery()
        }
        if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) {
            currentMediaMetadata.value = player.currentMetadata
        }
        if (events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
            )
        ) {
            updateHistoryTrackingPlaybackState()
        }
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest &&
            events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
        ) {
            if (!joined.roomState.settings.allowGuestsToControlPlayback) {
                scope.launch(SilentHandler) { applyRemoteRoomState(joined.roomState, force = true) }
            } else {
                val now = android.os.SystemClock.elapsedRealtime()
                val playWhenReady = this.player.playWhenReady
                val isEcho =
                    isTogetherApplyingRemote() ||
                        (
                            now < togetherSuppressEchoUntilElapsedMs &&
                                togetherLastRemoteAppliedPlayWhenReady != null &&
                                togetherLastRemoteAppliedPlayWhenReady == playWhenReady
                        )
                if (!isEcho) {
                    val action =
                        if (playWhenReady) {
                            moe.rukamori.archivetune.together.ControlAction.Play
                        } else {
                            moe.rukamori.archivetune.together.ControlAction.Pause
                        }
                    requestTogetherControl(action)
                }
            }
        }
        if (events.contains(Player.EVENT_DEVICE_VOLUME_CHANGED)) {
            handleDeviceMuteStateChanged()
        }
        if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) && isDeviceMutedNow() && this.player.playWhenReady) {
            handleDeviceMuteStateChanged(playbackRequestedWhileMuted = true)
        }
        if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
            (this.player.playbackState == Player.STATE_IDLE || this.player.playbackState == Player.STATE_ENDED)
        ) {
            wasAutoPausedByDeviceMute = false
            unregisterMuteRecoveryObserver()
            updateAudiblePlaybackRecovery()
        }
        if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
            isDeviceMutedNow() &&
            this.player.playWhenReady
        ) {
            handleDeviceMuteStateChanged(playbackRequestedWhileMuted = true)
        }
        if (events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
            )
        ) {
            if (player.playWhenReady) {
                ensureAudioFocusForActivePlayback()
            }
            updateWakeLock()
            if (hasResumablePlaybackNotification()) {
                cancelIdleStop()
                promoteToStartedService()
                ensureStartedAsForeground()
            } else {
                scheduleStopIfIdle()
            }
        }

        if (events.containsAny(EVENT_TIMELINE_CHANGED, EVENT_POSITION_DISCONTINUITY)) {
            currentMediaMetadata.value = player.currentMetadata
            requestDiscordSync(
                reason = "timeline_or_position_discontinuity",
                force = true,
            )
            val currentMediaId = player.currentMediaItem?.mediaId
            val currentMetadata = player.currentMetadata
            val currentDuration = player.duration
            val currentPosition = player.currentPosition
            scope.launch {
                try {
                    if (currentMetadata?.isPodcast == true) return@launch
                    val song = if (currentMediaId != null) withContext(Dispatchers.IO) { database.song(currentMediaId).first() } else null
                    val finalSong =
                        resolvePresenceSong(
                            dbSong = song,
                            mediaMetadata = currentMetadata,
                            durationMs = currentDuration,
                        ) ?: return@launch
                    try {
                        val lbEnabled = dataStore.get(ListenBrainzEnabledKey, false)
                        val lbToken = dataStore.get(ListenBrainzTokenKey, "")
                        val historyPaused = dataStore.get(PauseListenHistoryKey, false)
                        if (lbEnabled && !lbToken.isNullOrBlank() && !historyPaused) {
                            scope.launch(Dispatchers.IO) {
                                try {
                                    ListenBrainzManager.submitPlayingNow(
                                        this@MusicService,
                                        lbToken,
                                        finalSong,
                                        currentPosition,
                                    )
                                } catch (ie: Exception) {
                                    Timber.tag("MusicService").v(ie, "ListenBrainz playing_now submit failed on transition")
                                }
                            }
                        }

                        // Last.fm now playing - handled by ScrobbleManager
                    } catch (_: Exception) {
                    }
                } catch (e: Exception) {
                    Timber.tag("MusicService").v(e, "timeline/position follow-up work failed")
                }
            }
        }
        if (events.contains(EVENT_TIMELINE_CHANGED) && !isCrossfading) {
            scheduleCrossfade()
        }

        // Also handle immediate update for play state and media item transition events explicitly
        if (events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
            )
        ) {
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                currentMediaMetadata.value = player.currentMetadata
            }
            requestDiscordSync(
                reason = "is_playing_or_media_item_transition",
                force = true,
            )
            // Capture player state on Main thread
            val currentMediaId = player.currentMediaItem?.mediaId
            val currentMetadata = player.currentMetadata
            val currentPosition = player.currentPosition
            val currentDuration = player.duration
            val isPlaying = player.isPlaying

            scope.launch {
                try {
                    if (currentMetadata?.isPodcast == true) return@launch
                    val song =
                        if (currentMediaId !=
                            null
                        ) {
                            withContext(Dispatchers.IO) { database.song(currentMediaId).first() }
                        } else {
                            null
                        }
                    val finalSong =
                        resolvePresenceSong(
                            dbSong = song,
                            mediaMetadata = currentMetadata,
                            durationMs = currentDuration,
                        ) ?: return@launch
                    try {
                        val lbEnabled = withContext(Dispatchers.IO) { dataStore.get(ListenBrainzEnabledKey, false) }
                        val lbToken = withContext(Dispatchers.IO) { dataStore.get(ListenBrainzTokenKey, "") }
                        val historyPaused = withContext(Dispatchers.IO) { dataStore.get(PauseListenHistoryKey, false) }
                        if (lbEnabled && !lbToken.isNullOrBlank() && !historyPaused) {
                            scope.launch(Dispatchers.IO) {
                                try {
                                    ListenBrainzManager.submitPlayingNow(this@MusicService, lbToken, finalSong, currentPosition)
                                } catch (ie: Exception) {
                                    Timber
                                        .tag(
                                            "MusicService",
                                        ).v(ie, "ListenBrainz playing_now submit failed for isPlaying/mediaTransition")
                                }
                            }
                        }

                        // Last.fm now playing - handled by ScrobbleManager
                    } catch (_: Exception) {
                    }
                } catch (e: Exception) {
                    Timber.tag("MusicService").v(e, "isPlaying/mediaTransition follow-up work failed")
                }
            }
        }

        if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED)) {
            // Scrobble: Track play/pause state
            if (player.currentMetadata?.isPodcast != true) {
                scrobbleManager?.onPlayerStateChanged(player.isPlaying, player.currentMetadata, duration = player.duration)
            }
        }

        // Persist queue on play/pause so a force-stop right after pausing still restores the correct position
        if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) && player.mediaItemCount > 0) {
            scope.launch(SilentHandler) {
                if (withContext(Dispatchers.IO) { dataStore.get(PersistentQueueKey, true) }) {
                    saveQueueToDisk()
                }
            }
        }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        super.onPositionDiscontinuity(oldPosition, newPosition, reason)
        val isSeekDiscontinuity =
            reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
        if (isSeekDiscontinuity) {
            // Record which way a cross-track seek went so an auto-skip past a failed track can keep
            // moving the same way the user just navigated.
            if (newPosition.mediaItemIndex != oldPosition.mediaItemIndex) {
                lastCrossTrackSeekWasBackward =
                    isBackwardInPlayOrder(oldPosition.mediaItemIndex, newPosition.mediaItemIndex)
            }
            if (!crossfadeHandoffInProgress) {
                cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
            }
        }
        if (!isCrossfading && !crossfadeHandoffInProgress) {
            scheduleCrossfade()
        }
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        updateNotification()
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest) {
            if (!isTogetherApplyingRemote()) {
                if (!joined.roomState.settings.allowGuestsToControlPlayback) {
                    scope.launch(SilentHandler) { applyRemoteRoomState(joined.roomState, force = true) }
                    return
                }
                requestTogetherControl(
                    moe.rukamori.archivetune.together.ControlAction.SetShuffleEnabled(
                        shuffleEnabled = shuffleModeEnabled,
                    ),
                )
            }
            return
        }
        if (shuffleModeEnabled) {
            applyCurrentFirstShuffleOrder()
        }

        // Save state when shuffle mode changes - must be on Main thread to access player
        scope.launch {
            if (dataStore.get(PersistentQueueKey, true)) {
                saveQueueToDisk()
            }
        }
        if (!isCrossfading) {
            scheduleCrossfade()
        }
    }

    /**
     * "Repeat one" replays the current song a single time. Once that replay has started, repeat is
     * switched off so that playback continues with the rest of the queue when the song ends.
     */
    private fun consumeSingleRepeat() {
        if (player.repeatMode != REPEAT_MODE_ONE) return
        // "Repeat infinitely" is the same player mode, but it must keep looping the song.
        if (repeatSongInfinitely.value) return
        if (isTogetherGuestSession()) return
        player.repeatMode = REPEAT_MODE_OFF
    }

    /**
     * True while the current song loops forever. The player is in [REPEAT_MODE_ONE] for both
     * "repeat once" and "repeat infinitely"; only this flag tells them apart.
     */
    val repeatSongInfinitely = MutableStateFlow(false)

    /** Repeat state as shown to the user; see [REPEAT_MODE_SONG_INFINITE]. */
    fun displayRepeatMode(): Int =
        if (player.repeatMode == REPEAT_MODE_ONE && repeatSongInfinitely.value) {
            REPEAT_MODE_SONG_INFINITE
        } else {
            player.repeatMode
        }

    /** Repeat button cycle: off -> repeat song once -> repeat song infinitely -> off. */
    fun cycleRepeatMode() {
        when {
            player.repeatMode == REPEAT_MODE_OFF -> {
                repeatSongInfinitely.value = false
                player.repeatMode = REPEAT_MODE_ONE
            }

            player.repeatMode == REPEAT_MODE_ONE && !repeatSongInfinitely.value -> {
                // The player mode does not change, so no onRepeatModeChanged follows: refresh the
                // media controls (notification, Android Auto) explicitly.
                repeatSongInfinitely.value = true
                updateNotification()
            }

            else -> {
                repeatSongInfinitely.value = false
                player.repeatMode = REPEAT_MODE_OFF
            }
        }
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
        if (repeatMode != REPEAT_MODE_ONE) repeatSongInfinitely.value = false
        updateNotification()
        val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
        if (joined?.role is moe.rukamori.archivetune.together.TogetherRole.Guest) {
            if (!isTogetherApplyingRemote()) {
                if (!joined.roomState.settings.allowGuestsToControlPlayback) {
                    scope.launch(SilentHandler) { applyRemoteRoomState(joined.roomState, force = true) }
                    return
                }
                requestTogetherControl(
                    moe.rukamori.archivetune.together.ControlAction.SetRepeatMode(
                        repeatMode = repeatMode,
                    ),
                )
            }
            return
        }
        scope.launch {
            dataStore.edit { settings ->
                settings[RepeatModeKey] = repeatMode
            }
        }

        // Save state when repeat mode changes - must be on Main thread to access player
        scope.launch {
            if (dataStore.get(PersistentQueueKey, true)) {
                saveQueueToDisk()
            }
        }
        if (!isCrossfading) {
            scheduleCrossfade()
        }
    }

    /**
     * Whether a move from [fromIndex] to [toIndex] goes back in play order. The queue index alone
     * cannot tell: with shuffle on, the next song often sits at a lower index, and a forward skip
     * read as "previous" sent the next auto-skip back to the song that had just failed.
     */
    private fun isBackwardInPlayOrder(
        fromIndex: Int,
        toIndex: Int,
    ): Boolean {
        val timeline = player.currentTimeline
        val count = timeline.windowCount
        if (fromIndex !in 0 until count || toIndex !in 0 until count) return toIndex < fromIndex
        val shuffle = player.shuffleModeEnabled
        val stepRepeatMode = if (player.repeatMode == REPEAT_MODE_ALL) REPEAT_MODE_ALL else REPEAT_MODE_OFF
        if (timeline.getNextWindowIndex(fromIndex, stepRepeatMode, shuffle) == toIndex) return false
        if (timeline.getPreviousWindowIndex(fromIndex, stepRepeatMode, shuffle) == toIndex) return true
        // A jump over several songs: compare both positions in play order.
        var fromPosition = -1
        var toPosition = -1
        var index = timeline.getFirstWindowIndex(shuffle)
        var position = 0
        while (index != C.INDEX_UNSET && position < count && (fromPosition < 0 || toPosition < 0)) {
            if (index == fromIndex) fromPosition = position
            if (index == toIndex) toPosition = position
            index = timeline.getNextWindowIndex(index, REPEAT_MODE_OFF, shuffle)
            position++
        }
        if (fromPosition < 0 || toPosition < 0) return toIndex < fromIndex
        return toPosition < fromPosition
    }

    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)
        logPlaybackFailure(error)
        val snapshot = capturePlaybackRecoverySnapshot() ?: return
        playbackErrorRecoveryJob?.cancel()
        playbackErrorRecoveryJob = scope.launch {
            handlePlaybackError(error, snapshot)
        }
    }

    private fun PlaybackException.isContentUnavailable(): Boolean =
        generateSequence(this as Throwable) { it.cause }
            .take(16)
            .any { cause ->
                (cause is PlaybackException &&
                    cause.errorCode == ERROR_CODE_CONTENT_UNAVAILABLE) ||
                    (cause is YoutubeiException &&
                        (cause.kind == YoutubeiFailureKind.UNAVAILABLE ||
                            cause.kind == YoutubeiFailureKind.NO_FORMAT))
            }

    private fun PlaybackException.isCachedStreamMismatch(): Boolean =
        generateSequence(this as Throwable) { it.cause }
            .take(16)
            .any { cause ->
                cause is Cache.CacheException && cause.message == CACHED_STREAM_MISMATCH_MESSAGE
            }

    /**
     * Archives a playback failure together with the stream URL that failed. Logged at error level
     * under the MusicService tag, which the error log files as a playback error.
     */
    private fun logPlaybackFailure(error: PlaybackException) {
        runCatching {
            val mediaItem = player.currentMediaItem
            val mediaId = mediaItem?.mediaId
            // The HTTP failure carries the exact request URL; otherwise fall back to the URL the
            // resolver produced for this item, then to the item's own URI (local files).
            val failedRequestUrl =
                generateSequence(error as Throwable) { it.cause }
                    .take(16)
                    .filterIsInstance<HttpDataSource.HttpDataSourceException>()
                    .firstOrNull()
                    ?.dataSpec
                    ?.uri
                    ?.toString()
            if (error.isContentUnavailable()) {
                val knownUnplayable =
                    generateSequence(error as Throwable) { it.cause }
                        .take(16)
                        .filterIsInstance<KnownUnplayableContentException>()
                        .firstOrNull()
                if (knownUnplayable != null) {
                    // Already archived when YouTube first refused it; archiving every repeat skip
                    // would flood the error log with the same song.
                    Timber.tag("MusicService").i(
                        "Skipped %s again without re-checking: %s",
                        mediaId ?: "unknown",
                        knownUnplayable.message,
                    )
                    return@runCatching
                }
                // No stream client could play the item (deleted, private, region-blocked, or refused
                // by every client), so it is skipped. The skip is visible to the listener and the
                // brief error dialog closes with it, so it is archived as a playback error together
                // with the resolver's reason and the clients it tried.
                val resolutionFailure =
                    generateSequence(error as Throwable) { it.cause }
                        .take(16)
                        .filterIsInstance<YoutubeiException>()
                        .firstOrNull()
                Timber.tag("MusicService").e(
                    "Skipped unplayable content %s (%s, %s): %s",
                    mediaId ?: "unknown",
                    error.errorCodeName,
                    resolutionFailure?.kind ?: "no resolver failure",
                    resolutionFailure?.message
                        ?: generateSequence(error as Throwable) { it.cause }
                            .take(16)
                            .lastOrNull { !it.message.isNullOrBlank() }
                            ?.message
                        ?: error.errorCodeName,
                )
                return@runCatching
            }
            if (!isNetworkCurrentlyConnected() && error.isTransientNetworkFailure()) {
                // Offline and the stream could not be fetched: handlePlaybackError waits for the
                // network and resumes, so this is an expected state rather than a playback bug.
                Timber.tag("MusicService").w(
                    "Offline; waiting for network to play %s (%s)",
                    mediaId ?: "unknown",
                    error.errorCodeName,
                )
                return@runCatching
            }
            val streamUrl =
                failedRequestUrl
                    ?: mediaId?.let(lastResolvedStreamUrls::get)
                    ?: mediaItem?.localConfiguration?.uri?.toString()
            if (mediaId != null && mediaId !in cacheBypassMediaIds && error.isCachedStreamMismatch()) {
                // The partially cached audio belongs to another format than the freshly resolved
                // stream. handlePlaybackError drops that cache once and replays from the network,
                // so only a repeat of this failure is a real error.
                Timber.tag("MusicService").w(
                    "Cached audio of %s does not match the resolved stream; replaying from the network",
                    mediaId,
                )
                return@runCatching
            }
            val streamHttpFailure = findStreamHttpFailure(error)
            if (streamHttpFailure != null && streamHttpFailure.responseCode in RETRYABLE_STREAM_RESPONSE_CODES) {
                // handlePlaybackError re-resolves the stream and retries; only a failure it cannot
                // recover from is archived as a playback error (logStreamHttpFailure).
                Timber.tag("MusicService").w(
                    "Stream HTTP %d for %s; re-resolving the stream (%s)",
                    streamHttpFailure.responseCode,
                    mediaId ?: "unknown",
                    streamUrl?.let { redactStreamUrlForLog(it) } ?: "not resolved",
                )
                return@runCatching
            }
            Timber.tag("MusicService").e(
                error,
                "Playback error for %s (%s, code %d); stream URL: %s",
                mediaId ?: "unknown",
                error.errorCodeName,
                error.errorCode,
                streamUrl?.let { redactStreamUrlForLog(it) } ?: "not resolved",
            )
        }
    }

    /**
     * Archives a stream HTTP failure that [handlePlaybackError] could not recover from by
     * re-resolving the stream. Logged at error level under the MusicService tag, like
     * [logPlaybackFailure], which deferred it.
     */
    private fun logStreamHttpFailure(
        error: PlaybackException,
        mediaId: String,
        responseException: HttpDataSource.InvalidResponseCodeException,
    ) {
        Timber.tag("MusicService").e(
            error,
            "Playback error for %s (%s, code %d) after stream recovery failed; stream URL: %s",
            mediaId,
            error.errorCodeName,
            error.errorCode,
            redactStreamUrlForLog(responseException.dataSpec.uri.toString()),
        )
    }

    /** Drops the listener's IP and the PO token from a googlevideo URL before it is logged. */
    private fun redactStreamUrlForLog(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url
        val present = LOGGED_STREAM_URL_REDACTED_PARAMETERS.filter { parsed.queryParameter(it) != null }
        if (present.isEmpty()) return url
        val builder = parsed.newBuilder()
        present.forEach { name -> builder.setQueryParameter(name, "REDACTED") }
        return builder.build().toString()
    }

    /**
     * Lets the module that supplied [selection] decide how its own stream failure is handled: retry
     * with a fresh stream, fall back to the next module or YouTube Music, or fail. Returns true when
     * playback was restarted or the error no longer applies, and false when the usual skip/stop
     * handling should run.
     */
    private suspend fun recoverModulePlaybackError(
        error: PlaybackException,
        recoverySnapshot: PlaybackRecoverySnapshot,
        selection: ModuleAudioSelection,
    ): Boolean {
        val mediaId = recoverySnapshot.mediaId
        val outcome = moduleSourceOutcomes[mediaId]
        if (outcome is ModuleSourceOutcome.Selected && outcome.offline) return false
        val httpStatus = findStreamHttpFailure(error)?.responseCode
        val category = ModulePlaybackRecoveryPolicy.category(error.errorCode, httpStatus)
        val duration = player.duration.takeIf { it > 0L && it != C.TIME_UNSET }
        val failure =
            ModulePlaybackFailure(
                category = category.id,
                errorCode = error.errorCode,
                errorCodeName = error.errorCodeName,
                httpStatus = httpStatus,
                positionMs = recoverySnapshot.positionMs,
                durationMs = duration,
                attempt = modulePlaybackRecoveryPolicy.retriesUsed(mediaId, selection.module.id) + 1,
                variant = selection.stream.variant,
                mimeType = selection.stream.mimeType,
            )
        val decision = withContext(Dispatchers.IO) { moduleAudio.handlePlaybackError(selection, failure) }
        if (player.currentMediaItem?.mediaId != mediaId || player.playerError !== error) return true
        return when (val step = modulePlaybackRecoveryPolicy.step(mediaId, selection.module.id, decision)) {
            is ModulePlaybackRecoveryStep.Retry -> {
                val refreshed =
                    withContext(Dispatchers.IO) {
                        if (category == ModulePlaybackErrorCategory.PARSING || category == ModulePlaybackErrorCategory.DECODING) {
                            try {
                                playerCache.removeResource(selection.cacheKey)
                            } catch (failure: IOException) {
                                Timber.tag("MusicService").w(failure, "Failed to remove module stream cache for %s", mediaId)
                            }
                        }
                        moduleAudio.retry(selection, failure.copy(attempt = step.attempt))
                    } ?: return false
                if (player.currentMediaItem?.mediaId != mediaId || player.playerError !== error) return true
                Timber.tag("MusicService").i(
                    "Retrying module playback for %s (attempt %d, variant %s)",
                    mediaId,
                    step.attempt,
                    refreshed.stream.variant,
                )
                preparePlaybackFromSnapshot(recoverySnapshot)
            }

            ModulePlaybackRecoveryStep.Fallback -> {
                moduleAudio.exclude(mediaId, selection.module.id)
                Timber.tag("MusicService").i("Module requested fallback for %s", mediaId)
                preparePlaybackFromSnapshot(recoverySnapshot)
            }

            is ModulePlaybackRecoveryStep.Fail -> {
                Timber.tag("MusicService").w(
                    "Module %s stopped playback of %s: %s",
                    selection.module.id,
                    mediaId,
                    step.message ?: "no reason given",
                )
                false
            }

            ModulePlaybackRecoveryStep.Default -> false
        }
    }

    private suspend fun handlePlaybackError(
        error: PlaybackException,
        recoverySnapshot: PlaybackRecoverySnapshot,
    ) {
        val currentMediaId = recoverySnapshot.mediaId
        // Module streams are not YouTube streams: the YouTube-specific recovery below cannot help
        // them, so the module that supplied the stream decides first, then the usual skip/stop runs.
        activeModuleAudio[currentMediaId]?.let { selection ->
            if (!recoverModulePlaybackError(error, recoverySnapshot, selection)) {
                if (dataStore.get(AutoSkipNextOnErrorKey, true)) skipOnError() else stopOnError()
            }
            return
        }
        val isLocalMedia = currentMediaId.isLocalMediaId() ||
            player.currentMediaItem?.localConfiguration?.uri?.shouldBypassPlayerCache() == true
        val (isFullyDownloadedMedia, hasAnyCachedData) = withContext(Dispatchers.IO) {
            if (isLocalMedia || currentMediaId in cacheBypassMediaIds) {
                false to false
            } else {
                try {
                    downloadCache.isFullyCached(currentMediaId) to
                        (downloadCache.getCachedSpans(currentMediaId).isNotEmpty() ||
                            playerCache.getCachedSpans(currentMediaId).isNotEmpty())
                } catch (failure: IOException) {
                    Timber.tag("MusicService").w(failure, "Failed to inspect playback cache for %s", currentMediaId)
                    false to true
                }
            }
        }
        if (player.currentMediaItem?.mediaId != currentMediaId || player.playerError !== error) return

        // Content is permanently unavailable (deleted, geo-blocked, age-restricted without login,
        // or no playable format).  Skip immediately – no retry is useful.
        // The resolver's PlaybackException reaches onPlayerError wrapped in an ExoPlaybackException
        // ("Source error") via Loader.UnexpectedLoaderException, so the outer error code is a generic
        // IO code: inspect the whole cause chain rather than only the top-level code.
        val isContentUnavailable = error.isContentUnavailable()
        val unavailableMediaId = lastUnavailableMediaId
        lastUnavailableMediaId = null
        if (isContentUnavailable &&
            unavailableMediaId != null &&
            unavailableMediaId != currentMediaId &&
            !isTogetherGuestSession()
        ) {
            // The unavailable stream belongs to an upcoming queue item that ExoPlayer was buffering
            // ahead; the current song itself is fine. Drop the unplayable item(s) from the queue and
            // resume the current song where it stopped instead of stopping/skipping it.
            val currentIndex = player.currentMediaItemIndex
            val upcomingIndices =
                (0 until player.mediaItemCount).filter { index ->
                    index != currentIndex && player.getMediaItemAt(index).mediaId == unavailableMediaId
                }
            if (upcomingIndices.isNotEmpty()) {
                Timber.tag("MusicService").i(
                    "Removing unavailable upcoming item %s and resuming %s",
                    unavailableMediaId,
                    currentMediaId,
                )
                upcomingIndices.sortedDescending().forEach { index ->
                    if (!restoreOfficialAudioSourceAt(index)) player.removeMediaItem(index)
                }
                if (preparePlaybackFromSnapshot(recoverySnapshot)) return
            }
        }
        if (!isLocalMedia &&
            !isFullyDownloadedMedia &&
            isContentUnavailable &&
            !recoverySnapshot.playWhenReady &&
            !isTogetherGuestSession()
        ) {
            // Nothing asked to play this song: it was only prepared, typically as the current song
            // of the queue restored at app start. It can never play, so it leaves the queue instead
            // of greeting every start with an error dialog.
            if (restoreOfficialAudioSource()) return
            removeUnavailablePreparedItem(currentMediaId)
            return
        }
        if (!isLocalMedia && !isFullyDownloadedMedia && isContentUnavailable) {
            // No retry can help, so skip the whole recovery chain; still honour the user's
            // "skip to next on error" choice instead of always skipping.
            Timber.tag("MusicService").i("Unavailable content, not retrying: %s", currentMediaId)
            if (dataStore.get(AutoSkipNextOnErrorKey, true)) skipOnError(contentUnavailable = true) else stopOnError()
            return
        }

        if (!isLocalMedia && isCacheCorruptionError(error, hasAnyCachedData)) {
            if (!isNetworkCurrentlyConnected()) {
                waitOnNetworkError()
                return
            }
            if (cacheBypassMediaIds.add(currentMediaId)) {
                Timber.tag("MusicService").w(
                    error,
                    "Retrying %s from the network after a cache or truncated stream failure",
                    currentMediaId,
                )
                resolveAudioStream.invalidate(currentMediaId)
                YTPlayerUtils.invalidateCachedStreamUrls(currentMediaId)
                withContext(Dispatchers.IO) {
                    try {
                        playerCache.removeResource(currentMediaId)
                    } catch (failure: IOException) {
                        Timber.tag("MusicService").w(failure, "Failed to remove damaged streaming cache for %s", currentMediaId)
                    }
                }
                if (player.currentMediaItem?.mediaId != currentMediaId || player.playerError !== error) return
                val retrySnapshot = capturePlaybackRecoverySnapshot() ?: return
                player.stop()
                if (preparePlaybackFromSnapshot(retrySnapshot)) return
            }
            if (dataStore.get(AutoSkipNextOnErrorKey, true)) skipOnError() else stopOnError()
            return
        }

        if (!isLocalMedia && !isFullyDownloadedMedia && !isNetworkCurrentlyConnected()) {
            waitOnNetworkError()
            return
        }

        if (!isLocalMedia &&
            !isFullyDownloadedMedia &&
            (error.isTransientNetworkFailure() || error.isInterruptedStreamConnection()) &&
            retryPlaybackAfterNetworkFailure(currentMediaId, isFullyDownloadedMedia, error)
        ) {
            return
        }

        val streamHttpFailure = findStreamHttpFailure(error)
        if (streamHttpFailure != null && streamHttpFailure.responseCode in RETRYABLE_STREAM_RESPONSE_CODES) {
            if (retryPlaybackAfterStreamFailure(currentMediaId, isFullyDownloadedMedia, streamHttpFailure)) {
                return
            }
            // No retry was possible (retries exhausted, or nothing to re-resolve): this is the
            // failure logPlaybackFailure deferred.
            logStreamHttpFailure(error, currentMediaId, streamHttpFailure)
        }

        if (!isLocalMedia && !isFullyDownloadedMedia && YTPlayerUtils.isBotDetectionException(error)) {
            val recoverySnapshot = capturePlaybackRecoverySnapshot()
            resolveAudioStream.invalidate(currentMediaId)
            YTPlayerUtils.invalidateCachedStreamUrls(currentMediaId)
            YTPlayerUtils.clearPlaybackAuthCaches()
            if (playbackStreamRecoveryTracker.registerRetryAttempt(currentMediaId)) {
                Timber.tag("MusicService").i("Retrying playback for %s after bot-detection source error", currentMediaId)
                if (preparePlaybackFromSnapshot(recoverySnapshot)) return
            }
        }

        if (!isLocalMedia && !isFullyDownloadedMedia && YTPlayerUtils.isBadStreamPlayerResponseException(error)) {
            resolveAudioStream.invalidate(currentMediaId)
            YTPlayerUtils.invalidateCachedStreamUrls(currentMediaId)
            if (playbackStreamRecoveryTracker.registerRetryAttempt(currentMediaId)) {
                withContext(Dispatchers.IO) {
                    try {
                        YTPlayerUtils.recoverFromBadStreamPlayerResponse(currentMediaId)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (failure: Exception) {
                        Timber.tag("MusicService").w(
                            failure,
                            "Failed to refresh stream session for %s after all stream clients failed",
                            currentMediaId,
                        )
                        reportException(failure)
                    }
                }
                if (player.currentMediaItem?.mediaId != currentMediaId || player.playerError !== error) return
                Timber.tag("MusicService").i(
                    "Retrying playback for %s after refreshing stream session",
                    currentMediaId,
                )
                if (preparePlaybackFromSnapshot(capturePlaybackRecoverySnapshot())) return
            }
        }

        if (!isLocalMedia && !isFullyDownloadedMedia && isRetryableRemoteParserFailure(error)) {
            val recoverySnapshot = capturePlaybackRecoverySnapshot()
            resolveAudioStream.invalidate(currentMediaId)
            YTPlayerUtils.invalidateCachedStreamUrls(currentMediaId)
            if (playbackStreamRecoveryTracker.registerRetryAttempt(currentMediaId)) {
                Timber.tag("MusicService").i(
                    "Retrying playback for %s after parser source error %d",
                    currentMediaId,
                    error.errorCode,
                )
                if (preparePlaybackFromSnapshot(recoverySnapshot)) return
            }
        }

        if (dataStore.get(AutoSkipNextOnErrorKey, true)) {
            skipOnError()
        } else {
            stopOnError()
        }
    }

    private suspend fun trimPlayerCacheToBytes(limitBytes: Long) {
        if (limitBytes <= 0L) return

        withContext(Dispatchers.IO) {
            val cacheDir = StorageLocationRepository.cacheDirectory(this@MusicService, StorageFolderKind.SONG_CACHE)
            val currentSpace = runCatching { playerCache.cacheSpace }.getOrNull() ?: 0L
            var totalBytes = if (currentSpace > 0L) currentSpace else cacheDir.directorySizeBytes()
            if (totalBytes <= limitBytes) return@withContext

            data class Candidate(
                val key: String,
                val lastTouchTimestamp: Long,
                val sizeBytes: Long,
            )

            val candidates =
                runCatching {
                    playerCache.keys
                        .mapNotNull { key ->
                            runCatching {
                                val spans = playerCache.getCachedSpans(key)
                                if (spans.isEmpty()) return@runCatching null
                                val oldestTouch = spans.minOf { it.lastTouchTimestamp }
                                val sizeBytes = spans.sumOf { it.length }
                                Candidate(key = key, lastTouchTimestamp = oldestTouch, sizeBytes = sizeBytes)
                            }.getOrNull()
                        }.sortedBy { it.lastTouchTimestamp }
                }.getOrNull().orEmpty()

            for (candidate in candidates) {
                if (totalBytes <= limitBytes) break
                val removedSize = candidate.sizeBytes.coerceAtLeast(0L)
                runCatching { playerCache.removeResource(candidate.key) }
                totalBytes -= removedSize
            }
        }
    }

    private fun createPlayerCacheDataSourceFactory(cacheWriteEnabled: Boolean): CacheDataSource.Factory =
        CacheDataSource
            .Factory()
            .setCache(playerCache)
            .setUpstreamDataSourceFactory(createResolvedUpstreamDataSourceFactory())
            .apply {
                if (!cacheWriteEnabled) {
                    setCacheWriteDataSinkFactory(null)
                }
            }.setFlags(FLAG_IGNORE_CACHE_ON_ERROR)

    private fun createDataSourceFactory(): DataSource.Factory {
        val downloadedFactory =
            CacheDataSource.Factory()
                .setCache(downloadCache)
                .setCacheWriteDataSinkFactory(null)
        val streamingFactory = DataSource.Factory {
            createPlayerCacheDataSourceFactory(
                cacheWriteEnabled = !isLowDataModeActive(),
            ).createDataSource()
        }
        val directFactory = createResolvedUpstreamDataSourceFactory()

        return DataSource.Factory {
            SchemeRoutingDataSource { dataSpec ->
                val mediaId = dataSpec.key
                when {
                    dataSpec.uri.shouldBypassPlayerCache() || (mediaId != null && mediaId in cacheBypassMediaIds) -> directFactory
                    else -> {
                        if (mediaId != null) {
                            database.getFormatByIdBlocking(mediaId)?.let { format ->
                                format.toCastMimeType()?.let { castMimeTypeCache.put(mediaId, it) }
                                audioNormalizationFactorCache[mediaId] =
                                    calculateAudioNormalizationFactor(format, normalizeAudio = true)
                            }
                            scope.launch(Dispatchers.IO) { recoverSong(mediaId) }
                        }
                        if (mediaId != null && downloadCache.isFullyCached(mediaId)) {
                            downloadedFactory
                        } else {
                            streamingFactory
                        }
                    }
                }
            }
        }
    }

    private fun Cache.isFullyCached(mediaId: String): Boolean {
        val contentLength = ContentMetadata.getContentLength(getContentMetadata(mediaId))
        return contentLength > 0L && isCached(mediaId, 0L, contentLength)
    }

    private fun Cache.cachedContentLengthOrNull(mediaId: String): Long? =
        runCatching { ContentMetadata.getContentLength(getContentMetadata(mediaId)) }
            .getOrNull()
            ?.takeIf { it > 0L }

    /**
     * Returns a cache-backed [DataSpec] when the requested range of [dataSpec] is already fully
     * cached, so playback can start straight from disk without a blocking stream resolution.
     *
     * The whole-song "next song cache" writes the complete upcoming track ahead of the change, but
     * without this the player still resolves its stream URL over the network on the transition,
     * which reads as "a wait as if nothing was cached". Short-circuiting here makes a cached next
     * track start instantly, whether the queue is in order or shuffled. Partially cached tracks and
     * uncached tracks return `null` and fall through to the normal resolving path unchanged.
     */
    private fun resolveCachedPlaybackDataSpec(dataSpec: DataSpec): DataSpec? {
        if (dataSpec.uri.shouldBypassYouTubeResolver()) return null
        val mediaId = dataSpec.key ?: return null
        if (mediaId.isLocalMediaId() || mediaId in cacheBypassMediaIds) return null

        // A track cached at a sub-premium bitrate would otherwise stay pinned to that format
        // forever: cached spans pin the itag in resolvePlaybackDataSpec, and a fully cached track
        // short-circuits below without any stream resolution at all. Re-check for a premium
        // upgrade before serving stale low-quality bytes.
        if (dataSpec.position == 0L) {
            maybeUpgradeCachedPlaybackStream(mediaId)
        }

        val hasCachedSpans =
            runCatching { downloadCache.getCachedSpans(mediaId).isNotEmpty() }.getOrDefault(false) ||
                runCatching { playerCache.getCachedSpans(mediaId).isNotEmpty() }.getOrDefault(false)
        if (!hasCachedSpans) return null

        // Prefer the cache's own recorded length (it describes exactly the cached stream); fall back
        // to the stored format only when the cache never recorded one, which is the case this fixes.
        val knownContentLength =
            downloadCache.cachedContentLengthOrNull(mediaId)
                ?: playerCache.cachedContentLengthOrNull(mediaId)
                ?: database.getFormatByIdBlocking(mediaId)?.takeIf { it.sourceId == null }?.contentLength?.takeIf { it > 0L }

        val requiredLength =
            when {
                dataSpec.length >= 0L -> dataSpec.length
                knownContentLength != null && knownContentLength > dataSpec.position ->
                    knownContentLength - dataSpec.position
                else -> return null
            }
        if (requiredLength <= 0L) return null

        val cachedLength = getContinuousCachedLength(mediaId, dataSpec.position, requiredLength)
        if (cachedLength < requiredLength) return null

        return dataSpec.subrange(0L, requiredLength)
    }

    /**
     * Re-resolves a cached track without its format pin when the user wants maximum quality and a
     * premium (>160 kbps) stream may exist, then drops the stale cached audio so playback and the
     * cache continue with the upgraded stream.
     *
     * Cached spans normally pin the previously cached itag (see [resolvePlaybackDataSpec]), which
     * makes `YoutubeiStreamRepository` skip its WEB_REMIX premium upgrade entirely. Without this,
     * a track first streamed at ~128-160 kbps (e.g. itag 140/251) can never reach itag 141/774
     * even with a Premium account and audio quality set to Max.
     *
     * Runs at most once per track and auth session, only with network available, never against
     * downloaded tracks, and falls back to the untouched cache on any failure.
     */
    private fun maybeUpgradeCachedPlaybackStream(mediaId: String) {
        if (isLowDataModeActive() || !isNetworkConnected.value) return
        val quality = audioQuality
        val wantsMaximumQuality =
            quality == AudioQuality.HIGHEST ||
                (quality == AudioQuality.AUTO && !connectivityManager.isActiveNetworkMetered)
        if (!wantsMaximumQuality) return
        val authState = YouTube.currentPlaybackAuthState()
        if (!authState.hasLoginCookie) return

        // Never disturb the download manager's copy; downloads keep their own format.
        if (runCatching { downloadCache.getCachedSpans(mediaId).isNotEmpty() }.getOrDefault(false)) return
        if (runCatching { playerCache.getCachedSpans(mediaId).isEmpty() }.getOrDefault(true)) return

        val storedFormat = database.getFormatByIdBlocking(mediaId)
        val contentMetadata = runCatching { playerCache.getContentMetadata(mediaId) }.getOrNull()
        val pinnedItag =
            contentMetadata
                ?.get(PLAYBACK_FORMAT_ID_METADATA_KEY, -1L)
                ?.toInt()
                ?.takeIf { it > 0 }
                ?: storedFormat?.itag?.takeIf { it > 0 } ?: return
        if (pinnedItag in PREMIUM_AUDIO_ITAGS) return

        // A persisted "no premium stream exists" marker makes this a one-time cost per track and
        // account instead of a re-check on the first replay of every app session.
        val fingerprint = authState.streamCacheFingerprint
        if (contentMetadata?.get(PREMIUM_UPGRADE_CHECKED_METADATA_KEY, null as String?) == fingerprint) return
        if (!premiumUpgradeCheckedKeys.add("$fingerprint:$mediaId")) return

        val resolved =
            runCatching {
                resolveAudioStream.resolveBlocking(
                    AudioStreamRequest(
                        mediaId = mediaId,
                        quality = quality,
                        networkMetered = false,
                        purpose = StreamPurpose.PLAYBACK,
                        authState = authState,
                        pinnedFormatId = null,
                        allowModules = false,
                    ),
                )
            }.getOrElse { failure ->
                if (failure is CancellationException) throw failure
                Timber.tag("MusicService").d(failure, "Premium upgrade re-check failed for %s", mediaId)
                return
            }

        val storedBitrate = storedFormat?.bitrate ?: 0
        if (resolved.formatId <= 0 || resolved.formatId == pinnedItag || resolved.bitrate <= storedBitrate) {
            // Nothing better is available for this account; remember that alongside the cached
            // bytes so later sessions serve this track from disk without another lookup.
            runCatching {
                playerCache.applyContentMetadataMutations(
                    mediaId,
                    ContentMetadataMutations().set(PREMIUM_UPGRADE_CHECKED_METADATA_KEY, fingerprint),
                )
            }
            return
        }

        Timber.tag("MusicService").i(
            "Dropping cached itag %d for %s; premium stream resolved at %d bps (itag %d)",
            pinnedItag,
            mediaId,
            resolved.bitrate,
            resolved.formatId,
        )
        runCatching { playerCache.removeResource(mediaId) }
            .onFailure { failure ->
                Timber.tag("MusicService").w(failure, "Failed to drop stale cached stream for %s", mediaId)
            }
    }

    /** Length of the uninterrupted cached run starting at [position], across both caches. */
    private fun getContinuousCachedLength(
        mediaId: String,
        position: Long,
        requestedLength: Long,
    ): Long {
        val targetEnd = position.saturatingAdd(requestedLength)
        var cursor = position
        val spans =
            (
                runCatching { downloadCache.getCachedSpans(mediaId).toList() }.getOrNull().orEmpty() +
                    runCatching { playerCache.getCachedSpans(mediaId).toList() }.getOrNull().orEmpty()
            ).asSequence()
                .filter { span -> span.position.saturatingAdd(span.length) > position }
                .sortedBy { span -> span.position }
                .toList()

        for (span in spans) {
            if (span.position > cursor) break
            val spanEnd = span.position.saturatingAdd(span.length)
            if (spanEnd > cursor) {
                cursor = minOf(spanEnd, targetEnd)
                if (cursor >= targetEnd) break
            }
        }

        return (cursor - position).coerceAtLeast(0L)
    }

    private fun Long.saturatingAdd(value: Long): Long {
        if (value <= 0L) return this
        val result = this + value
        return if (result < this) Long.MAX_VALUE else result
    }

    private fun createResolvedUpstreamDataSourceFactory(
        consumer: StreamResolutionConsumer = StreamResolutionConsumer.FOREGROUND,
    ): DataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(mediaCallFactory)
        val chunkedFactory = DataSource.Factory {
            ChunkedDataSource(httpFactory.createDataSource(), CHUNK_LENGTH)
        }
        // Whole-song writers also need bounded ranges to avoid a throttled full-resource request.
        val mediaFactory = DefaultDataSource.Factory(this, chunkedFactory)
        return ResolvingDataSource.Factory(mediaFactory) { dataSpec ->
            resolvePlaybackDataSpec(dataSpec, consumer)
        }
    }

    private fun createNextTrackCacheWriter(mediaId: String): NextTrackCacheWriter {
        val playerCacheDataSource =
            CacheDataSource
                .Factory()
                .setCache(playerCache)
                .setUpstreamDataSourceFactory(
                    createResolvedUpstreamDataSourceFactory(
                        consumer = StreamResolutionConsumer.BACKGROUND,
                    ),
                )
                .setCacheWriteDataSinkFactory(
                    androidx.media3.datasource.cache.CacheDataSink.Factory()
                        .setCache(playerCache)
                        .setFragmentSize(512 * 1024L),
                )
                // Wait for competing writers instead of reading uncached bytes past their locks.
                .createDataSourceForDownloading()
        val dataSpec =
            DataSpec
                .Builder()
                .setUri(mediaId.toUri())
                .setKey(mediaId)
                // Publish prefixes while the rest downloads, before playback opens this item.
                .setFlags(DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION)
                .build()
        val writer = CacheWriter(playerCacheDataSource, dataSpec, null, null)
        return object : NextTrackCacheWriter {
            override fun cache() {
                try {
                    writer.cache()
                } catch (error: IOException) {
                    val httpFailure = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                        .firstOrNull()
                    if (httpFailure != null && httpFailure.responseCode in listOf(401, 403, 410)) {
                        // Retrying the same signed URL cannot recover an expired/rejected stream.
                        // Remove only that URL's aliases, not a newer foreground resolution.
                        resolveAudioStream.invalidateUrl(httpFailure.dataSpec.uri.toString())
                    }
                    throw error
                }
            }

            override fun cancel() = writer.cancel()
        }
    }

    // Match playback routing: partial downloads are not a playback source, and may use another itag.
    private suspend fun isNextTrackFullyCached(mediaId: String): Boolean =
        downloadCache.isFullyCached(mediaId) || playerCache.isFullyCached(mediaId)

    private suspend fun isNextTrackCacheSatisfied(cacheKey: String): Boolean {
        if (isNextTrackFullyCached(cacheKey)) return true
        if (!moduleAudio.enabled()) return false
        val target = nextTrackCacheModuleTarget?.takeIf { it.cacheKey == cacheKey } ?: return false
        if (!target.metadata.eligible) return false
        return moduleAudio.resolve(target.mediaId, target.metadata) != null
    }

    private fun reconcileNextTrackCaching() {
        val coordinator = nextTrackCacheCoordinator ?: return
        val cachingAllowed =
            cacheNextTrackEnabled &&
                maxSongCacheSizeMb != 0 &&
                isNetworkConnected.value &&
                !isLowDataModeActive() &&
                !castConnectedForCaching
        val playbackMediaId = player.currentMediaItem?.mediaId
        if (!cachingAllowed || !player.playWhenReady || playbackMediaId == null ||
            (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING)
        ) {
            coordinator.cancel()
            return
        }
        // Keep the target through transient buffering, but cancel on pause or policy changes.

        val currentIndex = player.currentMediaItemIndex
        val nextIndex = nextPlayableMediaItemIndex(currentIndex)
        val currentMediaId =
            currentIndex.takeIf { it in 0 until player.mediaItemCount }
                ?.let(player::getMediaItemAt)
                ?.let { it.localConfiguration?.customCacheKey ?: it.mediaId }
        val nextItem =
            nextIndex.takeIf { it in 0 until player.mediaItemCount }
                ?.let(player::getMediaItemAt)
        val nextUri = nextItem?.localConfiguration?.uri
        val nextMediaId = nextItem?.let { it.localConfiguration?.customCacheKey ?: it.mediaId }
        val nextIsLocal =
            nextItem == null ||
                nextItem.mediaId.isLocalMediaId() ||
                nextUri == null ||
                nextUri.shouldBypassYouTubeResolver() ||
                nextMediaId in cacheBypassMediaIds
        nextTrackCacheModuleTarget =
            if (nextItem != null && nextMediaId != null && !nextIsLocal) {
                nextItem.metadata?.moduleMatchMetadata()?.let { metadata ->
                    NextTrackCacheModuleTarget(nextMediaId, nextItem.mediaId, metadata)
                }
            } else {
                null
            }
        val targetIndex =
            resolveNextTrackCacheIndex(
                NextTrackCachePolicyInput(
                    enabled = cacheNextTrackEnabled,
                    maxCacheSizeMb = maxSongCacheSizeMb,
                    networkConnected = isNetworkConnected.value,
                    lowDataModeActive = isLowDataModeActive(),
                    castConnected = castConnectedForCaching,
                    repeatMode = player.repeatMode,
                    currentIndex = currentIndex,
                    nextIndex = nextIndex,
                    mediaItemCount = player.mediaItemCount,
                    currentMediaId = currentMediaId,
                    nextMediaId = nextMediaId,
                    nextIsLocal = nextIsLocal,
                ),
            )
        coordinator.reconcile(
            mediaId =
                targetIndex
                    ?.takeIf { it == nextIndex }
                    ?.let { nextMediaId },
            // A new target waits until the current song is ready, so its own stream resolution and
            // first bytes never queue behind a background download of the next one.
            startAllowed = player.playbackState == Player.STATE_READY,
        )
    }

    /**
     * The queue item playback actually reaches after the current one: the next item in play order
     * (shuffle and repeat-all included), passing over songs already known to be unplayable, which
     * "Auto skip to next song when error occurs" skips. [C.INDEX_UNSET] when no such item exists.
     */
    private fun nextPlayableMediaItemIndex(currentIndex: Int): Int {
        val firstNextIndex = player.nextMediaItemIndex
        val unplayable = knownUnplayableMediaIds
        if (unplayable.isEmpty() || firstNextIndex == C.INDEX_UNSET) return firstNextIndex
        val timeline = player.currentTimeline
        if (currentIndex !in 0 until timeline.windowCount) return firstNextIndex
        // Navigation treats repeat-one like repeat-off; this also keeps the walk from standing still.
        val navigationRepeatMode =
            if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else player.repeatMode
        var index = firstNextIndex
        repeat(timeline.windowCount) {
            if (index == C.INDEX_UNSET || index == currentIndex) return C.INDEX_UNSET
            val item = player.getMediaItemAt(index)
            val cacheKey = item.localConfiguration?.customCacheKey ?: item.mediaId
            if (cacheKey !in unplayable && item.mediaId !in unplayable) return index
            index = timeline.getNextWindowIndex(index, navigationRepeatMode, player.shuffleModeEnabled)
        }
        return C.INDEX_UNSET
    }

    private fun String?.toCastMimeType(): String? {
        val normalized = this?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val baseType = normalized.substringBefore(';').trim()
        return normalized.takeIf {
            baseType.contains('/') && !baseType.endsWith("/*")
        }
    }

    private fun FormatEntity.toCastMimeType(): String? {
        val normalizedMimeType = mimeType.toCastMimeType() ?: return null
        val normalizedCodecs = codecs.trim()
        return if (normalizedCodecs.isEmpty() || normalizedMimeType.contains("codecs=", ignoreCase = true)) {
            normalizedMimeType
        } else {
            "$normalizedMimeType; codecs=\"$normalizedCodecs\""
        }
    }

    private fun resolveMediaItemForCast(
        mediaItem: MediaItem,
        blocking: Boolean,
    ): MediaItem {
        val localConfiguration = mediaItem.localConfiguration ?: return mediaItem
        val uri = localConfiguration.uri
        if (uri.shouldBypassYouTubeResolver()) return mediaItem
        val mediaId = localConfiguration.customCacheKey ?: mediaItem.mediaId
        val lowDataModeActive = isLowDataModeActive()
        val request =
            AudioStreamRequest(
                mediaId = mediaId,
                quality = if (lowDataModeActive) AudioQuality.LOW else audioQuality,
                networkMetered = lowDataModeActive,
                purpose = StreamPurpose.PLAYBACK,
                authState = YouTube.currentPlaybackAuthState(),
                allowModules = false,
            )
        val resolved =
            if (blocking) {
                resolveAudioStream.resolveBlocking(request)
            } else {
                resolveAudioStream.peek(request) ?: return mediaItem
            }
        val resolvedMimeType =
            localConfiguration.mimeType.toCastMimeType()
                ?: castMimeTypeCache.get(mediaId)
                ?: resolved.castMimeType()
        return mediaItem
            .buildUpon()
            .setUri(resolved.url)
            .apply { resolvedMimeType?.let(::setMimeType) }
            .build()
    }

    private fun ResolvedAudioStream.castMimeType(): String? =
        if (codecs.isBlank()) mimeType.toCastMimeType() else "$mimeType; codecs=\"$codecs\"".toCastMimeType()

    // Media id whose stream the resolver last reported as unavailable. ExoPlayer buffers the next
    // queue item while the current one is still playing, and a prepare failure of that upcoming
    // item is raised as an error of the *playing* item; this lets handlePlaybackError tell the two
    // apart. Written on the loader thread, read on the main thread.
    @Volatile
    private var lastUnavailableMediaId: String? = null

    /** Cause of a skip served from [PlaybackErrorStore] without asking YouTube again. */
    private class KnownUnplayableContentException(
        message: String,
    ) : IOException(message)

    /**
     * Fails fast for a song YouTube recently refused for good (private, deleted, or refused to
     * every client) instead of asking every stream client again: the answer is already known and
     * asking again only delays the skip by several seconds per song. The failure surfaces exactly
     * like a fresh refusal, so [handlePlaybackError] skips or stops as usual.
     *
     * A fresh lookup still happens once the record ages out (see
     * [PlaybackErrorRecord.skipsStreamRecheck]), after the error dialog's Retry, and whenever any
     * audio of the song is cached or downloaded.
     */
    private fun throwIfKnownUnplayable(mediaId: String) {
        if (forcedStreamRecheckMediaIds.remove(mediaId)) return
        val record = playbackErrorStore.get(mediaId) ?: return
        if (!record.skipsStreamRecheck()) return
        val hasCachedAudio =
            runCatching { downloadCache.getCachedSpans(mediaId).isNotEmpty() }.getOrDefault(false) ||
                runCatching { playerCache.getCachedSpans(mediaId).isNotEmpty() }.getOrDefault(false)
        if (hasCachedAudio) return
        lastUnavailableMediaId = mediaId
        val message = record.message ?: getString(R.string.error_no_stream)
        throw PlaybackException(
            message,
            KnownUnplayableContentException(message),
            ERROR_CODE_CONTENT_UNAVAILABLE,
        )
    }

    private fun resolvePlaybackDataSpec(
        dataSpec: DataSpec,
        consumer: StreamResolutionConsumer = StreamResolutionConsumer.FOREGROUND,
    ): DataSpec {
        if (dataSpec.uri.shouldBypassYouTubeResolver()) {
            return dataSpec
        }
        val mediaId = dataSpec.key ?: return dataSpec
        throwIfKnownUnplayable(mediaId)
        val storedFormat = database.getFormatByIdBlocking(mediaId)
        storedFormat?.let { format ->
            format.toCastMimeType()?.let { castMimeTypeCache.put(mediaId, it) }
            audioNormalizationFactorCache[mediaId] = calculateAudioNormalizationFactor(format, normalizeAudio = true)
        }
        val cachedMetadata =
            if (mediaId !in cacheBypassMediaIds && playerCache.getCachedSpans(mediaId).isNotEmpty()) {
                playerCache.getContentMetadata(mediaId)
            } else {
                null
            }
        val pinnedFormatId = cachedMetadata?.let { metadata ->
            metadata.get(PLAYBACK_FORMAT_ID_METADATA_KEY, -1L).toInt().takeIf { it > 0 }
                ?: storedFormat?.itag?.takeIf { it > 0 }
        }

        val lowDataModeActive = isLowDataModeActive()
        var resolvedRequestHeaders: Map<String, String> = emptyMap()
        val playbackData =
            runCatching {
                resolveAudioStream
                    .resolveBlocking(
                        AudioStreamRequest(
                            mediaId = mediaId,
                            quality = if (lowDataModeActive) AudioQuality.LOW else audioQuality,
                            networkMetered = lowDataModeActive,
                            purpose = StreamPurpose.PLAYBACK,
                            authState = YouTube.currentPlaybackAuthState(),
                            pinnedFormatId = pinnedFormatId,
                            allowModules = false,
                        ),
                        consumer = consumer,
                    ).also { resolved ->
                        resolvedRequestHeaders = resolved.requestHeaders
                    }.toPlaybackData(mediaId)
            }.getOrElse { throwable ->
                if (throwable is CancellationException) throw throwable
                when {
                    throwable is YTPlayerUtils.InvalidPlaybackLoginContextException -> {
                        promptLoginRecovery(mediaId, throwable.targetUrl)
                        throw IOException(
                            getString(R.string.playback_requires_youtube_music_login_refresh),
                            throwable,
                        )
                    }

                    throwable is YTPlayerUtils.LoginRequiredForPlaybackException -> {
                        throw IOException(
                            getString(R.string.playback_requires_youtube_music_confirmation),
                            throwable,
                        )
                    }

                    throwable is YTPlayerUtils.BotDetectionPlaybackException -> {
                        throw IOException(
                            getString(R.string.error_no_stream),
                            throwable,
                        )
                    }

                    throwable is YTPlayerUtils.BadStreamPlayerResponseException -> {
                        throw PlaybackException(
                            getString(R.string.error_no_stream),
                            throwable,
                            PlaybackException.ERROR_CODE_REMOTE_ERROR,
                        )
                    }

                    throwable is PlaybackException -> {
                        throw throwable
                    }

                    // Content permanently unavailable or no playable format: wrap in a
                    // PlaybackException tagged ERROR_CODE_CONTENT_UNAVAILABLE so handlePlaybackError
                    // can skip the item immediately without triggering the cache-corruption
                    // or network-retry paths.
                    throwable is YoutubeiException &&
                        (throwable.kind == YoutubeiFailureKind.UNAVAILABLE ||
                            throwable.kind == YoutubeiFailureKind.NO_FORMAT) -> {
                        lastUnavailableMediaId = mediaId
                        playbackErrorStore.record(
                            mediaId = mediaId,
                            message = throwable.message,
                            noFormat = throwable.kind == YoutubeiFailureKind.NO_FORMAT,
                        )
                        throw PlaybackException(
                            throwable.message ?: getString(R.string.error_no_stream),
                            throwable,
                            ERROR_CODE_CONTENT_UNAVAILABLE,
                        )
                    }

                    throwable.isNetworkConnectionFailure() -> {
                        throw PlaybackException(
                            getString(R.string.playback_error_no_internet),
                            throwable,
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        )
                    }

                    throwable.isRequestTimeout() -> {
                        throw PlaybackException(
                            getString(R.string.error_timeout),
                            throwable,
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                        )
                    }

                    else -> {
                        throw PlaybackException(
                            getString(R.string.playback_error_unknown),
                            throwable,
                            PlaybackException.ERROR_CODE_REMOTE_ERROR,
                        )
                    }
                }
            }

        val nonNullPlayback =
            requireNotNull(playbackData) {
                getString(R.string.playback_error_unknown)
            }
        nonNullPlayback.playbackTracking
            ?.remotePlaybackTrackingUrl()
            ?.let { remotePlaybackTrackingUrlCache[mediaId] = it }
        val format = nonNullPlayback.format
        format.mimeType.toCastMimeType()?.let { castMimeTypeCache.put(mediaId, it) }
        val loudnessDb = nonNullPlayback.audioConfig?.loudnessDb ?: storedFormat?.loudnessDb
        val perceptualLoudnessDb =
            nonNullPlayback.audioConfig?.perceptualLoudnessDb ?: storedFormat?.perceptualLoudnessDb
        val resolvedContentLength =
            format.contentLength?.takeIf { it > 0L } ?: 0L
        val resolvedCodecs =
            format.mimeType
                .substringAfter("codecs=", "")
                .removeSurrounding("\"")
                .substringBefore("\"")
                .ifBlank { storedFormat?.codecs.orEmpty() }
        val cachedContentLength = cachedMetadata?.let(ContentMetadata::getContentLength)
        if (cachedMetadata != null &&
            ((pinnedFormatId != null && format.itag != pinnedFormatId) ||
                (cachedContentLength != null && cachedContentLength > 0L &&
                    resolvedContentLength > 0L && cachedContentLength != resolvedContentLength))
        ) {
            throw Cache.CacheException(CACHED_STREAM_MISMATCH_MESSAGE)
        }
        if (mediaId !in cacheBypassMediaIds) {
            val mutations = ContentMetadataMutations()
                .set(PLAYBACK_FORMAT_ID_METADATA_KEY, format.itag.toLong())
            if (resolvedContentLength > 0L) {
                ContentMetadataMutations.setContentLength(mutations, resolvedContentLength)
            }
            playerCache.applyContentMetadataMutations(mediaId, mutations)
        }

        Timber
            .tag(
                "AudioNormalization",
            ).d("Storing format for $mediaId with loudnessDb: $loudnessDb, perceptualLoudnessDb: $perceptualLoudnessDb")
        if (loudnessDb == null && perceptualLoudnessDb == null) {
            Timber.tag("AudioNormalization").w("No loudness data available from YouTube for video: $mediaId")
        }

        val formatEntity =
            FormatEntity(
                id = mediaId,
                itag = format.itag.takeIf { it > 0 } ?: storedFormat?.itag ?: -1,
                mimeType = format.mimeType.split(";")[0],
                codecs = resolvedCodecs,
                bitrate = format.bitrate.takeIf { it > 0 } ?: storedFormat?.bitrate ?: 0,
                sampleRate = format.audioSampleRate ?: storedFormat?.sampleRate,
                contentLength = resolvedContentLength,
                loudnessDb = loudnessDb,
                perceptualLoudnessDb = perceptualLoudnessDb,
                playbackUrl =
                    nonNullPlayback.playbackTracking?.videostatsPlaybackUrl?.baseUrl
                        ?: storedFormat?.playbackUrl,
            )
        val resolvedNormalizationFactor = calculateAudioNormalizationFactor(formatEntity, normalizeAudio = true)
        audioNormalizationFactorCache[mediaId] = resolvedNormalizationFactor
        scope.launch {
            if (currentMediaMetadata.value?.id == mediaId &&
                dataStore.get(AudioNormalizationKey, true)
            ) {
                normalizeFactor.value = resolvedNormalizationFactor
            }
        }

        database.query {
            upsert(
                formatEntity,
            )
        }
        scope.launch(Dispatchers.IO) { recoverSong(mediaId, nonNullPlayback) }

        val streamUrl = nonNullPlayback.streamUrl
        lastResolvedStreamUrls[mediaId] = streamUrl
        playbackErrorStore.clear(mediaId)

        val resolvedDataSpec =
            dataSpec
                .buildUpon()
                .setUri(streamUrl.toUri())
                .setHttpRequestHeaders(dataSpec.httpRequestHeaders + resolvedRequestHeaders)
                .build()
        if (resolvedContentLength > 0L && dataSpec.position == resolvedContentLength) {
            return resolvedDataSpec.buildUpon().setLength(C.LENGTH_UNSET.toLong()).build()
        }
        val remainingLength = (resolvedContentLength - dataSpec.position).takeIf { it > 0L }
        val length = remainingLength?.let { remaining ->
            if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else minOf(dataSpec.length, remaining)
        }
        return length?.let { resolvedDataSpec.subrange(0L, it) } ?: resolvedDataSpec
    }

    private fun Uri.shouldBypassYouTubeResolver(): Boolean {
        val normalizedScheme = scheme?.lowercase(Locale.US)
        return normalizedScheme == "content" ||
            normalizedScheme == "file" ||
            normalizedScheme == "android.resource" ||
            normalizedScheme == "http" ||
            normalizedScheme == "https"
    }

    private fun Uri.shouldBypassPlayerCache(): Boolean {
        val normalizedScheme = scheme?.lowercase(Locale.US)
        return normalizedScheme == "content" ||
            normalizedScheme == "file" ||
            normalizedScheme == "android.resource"
    }

    private fun deviceSupportsMimeType(mimeType: String): Boolean =
        runCatching {
            val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
            codecList.codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
            }
        }.getOrDefault(false)

    private fun createMediaSourceFactory(): androidx.media3.exoplayer.source.MediaSource.Factory =
        ModuleMediaSourceFactory(
            delegate =
                DefaultMediaSourceFactory(
                    createCacheShortCircuitDataSourceFactory(createDataSourceFactory()),
                    DefaultExtractorsFactory(),
                ),
            resolver = moduleAudio,
            bindings = moduleBindings,
            storage = moduleStorage,
            completedDownload = { id ->
                downloadUtil.downloadManager.downloadIndex.getDownload(id)?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
            },
            selected = ::onModuleSourceOutcome,
            prepareFallback = ::prepareModuleFallbackStream,
        )

    /** Resolves the YouTube stream of [mediaItem] in the background while a slow module lookup is still running. */
    private fun prepareModuleFallbackStream(mediaItem: MediaItem) {
        val mediaId = mediaItem.mediaId.takeIf { it.isNotBlank() && !it.isLocalMediaId() } ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val lowDataModeActive = isLowDataModeActive()
                resolveAudioStream.preload(
                    AudioStreamRequest(
                        mediaId = mediaId,
                        quality = if (lowDataModeActive) AudioQuality.LOW else audioQuality,
                        networkMetered = lowDataModeActive,
                        purpose = StreamPurpose.PLAYBACK,
                        authState = YouTube.currentPlaybackAuthState(),
                        allowModules = false,
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.tag(TAG).d(error, "Module fallback stream preparation failed for %s", mediaId)
            }
        }
    }

    private fun onModuleSourceOutcome(mediaId: String, outcome: ModuleSourceOutcome) {
        moduleSourceOutcomes[mediaId] = outcome
        if (moduleSourceOutcomes.size > 256) {
            moduleSourceOutcomes.keys.filter { it != mediaId }.take(moduleSourceOutcomes.size - 256).forEach(moduleSourceOutcomes::remove)
        }
        when (outcome) {
            is ModuleSourceOutcome.Selected -> onModuleAudioSelected(mediaId, outcome.selection)
            is ModuleSourceOutcome.Fallback, ModuleSourceOutcome.Bypassed -> onModuleAudioSelected(mediaId, null)
            is ModuleSourceOutcome.Failed -> Unit
        }
    }

    private fun onModuleAudioSelected(mediaId: String, selection: ModuleAudioSelection?) {
        if (selection == null) {
            activeModuleAudio.remove(mediaId)
        } else {
            activeModuleAudio[mediaId] = selection
            if (activeModuleAudio.size > 256) {
                activeModuleAudio.keys.filter { it != mediaId }.take(activeModuleAudio.size - 256).forEach(activeModuleAudio::remove)
            }
            remotePlaybackTrackingUrlCache.remove(mediaId)
            audioNormalizationFactorCache[mediaId] = 1f
            selection.stream.mimeType.toCastMimeType()?.let { castMimeTypeCache.put(mediaId, it) }
            scope.launch {
                if (currentMediaMetadata.value?.id == mediaId) normalizeFactor.value = 1f
            }
        }
    }

    /**
     * Wraps the playback data-source chain so a fully cached track is served from disk without a
     * blocking network stream resolution. Uncached and partially cached tracks pass through the
     * original [base] chain untouched.
     */
    private fun createCacheShortCircuitDataSourceFactory(base: DataSource.Factory): DataSource.Factory =
        ResolvingDataSource.Factory(base) { dataSpec ->
            resolveCachedPlaybackDataSpec(dataSpec) ?: dataSpec
        }

    private class SchemeRoutingDataSource(
        private val selectFactory: (DataSpec) -> DataSource.Factory,
    ) : DataSource {
        private val transferListeners = mutableListOf<TransferListener>()
        private var delegate: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            transferListeners += transferListener
            delegate?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val selectedFactory = selectFactory(dataSpec)
            val selectedDataSource = selectedFactory.createDataSource()
            transferListeners.forEach(selectedDataSource::addTransferListener)
            delegate = selectedDataSource
            return selectedDataSource.open(dataSpec)
        }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int = checkNotNull(delegate).read(buffer, offset, length)

        override fun getUri(): Uri? = delegate?.uri

        override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders ?: emptyMap()

        override fun close() {
            val selected = delegate
            delegate = null
            selected?.close()
        }
    }

    private fun updateAudioOffload(enabled: Boolean) {
        val effectiveEnabled = enabled && !crossfadeEnabled
        runCatching {
            val builder = localPlayer.trackSelectionParameters.buildUpon()
            val audioOffloadPrefsClass = Class.forName("androidx.media3.common.AudioOffloadPreferences")
            val audioOffloadPrefsBuilderClass = Class.forName("androidx.media3.common.AudioOffloadPreferences\$Builder")

            val modeFieldName = if (effectiveEnabled) "AUDIO_OFFLOAD_MODE_ENABLED" else "AUDIO_OFFLOAD_MODE_DISABLED"
            val mode = audioOffloadPrefsClass.getField(modeFieldName).getInt(null)

            val prefsBuilder = audioOffloadPrefsBuilderClass.getDeclaredConstructor().newInstance()
            audioOffloadPrefsBuilderClass.getMethod("setAudioOffloadMode", Int::class.javaPrimitiveType).invoke(prefsBuilder, mode)
            val prefs = audioOffloadPrefsBuilderClass.getMethod("build").invoke(prefsBuilder)

            val setMethod =
                builder.javaClass.methods.firstOrNull { method ->
                    method.name == "setAudioOffloadPreferences" && method.parameterTypes.size == 1
                }
            if (setMethod != null) {
                setMethod.invoke(builder, prefs)
                localPlayer.trackSelectionParameters = builder.build()
            }
        }
        localPlayer.setOffloadEnabled(effectiveEnabled)
    }

    private fun updateWakeLock() {
        val wl = wakeLock ?: return
        val shouldHold = wakelockEnabled && player.isPlaying
        if (shouldHold && !wl.isHeld) {
            wl.acquire()
        } else if (!shouldHold && wl.isHeld) {
            wl.release()
        }
    }

    private fun createPrimaryLoadControl(): DefaultLoadControl =
        DefaultLoadControl
            .Builder()
            .setBufferDurationsMs(
                PRIMARY_MIN_BUFFER_MS,
                PRIMARY_MAX_BUFFER_MS,
                PRIMARY_BUFFER_FOR_PLAYBACK_MS,
                PRIMARY_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            ).setPrioritizeTimeOverSizeThresholds(true)
            .build()

    private fun createCrossfadeLoadControl(): DefaultLoadControl =
        DefaultLoadControl
            .Builder()
            .setBufferDurationsMs(
                CROSSFADE_MIN_BUFFER_MS,
                CROSSFADE_MAX_BUFFER_MS,
                CROSSFADE_MIN_BUFFER_BEFORE_START_MS.toInt(),
                CROSSFADE_MIN_BUFFER_BEFORE_START_MS.toInt(),
            ).setPrioritizeTimeOverSizeThresholds(true)
            .build()

    private fun createRenderersFactory() =
        object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                val standardSink =
                    DefaultAudioSink
                        .Builder(context)
                        .setEnableFloatOutput(false)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessorChain(
                            DefaultAudioSink.DefaultAudioProcessorChain(
                                SilenceSkippingAudioProcessor(
                                    1_500_000L,
                                    0.35f,
                                    500_000L,
                                    10,
                                    150.toShort(),
                                ),
                                SonicAudioProcessor(),
                            ),
                        ).build()
                return BitPerfectRoutingSink(standardSink, BitPerfectAudioSink(bitPerfectOutput))
            }
        }

    override fun onPlaybackStatsReady(
        eventTime: AnalyticsListener.EventTime,
        playbackStats: PlaybackStats,
    ) {
        val mediaItem = eventTime.timeline.getWindow(eventTime.windowIndex, Timeline.Window()).mediaItem
        val mediaId = mediaItem.mediaId
        val thresholdMs = historyThresholdMs()
        val pendingSession = popPendingHistoryFinalization(mediaId)
        val alreadyPersistedForSession = pendingSession?.eventId != null || pendingSession?.remoteRegistered == true
        val reachedHistoryThreshold =
            playbackStats.totalPlayTimeMs >= thresholdMs &&
                !dataStore.get(PauseListenHistoryKey, false)
        val shouldPersistHistory = alreadyPersistedForSession || reachedHistoryThreshold
        val fallbackMetadata = mediaItem.metadata

        if (shouldPersistHistory) {
            ioScope.launch {
                val pendingResult =
                    pendingSession?.let { session ->
                        historyRecordingJobs[session.sessionToken]
                            ?.let { deferred ->
                                runCatching { deferred.await() }
                                    .onFailure(::reportException)
                                    .getOrNull()
                            }?.let { result ->
                                session.copy(
                                    eventId = result.eventId ?: session.eventId,
                                    remoteRegistered = session.remoteRegistered || result.remoteRegistered,
                                )
                            }
                            ?: session
                    }

                val eventId =
                    pendingResult?.eventId ?: insertPlaybackHistoryEvent(
                        mediaId = mediaId,
                        playTimeMs = playbackStats.totalPlayTimeMs,
                        mediaMetadata = fallbackMetadata,
                    )

                if (eventId != null) {
                    runCatching {
                        database.updateEventPlayTime(eventId, playbackStats.totalPlayTimeMs)
                    }.onFailure(::reportException)
                }

                try {
                    database.withTransaction {
                        incrementTotalPlayTime(mediaId, playbackStats.totalPlayTimeMs)
                    }
                } catch (_: SQLException) {
                } catch (throwable: Throwable) {
                    reportException(throwable)
                }

                maybeAutoDownloadFrequentlyPlayedSong(mediaId)
                maybeAutoLikeFrequentlyPlayedSong(mediaId)

                if (pendingResult?.remoteRegistered != true) {
                    registerRemotePlaybackHistory(mediaId)
                }
            }

            if (fallbackMetadata?.isPodcast != true) {
                ioScope.launch {
                    try {
                        val song =
                            database.song(mediaId).first()
                                ?: return@launch
                        if (song.song.isPodcast) return@launch

                        val lbEnabled = dataStore.get(ListenBrainzEnabledKey, false)
                        val lbToken = dataStore.get(ListenBrainzTokenKey, "")
                        val historyPaused = dataStore.get(PauseListenHistoryKey, false)
                        if (lbEnabled && !lbToken.isNullOrBlank() && !historyPaused) {
                            val endMs = System.currentTimeMillis()
                            val startMs = endMs - playbackStats.totalPlayTimeMs
                            try {
                                pendingScrobbles.scrobbleToListenBrainz(
                                    artist = ListenBrainzManager.artistNames(song),
                                    track = song.title,
                                    album = song.album?.title,
                                    durationSeconds = song.song.duration,
                                    startedAtMs = startMs,
                                    endedAtMs = endMs,
                                )
                            } catch (ie: Exception) {
                                Timber.tag("MusicService").v(ie, "ListenBrainz finished submit failed")
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun currentPresenceSong(): Song? =
        resolvePresenceSong(
            dbSong = currentSong.value,
            mediaMetadata = player.currentMetadata,
            durationMs = player.duration,
        )

    private fun resolvePresenceSong(
        dbSong: Song?,
        mediaMetadata: MediaMetadata?,
        durationMs: Long,
    ): Song? {
        if (mediaMetadata?.isPodcast == true || dbSong?.song?.isPodcast == true) return null
        val metadataSong = mediaMetadata?.let { createTransientSongFromMedia(it) }
        val song =
            when {
                dbSong == null -> metadataSong
                metadataSong == null -> dbSong
                else -> dbSong.withPresenceMetadata(metadataSong)
            }

        return song.withResolvedPresenceDuration(durationMs)
    }

    private fun Song.withPresenceMetadata(metadataSong: Song): Song {
        val resolvedArtists =
            metadataSong.artists
                .takeIf { metadataArtists ->
                    metadataArtists.any { it.hasRemotePresenceId() }
                }?.map { metadataArtist ->
                    val persistedArtist =
                        artists.firstOrNull { artist ->
                            artist.id == metadataArtist.id || artist.channelId == metadataArtist.id
                        }
                    metadataArtist.copy(
                        thumbnailUrl = metadataArtist.thumbnailUrl ?: persistedArtist?.thumbnailUrl,
                        channelId = metadataArtist.channelId ?: persistedArtist?.channelId,
                    )
                } ?: artists

        return copy(
            song =
                song.copy(
                    thumbnailUrl = song.thumbnailUrl ?: metadataSong.song.thumbnailUrl,
                    albumId = song.albumId ?: metadataSong.song.albumId,
                    albumName = song.albumName ?: metadataSong.song.albumName,
                ),
            artists = resolvedArtists,
            album = album ?: metadataSong.album,
        )
    }

    private fun Song?.withResolvedPresenceDuration(durationMs: Long): Song? {
        val song = this ?: return null
        if (song.song.duration > 0 || durationMs <= 0) return song
        val durationSeconds =
            (durationMs / 1000L)
                .coerceAtLeast(1L)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
        return song.copy(song = song.song.copy(duration = durationSeconds))
    }

    private fun ArtistEntity.hasRemotePresenceId(): Boolean = channelId.isRemotePresenceId() || id.isRemotePresenceId()

    private fun String?.isRemotePresenceId(): Boolean {
        val id = this?.trim()?.takeIf { it.isNotBlank() } ?: return false
        return !id.isLocalMediaId() &&
            !id.startsWith("LOCAL_ARTIST_") &&
            !id.startsWith("LA") &&
            !id.contains("privately_owned_artist", ignoreCase = true)
    }

    // Create a transient Song object from current Player MediaMetadata when the DB doesn't have it.
    private fun createTransientSongFromMedia(media: MediaMetadata): Song {
        val songEntity =
            SongEntity(
                id = media.id,
                title = media.title,
                duration = media.duration,
                thumbnailUrl = media.thumbnailUrl,
                albumId = media.album?.id,
                albumName = media.album?.title,
                explicit = media.explicit,
                isMusicVideo = media.isMusicVideo,
                isPodcast = media.isPodcast,
                isLocal = media.id.isLocalMediaId(),
            )

        val artists =
            media.artists.map { artist ->
                ArtistEntity(
                    id = artist.id ?: "LA_unknown_${artist.name}",
                    name = artist.name,
                    thumbnailUrl = artist.thumbnailUrl,
                    isLocal = artist.id == null || artist.id.isLocalMediaId(),
                )
            }

        val album =
            media.album?.let { alb ->
                AlbumEntity(
                    id = alb.id,
                    playlistId = null,
                    title = alb.title,
                    year = null,
                    thumbnailUrl = media.thumbnailUrl,
                    themeColor = null,
                    songCount = 1,
                    duration = media.duration,
                    isLocal = media.id.isLocalMediaId(),
                )
            }

        return Song(
            song = songEntity,
            artists = artists,
            album = album,
            format = null,
        )
    }

    private inline fun <reified T> readPersistentObject(fileName: String): T? {
        val persistentFile = filesDir.resolve(fileName)
        if (!persistentFile.exists() || !persistentFile.isFile) return null

        return synchronized(persistentStateLock) {
            runCatching {
                persistentFile.inputStream().use { fis ->
                    ObjectInputStream(fis).use { input ->
                        val payload = input.readObject()
                        check(payload is T) { "Unexpected persistent payload type for $fileName" }
                        payload
                    }
                }
            }.onFailure {
                Timber.tag(TAG).w(it, "Failed to read persistent file: $fileName")
            }.getOrNull()
        }
    }

    private fun clearPersistedQueueFiles() {
        persistentSaveGeneration.incrementAndGet()
        synchronized(persistentStateLock) {
            listOf(
                PERSISTENT_QUEUE_FILE,
                PERSISTENT_PLAYER_STATE_FILE,
                PERSISTENT_AUTOMIX_FILE,
            ).forEach { fileName ->
                val persistentFile = filesDir.resolve(fileName)
                val tempFile = filesDir.resolve("$fileName.tmp")
                runCatching {
                    if (persistentFile.exists() && !persistentFile.delete()) {
                        Timber.tag(TAG).w("Failed to delete persistent file: $fileName")
                    }
                    if (tempFile.exists() && !tempFile.delete()) {
                        Timber.tag(TAG).w("Failed to delete temporary persistent file: $fileName")
                    }
                }.onFailure {
                    Timber.tag(TAG).w(it, "Failed to clear persistent file: $fileName")
                }
            }
        }
    }

    private fun writePersistentObject(
        fileName: String,
        payload: Serializable,
    ) {
        val persistentFile = filesDir.resolve(fileName)
        val tempFile = filesDir.resolve("$fileName.tmp")

        synchronized(persistentStateLock) {
            runCatching {
                FileOutputStream(tempFile).use { fos ->
                    ObjectOutputStream(fos).use { output ->
                        output.writeObject(payload)
                        output.flush()
                    }
                }

                if (!tempFile.renameTo(persistentFile)) {
                    if (persistentFile.exists() && !persistentFile.delete()) {
                        error("Could not replace $fileName")
                    }
                    if (!tempFile.renameTo(persistentFile)) {
                        error("Could not atomically move $fileName")
                    }
                }
            }.onFailure {
                runCatching { tempFile.delete() }
                reportException(it)
            }
        }
    }

    private fun MediaItem.toPersistableMetadata(): moe.rukamori.archivetune.models.MediaMetadata? {
        val tagged = metadata
        if (tagged != null) return tagged

        val id =
            mediaId
                .trim()
                .ifBlank {
                    localConfiguration
                        ?.uri
                        ?.toString()
                        ?.trim()
                        .orEmpty()
                }.takeIf { it.isNotBlank() } ?: return null

        val title =
            mediaMetadata.title
                ?.toString()
                ?.trim()
                .takeIf { !it.isNullOrBlank() }
                ?: id

        val artistText =
            mediaMetadata.artist
                ?.toString()
                ?.trim()
                .takeIf { !it.isNullOrBlank() }
                ?: mediaMetadata.subtitle
                    ?.toString()
                    ?.trim()
                    .takeIf { !it.isNullOrBlank() }

        val artists =
            artistText
                ?.split(",")
                ?.mapNotNull { it.trim().takeIf(String::isNotBlank) }
                ?.map { name ->
                    moe.rukamori.archivetune.models.MediaMetadata
                        .Artist(id = null, name = name)
                }.orEmpty()

        val thumbnailUrl = mediaMetadata.artworkUri?.toString()
        val albumTitle =
            mediaMetadata.albumTitle
                ?.toString()
                ?.trim()
                .takeIf { !it.isNullOrBlank() }
        val album =
            albumTitle?.let { titleValue ->
                moe.rukamori.archivetune.models.MediaMetadata
                    .Album(id = titleValue, title = titleValue)
            }

        return moe.rukamori.archivetune.models.MediaMetadata(
            id = id,
            title = title,
            artists = artists,
            duration = -1,
            thumbnailUrl = thumbnailUrl,
            album = album,
            explicit = false,
            liked = false,
            likedDate = null,
            inLibrary = null,
        )
    }

    private suspend fun saveQueueToDisk() {
        val saveGeneration = persistentSaveGeneration.get()
        val snapshot =
            withContext(Dispatchers.Main.immediate) {
                if (
                    saveGeneration != persistentSaveGeneration.get() ||
                    isRestoringPersistentState ||
                    isHydratingRestoredQueue
                ) {
                    return@withContext null
                }

                val mediaItemsSnapshot = player.mediaItems.mapNotNull { it.toPersistableMetadata() }
                if (mediaItemsSnapshot.isEmpty()) return@withContext null

                val currentMediaItemIndex = player.currentMediaItemIndex
                val currentPosition = player.currentPosition
                val persistQueue =
                    currentQueue.toPersistQueue(
                        title = queueTitle,
                        items = mediaItemsSnapshot,
                        mediaItemIndex = currentMediaItemIndex,
                        position = currentPosition,
                    )
                val persistPlayerState =
                    PersistPlayerState(
                        playWhenReady = player.playWhenReady,
                        repeatMode = player.repeatMode,
                        shuffleModeEnabled = player.shuffleModeEnabled,
                        volume = playerVolume.value,
                        currentPosition = currentPosition,
                        currentMediaItemIndex = currentMediaItemIndex,
                        playbackState = player.playbackState,
                    )

                persistQueue to persistPlayerState
            } ?: return

        withContext(Dispatchers.IO) {
            if (saveGeneration != persistentSaveGeneration.get()) return@withContext
            writePersistentObject(PERSISTENT_QUEUE_FILE, snapshot.first)
            if (saveGeneration != persistentSaveGeneration.get()) return@withContext
            writePersistentObject(PERSISTENT_PLAYER_STATE_FILE, snapshot.second)
        }
    }

    override fun onDestroy() {
        binder.release()
        if (::carConnection.isInitialized) {
            carConnection.type.removeObserver(carConnectionObserver)
        }
        // The callback owns its own CoroutineScope; without this it leaks across service restarts.
        mediaLibrarySessionCallback.release()
        voiceSearchJob?.cancel()
        voiceSearchJob = null
        equalizerPlaybackController.detach(this)
        sponsorBlockPlaybackController.detach()
        musicVideoController.detach()
        discordServiceStopping = true
        requestDiscordSync(
            reason = "service_destroy",
            force = true,
        )
        super.onDestroy()
        playbackErrorRecoveryJob?.cancel()
        effectiveVolumeRampJob?.cancel()
        effectiveVolumeRampJob = null
        cancelCrossfade(resetVolume = false, resetPauseAtEnd = true, resumeEndOfItemPause = false)
        audioRouteRecoveryJob?.cancel()
        if (audioDeviceCallbackRegistered) {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
            audioDeviceCallbackRegistered = false
        }
        unregisterBluetoothReceiver()
        unregisterTelephonyListener()
        unregisterAudioModeListener()
        callResumeJob?.cancel()
        callResumeJob = null
        cancelPendingPlaybackResumes()
        unregisterMuteRecoveryObserver()
        if (aodScreenOffReceiver != null) {
            try {
                unregisterReceiver(aodScreenOffReceiver)
            } catch (_: Exception) {
            }
            aodScreenOffReceiver = null
        }
        try {
            scope.launch { stopTogetherInternal() }
        } catch (_: Exception) {
        }
        try {
            connectivityObserver.unregister()
        } catch (_: Exception) {
        }
        abandonAudioFocus()
        try {
            releaseAudioEffects()
        } catch (_: Exception) {
        }
        try {
            if (dataStore.get(PersistentQueueKey, true) && player.mediaItemCount > 0) {
                runBlocking {
                    saveQueueToDisk()
                }
            }
        } catch (_: Exception) {
        }
        try {
            mediaSession.release()
        } catch (_: Exception) {
        }
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        try {
            localPlayer.removeListener(audioEffectPlayerListener)
            player.removeListener(this)
            player.removeListener(sleepTimer)
            player.release()
        } catch (_: Exception) {
        }
        nextStreamPreloader.cancel()
        nextTrackCacheCoordinator?.destroy()
        nextTrackCacheCoordinator = null
        scopeJob.cancel()
    }

    override fun onBind(intent: Intent?): android.os.IBinder? {
        hasBoundClients = true
        cancelIdleStop()
        val result = super.onBind(intent) ?: binder
        if (player.mediaItemCount > 0 && player.currentMediaItem != null) {
            currentMediaMetadata.value = player.currentMetadata
            scope.launch {
                delay(50)
                updateNotification()
            }
        }
        return result
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hasBoundClients = false
        scheduleStopIfIdle()
        return super.onUnbind(intent)
    }

    override fun onRebind(intent: Intent?) {
        hasBoundClients = true
        cancelIdleStop()
        super.onRebind(intent)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)

        val stopMusicOnTaskClearEnabled = dataStore.get(StopMusicOnTaskClearKey, false)

        try {
            val state = togetherSessionState.value
            val isHostSessionActive =
                state is moe.rukamori.archivetune.together.TogetherSessionState.Hosting ||
                    state is moe.rukamori.archivetune.together.TogetherSessionState.HostingOnline ||
                    (
                        state is moe.rukamori.archivetune.together.TogetherSessionState.Joined &&
                            state.role is moe.rukamori.archivetune.together.TogetherRole.Host
                    )

            val isPlaybackInactive = player.playbackState == Player.STATE_IDLE || player.mediaItemCount == 0

            if (shouldStopServiceOnTaskRemoved(stopMusicOnTaskClearEnabled, isHostSessionActive, isPlaybackInactive)) {
                if (stopMusicOnTaskClearEnabled) {
                    discordServiceStopping = true
                    requestDiscordSync(
                        reason = "task_removed_stop_music_on_task_clear",
                        force = true,
                    )
                    runCatching { stopAndClearPlayback(clearPersistentState = true) }
                    stopForegroundAndSelf()
                    return
                }

                if (isHostSessionActive && isPlaybackInactive) {
                    discordServiceStopping = true
                    requestDiscordSync(
                        reason = "task_removed_host_inactive",
                        force = true,
                    )
                    runCatching { scope.launch { stopTogetherInternal() } }
                    runCatching { togetherSessionState.value = moe.rukamori.archivetune.together.TogetherSessionState.Idle }
                    stopSelf()
                    return
                }
            }

            if (dataStore.get(PersistentQueueKey, true) && player.mediaItemCount > 0) {
                runBlocking { saveQueueToDisk() }
            }
        } catch (_: Exception) {
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = mediaSession

    private fun handleMediaNotificationDismissed(intent: Intent) {
        val originalDeleteIntent =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(
                    EXTRA_MEDIA_NOTIFICATION_DELETE_INTENT,
                    PendingIntent::class.java,
                )
            } else {
                intent.getParcelableExtra(EXTRA_MEDIA_NOTIFICATION_DELETE_INTENT)
            }

        val isForeground = isAppInForeground()
        if (!player.isPlaying && !isForeground) {
            pausedPresenceGate = PausedPresenceGate.HiddenByNotificationDismiss
            requestDiscordSync(
                reason = "notification_dismissed_while_paused_background",
                force = true,
            )
        } else if (!player.isPlaying) {
            Timber.tag(DISCORD_SYNC_TAG).d(
                "notification dismissed while paused but app is foreground; keeping paused RPC visible",
            )
        }

        runCatching {
            originalDeleteIntent?.send()
        }.onFailure {
            Timber.tag(DISCORD_SYNC_TAG).w(it, "failed to forward original notification delete intent")
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_MEDIA_NOTIFICATION_DISMISSED) {
            handleMediaNotificationDismissed(intent)
            return START_NOT_STICKY
        }

        ensureStartedAsForeground()
        when (intent?.action) {
            WidgetServiceActions.PLAY_PAUSE -> {
                if (player.isPlaying) player.pause() else player.play()
            }

            WidgetServiceActions.SKIP_NEXT -> {
                if (player.hasNextMediaItem()) {
                    player.seekToNext()
                    player.prepare()
                    player.play()
                }
            }

            WidgetServiceActions.SKIP_PREV -> {
                if (player.mediaItemCount > 0) {
                    seekToPreviousWithPolicy()
                    player.prepare()
                    player.play()
                }
            }

            WidgetServiceActions.PLAY_QUEUE_ITEM -> playWidgetQueueItem(intent)

            WidgetServiceActions.PLAY_SONG -> playWidgetSong(intent)
        }
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) {
        val shouldShowNotification =
            shouldShowPlaybackNotification(
                startInForegroundRequired = startInForegroundRequired,
                hasResumablePlayback = hasResumablePlaybackNotification(),
            )
        if (!shouldShowNotification) return

        ensureStartedAsForeground()
        // While Android refuses the foreground state the notification is still posted, just not as
        // a foreground one; asking Media3 for it would only repeat the refused promotion.
        runCatching { super.onUpdateNotification(session, hasCalledStartForeground || !foregroundStartBlocked) }
            .onFailure { reportException(it) }
    }

    // ── Widget Support ────────────────────────────────────────────────────────────

    fun updateWidget() {
        widgetUpdater.update()
        widgetUpdater.updateProgressTracking()
    }

    private fun playWidgetQueueItem(intent: Intent) {
        val mediaId = intent.getStringExtra(WidgetServiceActions.EXTRA_MEDIA_ID) ?: return
        val itemCount = player.mediaItemCount
        val hintedIndex = intent.getIntExtra(WidgetServiceActions.EXTRA_QUEUE_INDEX, C.INDEX_UNSET)
        val index =
            if (hintedIndex in 0 until itemCount && player.getMediaItemAt(hintedIndex).mediaId == mediaId) {
                hintedIndex
            } else {
                (0 until itemCount).firstOrNull { player.getMediaItemAt(it).mediaId == mediaId }
            } ?: return
        player.seekTo(index, 0L)
        player.prepare()
        player.play()
    }

    private fun playWidgetSong(intent: Intent) {
        val songId = intent.getStringExtra(WidgetServiceActions.EXTRA_MEDIA_ID) ?: return
        if (player.currentMediaItem?.mediaId == songId) {
            if (player.isPlaying) player.pause() else player.play()
            return
        }
        scope.launch(SilentHandler) {
            val song = withContext(Dispatchers.IO) { database.song(songId).first() } ?: return@launch
            playQueue(
                if (song.song.isLocal) {
                    ListQueue(items = listOf(song.toMediaItem()))
                } else {
                    YouTubeQueue.radio(song.toMediaMetadata())
                },
            )
        }
    }

    class MusicBinder internal constructor(service: MusicService) : Binder() {
        @Volatile
        private var serviceReference: MusicService? = service

        val service: MusicService
            get() = checkNotNull(serviceReference) { "MusicService has been destroyed" }

        internal fun release() {
            serviceReference = null
        }
    }

    companion object {
        internal fun shouldStopServiceOnTaskRemoved(
            stopMusicOnTaskClearEnabled: Boolean,
            isHostSessionActive: Boolean,
            isPlaybackInactive: Boolean,
        ): Boolean = (isHostSessionActive && isPlaybackInactive) || stopMusicOnTaskClearEnabled

        internal fun shouldShowPlaybackNotification(
            startInForegroundRequired: Boolean,
            hasResumablePlayback: Boolean,
        ): Boolean = startInForegroundRequired || hasResumablePlayback

        /**
         * App-defined [PlaybackException] error code for content that is permanently unavailable
         * (deleted, geo-blocked, no playable format). Uses Media3's reserved custom-code range.
         */
        const val ERROR_CODE_CONTENT_UNAVAILABLE = PlaybackException.CUSTOM_ERROR_CODE_BASE + 1

        const val ROOT = "root"
        const val HOME = "home"
        const val HOME_QUICK_PICKS = "home_quick_picks"
        const val HOME_FORGOTTEN_FAVORITES = "home_forgotten_favorites"
        const val HOME_KEEP_LISTENING = "home_keep_listening"
        const val HOME_SUGGESTED_SONGS = "home_suggested_songs"
        const val HOME_MIXES_AND_RADIOS = "home_mixes_and_radios"
        const val HOME_SPEED_DIAL = "home_speed_dial"
        const val HOME_ACCOUNT_PLAYLISTS = "home_account_playlists"
        const val HOME_SIMILAR_RECOMMENDATIONS = "home_similar_recommendations"

        /** Root of one YouTube Music home shelf; the second path segment is the encoded shelf key. */
        const val HOME_REMOTE_SHELF = "home_remote_shelf"

        /** Root of one Home shelf replayed from the phone feed; segment 1 is the encoded shelf key. */
        const val HOME_SHELF = "home_shelf"
        const val ONLINE_ALBUM = "online_album"
        const val ONLINE_ARTIST = "online_artist"
        const val QUICK_PICKS = "quick_picks"
        const val RECENT = "recent"
        const val LIKED = "liked"
        const val LIKED_MORE = "liked_more"
        const val DOWNLOADED = "downloaded"
        const val CACHED = "cached"
        const val LOCAL = "local"
        const val TOP = "top"
        const val SONG = "song"
        const val ARTIST = "artist"
        const val ALBUM = "album"
        const val PLAYLIST = "playlist"
        const val ONLINE_PLAYLIST = "online_playlist"

        private const val TAG = "MusicService"
        private const val AUDIO_EFFECT_INITIALIZATION_MAX_ATTEMPTS = 4
        private const val AUDIO_EFFECT_INITIALIZATION_RETRY_DELAY_MS = 250L
        private const val INFINITE_QUEUE_MAX_BOOTSTRAP_PAGES = 3

        // Restore the full persisted queue in a single setMediaItems call when it is at or below
        // this size. A windowed restore + delayed front-insert backfill shifts every timeline index
        // ~2s after restore, which makes the Android Auto Now Playing queue snap back to the top
        // while scrolling and prevents it from anchoring on the current track. Only queues larger
        // than this fall back to windowed hydration for faster cold startup.
        private const val FULL_RESTORE_MAX_ITEMS = 400
        private const val DISCORD_SYNC_TAG = "DiscordSync"
        private const val DISCORD_HOLD_TIMEOUT_MS = 7_000L
        private const val MAX_OFFICIAL_AUDIO_SOURCES = 256
        private const val OFFICIAL_AUDIO_CURRENT_ITEM_SWAP_WINDOW_MS = 5_000L
        private const val EXTRA_OFFICIAL_AUDIO_SOURCE_TOKEN = "moe.rukamori.archivetune.extra.OFFICIAL_AUDIO_SOURCE_TOKEN"
        const val CHANNEL_ID = "music_channel_01"
        const val ACTION_MEDIA_NOTIFICATION_DISMISSED =
            "moe.rukamori.archivetune.action.MEDIA_NOTIFICATION_DISMISSED"
        const val EXTRA_MEDIA_NOTIFICATION_DELETE_INTENT =
            "moe.rukamori.archivetune.extra.MEDIA_NOTIFICATION_DELETE_INTENT"
        const val NOTIFICATION_ID = 888
        private const val TOGETHER_NOTIFICATION_CHANNEL_ID = "together_room_events"
        private const val TOGETHER_PARTICIPANT_NOTIFICATION_ID = 891
        private const val TOGETHER_INACTIVITY_NOTIFICATION_ID = 892
        private const val TOGETHER_HOST_INACTIVITY_TIMEOUT_MS = 10 * 60 * 1000L
        const val ERROR_CODE_NO_STREAM = 1000001
        private const val PLAYBACK_FORMAT_ID_METADATA_KEY = "archivetune_playback_format_id"
        private const val CACHED_STREAM_MISMATCH_MESSAGE = "Cached audio does not match the resolved stream"

        /** YouTube Music Premium audio itags (256 kbps AAC / ~256+ kbps Opus); already maximal. */
        private val PREMIUM_AUDIO_ITAGS = setOf(141, 774)

        /**
         * Stores the auth fingerprint that already confirmed no premium stream exists for a cached
         * track, so the max-quality re-check never repeats for that track and account.
         */
        private const val PREMIUM_UPGRADE_CHECKED_METADATA_KEY = "archivetune_premium_upgrade_checked"
        const val CHUNK_LENGTH = 8 * 1024 * 1024L

        /** How long a song plays before the whole next song starts downloading into the cache. */
        private const val NEXT_TRACK_CACHE_START_DELAY_MS = 5_000L
        val RETRYABLE_STREAM_RESPONSE_CODES = setOf(403, 404, 410, 416)

        /** Stream URL query parameters left out of logged URLs: the listener's IP and the PO token. */
        private val LOGGED_STREAM_URL_REDACTED_PARAMETERS = listOf("ip", "pot")
        const val PERSISTENT_QUEUE_FILE = "persistent_queue.data"
        const val PERSISTENT_AUTOMIX_FILE = "persistent_automix.data"
        const val PERSISTENT_PLAYER_STATE_FILE = "persistent_player_state.data"
        const val MAX_CONSECUTIVE_ERR = 5

        /**
         * How long the service outlives a queue that stopped on an error before it shuts down. It
         * matches Media3's foreground-service timeout, so the notification stays available to resume
         * for as long as the system keeps the service in the foreground anyway.
         */
        const val QUEUED_PLAYBACK_IDLE_STOP_DELAY_MS = 10 * 60_000L

        /**
         * Attempts to re-open a stream that lost its connection, per song, before giving up on it.
         * Long songs keep one connection open for a long time, so a single dropped connection (a
         * network handover, a reset from the server) must not end them.
         */
        const val MAX_NETWORK_RETRY_ATTEMPTS = 3

        /** Wait before each network retry, by attempt (the first retry is immediate). */
        val NETWORK_RETRY_DELAYS_MS = longArrayOf(0L, 2_000L, 5_000L)

        /** OkHttp's HTTP/2 stream reset; matched by name because the class is OkHttp-internal. */
        private const val OKHTTP_STREAM_RESET_EXCEPTION = "okhttp3.internal.http2.StreamResetException"
        const val AUDIO_ROUTE_CHANGE_DEBOUNCE_MS = 350L
        const val AUDIO_EFFECT_ROUTE_REBIND_DELAY_MS = 200L
        const val AUDIO_ROUTE_RECOVERY_MIN_INTERVAL_MS = 1_500L
        const val AUDIO_ROUTE_RECOVERY_RESUME_DELAY_MS = 150L

        /**
         * Cumulative delays after Android Auto connects at which a fresh audio-focus request is
         * re-issued. The car head unit opens its media audio channel a moment after the connection
         * is reported, so spacing genuine focus grants across this window ensures at least one lands
         * on the established car route instead of the phone's previous route.
         */
        val ANDROID_AUTO_FOCUS_REACQUIRE_DELAYS_MS = longArrayOf(1_200L, 1_600L, 2_000L)
        const val DEVICE_MUTE_PLAYBACK_NOTICE_INTERVAL_MS = 1_200L
        const val MIN_AUDIO_FOCUS_VOLUME_FACTOR = 0.2f

        /** Tag used for audio focus failures; ErrorType.classify files it under PLAYBACK. */
        const val AUDIO_FOCUS_TAG = "AudioFocus"
        const val MIN_AUDIO_NORMALIZATION_FACTOR = 0.25f
        const val MAX_AUDIO_NORMALIZATION_FACTOR = 1.414f
        const val EFFECTIVE_VOLUME_RAMP_FRAME_MS = 16L
        const val EFFECTIVE_VOLUME_RAMP_UP_MS = 350L
        const val EFFECTIVE_VOLUME_RAMP_DOWN_MS = 180L
        const val EFFECTIVE_VOLUME_RAMP_MIN_DELTA = 0.015f
        const val MIN_CROSSFADE_DURATION_MS = 500L
        const val CROSSFADE_END_GUARD_MS = 150L
        const val CROSSFADE_PREPARE_AHEAD_MS = 30_000L
        const val CROSSFADE_READY_TIMEOUT_MS = 5_000L
        const val CROSSFADE_HANDOFF_READY_TIMEOUT_MS = 5_000L
        const val CROSSFADE_HANDOFF_BUFFER_MS = 5_000L
        const val CROSSFADE_HANDOFF_SEEK_GUARD_MS = 750L
        const val CROSSFADE_HANDOFF_MAX_DRIFT_MS = 75L
        const val CROSSFADE_HANDOFF_DURATION_MS = 96L
        const val CROSSFADE_HANDOFF_FRAME_MS = 8L
        const val CROSSFADE_HANDOFF_POLL_MS = 10L
        const val CROSSFADE_MIN_BUFFER_BEFORE_START_MS = 5_000L
        const val CROSSFADE_MAX_BUFFER_BEFORE_START_MS = 12_500L
        const val PRIMARY_MIN_BUFFER_MS = 20_000
        const val PRIMARY_MAX_BUFFER_MS = 60_000
        const val PRIMARY_BUFFER_FOR_PLAYBACK_MS = 750
        const val PRIMARY_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 2_500
        const val CROSSFADE_MIN_BUFFER_MS = 15_000
        const val CROSSFADE_MAX_BUFFER_MS = 45_000
        const val CROSSFADE_FRAME_MS = 32L
        const val MIN_AUDIBLE_EFFECTIVE_VOLUME = 0.01f
        const val STUCK_MUTED_VOLUME_EPSILON = 0.001f
        const val AUDIBLE_PLAYBACK_VOLUME_CHECK_MS = 2_000L
    }
}
