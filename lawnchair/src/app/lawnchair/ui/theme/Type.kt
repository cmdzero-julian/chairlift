/*
 * Copyright 2021, Lawnchair
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.unit.sp
import app.lawnchair.preferences.observeAsState

private val base = Typography()

val Typography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = GoogleSansFlex.Display.Emphasized.Large),
    displayMedium = base.displayMedium.copy(fontFamily = GoogleSansFlex.Display.Emphasized.Medium),
    displaySmall = base.displaySmall.copy(fontFamily = GoogleSansFlex.Display.Emphasized.Large),
    headlineLarge = base.headlineLarge.copy(fontFamily = GoogleSansFlex.Headline.Emphasized.Large),
    headlineMedium = base.headlineMedium.copy(fontFamily = GoogleSansFlex.Headline.Emphasized.Medium),
    headlineSmall = base.headlineSmall.copy(fontFamily = GoogleSansFlex.Headline.Emphasized.Large),
    titleLarge = base.titleLarge.copy(fontFamily = GoogleSansFlex.Title.Emphasized.Large),
    titleMedium = base.titleMedium.copy(fontFamily = GoogleSansFlex.Title.Emphasized.Medium),
    titleSmall = base.titleSmall.copy(fontFamily = GoogleSansFlex.Title.Emphasized.Small),
    bodyLarge = base.bodyLarge.copy(fontFamily = GoogleSansFlex.Body.Normal.Large, letterSpacing = 0.sp),
    bodyMedium = base.bodyMedium.copy(fontFamily = GoogleSansFlex.Body.Normal.Medium, letterSpacing = 0.1.sp),
    bodySmall = base.bodySmall.copy(fontFamily = GoogleSansFlex.Body.Normal.Small),
    labelLarge = base.labelLarge.copy(fontFamily = GoogleSansFlex.Label.Normal.Large),
    labelMedium = base.labelMedium.copy(fontFamily = GoogleSansFlex.Label.Normal.Medium),
    labelSmall = base.labelSmall.copy(fontFamily = GoogleSansFlex.Label.Normal.Small),
    displayLargeEmphasized = base.displayLargeEmphasized.copy(fontFamily = GoogleSansFlex.Display.Emphasized.Large),
    displayMediumEmphasized = base.displayMediumEmphasized.copy(fontFamily = GoogleSansFlex.Display.Emphasized.Medium),
    displaySmallEmphasized = base.displaySmallEmphasized.copy(fontFamily = GoogleSansFlex.Display.Emphasized.Large),
    headlineLargeEmphasized = base.headlineLargeEmphasized.copy(fontFamily = GoogleSansFlex.Headline.Emphasized.Large),
    headlineMediumEmphasized = base.headlineMediumEmphasized.copy(fontFamily = GoogleSansFlex.Headline.Emphasized.Medium),
    headlineSmallEmphasized = base.headlineSmallEmphasized.copy(fontFamily = GoogleSansFlex.Headline.Emphasized.Large),
    titleLargeEmphasized = base.titleLargeEmphasized.copy(fontFamily = GoogleSansFlex.Title.Emphasized.Large),
    titleMediumEmphasized = base.titleMediumEmphasized.copy(fontFamily = GoogleSansFlex.Title.Emphasized.Medium),
    titleSmallEmphasized = base.titleSmallEmphasized.copy(fontFamily = GoogleSansFlex.Title.Emphasized.Small),
    bodyLargeEmphasized = base.bodyLargeEmphasized.copy(fontFamily = GoogleSansFlex.Body.Emphasized.Large),
    bodyMediumEmphasized = base.bodyMediumEmphasized.copy(fontFamily = GoogleSansFlex.Body.Emphasized.Medium),
    bodySmallEmphasized = base.bodySmallEmphasized.copy(fontFamily = GoogleSansFlex.Body.Emphasized.Small),
    labelLargeEmphasized = base.labelLargeEmphasized.copy(fontFamily = GoogleSansFlex.Label.Emphasized.Large),
    labelMediumEmphasized = base.labelMediumEmphasized.copy(fontFamily = GoogleSansFlex.Label.Emphasized.Medium),
    labelSmallEmphasized = base.labelSmallEmphasized.copy(fontFamily = GoogleSansFlex.Label.Emphasized.Small),
)

@androidx.compose.runtime.Composable
fun rememberCustomTypography(): Typography {
    if (androidx.compose.ui.platform.LocalInspectionMode.current) return Typography

    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = app.lawnchair.preferences.preferenceManager()
    val fontCache = androidx.compose.runtime.remember(context) {
        app.lawnchair.font.FontCache.INSTANCE.get(context)
    }

    val workspaceFont = prefs.fontWorkspace.observeAsState().value
    val headingFont = prefs.fontHeading.observeAsState().value
    val headingMediumFont = prefs.fontHeadingMedium.observeAsState().value
    val bodyFont = prefs.fontBody.observeAsState().value
    val bodyMediumFont = prefs.fontBodyMedium.observeAsState().value

    return androidx.compose.runtime.remember(
        workspaceFont,
        headingFont,
        headingMediumFont,
        bodyFont,
        bodyMediumFont,
    ) {
        val labelFamily = workspaceFont.takeIf { it != fontCache.uiText }?.composeFontFamily
        val headingFamily = headingFont.takeIf { it != fontCache.uiRegular }?.composeFontFamily
        val headingMediumFamily = headingMediumFont.takeIf { it != fontCache.uiMedium }?.composeFontFamily
        val bodyFamily = bodyFont.takeIf { it != fontCache.uiText }?.composeFontFamily
        val bodyMediumFamily = bodyMediumFont.takeIf { it != fontCache.uiTextMedium }?.composeFontFamily

        if (labelFamily == null &&
            headingFamily == null &&
            headingMediumFamily == null &&
            bodyFamily == null &&
            bodyMediumFamily == null
        ) {
            Typography
        } else {
            Typography(
                displayLarge = Typography.displayLarge.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                displayMedium = Typography.displayMedium.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                displaySmall = Typography.displaySmall.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                headlineLarge = Typography.headlineLarge.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                headlineMedium = Typography.headlineMedium.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                headlineSmall = Typography.headlineSmall.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                titleLarge = Typography.titleLarge.let { if (headingMediumFamily != null) it.copy(fontFamily = headingMediumFamily) else it },
                titleMedium = Typography.titleMedium.let { if (headingMediumFamily != null) it.copy(fontFamily = headingMediumFamily) else it },
                titleSmall = Typography.titleSmall.let { if (headingMediumFamily != null) it.copy(fontFamily = headingMediumFamily) else it },
                bodyLarge = Typography.bodyLarge.let { if (bodyFamily != null) it.copy(fontFamily = bodyFamily) else it },
                bodyMedium = Typography.bodyMedium.let { if (bodyMediumFamily != null) it.copy(fontFamily = bodyMediumFamily) else it },
                bodySmall = Typography.bodySmall.let { if (bodyFamily != null) it.copy(fontFamily = bodyFamily) else it },
                labelLarge = Typography.labelLarge.let { if (labelFamily != null) it.copy(fontFamily = labelFamily) else it },
                labelMedium = Typography.labelMedium.let { if (labelFamily != null) it.copy(fontFamily = labelFamily) else it },
                labelSmall = Typography.labelSmall.let { if (labelFamily != null) it.copy(fontFamily = labelFamily) else it },
                displayLargeEmphasized = Typography.displayLargeEmphasized.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                displayMediumEmphasized = Typography.displayMediumEmphasized.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                displaySmallEmphasized = Typography.displaySmallEmphasized.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                headlineLargeEmphasized = Typography.headlineLargeEmphasized.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                headlineMediumEmphasized = Typography.headlineMediumEmphasized.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                headlineSmallEmphasized = Typography.headlineSmallEmphasized.let { if (headingFamily != null) it.copy(fontFamily = headingFamily) else it },
                titleLargeEmphasized = Typography.titleLargeEmphasized.let { if (headingMediumFamily != null) it.copy(fontFamily = headingMediumFamily) else it },
                titleMediumEmphasized = Typography.titleMediumEmphasized.let { if (headingMediumFamily != null) it.copy(fontFamily = headingMediumFamily) else it },
                titleSmallEmphasized = Typography.titleSmallEmphasized.let { if (headingMediumFamily != null) it.copy(fontFamily = headingMediumFamily) else it },
                bodyLargeEmphasized = Typography.bodyLargeEmphasized.let { if (bodyFamily != null) it.copy(fontFamily = bodyFamily) else it },
                bodyMediumEmphasized = Typography.bodyMediumEmphasized.let { if (bodyMediumFamily != null) it.copy(fontFamily = bodyMediumFamily) else it },
                bodySmallEmphasized = Typography.bodySmallEmphasized.let { if (bodyFamily != null) it.copy(fontFamily = bodyFamily) else it },
                labelLargeEmphasized = Typography.labelLargeEmphasized.let { if (labelFamily != null) it.copy(fontFamily = labelFamily) else it },
                labelMediumEmphasized = Typography.labelMediumEmphasized.let { if (labelFamily != null) it.copy(fontFamily = labelFamily) else it },
                labelSmallEmphasized = Typography.labelSmallEmphasized.let { if (labelFamily != null) it.copy(fontFamily = labelFamily) else it },
            )
        }
    }
}
