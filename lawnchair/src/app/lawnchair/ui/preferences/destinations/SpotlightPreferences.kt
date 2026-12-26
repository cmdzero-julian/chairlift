package app.lawnchair.ui.preferences.destinations

import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences.preferenceManager
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.search.algorithms.LawnchairSearchAlgorithm
import app.lawnchair.search.algorithms.engine.provider.web.CustomWebSearchProvider
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.LocalNavController
import app.lawnchair.ui.preferences.components.HiddenAppsInSearchPreference
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.controls.TwoTargetSwitchPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.search.SearchProviderId
import app.lawnchair.ui.preferences.navigation.SearchProviderPreference
import app.lawnchair.util.FileAccessManager
import com.android.launcher3.R
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun SpotlightPreferences(
    modifier: Modifier = Modifier,
) {
    val prefs = preferenceManager()
    val prefs2 = preferenceManager2()
    val context = LocalContext.current
    val navController = LocalNavController.current
    val hiddenApps = prefs2.hiddenApps.getAdapter().state.value
    val searchAlgorithm = prefs2.searchAlgorithm.getAdapter().state.value

    val searchAlgorithmEntries = remember {
        sequenceOf(
            ListPreferenceEntry(LawnchairSearchAlgorithm.APP_SEARCH) {
                stringResource(R.string.search_algorithm_app_search)
            },
            ListPreferenceEntry(LawnchairSearchAlgorithm.LOCAL_SEARCH) {
                stringResource(R.string.search_algorithm_global_search_on_device)
            },
            ListPreferenceEntry(LawnchairSearchAlgorithm.ASI_SEARCH) {
                stringResource(R.string.search_algorithm_global_search_via_asi)
            },
        ).filter {
            when (it.value) {
                LawnchairSearchAlgorithm.ASI_SEARCH -> LawnchairSearchAlgorithm.isASISearchEnabled(context)
                else -> true
            }
        }.toList()
    }

    PreferenceLayout(
        label = "Spotlight",
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        PreferenceGroup(heading = "Appearance") {
            SliderPreference(
                label = "Corner radius",
                adapter = prefs.chairliftSpotlightCornerRadius.getAdapter(),
                step = 2,
                valueRange = 0..48,
                showUnit = "dp",
            )
            SliderPreference(
                label = "Opacity",
                adapter = prefs.chairliftSpotlightOpacity.getAdapter(),
                step = 5,
                valueRange = 10..100,
                showUnit = "%",
            )
            SliderPreference(
                label = "Top padding",
                adapter = prefs.chairliftSpotlightTopPadding.getAdapter(),
                step = 4,
                valueRange = 0..120,
                showUnit = "dp",
            )
        }

        PreferenceGroup(heading = "Search engine") {
            if (hiddenApps.isNotEmpty()) {
                HiddenAppsInSearchPreference()
            }
            ListPreference(
                adapter = prefs2.searchAlgorithm.getAdapter(),
                entries = searchAlgorithmEntries,
                label = stringResource(R.string.app_search_algorithm),
            )
        }

        PreferenceGroup(heading = stringResource(id = R.string.show_search_result_types)) {
            if (searchAlgorithm != LawnchairSearchAlgorithm.ASI_SEARCH) {
                val canDisable = searchAlgorithm != LawnchairSearchAlgorithm.APP_SEARCH
                val appsAdapter = prefs.searchResultApps.getAdapter()

                TwoTargetSwitchPreference(
                    checked = if (canDisable) appsAdapter.state.value else true,
                    onCheckedChange = if (canDisable) appsAdapter::onChange else ({}),
                    enabled = canDisable,
                    label = stringResource(R.string.search_pref_result_apps_and_shortcuts_title),
                    onClick = {
                        navController.navigate(SearchProviderPreference(SearchProviderId.APPS))
                    },
                )
            }

            when (searchAlgorithm) {
                LawnchairSearchAlgorithm.LOCAL_SEARCH -> {
                    val webSuggestionProvider =
                        stringResource(prefs2.webSuggestionProvider.getAdapter().state.value.label)

                    TwoTargetSwitchPreference(
                        adapter = prefs.searchResultStartPageSuggestion.getAdapter(),
                        label = stringResource(id = R.string.search_pref_result_web_title),
                        description = if (webSuggestionProvider == stringResource(CustomWebSearchProvider.label)) {
                            webSuggestionProvider
                        } else {
                            stringResource(
                                id = R.string.search_pref_result_web_provider_description,
                                webSuggestionProvider,
                            )
                        },
                        onClick = {
                            navController.navigate(SearchProviderPreference(SearchProviderId.WEB))
                        },
                    )

                    val peopleAdapter = prefs.searchResultPeople.getAdapter()
                    val contactsPermission = rememberPermissionState(Manifest.permission.READ_CONTACTS) { granted ->
                        if (granted) {
                            peopleAdapter.onChange(true)
                        }
                    }
                    val peopleEnabled = contactsPermission.status.isGranted
                    TwoTargetSwitchPreference(
                        checked = peopleEnabled && peopleAdapter.state.value,
                        onCheckedChange = { checked ->
                            if (peopleEnabled) {
                                peopleAdapter.onChange(checked)
                            } else if (checked) {
                                contactsPermission.launchPermissionRequest()
                            }
                        },
                        label = stringResource(id = R.string.search_pref_result_people_title),
                        description = if (peopleEnabled) {
                            stringResource(id = R.string.search_pref_result_contacts_description)
                        } else {
                            "Tap to grant Contacts permission"
                        },
                        onClick = {
                            if (peopleEnabled) {
                                navController.navigate(SearchProviderPreference(SearchProviderId.CONTACTS))
                            } else {
                                contactsPermission.launchPermissionRequest()
                            }
                        },
                    )

                    val filesAdapter = prefs.searchResultFilesToggle.getAdapter()
                    val filesEnabled = remember { FileAccessManager.getInstance(context) }
                        .hasAnyPermission.collectAsStateWithLifecycle().value
                    TwoTargetSwitchPreference(
                        checked = filesEnabled && filesAdapter.state.value,
                        onCheckedChange = filesAdapter::onChange,
                        switchEnabled = filesEnabled,
                        label = stringResource(R.string.search_pref_result_files_title),
                        description = stringResource(R.string.search_pref_result_files_description),
                        onClick = {
                            navController.navigate(SearchProviderPreference(SearchProviderId.FILES))
                        },
                    )

                    TwoTargetSwitchPreference(
                        adapter = prefs.searchResultSettingsEntry.getAdapter(),
                        label = stringResource(id = R.string.search_pref_result_settings_title),
                        onClick = {
                            navController.navigate(SearchProviderPreference(SearchProviderId.SETTINGS))
                        },
                    )

                    TwoTargetSwitchPreference(
                        adapter = prefs.searchResulRecentSuggestion.getAdapter(),
                        label = stringResource(id = R.string.search_pref_result_history_title),
                        onClick = {
                            navController.navigate(SearchProviderPreference(SearchProviderId.HISTORY))
                        },
                    )

                    SwitchPreference(
                        adapter = prefs.searchResultCalculator.getAdapter(),
                        label = stringResource(R.string.all_apps_search_result_calculator),
                    )
                }

                LawnchairSearchAlgorithm.ASI_SEARCH -> {
                    SwitchPreference(
                        adapter = prefs.searchResultShortcuts.getAdapter(),
                        label = stringResource(id = R.string.search_pref_result_shortcuts_title),
                    )
                    SwitchPreference(
                        adapter = prefs.searchResultPeople.getAdapter(),
                        label = stringResource(id = R.string.search_pref_result_people_title),
                    )
                    SwitchPreference(
                        adapter = prefs.searchResultPixelTips.getAdapter(),
                        label = stringResource(id = R.string.search_pref_result_tips_title),
                    )
                    SwitchPreference(
                        adapter = prefs.searchResultSettings.getAdapter(),
                        label = stringResource(id = R.string.search_pref_result_settings_title),
                    )
                }
            }
        }
    }
}
