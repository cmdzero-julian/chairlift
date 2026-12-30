package app.lawnchair.chairlift

import android.app.Activity
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.lawnchair.BlankActivity
import app.lawnchair.views.ComposeBottomSheet
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Launcher
import com.android.launcher3.widget.LauncherAppWidgetHostView
import com.android.launcher3.widget.LauncherAppWidgetProviderInfo
import com.android.launcher3.widget.WidgetManagerHelper
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * Horizontal-swipe stackable widgets for Chairlift.
 * Stacks extra bound appWidgetIds onto an existing home-screen LauncherAppWidgetHostView
 * without modifying Launcher3's workspace SQLite schema.
 */
object ChairliftWidgetStack {

    private const val PREFS_NAME = "chairlift_widget_stacks"
    private const val KEY_PREFIX_IDS = "stack_ids_"
    private const val KEY_PREFIX_IDX = "stack_idx_"
    private const val DOTS_VISIBLE_MS = 1500L
    private const val DOTS_FADE_MS = 350L

    private val STACK_CHILD_MARKER = Any()
    private fun getState(host: LauncherAppWidgetHostView): StackState? =
        host.mChairliftStackState as? StackState

    private fun getOrCreateState(host: LauncherAppWidgetHostView): StackState =
        (host.mChairliftStackState as? StackState) ?: StackState().also { host.mChairliftStackState = it }

    @JvmStatic
    fun onHostDetached(host: LauncherAppWidgetHostView) {
        val state = getState(host) ?: return
        state.velocityTracker?.recycle()
        state.velocityTracker = null
        state.dragging = false
        state.decided = false
    }

    private val dotActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
    }
    private val dotInactivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(115, 255, 255, 255)
    }
    private val dotBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(95, 0, 0, 0)
    }

    private class StackState {
        var extraViews: MutableList<Pair<Int, AppWidgetHostView>> = mutableListOf()
        var activeIndex: Int = 0
        var downX: Float = 0f
        var downY: Float = 0f
        var dragging: Boolean = false
        var decided: Boolean = false
        var velocityTracker: VelocityTracker? = null
        var dotsLastShownMs: Long = 0L
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @JvmStatic
    fun getExtraWidgetIds(context: Context, primaryId: Int): List<Int> {
        if (primaryId <= 0) return emptyList()
        val raw = prefs(context).getString("$KEY_PREFIX_IDS$primaryId", null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 && it != primaryId }.distinct()
    }

    @JvmStatic
    fun getStackCount(context: Context, primaryId: Int): Int = 1 + getExtraWidgetIds(context, primaryId).size

    @JvmStatic
    fun migratePrimaryId(context: Context, oldId: Int, newId: Int) {
        if (oldId <= 0 || newId <= 0 || oldId == newId) return
        val sp = prefs(context)
        val rawIds = sp.getString("$KEY_PREFIX_IDS$oldId", null)
        if (rawIds.isNullOrBlank()) return
        val idx = sp.getInt("$KEY_PREFIX_IDX$oldId", 0)
        sp.edit()
            .putString("$KEY_PREFIX_IDS$newId", rawIds)
            .putInt("$KEY_PREFIX_IDX$newId", idx)
            .remove("$KEY_PREFIX_IDS$oldId")
            .remove("$KEY_PREFIX_IDX$oldId")
            .apply()
    }

    @JvmStatic
    fun removeStack(
        context: Context,
        holder: com.android.launcher3.widget.LauncherWidgetHolder?,
        primaryId: Int,
    ) {
        if (primaryId <= 0) return
        val extraIds = getExtraWidgetIds(context, primaryId)
        for (extraId in extraIds) {
            runCatching { holder?.deleteAppWidgetId(extraId) }
        }
        prefs(context).edit()
            .remove("$KEY_PREFIX_IDS$primaryId")
            .remove("$KEY_PREFIX_IDX$primaryId")
            .apply()
    }

    @JvmStatic
    fun getAllStackedWidgetIds(context: Context): Set<Int> {
        val out = mutableSetOf<Int>()
        for ((key, value) in prefs(context).all) {
            if (key.startsWith(KEY_PREFIX_IDS) && value is String) {
                value.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }.forEach { out.add(it) }
            }
        }
        return out
    }

    private fun saveExtraWidgetIds(context: Context, primaryId: Int, ids: List<Int>) {
        val clean = ids.filter { it > 0 && it != primaryId }.distinct()
        val editor = prefs(context).edit()
        if (clean.isEmpty()) {
            editor.remove("$KEY_PREFIX_IDS$primaryId")
            editor.remove("$KEY_PREFIX_IDX$primaryId")
        } else {
            editor.putString("$KEY_PREFIX_IDS$primaryId", clean.joinToString(","))
        }
        editor.apply()
    }

    private fun getSavedActiveIndex(context: Context, primaryId: Int, maxSize: Int): Int {
        if (maxSize <= 1) return 0
        return prefs(context).getInt("$KEY_PREFIX_IDX$primaryId", 0).coerceIn(0, maxSize - 1)
    }

    private fun saveActiveIndex(context: Context, primaryId: Int, index: Int) {
        prefs(context).edit().putInt("$KEY_PREFIX_IDX$primaryId", index).apply()
    }

    @JvmStatic
    fun isStackChild(view: View): Boolean = view.tag === STACK_CHILD_MARKER

    @JvmStatic
    fun attach(host: LauncherAppWidgetHostView) {
        if (isStackChild(host)) return
        val primaryId = host.appWidgetId
        if (primaryId <= 0) return
        val extraIds = getExtraWidgetIds(host.context, primaryId)
        val state = getOrCreateState(host)
        if (extraIds.isEmpty()) {
            clearExtraViews(host, state)
            state.activeIndex = 0
            applyActiveVisibility(host, state, animateFromPx = 0f)
            return
        }
        syncExtraViews(host, state, extraIds)
        state.activeIndex = getSavedActiveIndex(host.context, primaryId, 1 + state.extraViews.size)
        applyActiveVisibility(host, state, animateFromPx = 0f)
    }

    @JvmStatic
    fun onHostSizeChanged(host: LauncherAppWidgetHostView, widthPx: Int, heightPx: Int) {
        if (isStackChild(host) || widthPx <= 0 || heightPx <= 0) return
        val state = getState(host) ?: return
        if (state.extraViews.isEmpty()) return
        val density = host.resources.displayMetrics.density.coerceAtLeast(1f)
        val widthDp = (widthPx / density).toInt().coerceAtLeast(60)
        val heightDp = (heightPx / density).toInt().coerceAtLeast(60)
        for ((_, child) in state.extraViews) {
            runCatching { child.updateAppWidgetSize(Bundle(), widthDp, heightDp, widthDp, heightDp) }
        }
    }

    @JvmStatic
    fun onPrimaryWidgetUpdated(host: LauncherAppWidgetHostView) {
        if (isStackChild(host)) return
        val state = getState(host) ?: return
        if (state.extraViews.isEmpty()) return
        for ((_, child) in state.extraViews) {
            if (child.parent !== host) {
                (child.parent as? ViewGroup)?.removeView(child)
                host.addView(
                    child,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        }
        applyActiveVisibility(host, state, animateFromPx = 0f)
    }

    private fun clearExtraViews(host: LauncherAppWidgetHostView, state: StackState) {
        for ((_, child) in state.extraViews) {
            (child.parent as? ViewGroup)?.removeView(child)
        }
        state.extraViews.clear()
    }

    private fun syncExtraViews(
        host: LauncherAppWidgetHostView,
        state: StackState,
        extraIds: List<Int>,
    ) {
        val launcher = runCatching { Launcher.getLauncher(host.context) }.getOrNull() ?: return
        val awm = AppWidgetManager.getInstance(launcher)
        val existingById = state.extraViews.toMap()
        val newList = mutableListOf<Pair<Int, AppWidgetHostView>>()

        for ((id, view) in state.extraViews) {
            if (id !in extraIds) {
                (view.parent as? ViewGroup)?.removeView(view)
            }
        }

        val density = host.resources.displayMetrics.density.coerceAtLeast(1f)
        val hasSize = host.width > 0 && host.height > 0
        val widthDp = if (hasSize) (host.width / density).toInt().coerceAtLeast(60) else 0
        val heightDp = if (hasSize) (host.height / density).toInt().coerceAtLeast(60) else 0

        for (id in extraIds) {
            val existing = existingById[id]
            val childView = if (existing != null) {
                existing
            } else {
                val rawInfo = awm.getAppWidgetInfo(id) ?: continue
                val providerInfo = LauncherAppWidgetProviderInfo.fromProviderInfo(launcher, rawInfo)
                runCatching {
                    launcher.appWidgetHolder.createView(id, providerInfo).apply {
                        tag = STACK_CHILD_MARKER
                        if (hasSize) {
                            updateAppWidgetSize(Bundle(), widthDp, heightDp, widthDp, heightDp)
                        }
                    }
                }.getOrNull() ?: continue
            }
            if (childView.parent !== host) {
                (childView.parent as? ViewGroup)?.removeView(childView)
                host.addView(
                    childView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
            newList.add(id to childView)
        }
        state.extraViews = newList
    }

    private fun setActiveViewsTranslationX(host: LauncherAppWidgetHostView, state: StackState, tx: Float) {
        if (state.activeIndex == 0) {
            for (i in 0 until host.childCount) {
                val c = host.getChildAt(i)
                if (c.tag !== STACK_CHILD_MARKER) {
                    c.translationX = tx
                }
            }
        } else {
            val activeChild = state.extraViews.getOrNull(state.activeIndex - 1)?.second
            activeChild?.translationX = tx
        }
    }

    private fun applyActiveVisibility(
        host: LauncherAppWidgetHostView,
        state: StackState,
        animateFromPx: Float,
    ) {
        val total = 1 + state.extraViews.size
        state.activeIndex = state.activeIndex.coerceIn(0, (total - 1).coerceAtLeast(0))

        for (i in 0 until host.childCount) {
            val c = host.getChildAt(i)
            if (c.tag !== STACK_CHILD_MARKER) {
                c.animate().cancel()
                if (state.activeIndex == 0) {
                    c.visibility = View.VISIBLE
                    if (animateFromPx != 0f) {
                        c.translationX = animateFromPx
                        c.animate().translationX(0f).setDuration(180L).setInterpolator(DecelerateInterpolator()).start()
                    } else {
                        c.translationX = 0f
                    }
                } else {
                    c.visibility = View.GONE
                    c.translationX = 0f
                }
            }
        }

        state.extraViews.forEachIndexed { idx, (_, child) ->
            child.animate().cancel()
            if (state.activeIndex == idx + 1) {
                child.visibility = View.VISIBLE
                child.bringToFront()
                if (animateFromPx != 0f) {
                    child.translationX = animateFromPx
                    child.animate().translationX(0f).setDuration(180L).setInterpolator(DecelerateInterpolator()).start()
                } else {
                    child.translationX = 0f
                }
            } else {
                child.visibility = View.GONE
                child.translationX = 0f
            }
        }
        host.invalidate()
    }

    private fun tryStartDrag(
        host: LauncherAppWidgetHostView,
        state: StackState,
        ev: MotionEvent,
        total: Int,
    ): Boolean {
        if (state.dragging) return true
        if (state.decided) return false
        val touchSlop = ViewConfiguration.get(host.context).scaledTouchSlop
        val dx = ev.x - state.downX
        val dy = ev.y - state.downY
        if (abs(dy) > touchSlop && abs(dy) >= abs(dx)) {
            state.decided = true
            state.dragging = false
            return false
        }
        if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.2f) {
            val canSwipeLeft = dx < 0f && state.activeIndex < total - 1
            val canSwipeRight = dx > 0f && state.activeIndex > 0
            state.decided = true
            if (canSwipeLeft || canSwipeRight) {
                state.dragging = true
                host.cancelLongPress()
                host.parent?.requestDisallowInterceptTouchEvent(true)
                runCatching {
                    Launcher.getLauncher(host.context).dragLayer.requestDisallowInterceptTouchEvent(true)
                }
                state.dotsLastShownMs = SystemClock.uptimeMillis()
                host.invalidate()
                return true
            }
        }
        return false
    }

    @JvmStatic
    fun onInterceptTouchEvent(host: LauncherAppWidgetHostView, ev: MotionEvent): Boolean {
        if (isStackChild(host)) return false
        val state = getState(host) ?: return false
        val total = 1 + state.extraViews.size
        if (total <= 1) return false

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                state.downX = ev.x
                state.downY = ev.y
                state.dragging = false
                state.decided = false
                state.velocityTracker?.recycle()
                state.velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                state.velocityTracker?.addMovement(ev)
                if (tryStartDrag(host, state, ev, total)) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                state.dragging = false
                state.decided = false
                state.velocityTracker?.recycle()
                state.velocityTracker = null
            }
        }
        return false
    }

    @JvmStatic
    fun onTouchEvent(host: LauncherAppWidgetHostView, ev: MotionEvent): Boolean {
        if (isStackChild(host)) return false
        val state = getState(host) ?: return false
        val total = 1 + state.extraViews.size
        if (total <= 1) {
            state.dragging = false
            return false
        }
        if (!state.dragging) {
            if (ev.actionMasked == MotionEvent.ACTION_MOVE) {
                state.velocityTracker?.addMovement(ev)
                if (!tryStartDrag(host, state, ev, total)) return false
            } else {
                return false
            }
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                state.velocityTracker?.addMovement(ev)
                val dx = ev.x - state.downX
                setActiveViewsTranslationX(host, state, dx * 0.55f)
                state.dotsLastShownMs = SystemClock.uptimeMillis()
                host.invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                state.velocityTracker?.addMovement(ev)
                state.velocityTracker?.computeCurrentVelocity(1000)
                val vx = state.velocityTracker?.xVelocity ?: 0f
                val dx = ev.x - state.downX
                val threshold = (host.width * 0.18f).coerceAtLeast(48f)
                val minFling = ViewConfiguration.get(host.context).scaledMinimumFlingVelocity * 3f

                var newIndex = state.activeIndex
                var slideFrom = 0f
                if (ev.actionMasked == MotionEvent.ACTION_UP) {
                    if ((dx < -threshold || vx < -minFling) && state.activeIndex < total - 1) {
                        newIndex = state.activeIndex + 1
                        slideFrom = (host.width * 0.35f).coerceAtLeast(80f)
                    } else if ((dx > threshold || vx > minFling) && state.activeIndex > 0) {
                        newIndex = state.activeIndex - 1
                        slideFrom = -(host.width * 0.35f).coerceAtLeast(80f)
                    }
                }

                state.activeIndex = newIndex
                saveActiveIndex(host.context, host.appWidgetId, newIndex)
                applyActiveVisibility(host, state, animateFromPx = slideFrom)
                state.dotsLastShownMs = SystemClock.uptimeMillis()
                host.invalidate()

                state.dragging = false
                state.decided = false
                state.velocityTracker?.recycle()
                state.velocityTracker = null
            }
        }
        return true
    }

    @JvmStatic
    fun drawPageDots(host: LauncherAppWidgetHostView, canvas: Canvas) {
        if (isStackChild(host)) return
        val state = getState(host) ?: return
        val total = 1 + state.extraViews.size
        if (total <= 1) return

        val elapsed = SystemClock.uptimeMillis() - state.dotsLastShownMs
        if (elapsed > DOTS_VISIBLE_MS + DOTS_FADE_MS) return

        val alphaFactor = if (elapsed <= DOTS_VISIBLE_MS) {
            1f
        } else {
            (1f - (elapsed - DOTS_VISIBLE_MS).toFloat() / DOTS_FADE_MS.toFloat()).coerceIn(0f, 1f)
        }

        val density = host.resources.displayMetrics.density
        val dotRadius = 3.2f * density
        val dotSpacing = 10f * density
        val totalW = (total - 1) * dotSpacing + dotRadius * 2f
        val padH = 8f * density
        val padV = 4.5f * density
        val cy = host.height - 12f * density
        val cx = host.width / 2f

        dotBgPaint.alpha = (95 * alphaFactor).toInt()
        canvas.drawRoundRect(
            cx - totalW / 2f - padH,
            cy - dotRadius - padV,
            cx + totalW / 2f + padH,
            cy + dotRadius + padV,
            dotRadius + padV,
            dotRadius + padV,
            dotBgPaint,
        )

        dotActivePaint.alpha = (255 * alphaFactor).toInt()
        dotInactivePaint.alpha = (115 * alphaFactor).toInt()
        val startX = cx - ((total - 1) * dotSpacing) / 2f
        for (i in 0 until total) {
            val paint = if (i == state.activeIndex) dotActivePaint else dotInactivePaint
            canvas.drawCircle(startX + i * dotSpacing, cy, dotRadius, paint)
        }
        host.postInvalidateDelayed(16L)
    }

    @JvmStatic
    fun openStackEditor(launcher: Launcher, host: LauncherAppWidgetHostView) {
        val primaryId = host.appWidgetId
        if (primaryId <= 0) return
        AbstractFloatingView.closeAllOpenViews(launcher)
        ComposeBottomSheet.show(
            context = launcher,
            contentPaddings = PaddingValues(bottom = 48.dp),
        ) {
            WidgetStackEditorSheet(
                launcher = launcher,
                host = host,
                primaryId = primaryId,
                onClose = { close(true) },
            )
        }
    }
}

private data class WidgetCandidate(
    val info: AppWidgetProviderInfo,
    val label: String,
    val appLabel: String,
)

@Composable
private fun WidgetStackEditorSheet(
    launcher: Launcher,
    host: LauncherAppWidgetHostView,
    primaryId: Int,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val awm = remember(context) { AppWidgetManager.getInstance(context) }
    val widgetHelper = remember(context) { WidgetManagerHelper(context) }

    var extraIds by remember(primaryId) {
        mutableStateOf(ChairliftWidgetStack.getExtraWidgetIds(context, primaryId))
    }
    var pickingWidget by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun commitAddedWidget(widgetId: Int) {
        val updated = (extraIds + widgetId).distinct()
        extraIds = updated
        val prefs = context.applicationContext.getSharedPreferences("chairlift_widget_stacks", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("stack_ids_$primaryId", updated.joinToString(","))
            .putInt("stack_idx_$primaryId", updated.size)
            .apply()
        ChairliftWidgetStack.attach(host)
        pickingWidget = false
        searchQuery = ""
    }

    fun finishAddingWidget(widgetId: Int, info: AppWidgetProviderInfo) {
        val configComponent = info.configure
        val isConfigOptional = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P &&
            (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0
        if (configComponent != null && !isConfigOptional) {
            val configIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                component = configComponent
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            }
            scope.launch {
                val result = runCatching {
                    BlankActivity.startBlankActivityForResult(launcher, configIntent)
                }.getOrNull()
                if (result?.resultCode == Activity.RESULT_OK) {
                    commitAddedWidget(widgetId)
                } else {
                    runCatching { launcher.appWidgetHolder.deleteAppWidgetId(widgetId) }
                }
            }
        } else {
            commitAddedWidget(widgetId)
        }
    }

    fun updateExtras(newExtras: List<Int>) {
        extraIds = newExtras
        val prefs = context.applicationContext.getSharedPreferences("chairlift_widget_stacks", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (newExtras.isEmpty()) {
            editor.remove("stack_ids_$primaryId")
            editor.remove("stack_idx_$primaryId")
        } else {
            editor.putString("stack_ids_$primaryId", newExtras.joinToString(","))
        }
        editor.apply()
        ChairliftWidgetStack.attach(host)
    }

    val candidates = remember(pickingWidget, context) {
        if (!pickingWidget) emptyList()
        else {
            val pm = context.packageManager
            awm.installedProviders.mapNotNull { info ->
                runCatching {
                    val label = info.loadLabel(pm).orEmpty()
                    val appLabel = pm.getApplicationLabel(
                        pm.getApplicationInfo(info.provider.packageName, 0),
                    ).toString()
                    WidgetCandidate(info, label.ifBlank { appLabel }, appLabel)
                }.getOrNull()
            }.sortedWith(compareBy({ it.appLabel.lowercase() }, { it.label.lowercase() }))
        }
    }

    val filteredCandidates = remember(candidates, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) candidates
        else candidates.filter { it.label.lowercase().contains(q) || it.appLabel.lowercase().contains(q) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (pickingWidget) "Add widget to stack" else "Widget Stack",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    if (pickingWidget) pickingWidget = false else onClose()
                },
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Close")
            }
        }

        if (!pickingWidget) {
            Text(
                text = "Swipe horizontally on this widget to switch between stacked widgets.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))

            val allIds = listOf(primaryId) + extraIds
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
            ) {
                items(allIds.size) { index ->
                    val wid = allIds[index]
                    val info = remember(wid) { awm.getAppWidgetInfo(wid) }
                    val pm = context.packageManager
                    val label = remember(info) {
                        info?.loadLabel(pm)?.takeIf { it.isNotBlank() } ?: "Widget #$wid"
                    }
                    val appLabel = remember(info) {
                        info?.provider?.packageName?.let { pkg ->
                            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
                        }.orEmpty()
                    }
                    val iconBmp = remember(info) {
                        info?.provider?.packageName?.let { pkg ->
                            runCatching { pm.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            if (iconBmp != null) {
                                Image(
                                    bitmap = iconBmp,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                            } else {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    Icon(Icons.Rounded.Widgets, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (index == 0) "$appLabel • Primary" else appLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (index > 0) {
                                val extraIdx = index - 1
                                if (extraIdx > 0) {
                                    IconButton(
                                        onClick = {
                                            val list = extraIds.toMutableList()
                                            val item = list.removeAt(extraIdx)
                                            list.add(extraIdx - 1, item)
                                            updateExtras(list)
                                        },
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                                    }
                                }
                                if (extraIdx < extraIds.lastIndex) {
                                    IconButton(
                                        onClick = {
                                            val list = extraIds.toMutableList()
                                            val item = list.removeAt(extraIdx)
                                            list.add(extraIdx + 1, item)
                                            updateExtras(list)
                                        },
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val list = extraIds.toMutableList()
                                        list.removeAt(extraIdx)
                                        runCatching { launcher.appWidgetHolder.deleteAppWidgetId(wid) }
                                        updateExtras(list)
                                    },
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = { pickingWidget = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Add widget to stack")
            }
        } else {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search widgets...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
            ) {
                items(filteredCandidates, key = { it.info.provider.flattenToString() }) { candidate ->
                    val pm = context.packageManager
                    val iconBmp = remember(candidate.info.provider.packageName) {
                        runCatching {
                            pm.getApplicationIcon(candidate.info.provider.packageName)
                                .toBitmap(96, 96)
                                .asImageBitmap()
                        }.getOrNull()
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val newId = launcher.appWidgetHolder.allocateAppWidgetId()
                                val bound = widgetHelper.bindAppWidgetIdIfAllowed(newId, candidate.info, null)
                                if (bound) {
                                    finishAddingWidget(newId, candidate.info)
                                } else {
                                    val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, newId)
                                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, candidate.info.provider)
                                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, candidate.info.profile)
                                    }
                                    scope.launch {
                                        val result = runCatching {
                                            BlankActivity.startBlankActivityForResult(launcher, intent)
                                        }.getOrNull()
                                        if (result?.resultCode == Activity.RESULT_OK) {
                                            finishAddingWidget(newId, candidate.info)
                                        } else {
                                            runCatching { launcher.appWidgetHolder.deleteAppWidgetId(newId) }
                                            if (result == null) {
                                                Toast.makeText(context, "Could not bind widget", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                            },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            if (iconBmp != null) {
                                Image(
                                    bitmap = iconBmp,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = candidate.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = candidate.appLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
}
