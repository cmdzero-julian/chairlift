package app.lawnchair.chairlift

import android.app.Dialog
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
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
 * Standalone top-down frosted Spotlight Search overlay triggered by home-screen swipe-down.
 * Features filled black search/result bubbles, subtle slide-down entrance animation, and
 * reliable dismissal via swipe-up anywhere, tap outside, Back, or launching an app.
 */
object ChairliftSpotlightOverlay {

    private var activeDialog: Dialog? = null

    fun show(launcher: LawnchairLauncher) {
        if (activeDialog?.isShowing == true) return
        val prefs = PreferenceManager.getInstance(launcher)
        val apps = launcher.appsView.appsStore.apps.toList()
        val cornerRadiusDp = prefs.chairliftAppLibraryCornerRadius.get()
        val topPaddingDp = prefs.chairliftAppLibraryTopPadding.get()

        val dialog = Dialog(launcher, android.R.style.Theme_Translucent_NoTitleBar)
        val dismissCleanly = {
            dialog.currentFocus?.let { view ->
                val imm = launcher.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(view.windowToken, 0)
            }
            dialog.dismiss()
        }

        val composeView = ComposeView(launcher).apply {
            setViewTreeLifecycleOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                ChairliftSpotlightContent(
                    apps = apps,
                    cornerRadiusDp = cornerRadiusDp,
                    topPaddingDp = topPaddingDp,
                    onLaunchApp = { app ->
                        dismissCleanly()
                        app.intent?.let { runCatching { launcher.startActivity(it) } }
                    },
                    onDismiss = dismissCleanly,
                )
            }
        }

        dialog.setContentView(
            composeView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        dialog.window?.apply {
            setGravity(Gravity.TOP)
            setBackgroundDrawable(ColorDrawable(AndroidColor.argb(110, 0, 0, 0)))
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                setBackgroundBlurRadius(70)
            }
        }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }
}

@Composable
private fun ChairliftSpotlightContent(
    apps: List<AppInfo>,
    cornerRadiusDp: Int,
    topPaddingDp: Int,
    onLaunchApp: (AppInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var dragAccumulatedY by remember { mutableFloatStateOf(0f) }
    val slideY = remember { Animatable(-80f) }
    val fadeIn = remember { Animatable(0f) }
    val focusRequester = remember { FocusRequester() }

    val shape = RoundedCornerShape(cornerRadiusDp.coerceAtLeast(18).dp)
    val bubbleFill = Color(0xF009090B)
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

    LaunchedEffect(Unit) {
        slideY.animateTo(0f, animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(Unit) {
        fadeIn.animateTo(1f, animationSpec = tween(durationMillis = 160))
        focusRequester.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccumulatedY = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        dragAccumulatedY += dragAmount
                        if (dragAccumulatedY < -110f) {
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
