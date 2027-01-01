package app.lawnchair.chairlift

import app.lawnchair.search.adapter.SearchTargetCompat
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Color as AndroidColor
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.lawnchair.LawnchairLauncher
import app.lawnchair.ui.theme.isSelectedThemeDark
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.search.adapter.HISTORY
import app.lawnchair.search.adapter.SearchAdapterItem
import app.lawnchair.search.algorithms.LawnchairASISearchAlgorithm
import app.lawnchair.search.algorithms.LawnchairAppSearchAlgorithm
import app.lawnchair.search.algorithms.LawnchairLocalSearchAlgorithm
import app.lawnchair.search.algorithms.LawnchairSearchAlgorithm
import com.android.launcher3.allapps.BaseAllAppsAdapter
import com.android.launcher3.search.SearchCallback
import java.lang.ref.WeakReference
import java.util.ArrayList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * In-launcher pre-warmed top-down Spotlight Search overlay attached directly to launcher.dragLayer.
 * Uses Lawnchair's built-in LawnchairLocalSearchAlgorithm and WeakReferences to avoid Activity leaks.
 */
object ChairliftSpotlightOverlay {

    private var overlayView: WeakReference<FrameLayout>? = null
    internal var activeLauncher: WeakReference<LawnchairLauncher>? = null
    private val openVersion = mutableIntStateOf(0)
    private val focusVersion = mutableIntStateOf(0)
    private val cornerRadiusState = mutableIntStateOf(24)
    private val opacityState = mutableIntStateOf(94)
    private val topPaddingState = mutableIntStateOf(24)
    private var activeSpring: SpringAnimation? = null
    private var animGen: Int = 0

    private fun cancelAnim() {
        animGen += 1
        activeSpring?.cancel()
        activeSpring = null
    }

    private fun applyDragVisuals(container: View, translationY: Float) {
        container.translationY = translationY
        val travelPx = (container.resources.displayMetrics.density * 220f).coerceAtLeast(300f)
        val travel = travelPx.coerceAtLeast(1f)
        val progress = (1f + translationY / travel).coerceIn(0f, 1f)
        val scale = 0.93f + 0.07f * progress
        container.scaleX = scale
        container.scaleY = scale
        container.alpha = progress
      container.setBackgroundColor(AndroidColor.TRANSPARENT)
        activeLauncher?.get()?.let { l ->
            ChairliftFolderBlur.setFullScreenBlur(l, l.dragLayer, container, progress)
            val wsScale = 1f - 0.05f * progress
            l.workspace?.let { ws -> ws.scaleX = wsScale; ws.scaleY = wsScale }
            l.hotseat?.let { hs -> hs.scaleX = wsScale; hs.scaleY = wsScale }
        }  
    }

    @Volatile
    private var openFlag: Boolean = false
    @Volatile internal var resultsRect: RectF? = null
    fun isInsideResults(x: Float, y: Float): Boolean = isOpen && resultsRect?.contains(x, y) == true

    val isOpen: Boolean
        get() = openFlag && overlayView?.get()?.visibility == View.VISIBLE

    fun show(launcher: LawnchairLauncher) {
        prepareForDrag(launcher)
        finishDrag(open = true)
    }

    fun prepareForDrag(launcher: LawnchairLauncher) {
        activeLauncher = WeakReference(launcher)
        val prefs = PreferenceManager.getInstance(launcher)
        cornerRadiusState.intValue = prefs.chairliftSpotlightCornerRadius.get()
        opacityState.intValue = prefs.chairliftSpotlightOpacity.get()
        topPaddingState.intValue = prefs.chairliftSpotlightTopPadding.get()

        val container = ensureOverlay(launcher)
        cancelAnim()
        container.setBackgroundColor(AndroidColor.TRANSPARENT)
        if (!isOpen) {
            openVersion.intValue += 1
            container.scaleX = 1f
            container.scaleY = 1f
            container.alpha = 0f
        }
        container.isClickable = false
        container.isFocusable = false
        container.isFocusableInTouchMode = false
        container.visibility = View.VISIBLE
    }

    fun setDragTranslationY(translationY: Float) {
        val container = overlayView?.get() ?: return
        cancelAnim()
        applyDragVisuals(container, translationY)
    }

    fun finishDrag(open: Boolean, velocityY: Float = 0f) {
        val container = overlayView?.get() ?: return
        cancelAnim()
        val travelPx = (container.resources.displayMetrics.density * 220f).coerceAtLeast(300f)
        if (open) {
            val gen = animGen
            openFlag = true
            container.visibility = View.VISIBLE
            val spring = SpringAnimation(FloatValueHolder(container.translationY)).apply {
                this.spring = SpringForce(0f)
                    .setStiffness(440f)
                    .setDampingRatio(0.90f)
                setStartVelocity(velocityY.coerceIn(-6000f, 6000f))
                setMinimumVisibleChange(1f)
                addUpdateListener { _, value, _ ->
                    if (gen == animGen) {
                        applyDragVisuals(container, value)
                    }
                }
                addEndListener { _, _, _, _ ->
                    if (gen == animGen && openFlag) {
                        activeSpring = null
                        applyDragVisuals(container, 0f)
                        container.isClickable = true
                        container.isFocusable = true
                        container.isFocusableInTouchMode = true
                        focusVersion.intValue += 1
                    }
                }
            }
            activeSpring = spring
            spring.start()
        } else {
            openFlag = false
            resultsRect = null
            hideKeyboard(container)
            container.clearFocus()
            container.isClickable = false
            container.isFocusable = false
            container.isFocusableInTouchMode = false
            val gen = animGen
            val spring = SpringAnimation(FloatValueHolder(container.translationY)).apply {
                this.spring = SpringForce(-travelPx)
                    .setStiffness(440f)
                    .setDampingRatio(0.90f)
                setStartVelocity(velocityY.coerceIn(-6000f, 6000f))
                setMinimumVisibleChange(1f)
                addUpdateListener { _, value, _ ->
                    if (gen == animGen) {
                        applyDragVisuals(container, value)
                    }
                }
                addEndListener { _, _, _, _ ->
                    if (gen == animGen && !openFlag) {
                        activeSpring = null
                        hideKeyboard(container)
                        container.clearFocus()
                        container.isClickable = false
                        container.isFocusable = false
                        container.isFocusableInTouchMode = false
                        (container.parent as? ViewGroup)?.removeView(container)
                        container.visibility = View.GONE
                        container.translationY = 0f
                        container.scaleX = 1f
                        container.scaleY = 1f
                        container.alpha = 1f
        container.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        activeLauncher?.get()?.let { l ->
                            ChairliftFolderBlur.clearFullScreenBlur(l, l.dragLayer)
                            l.workspace?.let { ws -> ws.scaleX = 1f; ws.scaleY = 1f }
                            l.hotseat?.let { hs -> hs.scaleX = 1f; hs.scaleY = 1f }
                        }
                        resultsRect = null
                        activeLauncher?.get()?.workspace?.let { ws -> ws.post { ws.requestFocus() } }
                    }
                }
            }
            activeSpring = spring
            spring.start()
        }
    }

    fun hide(launcher: LawnchairLauncher? = null) {
        if (launcher != null) {
            val current = activeLauncher?.get()
            if (current != null && current !== launcher) return
        }
        openFlag = false
        resultsRect = null
        val container = overlayView?.get() ?: return
        if (launcher != null && container.context !== launcher) return
        cancelAnim()
        hideKeyboard(container)
        container.clearFocus()
        container.isClickable = false
        container.isFocusable = false
        container.isFocusableInTouchMode = false
        container.visibility = View.GONE
        container.translationY = 0f
        container.scaleX = 1f
        container.scaleY = 1f
        container.alpha = 1f
        container.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        activeLauncher?.get()?.let { l ->
            ChairliftFolderBlur.clearFullScreenBlur(l, l.dragLayer)
            l.workspace?.let { ws -> ws.scaleX = 1f; ws.scaleY = 1f }
            l.hotseat?.let { hs -> hs.scaleX = 1f; hs.scaleY = 1f }
        }
        (container.parent as? ViewGroup)?.removeView(container)
        activeLauncher?.get()?.workspace?.let { ws -> ws.post { ws.requestFocus() } }
    }

    fun onLauncherDestroyed(launcher: LawnchairLauncher) {
        val existing = overlayView?.get()
        val ownsOverlay = existing != null && existing.context === launcher
        val ownsActive = activeLauncher?.get() === launcher
        if (ownsOverlay || ownsActive) {
            openFlag = false
            resultsRect = null
            cancelAnim()
            if (existing != null && existing.context === launcher) {
                hideKeyboard(existing)
                existing.clearFocus()
                existing.visibility = View.GONE
                (existing.parent as? ViewGroup)?.removeView(existing)
                overlayView = null
            }
            if (ownsActive) {
                activeLauncher = null
            }
            ChairliftFolderBlur.clearFullScreenBlur(launcher, launcher.dragLayer)
            launcher.workspace?.let { ws -> ws.scaleX = 1f; ws.scaleY = 1f }
            launcher.hotseat?.let { hs -> hs.scaleX = 1f; hs.scaleY = 1f }
        }
    }

    fun dismiss(launcher: LawnchairLauncher) {
        activeLauncher = WeakReference(launcher)
        if (isOpen) {
            finishDrag(open = false)
        } else {
            hide(launcher)
        }
    }

    private fun hideKeyboard(container: View) {
        val ctx = activeLauncher?.get() ?: container.context
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val token = container.findFocus()?.windowToken ?: container.windowToken
        if (token != null) {
            imm?.hideSoftInputFromWindow(token, 0)
        }
    }

    private fun ensureOverlay(launcher: LawnchairLauncher): FrameLayout {
        val existing = overlayView?.get()
        if (existing != null) {
            if (existing.context !== launcher) {
                (existing.parent as? ViewGroup)?.removeView(existing)
                overlayView = null
                openFlag = false
            } else {
                if (existing.parent == null) {
                    launcher.dragLayer.addView(
                        existing,
                        com.android.launcher3.views.BaseDragLayer.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        ).apply { ignoreInsets = true },
                    )
                }
                if (existing.parent === launcher.dragLayer) {
                    existing.setBackgroundColor(AndroidColor.TRANSPARENT)
                    existing.isClickable = false
                    existing.isFocusable = false
                    existing.isFocusableInTouchMode = false
                    return existing
                }
            }
        }

        openFlag = false

        val container = FrameLayout(launcher).apply {
            layoutParams = com.android.launcher3.views.BaseDragLayer.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply { ignoreInsets = true }
            setBackgroundColor(AndroidColor.TRANSPARENT)
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            visibility = View.GONE

        }

        val composeView = ComposeView(launcher).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(launcher))
            setViewTreeLifecycleOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                app.lawnchair.ui.theme.LawnchairTheme {
                    ChairliftSpotlightContent(
                        openKey = openVersion.intValue,
                        focusKey = focusVersion.intValue,
                        cornerRadiusDp = cornerRadiusState.intValue,
                        opacityPercent = opacityState.intValue,
                        topPaddingDp = topPaddingState.intValue,
                        onDismiss = { dismiss(launcher) },
                    )
                }
            }
        }
        container.addView(
            composeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        launcher.dragLayer.addView(container)
        overlayView = WeakReference(container)
        return container
    }
}

private data class SpotlightSearchRow(
    val title: String,
    val subtitle: String?,
    val target: SearchTargetCompat,
)

private fun spotlightSectionKey(row: SpotlightSearchRow): String {
    val target = row.target
    val rt = target.resultType
    return when {
        target.packageName == HISTORY -> "HISTORY"
        rt == SearchTargetCompat.RESULT_TYPE_SUGGESTIONS ||
            rt == SearchTargetCompat.RESULT_TYPE_REDIRECTION ||
            row.title.startsWith("Search web", ignoreCase = true) -> "WEB"
        rt == SearchTargetCompat.RESULT_TYPE_CALCULATOR -> "CALCULATOR"
        rt == SearchTargetCompat.RESULT_TYPE_APPLICATION -> "APPS"
        rt == SearchTargetCompat.RESULT_TYPE_SHORTCUT -> "SHORTCUTS"
        rt == SearchTargetCompat.RESULT_TYPE_SETTING_TILE ||
            rt == SearchTargetCompat.RESULT_TYPE_SEARCH_SETTINGS -> "SETTINGS"
        rt == SearchTargetCompat.RESULT_TYPE_CONTACT_TILE -> "CONTACTS"
        rt == SearchTargetCompat.RESULT_TYPE_FILE_TILE -> "FILES"
        target.shortcutInfo != null -> "SHORTCUTS"
        !target.packageName.isNullOrBlank() && target.searchAction == null -> "APPS"
        else -> "WEB"
    }
}

private fun spotlightSectionDisplayName(key: String): String = when (key) {
    "APPS" -> "Apps"
    "SHORTCUTS" -> "Shortcuts"
    "CONTACTS" -> "Contacts"
    "SETTINGS" -> "Settings"
    "CALCULATOR" -> "Calculator"
    "FILES" -> "Files"
    "HISTORY" -> "Recent"
    "WEB" -> "Suggestions"
    else -> key.lowercase().replaceFirstChar { it.uppercase() }
}

private fun spotlightSectionOrder(key: String): Int = when (key) {
    "CALCULATOR" -> 0
    "APPS" -> 1
    "SHORTCUTS" -> 2
    "CONTACTS" -> 3
    "SETTINGS" -> 4
    "FILES" -> 5
    "HISTORY" -> 6
    "WEB" -> 7
    else -> 8
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChairliftSpotlightContent(
    openKey: Int,
    focusKey: Int,
    cornerRadiusDp: Int,
    opacityPercent: Int,
    topPaddingDp: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val launcherApps = remember(context) {
        context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
    }
    val searchPrefs = remember(context) { PreferenceManager.getInstance(context) }
    val prefs2 = preferenceManager2()
    val searchAlgorithmPref by prefs2.searchAlgorithm.asState()
    val hiddenAppsAdapter = prefs2.hiddenApps.getAdapter()
    val hiddenApps by hiddenAppsAdapter.state
    val rootScope = rememberCoroutineScope()
    val onToggleHideApp: (String, Boolean) -> Unit = { componentKeyStr, currentlyHidden ->
        val updated = hiddenApps.toMutableSet().apply {
            if (currentlyHidden) remove(componentKeyStr) else add(componentKeyStr)
        }
        rootScope.launch {
            delay(100)
            runCatching { hiddenAppsAdapter.onChange(updated) }
        }
    }
    val algorithm = remember(context, searchAlgorithmPref) {
        when {
            searchAlgorithmPref == LawnchairSearchAlgorithm.ASI_SEARCH &&
                LawnchairSearchAlgorithm.isASISearchEnabled(context) ->
                LawnchairASISearchAlgorithm(context)
            searchAlgorithmPref == LawnchairSearchAlgorithm.LOCAL_SEARCH ->
                LawnchairLocalSearchAlgorithm(context)
            else ->
                LawnchairAppSearchAlgorithm(context)
        }
    }

    var query by remember(openKey) { mutableStateOf("") }
    var rows by remember(openKey) { mutableStateOf<List<SpotlightSearchRow>>(emptyList()) }
    val groupedSections = remember(rows) {
        rows.groupBy { spotlightSectionKey(it) }
            .entries
            .sortedBy { spotlightSectionOrder(it.key) }
    }
    val focusRequester = remember { FocusRequester() }
    val cardShape = RoundedCornerShape(cornerRadiusDp.dp)
    val searchBarShape = RoundedCornerShape(33.dp)
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val liveTopPadding = remember(density, openKey, statusBarTop, topPaddingDp) {
        val l = ChairliftSpotlightOverlay.activeLauncher?.get()
        val dragLayer = l?.dragLayer
        val ws = l?.workspace
        val dp = l?.deviceProfile
        val cl = ws?.getChildAt(ws.currentPage) as? com.android.launcher3.CellLayout
        val topPx = if (dragLayer != null && cl != null) {
            val dragLoc = IntArray(2)
            val clLoc = IntArray(2)
            dragLayer.getLocationInWindow(dragLoc)
            cl.getLocationInWindow(clLoc)
            (clLoc[1] - dragLoc[1]) + cl.paddingTop
        } else if (ws != null && dp != null) {
            dp.insets.top + ws.paddingTop + dp.cellLayoutPaddingPx.top
        } else {
            0
        }
        val measured = if (topPx > 0) with(density) { topPx.toDp() } else statusBarTop + 12.dp
        maxOf(measured, statusBarTop + 12.dp) + topPaddingDp.dp
    }
    val isDark = isSelectedThemeDark
    val cardAlpha = (opacityPercent / 100f).coerceIn(0.15f, 1f)
    val bubbleFill = (if (isDark) Color(0xFF1C1C1E) else Color.White).copy(alpha = cardAlpha)
    val bubbleBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.08f)
    val badgeBgColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
    val primaryTextColor = if (isDark) Color.White else Color.Black
    val secondaryTextColor = if (isDark) Color.White.copy(alpha = 0.60f) else Color(0xFF6E6E73)
    val mutedTextColor = if (isDark) Color.White.copy(alpha = 0.45f) else Color(0xFF6E6E73)

    DisposableEffect(algorithm) {
        onDispose {
            runCatching { algorithm.cancel(true) }
        }
    }

    LaunchedEffect(focusKey) {
        if (focusKey > 0) {
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    LaunchedEffect(query, algorithm, openKey) {
        val q = query.trim()
        if (q.isEmpty()) {
            runCatching { algorithm.cancel(true) }
            rows = emptyList()
            return@LaunchedEffect
        }
        val callback = object : SearchCallback<BaseAllAppsAdapter.AdapterItem> {
            override fun onSearchResult(
                searchQuery: String,
                items: ArrayList<BaseAllAppsAdapter.AdapterItem>,
            ) {
                val parsed = items
                    .filterIsInstance<SearchAdapterItem>()
                    .mapNotNull { adapterItem ->
                        val target = adapterItem.searchTarget ?: return@mapNotNull null
                        val rt = target.resultType
                        if (rt == SearchTargetCompat.RESULT_TYPE_SECTION_HEADER ||
                            rt == SearchTargetCompat.RESULT_TYPE_EMPTY_RESULT ||
                            rt == SearchTargetCompat.RESULT_TYPE_SEARCH_SETTINGS
                        ) {
                            return@mapNotNull null
                        }
                        val action = target.searchAction
                        val pkg = target.packageName.orEmpty()
                        val cls = target.extras?.getString("class")
                        val user = target.userHandle
                        val title = action?.title?.toString()?.takeIf { it.isNotBlank() }
                            ?: if (action == null && pkg.isNotBlank()) {
                                val storeApps = ChairliftSpotlightOverlay.activeLauncher?.get()?.appsView?.appsStore?.apps
                                storeApps?.firstOrNull { a ->
                                    val c = a.targetComponent
                                    c != null && c.packageName == pkg &&
                                        (cls.isNullOrBlank() || c.className == cls) &&
                                        a.user == user
                                }?.title?.toString()?.takeIf { it.isNotBlank() }
                                    ?: runCatching {
                                        val la = context.getSystemService(LauncherApps::class.java)
                                        val ai = la?.getApplicationInfo(pkg, 0, user)
                                        if (ai != null) context.packageManager.getApplicationLabel(ai).toString() else null
                                    }.getOrNull()
                                    ?: runCatching {
                                        val pm = context.packageManager
                                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                                    }.getOrNull()
                            } else {
                                null
                            }
                            ?: return@mapNotNull null
                        SpotlightSearchRow(
                            title = title,
                            subtitle = action?.subtitle?.toString()?.takeIf { it.isNotBlank() },
                            target = target,
                        )
                    }
                val showApps = searchAlgorithmPref == LawnchairSearchAlgorithm.APP_SEARCH || searchPrefs.searchResultApps.get()
                val showShortcuts = searchPrefs.searchResultShortcuts.get()
                val showWeb = searchAlgorithmPref != LawnchairSearchAlgorithm.APP_SEARCH && searchPrefs.searchResultStartPageSuggestion.get()
                val showPeople = searchPrefs.searchResultPeople.get()
                val showFiles = searchPrefs.searchResultFilesToggle.get()
                val showSettings = searchPrefs.searchResultSettingsEntry.get() || searchPrefs.searchResultSettings.get()
                val showCalc = searchPrefs.searchResultCalculator.get()
                val showHistory = searchPrefs.searchResulRecentSuggestion.get()
                val seenApps = HashSet<String>()
                rows = parsed.filter { row ->
                    val section = spotlightSectionKey(row)
                    val allowed = when (section) {
                        "APPS" -> showApps
                        "SHORTCUTS" -> showShortcuts
                        "WEB" -> showWeb
                        "CONTACTS" -> showPeople
                        "FILES" -> showFiles
                        "SETTINGS" -> showSettings
                        "CALCULATOR" -> showCalc
                        "HISTORY" -> showHistory
                        else -> true
                    }
                    if (!allowed) return@filter false
                    if (section == "APPS" && row.target.resultType == SearchTargetCompat.RESULT_TYPE_APPLICATION) {
                        val pkg = row.target.packageName.orEmpty()
                        val cls = row.target.extras?.getString("class").orEmpty()
                        val uid = row.target.userHandle.hashCode()
                        seenApps.add("$pkg/$cls/$uid")
                    } else {
                        true
                    }
                }
            }

            override fun clearSearchResult() {
                rows = emptyList()
            }
        }
        runCatching { algorithm.doSearch(q, callback) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = liveTopPadding, start = 16.dp, end = 16.dp)
                .clickable(enabled = false) {},
        ) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 66.dp)
                    .clip(searchBarShape)
                    .background(bubbleFill)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search",
                        style = TextStyle(color = mutedTextColor, fontSize = 18.sp, fontFamily = MaterialTheme.typography.bodyLarge.fontFamily),
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = primaryTextColor, fontSize = 18.sp, fontFamily = MaterialTheme.typography.bodyLarge.fontFamily),
                    cursorBrush = SolidColor(primaryTextColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }

            if (groupedSections.isNotEmpty()) {
                DisposableEffect(Unit) { onDispose { ChairliftSpotlightOverlay.resultsRect = null } }
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .onGloballyPositioned { coords ->
                            val r = coords.boundsInRoot()
                            ChairliftSpotlightOverlay.resultsRect = RectF(r.left, r.top, r.right, r.bottom)
                        }
                        .verticalScroll(rememberScrollState()),
                ) {
                    groupedSections.forEach { (sectionKey, sectionRows) ->
                        Surface(
                            shape = cardShape,
                            color = bubbleFill,
                            border = BorderStroke(0.5.dp, bubbleBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                Text(
                                    text = spotlightSectionDisplayName(sectionKey),
                                    color = secondaryTextColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 6.dp,
                                        bottom = 6.dp,
                                    ),
                                )
                                SpotlightDivider(dividerColor)

                                sectionRows.forEachIndexed { index, row ->
                                    if (index > 0) {
                                        SpotlightDivider(dividerColor)
                                    }
                                    val target = row.target
                                    val action = target.searchAction
                                    val shortcut = target.shortcutInfo
                                    val pkg = target.packageName.orEmpty()
                                    val pkgName = row.target.packageName
                                    val clsName = target.extras?.getString("class")
                                    val userHandle = target.userHandle ?: android.os.Process.myUserHandle()
                                    val matchedApp = remember(pkgName, clsName, userHandle) {
                                        if (pkgName.isNullOrBlank()) null
                                        else {
                                            val apps = ChairliftSpotlightOverlay.activeLauncher?.get()?.appsView?.appsStore?.apps
                                            apps?.firstOrNull { app ->
                                                val comp = app.targetComponent
                                                comp != null &&
                                                    comp.packageName == pkgName &&
                                                    (clsName.isNullOrBlank() || comp.className == clsName) &&
                                                    app.user == userHandle
                                            } ?: apps?.firstOrNull {
                                                it.targetComponent?.packageName == pkgName && it.user == userHandle
                                            }
                                        }
                                    }
                                    var showMenu by remember(pkgName, clsName, userHandle) { mutableStateOf(false) }

                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .combinedClickable(
                                                    onClick = {
                                                        onDismiss()
                                                        val pi = action?.pendingIntent
                                                        val intent = action?.intent
                                                        val activeLauncher = ChairliftSpotlightOverlay.activeLauncher?.get()
                                                        when {
                                                            pi != null -> runCatching { pi.send() }
                                                            intent != null -> runCatching {
                                                                context.startActivity(
                                                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                                )
                                                            }
                                                            shortcut != null -> runCatching {
                                                                launcherApps?.startShortcut(shortcut, null, null)
                                                            }
                                                            matchedApp != null && activeLauncher != null -> runCatching {
                                                                activeLauncher.startActivitySafely(null, matchedApp.intent, matchedApp)
                                                            }
                                                            pkg.isNotBlank() && !clsName.isNullOrBlank() && launcherApps != null -> runCatching {
                                                                launcherApps.startMainActivity(
                                                                    android.content.ComponentName(pkg, clsName),
                                                                    userHandle,
                                                                    null,
                                                                    null,
                                                                )
                                                            }
                                                            pkg.isNotBlank() -> runCatching {
                                                                val activity = launcherApps?.getActivityList(pkg, userHandle)?.firstOrNull()
                                                                if (activity != null) {
                                                                    launcherApps.startMainActivity(activity.componentName, userHandle, null, null)
                                                                } else {
                                                                    context.packageManager
                                                                        .getLaunchIntentForPackage(pkg)
                                                                        ?.let {
                                                                            context.startActivity(
                                                                                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                                            )
                                                                        }
                                                                }
                                                            }
                                                        }
                                                    },
                                                    onLongClick = {
                                                        if (matchedApp != null) {
                                                            showMenu = true
                                                        }
                                                    },
                                                )
                                                .padding(horizontal = 16.dp, vertical = 11.dp),
                                        ) {
                                            SpotlightRowLeadingIcon(
                                                sectionKey = sectionKey,
                                                row = row,
                                                context = context,
                                                badgeBgColor = badgeBgColor,
                                                iconTint = secondaryTextColor,
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = row.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = primaryTextColor,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (!row.subtitle.isNullOrBlank()) {
                                                    Text(
                                                        text = row.subtitle,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = secondaryTextColor,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            if (sectionKey == "WEB") {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Icon(
                                                    imageVector = Icons.Rounded.NorthEast,
                                                    contentDescription = null,
                                                    tint = mutedTextColor,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                        if (matchedApp != null) {
                                            AppLongPressMenu(
                                                expanded = showMenu,
                                                app = matchedApp,
                                                hiddenApps = hiddenApps,
                                                onToggleHideApp = onToggleHideApp,
                                                onDismiss = { showMenu = false },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotlightRowLeadingIcon(
    sectionKey: String,
    row: SpotlightSearchRow,
    context: Context,
    badgeBgColor: Color,
    iconTint: Color,
) {
    val target = row.target
    val action = target.searchAction
    val pkg = target.packageName.orEmpty()

    when (sectionKey) {
        "APPS", "SHORTCUTS" -> {
            val appIcon = remember(pkg, action?.id) {
                runCatching {
                    val drawable = action?.icon?.loadDrawable(context)
                        ?: if (pkg.isNotBlank()) context.packageManager.getApplicationIcon(pkg) else null
                    drawable?.toBitmap(96, 96)?.asImageBitmap()
                }.getOrNull()
            }
            if (appIcon != null) {
                Image(
                    bitmap = appIcon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(9.dp)),
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
        }

        "CONTACTS" -> {
            val contactIcon = remember(action?.id) {
                runCatching {
                    action?.icon?.loadDrawable(context)?.toBitmap(96, 96)?.asImageBitmap()
                }.getOrNull()
            }
            if (contactIcon != null) {
                Image(
                    bitmap = contactIcon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(badgeBgColor),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        "FILES" -> {
            val fileThumb = remember(action?.id) {
                runCatching {
                    action?.icon?.loadDrawable(context)?.toBitmap(96, 96)?.asImageBitmap()
                }.getOrNull()
            }
            if (fileThumb != null) {
                Image(
                    bitmap = fileThumb,
                    contentDescription = null,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeBgColor),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Description,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        "SETTINGS" -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBgColor),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        "CALCULATOR" -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBgColor),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Calculate,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        "HISTORY" -> {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
        }

        "WEB" -> {
            val isRedirect = target.resultType == SearchTargetCompat.RESULT_TYPE_REDIRECTION
            Icon(
                imageVector = if (isRedirect) Icons.Rounded.Public else Icons.Rounded.Search,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
    }
}

@Composable
private fun SpotlightDivider(color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(0.5.dp)
            .background(color),
    )
}
