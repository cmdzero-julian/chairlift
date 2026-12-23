package app.lawnchair.ui.preferences.destinations

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences.preferenceManager
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout

@Composable
fun SpotlightPreferences(
    modifier: Modifier = Modifier,
) {
    val prefs = preferenceManager()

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
        PreferenceGroup(heading = "Search sources") {
            SwitchPreference(
                adapter = prefs.chairliftSpotlightSearchApps.getAdapter(),
                label = "Apps",
            )
            SwitchPreference(
                adapter = prefs.chairliftSpotlightSearchShortcuts.getAdapter(),
                label = "Shortcuts",
            )
            SwitchPreference(
                adapter = prefs.chairliftSpotlightSearchContacts.getAdapter(),
                label = "Contacts",
            )
            SwitchPreference(
                adapter = prefs.chairliftSpotlightSearchFiles.getAdapter(),
                label = "Files",
            )
            SwitchPreference(
                adapter = prefs.chairliftSpotlightSearchWeb.getAdapter(),
                label = "Web",
            )
        }
    }
}
