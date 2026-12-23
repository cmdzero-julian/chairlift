package app.lawnchair.chairlift

import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences.PreferenceManager
import com.android.launcher3.model.data.AppInfo
import kotlin.math.roundToInt

/**
 * In-launcher pre-warmed top-down Spotlight Search overlay attached directly to launcher.dragLayer.
 * Closes reliably on swipe-up anywhere, Home bar/button, Back key, tap outside, or app launch.
 */
object ChairliftSpotlightOverlay {

    private var overlayView: FrameLayout? = null
    private val openVersion = mutableIntStateOf(0)
    private val cachedApps = mutableStateOf<List<AppInfo>>(emptyList())
    private val cornerRadiusState = mutableIntStateOf(24)
    private val opacityState = mutableIntStateOf(94)
    private val topPaddingState = mutableIntStateOf(24)

    fun show(launcher: LawnchairLauncher) {
        val prefs = PreferenceManager.getInstance(launcher)
        cachedApps.value = launcher.appsView?.appsStore?.apps?.toList().orEmpty()
        cornerRadiusState.intValue = prefs.chairliftSpotlightCornerRadius.get()
        opacityState.intValue = prefs.chairliftSpotlightOpacity.get()
        topPaddingState.intValue = prefs.chairliftSpotlightTopPadding.get()

        val container = ensureOverlay(launcher)
        openVersion.intValue += 1
        container.visibility = View.VISIBLE
        container.requestFocus()
    }

    fun dismiss(launcher: LawnchairLauncher) {
        val container = overlayView ?: return
        container.findFocus()?.let { view ->
            val imm = launcher.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        }
        container.visibility = View.GONE
    }

    private fun ensureOverlay(launcher: LawnchairLauncher): FrameLayout {
        val existing = overlayView
        if (existing != null && existing.parent === launcher.dragLayer) {
            return existing
        }

        val container = FrameLayout(launcher).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(AndroidColor.argb(120, 0, 0, 0))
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
            setViewTreeLifecycleOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                ChairliftSpotlightContent(
                    apps = cachedApps.value,
                    openKey = openVersion.intValue,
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

@Composable
private fun ChairliftSpotlightContent(
    apps: List<AppInfo>,
    openKey: Int,
    cornerRadiusDp: Int,
    opacityPercent: Int,
    topPaddingDp: Int,
    onLaunchApp: (AppInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember(openKey) { mutableStateOf("") }
    var dragAccumulatedY by remember { mutableFloatStateOf(0f) }
    val slideY = remember { Animatable(-90f) }
    val fadeIn = remember { Animatable(0f) }
    val focusRequester = remember { FocusRequester() }

    val shape = RoundedCornerShape(cornerRadiusDp.coerceAtLeast(18).dp)
    val bubbleFill = Color(0xFF09090B).copy(alpha = (opacityPercent.coerceIn(20, 100) / 100f))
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

    LaunchedEffect(openKey) {
        slideY.snapTo(-90f)
        fadeIn.snapTo(0f)
        slideY.animateTo(0f, animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(openKey) {
        fadeIn.animateTo(1f, animationSpec = tween(durationMillis = 150))
        focusRequester.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(openKey) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccumulatedY = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        dragAccumulatedY += dragAmount
                        if (dragAccumulatedY < -90f) {
                            onDismiss()
                        }
                    },
                )
            }
            .clickable { onDismiss() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, slideY.value.roundToInt()) }
                .alpha(fadeIn.value)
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
                                .clickable { onLaunchApp(app) }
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
