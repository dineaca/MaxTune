/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.about.AboutDependencyLicense
import moe.rukamori.archivetune.about.AboutDependencyLicenseCollection
import moe.rukamori.archivetune.about.AboutTranslationContributor
import moe.rukamori.archivetune.about.AboutTranslationContributorCollection
import moe.rukamori.archivetune.about.FetchAboutDependencyLicensesUseCase
import moe.rukamori.archivetune.about.FetchAboutTranslationContributorsUseCase
import moe.rukamori.archivetune.currentBuildHash
import javax.inject.Inject

sealed interface AboutScreenState {
    data object Loading : AboutScreenState

    data class Success(
        val model: AboutUiModel,
    ) : AboutScreenState

    data object Empty : AboutScreenState

    data class Error(
        @StringRes val messageResId: Int,
    ) : AboutScreenState
}

@Immutable
data class AboutUiModel(
    @StringRes val appNameResId: Int,
    val versionName: String,
    val buildHash: String?,
    val buildVariant: String,
    val actions: AboutActionCollection,
    val licenseTextUrl: String,
    val sourceCodeUrl: String,
    val activeDialog: AboutDialog,
    val translationContributorsState: AboutTranslationContributorsUiState,
    val dependencyLicensesState: AboutDependencyLicensesUiState,
)

@Immutable
sealed interface AboutActionUiModel {
    val id: String

    @get:DrawableRes
    val iconResId: Int

    @get:StringRes
    val labelResId: Int

    @Immutable
    data class Link(
        override val id: String,
        @DrawableRes override val iconResId: Int,
        @StringRes override val labelResId: Int,
        val url: String,
    ) : AboutActionUiModel

    @Immutable
    data class Dialog(
        override val id: String,
        @DrawableRes override val iconResId: Int,
        @StringRes override val labelResId: Int,
        val dialog: AboutDialog,
    ) : AboutActionUiModel
}

@Immutable
data class AboutActionCollection private constructor(
    private val values: List<AboutActionUiModel>,
) {
    val size: Int get() = values.size

    operator fun get(index: Int): AboutActionUiModel = values[index]

    companion object {
        fun of(vararg values: AboutActionUiModel): AboutActionCollection = AboutActionCollection(values.toList())
    }
}

enum class AboutDialog {
    NONE,
    TRANSLATION_CONTRIBUTORS,
    LEGAL_NOTICE,
    DEPENDENCY_LICENSES,
}

sealed interface AboutTranslationContributorsUiState {
    data object Loading : AboutTranslationContributorsUiState

    data class Success(
        val contributors: AboutTranslationContributorUiCollection,
    ) : AboutTranslationContributorsUiState

    data object Empty : AboutTranslationContributorsUiState

    data class Error(
        @StringRes val messageResId: Int,
    ) : AboutTranslationContributorsUiState
}

@Immutable
data class AboutTranslationContributorUiModel(
    val language: String,
    val contributors: String?,
)

@Immutable
data class AboutTranslationContributorUiCollection private constructor(
    private val values: List<AboutTranslationContributorUiModel>,
) {
    val size: Int get() = values.size
    val isEmpty: Boolean get() = values.isEmpty()

    operator fun get(index: Int): AboutTranslationContributorUiModel = values[index]

    companion object {
        fun from(values: List<AboutTranslationContributorUiModel>): AboutTranslationContributorUiCollection =
            AboutTranslationContributorUiCollection(values.toList())
    }
}

sealed interface AboutDependencyLicensesUiState {
    data object Loading : AboutDependencyLicensesUiState

    data class Success(
        val licenses: AboutDependencyLicenseUiCollection,
    ) : AboutDependencyLicensesUiState

    data object Empty : AboutDependencyLicensesUiState

    data class Error(
        @StringRes val messageResId: Int,
    ) : AboutDependencyLicensesUiState
}

@Immutable
data class AboutDependencyLicenseUiModel(
    val name: String,
    val version: String?,
    val licenses: String?,
)

@Immutable
data class AboutDependencyLicenseUiCollection private constructor(
    private val values: List<AboutDependencyLicenseUiModel>,
) {
    val size: Int get() = values.size
    val isEmpty: Boolean get() = values.isEmpty()

    operator fun get(index: Int): AboutDependencyLicenseUiModel = values[index]

    companion object {
        fun from(values: List<AboutDependencyLicenseUiModel>): AboutDependencyLicenseUiCollection =
            AboutDependencyLicenseUiCollection(values.toList())
    }
}

sealed interface AboutScreenEffect {
    data class OpenUri(
        val uri: String,
    ) : AboutScreenEffect
}

@HiltViewModel
class AboutViewModel
    @Inject
    constructor(
        private val fetchTranslationContributors: FetchAboutTranslationContributorsUseCase,
        private val fetchDependencyLicenses: FetchAboutDependencyLicensesUseCase,
    ) : ViewModel() {
        private val _state = MutableStateFlow<AboutScreenState>(AboutScreenState.Loading)
        val state: StateFlow<AboutScreenState> = _state.asStateFlow()

        private val _effects = MutableSharedFlow<AboutScreenEffect>(extraBufferCapacity = 1)
        val effects = _effects.asSharedFlow()

        private var translationContributorsJob: Job? = null
        private var dependencyLicensesJob: Job? = null
        private var translationContributorsState: AboutTranslationContributorsUiState =
            AboutTranslationContributorsUiState.Loading
        private var dependencyLicensesState: AboutDependencyLicensesUiState = AboutDependencyLicensesUiState.Loading
        private var activeDialog = AboutDialog.NONE

        init {
            updateState()
        }

        fun openTranslationContributors() {
            activeDialog = AboutDialog.TRANSLATION_CONTRIBUTORS
            updateState()
            loadTranslationContributors()
        }

        fun openLegalNotice() {
            activeDialog = AboutDialog.LEGAL_NOTICE
            updateState()
        }

        fun openDependencyLicenses() {
            activeDialog = AboutDialog.DEPENDENCY_LICENSES
            updateState()
            loadDependencyLicenses()
        }

        fun dismissDialog() {
            activeDialog = AboutDialog.NONE
            updateState()
        }

        fun retryTranslationContributors() {
            loadTranslationContributors(force = true)
        }

        fun retryDependencyLicenses() {
            loadDependencyLicenses(force = true)
        }

        fun openUri(uri: String) {
            if (uri.isBlank()) return
            _effects.tryEmit(AboutScreenEffect.OpenUri(uri))
        }

        private fun loadTranslationContributors(force: Boolean = false) {
            if (translationContributorsJob?.isActive == true) return
            if (!force &&
                (translationContributorsState is AboutTranslationContributorsUiState.Success ||
                    translationContributorsState is AboutTranslationContributorsUiState.Empty)
            ) return
            translationContributorsState = AboutTranslationContributorsUiState.Loading
            updateState()
            translationContributorsJob =
                viewModelScope.launch {
                    translationContributorsState =
                        try {
                            fetchTranslationContributors()
                                .fold(
                                    onSuccess = { contributors ->
                                        val contributorUiModels = contributors.toUiCollection()
                                        if (contributorUiModels.isEmpty) {
                                            AboutTranslationContributorsUiState.Empty
                                        } else {
                                            AboutTranslationContributorsUiState.Success(contributorUiModels)
                                        }
                                    },
                                    onFailure = {
                                        AboutTranslationContributorsUiState.Error(R.string.about_translation_contributors_error)
                                    },
                                )
                        } catch (throwable: Throwable) {
                            if (throwable is CancellationException) throw throwable
                            AboutTranslationContributorsUiState.Error(R.string.about_translation_contributors_error)
                        }
                    updateState()
                }
        }

        private fun loadDependencyLicenses(force: Boolean = false) {
            if (!force && dependencyLicensesJob?.isActive == true) return
            if (!force && dependencyLicensesState is AboutDependencyLicensesUiState.Success) return
            dependencyLicensesJob?.cancel()
            dependencyLicensesState = AboutDependencyLicensesUiState.Loading
            updateState()
            dependencyLicensesJob =
                viewModelScope.launch {
                    dependencyLicensesState =
                        try {
                            fetchDependencyLicenses()
                                .fold(
                                    onSuccess = { licenses ->
                                        val licenseUiModels = licenses.toUiCollection()
                                        if (licenseUiModels.isEmpty) {
                                            AboutDependencyLicensesUiState.Empty
                                        } else {
                                            AboutDependencyLicensesUiState.Success(licenseUiModels)
                                        }
                                    },
                                    onFailure = {
                                        AboutDependencyLicensesUiState.Error(R.string.error_unknown)
                                    },
                                )
                        } catch (throwable: Throwable) {
                            if (throwable is CancellationException) throw throwable
                            AboutDependencyLicensesUiState.Error(R.string.error_unknown)
                        }
                    updateState()
                }
        }

        private fun updateState() {
            _state.value = AboutScreenState.Success(buildUiModel())
        }

        private fun buildUiModel(): AboutUiModel =
            AboutUiModel(
                appNameResId = R.string.app_name,
                versionName = BuildConfig.VERSION_NAME,
                buildHash = currentBuildHash,
                buildVariant = if (BuildConfig.DEBUG) DebugBuildBadge else BuildConfig.ARCHITECTURE.uppercase(),
                actions =
                    AboutActionCollection.of(
                        AboutActionUiModel.Link(
                            id = "donate",
                            iconResId = R.drawable.coffee,
                            labelResId = R.string.about_content_desc_donate,
                            url = "https://ko-fi.com/dineaca",
                        ),
                        AboutActionUiModel.Link(
                            id = "github",
                            iconResId = R.drawable.github,
                            labelResId = R.string.about_content_desc_github,
                            url = RepositoryUrl,
                        ),
                        AboutActionUiModel.Dialog(
                            id = "translation_contributors",
                            iconResId = R.drawable.translate,
                            labelResId = R.string.about_contributor_translation,
                            dialog = AboutDialog.TRANSLATION_CONTRIBUTORS,
                        ),
                        AboutActionUiModel.Link(
                            id = "telegram",
                            iconResId = R.drawable.telegram,
                            labelResId = R.string.about_content_desc_telegram,
                            url = "https://t.me/maxtune",
                        ),
                        AboutActionUiModel.Link(
                            id = "privacy_policy",
                            iconResId = R.drawable.lock,
                            labelResId = R.string.privacy,
                            url = "https://github.com/dineaca/MaxTune/blob/main/PRIVACY.md",
                        ),
                        AboutActionUiModel.Dialog(
                            id = "legal_notice",
                            iconResId = R.drawable.security,
                            labelResId = R.string.about_legal_notice,
                            dialog = AboutDialog.LEGAL_NOTICE,
                        ),
                        AboutActionUiModel.Dialog(
                            id = "dependency_licenses",
                            iconResId = R.drawable.info,
                            labelResId = R.string.about_license,
                            dialog = AboutDialog.DEPENDENCY_LICENSES,
                        ),
                    ),
                licenseTextUrl = LicenseTextUrl,
                sourceCodeUrl = RepositoryUrl,
                activeDialog = activeDialog,
                translationContributorsState = translationContributorsState,
                dependencyLicensesState = dependencyLicensesState,
            )

        private fun AboutTranslationContributorCollection.toUiCollection(): AboutTranslationContributorUiCollection {
            val contributors = ArrayList<AboutTranslationContributorUiModel>(size)
            for (index in 0 until size) {
                contributors.add(this[index].toUiModel())
            }
            return AboutTranslationContributorUiCollection.from(contributors)
        }

        private fun AboutTranslationContributor.toUiModel(): AboutTranslationContributorUiModel =
            AboutTranslationContributorUiModel(
                language = language,
                contributors = contributors.joinToString().takeIf(String::isNotBlank),
            )

        private fun AboutDependencyLicenseCollection.toUiCollection(): AboutDependencyLicenseUiCollection {
            val licenses = ArrayList<AboutDependencyLicenseUiModel>(size)
            for (index in 0 until size) {
                licenses.add(this[index].toUiModel())
            }
            return AboutDependencyLicenseUiCollection.from(licenses)
        }

        private fun AboutDependencyLicense.toUiModel(): AboutDependencyLicenseUiModel =
            AboutDependencyLicenseUiModel(
                name = name,
                version = version,
                licenses = licenses,
            )

        private companion object {
            const val DebugBuildBadge = "DEBUG"
            const val RepositoryUrl = "https://github.com/dineaca/MaxTune"
            const val LicenseTextUrl = "https://www.gnu.org/licenses/gpl-3.0.html"
        }
    }
