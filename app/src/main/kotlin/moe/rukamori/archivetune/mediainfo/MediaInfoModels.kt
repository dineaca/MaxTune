package moe.rukamori.archivetune.mediainfo

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.google.common.collect.ImmutableList
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.modules.ModuleTrackDetailsResult
import moe.rukamori.archivetune.playback.PlaybackErrorRecord

@Immutable
sealed interface MediaInfoState<out T> {
    data object Loading : MediaInfoState<Nothing>

    @Immutable
    data class Success<T>(val data: T) : MediaInfoState<T>

    data object Empty : MediaInfoState<Nothing>

    @Immutable
    data class Error(val reason: MediaInfoError) : MediaInfoState<Nothing>
}

enum class MediaInfoError {
    Network,
    Unavailable,
}

@Immutable
data class LocalMediaInfo(
    val title: String?,
    val artists: String?,
    val artwork: String?,
    val isLocal: Boolean,
    val format: MediaInfoFormat?,
    val playbackError: PlaybackErrorRecord? = null,
)

@Immutable
data class MediaInfoFormat(
    val itag: Int,
    val mimeType: String,
    val codecs: String,
    val bitrate: Int,
    val sampleRate: Int?,
    val loudnessDb: Double?,
    val contentLength: Long,
    val sourceName: String? = null,
    val sourceId: String? = null,
)

@Immutable
data class MediaInfoMetadata(
    val title: String?,
    val author: String?,
    val artwork: String?,
    val description: String?,
    val subscribers: String?,
)

@Immutable
data class MediaInfoStatistics(
    val views: Int?,
    val likes: Int?,
    val dislikes: Int?,
)

@Immutable
data class MediaInfoData(
    val local: MediaInfoState<LocalMediaInfo>,
    val metadata: MediaInfoState<MediaInfoMetadata>,
    val statistics: MediaInfoState<MediaInfoStatistics>,
    val module: MediaInfoState<ModuleTrackDetailsResult>,
)

enum class MediaInfoTab(@param:StringRes val labelRes: Int) {
    Information(R.string.information),
    Details(R.string.details),
    Numbers(R.string.numbers),
}

@Immutable
data class MediaInfoQuickFact(@param:DrawableRes val iconRes: Int, val text: String)

@Immutable
data class MediaInfoDetail(
    @param:StringRes val labelRes: Int,
    val value: String?,
    @param:StringRes val valueRes: Int? = null,
)

@Immutable
data class MediaInfoModuleDetails(val moduleName: String, val items: ImmutableList<MediaInfoDetail>)

@Immutable
data class MediaInfoMetric(@param:StringRes val labelRes: Int, val value: String?)

@Immutable
data class MediaInfoUiModel(
    val videoId: String,
    val title: String,
    val subtitle: String?,
    val artwork: String?,
    val metadata: MediaInfoState<MediaInfoMetadata>,
    val descriptionState: MediaInfoState<String>,
    val technicalDetails: MediaInfoState<ImmutableList<MediaInfoDetail>>,
    val moduleDetails: MediaInfoState<MediaInfoModuleDetails>,
    val statistics: MediaInfoState<MediaInfoStatistics>,
    val overview: ImmutableList<MediaInfoDetail>,
    val quickFacts: ImmutableList<MediaInfoQuickFact>,
    val metrics: ImmutableList<MediaInfoMetric>,
)

sealed interface MediaInfoEvent {
    data class Copy(val value: String) : MediaInfoEvent
    data class Share(val url: String) : MediaInfoEvent
    data object Close : MediaInfoEvent
}
