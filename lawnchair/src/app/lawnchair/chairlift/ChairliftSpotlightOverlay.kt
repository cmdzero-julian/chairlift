package app.lawnchair.chairlift

import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences.PreferenceManager
import com.android.launcher3.model.ItemInstallQueue
import com.android.launcher3.model.data.AppInfo

/**
 * In-launcher pre-warmed top-down Spotlight Search overlay attached directly to launcher.dragLayer.
 * Closes reliably on swipe-up anywhere, Home bar/button, Back key, tap outside, or app launch.
 */
object ChairliftSpotlightOverlay {

    private var overlayView: FrameLayout? = null
    private var activeLauncher: LawnchairLauncher? = null
    private val openVersion = mutableIntStateOf(0)
    private val focusVersion = mutableIntStateOf(0)
    private val cachedApps = mutableStateOf<List<AppInfo>>(emptyList())
    private val cornerRadiusState = mutableIntStateOf(24)
    private val opacityState = mutableIntStateOf(94)
    private val topPaddingState = mutableIntStateOf(24)

    var isOpen: Boolean = false
        private set

    fun show(launcher: LawnchairLauncher) {
        prepareForDrag(launcher)
        finishDrag(open = true)
    }

    fun prepareForDrag(launcher: LawnchairLauncher) {
        activeLauncher = launcher
        val prefs = PreferenceManager.getInstance(launcher)
        cachedApps.value = launcher.appsView?.appsStore?.apps?.toList().orEmpty()
        cornerRadiusState.intValue = prefs.chairliftSpotlightCornerRadius.get()
        opacityState.intValue = prefs.chairliftSpotlightOpacity.get()
        topPaddingState.intValue = prefs.chairliftSpotlightTopPadding.get()

        val container = ensureOverlay(launcher)
        container.animate().cancel()
        container.setBackgroundColor(AndroidColor.TRANSPARENT)
        if (!isOpen) {
            openVersion.intValue += 1
        }
        container.visibility = View.VISIBLE
    }

    fun setDragTranslationY(translationY: Float) {
        val container = overlayView ?: return
        container.animate().cancel()
        container.translationY = translationY
    }

    fun finishDrag(open: Boolean) {
        val container = overlayView ?: return
        container.animate().cancel()
        val launcher = activeLauncher
        if (open) {
            isOpen = true
            container.visibility = View.VISIBLE
            container.animate()
                .translationY(0f)
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    container.requestFocus()
                    focusVersion.intValue += 1
                    launcher?.let { l ->
                        container.findFocus()?.let { view ->
                            val imm = l.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                }
                .start()
        } else {
            isOpen = false
            hideKeyboard(container)
            container.clearFocus()
            val travelPx = (container.resources.displayMetrics.density * 220f).coerceAtLeast(300f)
            container.animate()
                .translationY(-travelPx)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    if (!isOpen) {
                        container.visibility = View.GONE
                        container.translationY = 0f
                    }
                }
                .start()
        }
    }

    fun hide() {
        val container = overlayView ?: return
        container.animate().cancel()
        isOpen = false
        hideKeyboard(container)
        container.clearFocus()
        container.visibility = View.GONE
        container.translationY = 0f
    }

    fun dismiss(launcher: LawnchairLauncher) {
        activeLauncher = launcher
        hide()
    }

    private fun hideKeyboard(container: View) {
        val ctx = activeLauncher ?: container.context
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val token = container.findFocus()?.windowToken ?: container.windowToken
        if (token != null) {
            imm?.hideSoftInputFromWindow(token, 0)
        }
    }

    private fun ensureOverlay(launcher: LawnchairLauncher): FrameLayout {
        val existing = overlayView
        if (existing != null && existing.parent === launcher.dragLayer) {
            existing.setBackgroundColor(AndroidColor.TRANSPARENT)
            return existing
        }

        val container = FrameLayout(launcher).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(AndroidColor.TRANSPARENT)
            isFocusableInTouchMode = true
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
                    apps = cachedApps.value,
                    openKey = openVersion.intValue,
                    focusKey = focusVersion.intValue,
                    cornerRadiusDp = cornerRadiusState.intValue,
                    opacityPercent = opacityState.intValue,
                    topPaddingDp = topPaddingState.intValue,
                    onLaunchApp = { app ->
                        dismiss(launcher)
                        app.intent?.let { runCatching { launcher.startActivity(it) } }
                    },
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
        overlayView = container
        return container
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChairliftSpotlightContent(
    apps: List<AppInfo>,
    openKey: Int,
    focusKey: Int,
    cornerRadiusDp: Int,
    opacityPercent: Int,
    topPaddingDp: Int,
    onLaunchApp: (AppInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember(openKey) { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val shape = RoundedCornerShape(cornerRadiusDp.dp)
    val bubbleFill = Color(0xFF1C1C1E).copy(alpha = opacityPercent.coerceIn(10, 100) / 100f)
    val bubbleBorder = Color.White.copy(alpha = 0.14f)

    val results = remember(apps, query) {
        if (query.isBlank()) {
            emptyList()
        } else {
            apps.filter {
                it.title?.toString()?.contains(query.trim(), ignoreCase = true) == true
            }.sortedBy { it.title?.toString()?.lowercase() }.take(20)
        }
    }

    LaunchedEffect(focusKey) {
        if (focusKey > 0) {
            focusRequester.requestFocus()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .clickable(onClick = onDismiss),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = (topPaddingDp + 24).dp, start = 16.dp, end = 16.dp)
                .clickable(enabled = false) {},
        ) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(bubbleFill)
                    .border(width = 1.dp, color = bubbleBorder, shape = shape)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search apps…",
                        style = TextStyle(color = Color.White.copy(alpha = 0.45f), fontSize = 16.sp),
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            if (results.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(results) { app ->
                        val iconBitmap = remember(app) {
                            val raw = app.bitmap?.icon
                            if (raw != null && !raw.isRecycled) raw.asImageBitmap() else null
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(bubbleFill)
                                .border(width = 1.dp, color = bubbleBorder, shape = shape)
                                .combinedClickable(
                                    onClick = { onLaunchApp(app) },
                                    onLongClick = {
                                        val pkg = app.targetComponent?.packageName ?: app.intent?.`package`
                                        if (!pkg.isNullOrBlank()) {
                                            ItemInstallQueue.INSTANCE.get(context).queueItem(pkg, app.user)
                                            Toast.makeText(context, "Added to Home Screen", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            if (iconBitmap != null) {
                                Image(
                                    bitmap = iconBitmap,
                                    contentDescription = app.title?.toString(),
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                            }
                            Text(
                                text = app.title?.toString().orEmpty(),
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
