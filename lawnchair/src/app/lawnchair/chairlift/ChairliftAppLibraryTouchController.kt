package app.lawnchair.chairlift

import android.graphics.Color as AndroidColor
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences.PreferenceManager
import com.android.launcher3.LauncherState
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.util.TouchController
import kotlin.math.abs

/**
 * Hosts ChairliftAppLibrary as a pre-warmed right-edge page attached directly to launcher.dragLayer.
 * Tracks horizontal finger drags at 120Hz from the last home screen page with zero Dialog lag.
 */
class ChairliftAppLibraryTouchController(
    private val launcher: LawnchairLauncher,
) : TouchController {

    companion object {
        @Volatile
        var isAppLibraryOpen: Boolean = false
    }

    private val prefs = PreferenceManager.getInstance(launcher)
    private val touchSlop = ViewConfiguration.get(launcher).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(launcher).scaledMinimumFlingVelocity

    private var downX = 0f
    private var downY = 0f
    private var startTranslationX = 0f
    private var tracking = false
    private var draggingPanel = false
    private var isOpen = false
    private var velocityTracker: VelocityTracker? = null

    private var panelContainer: FrameLayout? = null
    private val cachedApps = mutableStateOf<List<AppInfo>>(emptyList())
    private val cachedStyle = mutableStateOf(ChairliftAppLibraryStyle())

    private fun ensurePanel(): FrameLayout {
        panelContainer?.let { return it }

        refreshData()

        val container = FrameLayout(launcher).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(AndroidColor.TRANSPARENT)
            visibility = View.GONE
            translationX = screenWidth()
        }

        val composeView = ComposeView(launcher).apply {
            setViewTreeLifecycleOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                ChairliftAppLibrary(
                    apps = cachedApps.value,
                    style = cachedStyle.value,
                    onLaunchApp = { app ->
                        animatePanel(open = false)
                        app.intent?.let { runCatching { launcher.startActivity(it) } }
                    },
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
        panelContainer = container
        return container
    }

    private fun refreshData() {
        val currentApps = launcher.appsView?.appsStore?.apps?.toList().orEmpty()
        if (currentApps.isNotEmpty()) {
            cachedApps.value = currentApps
        }
        cachedStyle.value = ChairliftAppLibraryStyle(
            cornerRadiusDp = prefs.chairliftAppLibraryCornerRadius.get(),
            opacityPercent = prefs.chairliftAppLibraryOpacity.get(),
            topPaddingDp = prefs.chairliftAppLibraryTopPadding.get(),
            columnsFolded = prefs.chairliftAppLibraryColumnsFolded.get(),
            columnsUnfolded = prefs.chairliftAppLibraryColumnsUnfolded.get(),
            isUnfolded = launcher.deviceProfile.deviceProperties.isTablet,
        )
    }

    private fun screenWidth(): Float = launcher.dragLayer.width.takeIf { it > 0 }?.toFloat()
        ?: launcher.resources.displayMetrics.widthPixels.toFloat()

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!prefs.chairliftAppLibraryEnabled.get()) return false
        if (!launcher.isInState(LauncherState.NORMAL)) return false

        val workspace = launcher.workspace ?: return false
        val onLastPage = workspace.currentPage + workspace.panelCount >= workspace.pageCount

        if (!isOpen && !onLastPage) {
            tracking = false
            draggingPanel = false
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                tracking = true
                draggingPanel = false
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                velocityTracker?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                val shouldIntercept = if (isOpen) {
                    dx > touchSlop * 2 && abs(dx) > abs(dy) * 1.5f
                } else {
                    dx < -touchSlop && abs(dx) > abs(dy) * 1.25f
                }
                if (shouldIntercept) {
                    val panel = ensurePanel()
                    refreshData()
                    panel.animate().cancel()
                    panel.visibility = View.VISIBLE; if (isOpen) { launcher.workspace?.visibility = View.VISIBLE; launcher.hotseat?.visibility = View.VISIBLE }
                    startTranslationX = if (isOpen) 0f else screenWidth()
                    draggingPanel = true
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
                draggingPanel = false
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        if (!draggingPanel) return false
        val panel = panelContainer ?: return false
        val width = screenWidth()

        velocityTracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                panel.translationX = (startTranslationX + dx).coerceIn(0f, width)
                launcher.workspace?.translationX = panel.translationX - width; launcher.hotseat?.translationX = launcher.workspace?.translationX ?: 0f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                val shouldOpen = when {
                    vx < -minFlingVelocity * 3 -> true
                    vx > minFlingVelocity * 3 -> false
                    else -> panel.translationX < width * 0.5f
                }
                animatePanel(open = shouldOpen)
                tracking = false
                draggingPanel = false
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return true
    }

    private fun animatePanel(open: Boolean) {
        val panel = ensurePanel()
        val width = screenWidth()
        val target = if (open) 0f else width
        isOpen = open
        isAppLibraryOpen = open
        panel.visibility = View.VISIBLE; if (!open) { launcher.workspace?.visibility = View.VISIBLE; launcher.hotseat?.visibility = View.VISIBLE }
        panel.animate()
            .translationX(target)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .setUpdateListener {
                launcher.workspace?.translationX = panel.translationX - width; launcher.hotseat?.translationX = launcher.workspace?.translationX ?: 0f
            }
            .withEndAction {
                if (!open) {
                    panel.visibility = View.GONE
                    launcher.workspace?.translationX = 0f; launcher.hotseat?.translationX = 0f
                } else { launcher.workspace?.visibility = View.INVISIBLE; launcher.hotseat?.visibility = View.INVISIBLE }
            }
            .start()
    }
}
