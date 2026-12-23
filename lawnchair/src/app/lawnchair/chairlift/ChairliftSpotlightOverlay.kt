package app.lawnchair.chairlift

import android.app.Dialog
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences.PreferenceManager
import com.android.launcher3.model.data.AppInfo

/**
 * Standalone top-down frosted Spotlight Search overlay triggered by home-screen swipe-down.
 * Detached from the All Apps drawer grid.
 */
object ChairliftSpotlightOverlay {

    private var activeDialog: Dialog? = null

    fun show(launcher: LawnchairLauncher) {
        if (activeDialog?.isShowing == true) return
        val prefs = PreferenceManager.getInstance(launcher)
        val apps = launcher.appsView.appsStore.apps.toList()
        val cornerRadiusDp = prefs.chairliftAppLibraryCornerRadius.get()
        val opacityPercent = prefs.chairliftAppLibraryOpacity.get()
        val topPaddingDp = prefs.chairliftAppLibraryTopPadding.get()

        val dialog = Dialog(launcher, android.R.style.Theme_Translucent_NoTitleBar)
        val composeView = ComposeView(launcher).apply {
            setViewTreeLifecycleOwner(launcher)
            setViewTreeViewModelStoreOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                ChairliftSpotlightContent(
                    apps = apps,
                    cornerRadiusDp = cornerRadiusDp,
                    opacityPercent = opacityPercent,
                    topPaddingDp = topPaddingDp,
                    onLaunchApp = { app ->
                        dialog.dismiss()
                        app.intent?.let { runCatching { launcher.startActivity(it) } }
                    },
                    onDismiss = { dialog.dismiss() },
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
            setBackgroundDrawable(ColorDrawable(AndroidColor.argb(96, 10, 10, 12)))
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
    opacityPercent: Int,
    topPaddingDp: Int,
    onLaunchApp: (AppInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val shape = RoundedCornerShape(cornerRadiusDp.coerceAtLeast(18).dp)
    val baseAlpha = (opacityPercent.coerceIn(15, 100) / 100f)
    val glassBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF28282C).copy(alpha = (baseAlpha + 0.12f).coerceAtMost(1f)),
            Color(0xFF141418).copy(alpha = baseAlpha),
        ),
    )
    val glassBorder = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.28f),
            Color.White.copy(alpha = 0.06f),
        ),
    )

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
        focusRequester.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable { onDismiss() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = (topPaddingDp + 24).dp, start = 16.dp, end = 16.dp)
                .clickable(enabled = false) {},
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search apps…") },
                singleLine = true,
                shape = shape,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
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
                                .background(glassBrush)
                                .border(width = 1.dp, brush = glassBorder, shape = shape)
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
