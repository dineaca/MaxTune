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
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.App
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.about.AboutDependencyLicense
import moe.rukamori.archivetune.about.AboutDependencyLicenseCollection
import moe.rukamori.archivetune.about.AboutTranslationContributor
import moe.rukamori.archivetune.about.AboutTranslationContributorCollection
import moe.rukamori.archivetune.about.FetchAboutDependencyLicensesUseCase
import moe.rukamori.archivetune.about.FetchAboutTranslationContributorsUseCase
import moe.rukamori.archivetune.constants.HasPressedStarKey
import moe.rukamori.archivetune.constants.RemindAfterKey
import moe.rukamori.archivetune.currentBuildHash
import moe.rukamori.archivetune.utils.InstalledApkArchitecture
import moe.rukamori.archivetune.utils.RepositoryMirror
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.reportException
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
    @StringRes val taglineResId: Int,
    val versionName: String,
    val buildHash: String?,
    val buildVariant: String,
    val sections: AboutActionSectionCollection,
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

    @get:StringRes
    val subtitleResId: Int

    @Immutable
    data class Link(
        override val id: String,
        @DrawableRes override val iconResId: Int,
        @StringRes override val labelResId: Int,
        @StringRes override val subtitleResId: Int,
        val url: String,
    ) : AboutActionUiModel

    @Immutable
    data class Dialog(
        override val id: String,
        @DrawableRes override val iconResId: Int,
        @StringRes override val labelResId: Int,
        @StringRes override val subtitleResId: Int,
        val dialog: AboutDialog,
    ) : AboutActionUiModel
}

@Immutable
data class AboutActionSection(
    val id: String,
    @StringRes val titleResId: Int,
    val actions: AboutActionCollection,
)

@Immutable
data class AboutActionSectionCollection private constructor(
    private val values: List<AboutActionSection>,
) {
    val size: Int get() = values.size

    operator fun get(index: Int): AboutActionSection = values[index]

    companion object {
        fun of(vararg values: AboutActionSection): AboutActionSectionCollection =
            AboutActionSectionCollection(values.toList())
    }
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
            // Links into MaxTune's GitHub repository open its GitLab mirror while GitHub is unavailable.
            viewModelScope.launch {
                // Using the Donate or GitHub entry counts like the buttons of the "Support development"
                // sheet (StarDialog): the sheet is not shown again.
                if (uri == SupportSectionUrl || uri == RepositoryUrl) {
                    try {
                        withContext(Dispatchers.IO) {
                            App.instance.dataStore.edit { prefs ->
                                prefs[HasPressedStarKey] = true
                                prefs[RemindAfterKey] = Int.MAX_VALUE
                            }
                        }
                    } catch (throwable: Throwable) {
                        if (throwable is CancellationException) throw throwable
                        reportException(throwable)
                    }
                }
                _effects.emit(AboutScreenEffect.OpenUri(RepositoryMirror.resolve(uri)))
            }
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
                taglineResId = R.string.about_tagline,
                versionName = BuildConfig.VERSION_NAME,
                buildHash = currentBuildHash,
                buildVariant =
                    if (BuildConfig.DEBUG) {
                        DebugBuildBadge
                    } else {
                        InstalledApkArchitecture.get(App.instance).uppercase()
                    },
                sections =
                    AboutActionSectionCollection.of(
                        AboutActionSection(
                            id = "support_community",
                            titleResId = R.string.about_section_support_community,
                            actions =
                                AboutActionCollection.of(
                                    AboutActionUiModel.Link(
                                        id = "donate",
                                        iconResId = R.drawable.coffee,
                                        labelResId = R.string.about_content_desc_donate,
                                        subtitleResId = R.string.about_donate_subtitle,
                                        url = SupportSectionUrl,
                                    ),
                                    AboutActionUiModel.Link(
                                        id = "github",
                                        iconResId = R.drawable.github,
                                        labelResId = R.string.about_content_desc_github,
                                        subtitleResId = R.string.about_github_subtitle,
                                        url = RepositoryUrl,
                                    ),
                                    // The "Contribute with translations" row (AboutDialog.TRANSLATION_CONTRIBUTORS) is
                                    // hidden until MaxTune has its own translation workflow; the dialog code is kept.
                                    AboutActionUiModel.Link(
                                        id = "telegram",
                                        iconResId = R.drawable.telegram,
                                        labelResId = R.string.about_content_desc_telegram,
                                        subtitleResId = R.string.about_telegram_subtitle,
                                        url = "https://t.me/maxtune",
                                    ),
                                ),
                        ),
                        AboutActionSection(
                            id = "legal",
                            titleResId = R.string.about_section_legal,
                            actions =
                                AboutActionCollection.of(
                                    AboutActionUiModel.Link(
                                        id = "privacy_policy",
                                        iconResId = R.drawable.lock,
                                        labelResId = R.string.privacy,
                                        subtitleResId = R.string.about_privacy_subtitle,
                                        url = "$RepositoryUrl/blob/main/PRIVACY.md",
                                    ),
                                    // Required by GPL-3.0 section 5(d): the app itself must show the copyright,
                                    // the warranty disclaimer and how to read the license.
                                    AboutActionUiModel.Dialog(
                                        id = "legal_notice",
                                        iconResId = R.drawable.security,
                                        labelResId = R.string.about_legal_notice,
                                        subtitleResId = R.string.about_legal_notice_subtitle,
                                        dialog = AboutDialog.LEGAL_NOTICE,
                                    ),
                                    AboutActionUiModel.Dialog(
                                        id = "dependency_licenses",
                                        iconResId = R.drawable.info,
                                        labelResId = R.string.about_license,
                                        subtitleResId = R.string.about_license_subtitle,
                                        dialog = AboutDialog.DEPENDENCY_LICENSES,
                                    ),
                                ),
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
            const val RepositoryUrl = RepositoryMirror.PrimaryRepositoryUrl

            // GitHub anchor of the README heading "💖 Support MaxTune" (the emoji is dropped from the slug).
            const val SupportSectionUrl = "$RepositoryUrl#-support-maxtune"
            const val LicenseTextUrl = "https://www.gnu.org/licenses/gpl-3.0.html"
        }
    }
