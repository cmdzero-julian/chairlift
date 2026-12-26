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
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.search.algorithms.LawnchairASISearchAlgorithm
import app.lawnchair.search.algorithms.LawnchairAppSearchAlgorithm
import app.lawnchair.search.algorithms.LawnchairSearchAlgorithm
import app.lawnchair.search.adapter.SearchAdapterItem
import app.lawnchair.search.algorithms.LawnchairLocalSearchAlgorithm
import com.android.launcher3.allapps.BaseAllAppsAdapter
import com.android.launcher3.model.ItemInstallQueue
import com.android.launcher3.search.SearchCallback
import java.lang.ref.WeakReference
import java.util.ArrayList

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
        container.setBackgroundColor(android.graphics.Color.argb((progress * 66f).toInt().coerceIn(0, 66), 0, 0, 0))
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
                    .setStiffness(360f)
                    .setDampingRatio(0.80f)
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
                    .setStiffness(360f)
                    .setDampingRatio(0.80f)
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
                        resultsRect = null
                        activeLauncher?.get()?.workspace?.let { ws -> ws.post { ws.requestFocus() } }
                    }
                }
            }
            activeSpring = spring
            spring.start()
        }
    }

    fun hide() {
        openFlag = false
        resultsRect = null
        val container = overlayView?.get() ?: return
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
        (container.parent as? ViewGroup)?.removeView(container); activeLauncher?.get()?.workspace?.let { ws -> ws.post { ws.requestFocus() } }
    }

    fun dismiss(launcher: LawnchairLauncher) {
        activeLauncher = WeakReference(launcher)
        hide()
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
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss(launcher)
                    true
                } else {
                    false
                }
            }
        }

        val composeView = ComposeView(launcher).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewTreeLifecycleOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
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

private fun spotlightSectionLabel(row: SpotlightSearchRow): String {
    val target = row.target
    val rt = target.resultType
    return when {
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
    val searchAlgorithmPref by preferenceManager2().searchAlgorithm.asState()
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
    val sortedRows = remember(rows) {
        rows.sortedBy { if (spotlightSectionLabel(it) == "WEB") 1 else 0 }
    }
    val focusRequester = remember { FocusRequester() }
    val shape = RoundedCornerShape(cornerRadiusDp.dp)
    val searchBarShape = RoundedCornerShape(33.dp)
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val liveTopPadding = remember(density, openKey, statusBarTop) {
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
        maxOf(measured, statusBarTop + 12.dp)
    }
    val isDark = isSystemInDarkTheme()
    val bubbleFill = if (isDark) Color.Black else Color.White
    val bubbleBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val primaryTextColor = if (isDark) Color.White else Color.Black
    val secondaryTextColor = if (isDark) Color.White.copy(alpha = 0.55f) else Color(0xFF6E6E73)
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
                        val title = action?.title?.toString()?.takeIf { it.isNotBlank() }
                            ?: if (action == null && pkg.isNotBlank()) {
                                runCatching {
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
                rows = parsed.filter { row ->
                    when (spotlightSectionLabel(row)) {
                        "APPS" -> showApps
                        "SHORTCUTS" -> showShortcuts
                        "WEB" -> showWeb
                        "CONTACTS" -> showPeople
                        "FILES" -> showFiles
                        "SETTINGS" -> showSettings
                        "CALCULATOR" -> showCalc
                        else -> true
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
                        style = TextStyle(color = mutedTextColor, fontSize = 18.sp),
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = primaryTextColor, fontSize = 18.sp),
                    cursorBrush = SolidColor(primaryTextColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }

            if (sortedRows.isNotEmpty()) {
            DisposableEffect(Unit) { onDispose { ChairliftSpotlightOverlay.resultsRect = null } }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = shape,
                    color = bubbleFill,
                    modifier = Modifier
                        .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        val r = coords.boundsInRoot()
                        ChairliftSpotlightOverlay.resultsRect = RectF(r.left, r.top, r.right, r.bottom)
                    }
                        .border(width = 1.dp, color = bubbleBorder, shape = searchBarShape),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp),
                    ) {
                        var lastSection: String? = null
                        sortedRows.forEachIndexed { index, row ->
                            val section = spotlightSectionLabel(row)
                            if (section != lastSection) {
                                if (lastSection != null) SpotlightDivider(dividerColor)
                                Text(
                                    text = section,
                                    color = mutedTextColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = if (lastSection == null) 8.dp else 10.dp,
                                        bottom = 4.dp,
                                    ),
                                )
                                lastSection = section
                            } else if (index > 0) {
                                SpotlightDivider(dividerColor)
                            }
                            val target = row.target
                            val action = target.searchAction
                            val shortcut = target.shortcutInfo
                            val pkg = target.packageName.orEmpty()
                            val user = target.userHandle
                            val pkgName = row.target.packageName
val matchedApp = remember(pkgName) {
    if (pkgName.isNullOrBlank()) null
    else ChairliftSpotlightOverlay.activeLauncher?.get()?.appsView?.appsStore?.apps
        ?.firstOrNull { it.targetComponent?.packageName == pkgName }
}
var showMenu by remember(pkgName) { mutableStateOf(false) }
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
                                                pkg.isNotBlank() -> runCatching {
                                                    context.packageManager
                                                        .getLaunchIntentForPackage(pkg)
                                                        ?.let {
                                                            context.startActivity(
                                                                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                            )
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
                                if ((section == "APPS" || section == "SHORTCUTS") && pkg.isNotBlank()) {
                                    val appIcon = remember(pkg) {
                                        runCatching {
                                            context.packageManager.getApplicationIcon(pkg).toBitmap().asImageBitmap()
                                        }.getOrNull()
                                    }
                                    if (appIcon != null) {
                                        Image(
                                            bitmap = appIcon,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                    }
                                }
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
                            }
                            if (matchedApp != null) {
    AppLongPressMenu(
        expanded = showMenu,
        app = matchedApp,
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
