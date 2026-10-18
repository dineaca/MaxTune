/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalAnimationsDisabled
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.SettingsSearchHistoryKey
import moe.rukamori.archivetune.utils.dataStore
import java.text.Normalizer

/**
 * Collapsed search affordance shown at the top of the settings root, matching the entry
 * point the Android OS settings expose above their category list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSearchEntryField(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SearchBar(
        inputField = {
            SearchBarDefaults.InputField(
                query = "",
                onQueryChange = { onClick() },
                onSearch = { onClick() },
                expanded = false,
                onExpandedChange = { expanded -> if (expanded) onClick() },
                placeholder = { Text(text = stringResource(R.string.settings_search_hint)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.search),
                        contentDescription = null,
                    )
                },
            )
        },
        expanded = false,
        onExpandedChange = { expanded -> if (expanded) onClick() },
        windowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        modifier = modifier.fillMaxWidth(),
    ) {}
}

/**
 * Full-screen settings search, modelled on the Android OS settings search: individual
 * settings from every sub-screen are matched, each result names the screen that hosts it,
 * and selecting a result opens that screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSearchScreen(
    navController: NavController,
    groups: List<SettingsGroup>,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    val coroutineScope = rememberCoroutineScope()
    val history by context.dataStore.data
        .collectAsState(initial = emptyPreferences())
        .let { preferences ->
            remember(preferences.value[SettingsSearchHistoryKey]) {
                mutableStateOf(preferences.value[SettingsSearchHistoryKey].orEmpty().toList())
            }
        }

    fun recordQuery(value: String) {
        val normalized = value.trim()
        if (normalized.isBlank()) return
        coroutineScope.launch {
            context.dataStore.edit { preferences ->
                preferences[SettingsSearchHistoryKey] =
                    (listOf(normalized) + preferences[SettingsSearchHistoryKey].orEmpty()
                        .filterNot { it.equals(normalized, ignoreCase = true) })
                        .take(8)
                        .toSet()
            }
        }
    }

    fun clearHistory() {
        coroutineScope.launch { context.dataStore.edit { it.remove(SettingsSearchHistoryKey) } }
    }

    BackHandler(onBack = onClose)

    val settingsLabel = stringResource(R.string.settings)
    val fallbackIcon = painterResource(R.drawable.settings)

    val categoryCandidates =
        remember(groups, settingsLabel) {
            groups.flatMap { group ->
                group.items.map { item ->
                    SettingsSearchCandidate(
                        key = "category/${item.key}",
                        title = item.title,
                        summary = item.subtitle,
                        breadcrumb = settingsLabel,
                        keywords = item.keywords,
                        icon = item.icon,
                        onClick = item.onClick,
                    )
                }
            }
        }

    val iconsByRoute =
        remember(groups) {
            groups
                .flatMap { group -> group.items }
                .mapNotNull { item -> item.route?.let { route -> route to item.icon } }
                .toMap()
        }

    val view = LocalView.current
    val highlightColor = MaterialTheme.colorScheme.primary.toArgb()
    val animationsDisabled = LocalAnimationsDisabled.current
    val settingCandidates =
        remember(configuration, iconsByRoute, settingsLabel, fallbackIcon, view, highlightColor, animationsDisabled) {
            settingsSearchIndex.map { entry ->
                val screenTitle = context.getString(entry.screenTitleRes)
                val title = entry.rawTitle ?: context.getString(entry.titleRes!!)
                SettingsSearchCandidate(
                    key = entry.key,
                    title = title,
                    summary = entry.rawSummary ?: entry.summaryRes?.let { context.getString(it) },
                    breadcrumb =
                        context.getString(
                            R.string.settings_search_breadcrumb,
                            settingsLabel,
                            screenTitle,
                        ),
                    keywords = emptyList(),
                    icon = iconForRoute(iconsByRoute, entry.route) ?: fallbackIcon,
                    onClick = {
                        navController.navigate(entry.route)
                        // Then scroll to the setting on the opened screen and blink it.
                        navController.revealSettingAfterNavigation(
                            view = view,
                            title = title,
                            highlightColor = highlightColor,
                            animationsDisabled = animationsDisabled,
                        )
                    },
                )
            }
        }

    val results =
        remember(query, categoryCandidates, settingCandidates) {
            matchSettings(query, categoryCandidates + settingCandidates)
        }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    LaunchedEffect(query) {
        if (query.isNotBlank()) {
            delay(600)
            recordQuery(query)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.settings_search_hint),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back),
                            contentDescription = stringResource(R.string.back_button_desc),
                        )
                    }
                },
                actions = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                painter = painterResource(R.drawable.close),
                                contentDescription = stringResource(R.string.clear),
                            )
                        }
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ),
        ) {
            when {
                query.isBlank() && history.isEmpty() ->
                    SettingsSearchMessage(text = stringResource(R.string.settings_search_empty_hint))

                query.isBlank() ->
                    SettingsSearchHistory(
                        history = history,
                        onSelect = { query = it },
                        onClear = ::clearHistory,
                    )

                results.isEmpty() ->
                    SettingsSearchMessage(
                        text = stringResource(R.string.settings_search_no_results, query.trim()),
                    )

                else ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding =
                            PaddingValues(
                                top = 8.dp,
                                bottom = SettingsDimensions.ScreenBottomPadding,
                            ),
                    ) {
                        items(
                            items = results,
                            key = { it.key },
                            contentType = { "settings_search_result" },
                        ) { result ->
                            SettingsSearchResultRow(
                                result = result,
                                onClick = {
                                    keyboardController?.hide()
                                    onClose()
                                    result.onClick()
                                },
                            )
                        }
                    }
            }
        }
    }
}

@Composable
private fun SettingsSearchMessage(text: String) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SettingsSearchHistory(
    history: List<String>,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.settings_search_history),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.clear),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onClear),
            )
        }
        history.forEach { entry ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(entry) }.padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painter = painterResource(R.drawable.history), contentDescription = null)
                Text(text = entry, modifier = Modifier.padding(start = 16.dp))
            }
        }
    }
}

@Composable
private fun SettingsSearchResultRow(
    result: SettingsSearchCandidate,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = result.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = result.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            result.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = true,
                )
            }
            Text(
                text = result.breadcrumb,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Icon(
            painter = painterResource(R.drawable.navigate_next),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.size(SettingsDimensions.ChevronSize),
        )
    }
}

/**
 * One searchable row, with every label already resolved so matching stays off the
 * composition and the list can be recomputed for each keystroke.
 */
private data class SettingsSearchCandidate(
    val key: String,
    val title: String,
    val summary: String?,
    val breadcrumb: String,
    val keywords: List<String>,
    val icon: Painter,
    val onClick: () -> Unit,
)

/**
 * Picks the icon of the closest settings category for [route], so a result for a nested
 * screen still shows the icon of the category it lives under.
 */
private fun iconForRoute(
    iconsByRoute: Map<String, Painter>,
    route: String,
): Painter? =
    iconsByRoute
        .entries
        .filter { (candidate, _) -> route == candidate || route.startsWith("$candidate/") }
        .maxByOrNull { (candidate, _) -> candidate.length }
        ?.value

/**
 * Matches every whitespace-separated term of [query] against the title, summary, hosting
 * screen and keywords of each candidate, then orders the hits so that title matches rank
 * above matches that only came from a summary.
 */
private fun matchSettings(
    query: String,
    candidates: List<SettingsSearchCandidate>,
): List<SettingsSearchCandidate> {
    val normalizedQuery = normalizeForSearch(query)
    if (normalizedQuery.isEmpty()) return emptyList()
    val terms = normalizedQuery.split(' ').filter { it.isNotEmpty() }

    return candidates
        .mapNotNull { candidate ->
            val title = normalizeForSearch(candidate.title)
            val summary = normalizeForSearch(candidate.summary.orEmpty())
            val breadcrumb = normalizeForSearch(candidate.breadcrumb)
            val keywords = normalizeForSearch(candidate.keywords.joinToString(" "))
            val haystack = "$title $summary $breadcrumb $keywords"
            if (terms.any { term -> !haystack.contains(term) }) return@mapNotNull null

            val rank =
                when {
                    title == normalizedQuery -> 0
                    title.startsWith(normalizedQuery) -> 1
                    title.contains(normalizedQuery) -> 2
                    terms.all { term -> title.contains(term) } -> 3
                    summary.contains(normalizedQuery) -> 4
                    else -> 5
                }
            rank to candidate
        }.sortedWith(
            compareBy<Pair<Int, SettingsSearchCandidate>> { it.first }
                .thenBy { it.second.title },
        ).map { (_, candidate) -> candidate }
        .distinctBy { candidate -> candidate.title to candidate.breadcrumb }
}

private val DiacriticRegex = Regex("\\p{Mn}+")

/** Lowercases and strips accents so that "Précharger" is reachable by typing "precharger". */
private fun normalizeForSearch(value: String): String =
    Normalizer
        .normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(DiacriticRegex, "")
        .replace('\n', ' ')
        .trim()
