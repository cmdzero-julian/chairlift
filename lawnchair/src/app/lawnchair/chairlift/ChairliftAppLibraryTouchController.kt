package app.lawnchair.chairlift

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Color as AndroidColor
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Build
import android.widget.ImageView
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences.PreferenceManager
import com.android.launcher3.LauncherState
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.util.TouchController
import java.lang.ref.WeakReference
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
        private var isOpenFlag: Boolean = false

        @Volatile
        private var panelViewRef: WeakReference<View>? = null
        @Volatile private var activeController: WeakReference<ChairliftAppLibraryTouchController>? = null
        @Volatile private var backdropViewRef: WeakReference<ImageView>? = null
       fun forceClose(launcher: LawnchairLauncher) {
            val active = activeController?.get()
            if (active != null && active.launcher !== launcher) return
            backdropViewRef?.get()?.let { bg ->
                if (bg.context === launcher) {
                    bg.alpha = 0f
                    bg.visibility = View.GONE
                    (bg.parent as? ViewGroup)?.removeView(bg)
                    launcher.dragLayer?.removeView(bg)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { launcher.window?.setBackgroundBlurRadius(0) }
            }
            active?.resetToClosed()
            panelViewRef?.get()?.let { panel ->
                if (panel.context === launcher) {
                    panel.visibility = View.GONE
                    panel.isClickable = false
                    panel.isFocusable = false
                    (panel.parent as? ViewGroup)?.removeView(panel)
                    launcher.dragLayer?.removeView(panel)
                }
            }
            isOpenFlag = false
            launcher.workspace?.visibility = View.VISIBLE
            launcher.workspace?.translationX = 0f
            launcher.hotseat?.visibility = View.VISIBLE
            launcher.hotseat?.translationX = 0f
        }

        fun onLauncherDestroyed(launcher: LawnchairLauncher) {
            val active = activeController?.get()
            if (active != null && active.launcher === launcher) {
                active.dispose()
                activeController = null
                isOpenFlag = false
            }
            backdropViewRef?.get()?.let { bg ->
                if (bg.context === launcher) {
                    bg.alpha = 0f
                    bg.visibility = View.GONE
                    (bg.parent as? ViewGroup)?.removeView(bg)
                    backdropViewRef = null
                }
            }
            panelViewRef?.get()?.let { panel ->
                if (panel.context === launcher) {
                    panel.visibility = View.GONE
                    (panel.parent as? ViewGroup)?.removeView(panel)
                    panelViewRef = null
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { launcher.window?.setBackgroundBlurRadius(0) }
            }
        }
 
        var isAppLibraryOpen: Boolean
            get() = isOpenFlag && panelViewRef?.get()?.visibility == View.VISIBLE
            set(value) {
                isOpenFlag = value
            }

        fun closeAnimated(launcher: LawnchairLauncher): Boolean {
            if (!isAppLibraryOpen) return false
            val active = activeController?.get()
            if (active != null && active.launcher === launcher) {
                active.animatePanel(open = false)
                return true
            }
            forceClose(launcher)
            return true
        }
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
    private var activeSpring: SpringAnimation? = null
    private var animGen: Int = 0

    private fun cancelAnim() {
        animGen += 1
        activeSpring?.cancel()
        activeSpring = null
    }

    private var panelContainer: FrameLayout? = null
    private var backdropView: ImageView? = null
    private val appsUpdateListener = com.android.launcher3.allapps.AllAppsStore.OnUpdateListener { 
        launcher.dragLayer?.post { runCatching { refreshData() } }
    }
    private val cachedApps = mutableStateOf<List<AppInfo>>(emptyList())
    private val cachedStyle = mutableStateOf(ChairliftAppLibraryStyle())
    init {
        panelViewRef?.get()?.let { stale ->
            if (stale.context !== launcher) {
                (stale.parent as? ViewGroup)?.removeView(stale)
                panelViewRef = null
                isOpenFlag = false
            }
        }
        backdropViewRef?.get()?.let { stale ->
            if (stale.context !== launcher) {
                (stale.parent as? ViewGroup)?.removeView(stale)
                backdropViewRef = null
            }
        }
        activeController = WeakReference(this)
        runCatching { launcher.appsView?.appsStore?.addUpdateListener(appsUpdateListener) }
    }

    private fun dispose() {
        cancelAnim()
        recycleVelocityTracker()
        runCatching { launcher.appsView?.appsStore?.removeUpdateListener(appsUpdateListener) }
        clearBackdrop()
        panelContainer?.let { panel ->
            panel.visibility = View.GONE
            (panel.parent as? ViewGroup)?.removeView(panel)
        }
        panelContainer = null
        backdropView = null
        isOpen = false
    }
    
    private fun ensurePanel(): FrameLayout {
        listOfNotNull(panelContainer, panelViewRef?.get() as? FrameLayout).distinct().forEach { panel ->
            if (panel.context !== launcher) {
                (panel.parent as? ViewGroup)?.removeView(panel)
                if (panelContainer === panel) panelContainer = null
                if (panelViewRef?.get() === panel) panelViewRef = null
                return@forEach
            }
            panelContainer = panel
            panelViewRef = WeakReference(panel)
            panel.translationY = 0f
            val lp = panel.layoutParams
            if (lp !is com.android.launcher3.views.BaseDragLayer.LayoutParams ||
                lp.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                lp.height != ViewGroup.LayoutParams.MATCH_PARENT
            ) {
                panel.layoutParams = com.android.launcher3.views.BaseDragLayer.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply { ignoreInsets = true }
            }
            if (panel.parent == null) {
                launcher.dragLayer.addView(
                    panel,
                    com.android.launcher3.views.BaseDragLayer.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ).apply { ignoreInsets = true },
                )
            }
            return panel
        }

        refreshData()

        val container = FrameLayout(launcher).apply {
            layoutParams = com.android.launcher3.views.BaseDragLayer.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply { ignoreInsets = true }
            setBackgroundColor(AndroidColor.TRANSPARENT)
            visibility = View.GONE
            isClickable = false
            isFocusable = false
            translationX = screenWidth()
            translationY = 0f
        }

        val composeView = ComposeView(launcher).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(launcher))
            setViewTreeLifecycleOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                ChairliftAppLibrary(
                    apps = cachedApps.value,
                    style = cachedStyle.value,
                    onLaunchApp = { app ->
                        animatePanel(open = false)
                        app.intent?.let { intent ->
                            runCatching { launcher.startActivitySafely(panelContainer, intent, app) }
                        }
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
        launcher.dragLayer.addView(
            container,
            com.android.launcher3.views.BaseDragLayer.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply { ignoreInsets = true },
        )
        panelContainer = container
        panelViewRef = WeakReference(container)
        return container
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun ensureBackdrop(panel: View): ImageView {
        val dm = launcher.resources.displayMetrics
        val blurred = ChairliftFolderBlur.getAppLibraryBlurredWallpaper(launcher, dm.widthPixels, dm.heightPixels)
        val existing = backdropView ?: backdropViewRef?.get()
        val view = if (existing != null && existing.context === launcher) {
            existing
        } else {
            (existing?.parent as? ViewGroup)?.removeView(existing)
            ImageView(launcher).apply {
                layoutParams = com.android.launcher3.views.BaseDragLayer.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply { ignoreInsets = true }
                scaleType = ImageView.ScaleType.CENTER_CROP
                isClickable = false
                isFocusable = false
                alpha = 0f
                visibility = View.GONE
            }
        }
        if (blurred != null && !blurred.isRecycled) {
            view.setImageBitmap(blurred)
            view.colorFilter = PorterDuffColorFilter(AndroidColor.argb(105, 0, 0, 0), PorterDuff.Mode.SRC_OVER)
            view.setBackgroundColor(AndroidColor.TRANSPARENT)
        } else {
            view.setImageDrawable(null)
            view.colorFilter = null
            view.setBackgroundColor(AndroidColor.argb(120, 0, 0, 0))
        }
        val dragLayer = launcher.dragLayer
        val panelIdx = dragLayer.indexOfChild(panel)
        if (view.parent == null) {
            val lp = com.android.launcher3.views.BaseDragLayer.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply { ignoreInsets = true }
            if (panelIdx >= 0) {
                dragLayer.addView(view, panelIdx, lp)
            } else {
                dragLayer.addView(view, lp)
            }
        } else if (panelIdx >= 0 && dragLayer.indexOfChild(view) > panelIdx) {
            dragLayer.removeView(view)
            dragLayer.addView(
                view,
                panelIdx,
                com.android.launcher3.views.BaseDragLayer.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply { ignoreInsets = true },
            )
        }
        backdropView = view
        backdropViewRef = WeakReference(view)
        return view
    }

    private fun clearBackdrop() {
        listOfNotNull(backdropView, backdropViewRef?.get()).distinct().forEach { bg ->
            bg.alpha = 0f
            bg.visibility = View.GONE
            (bg.parent as? ViewGroup)?.removeView(bg)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { launcher.window?.setBackgroundBlurRadius(0) }
        }
    }

    private fun applyDim(panel: View, width: Float) {
        val progress = (1f - panel.translationX / width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        panel.setBackgroundColor(AndroidColor.TRANSPARENT)
        if (progress > 0.005f) {
            val bg = ensureBackdrop(panel)
            bg.visibility = View.VISIBLE
            bg.alpha = progress
        } else {
            backdropView?.let { bg ->
                bg.alpha = 0f
                bg.visibility = View.GONE
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { launcher.window?.setBackgroundBlurRadius((progress * 90f).toInt()) }
        }
        val wsScale = 1f - 0.04f * progress
        launcher.workspace?.let { ws -> ws.scaleX = wsScale; ws.scaleY = wsScale }
        launcher.hotseat?.let { hs -> hs.scaleX = wsScale; hs.scaleY = wsScale }
    }

    private fun resetToClosed() {
        isOpen = false
        isAppLibraryOpen = false
        clearBackdrop()
        listOfNotNull(panelContainer, panelViewRef?.get()).distinct().forEach { panel ->
            cancelAnim()
            panel.visibility = View.GONE
            panel.isClickable = false
            panel.isFocusable = false
            panel.translationX = screenWidth()
            panel.setBackgroundColor(AndroidColor.TRANSPARENT)
            (panel.parent as? ViewGroup)?.removeView(panel)
        }
        launcher.workspace?.let { ws ->
            ws.visibility = View.VISIBLE
            ws.translationX = 0f; ws.scaleX = 1f; ws.scaleY = 1f
        }
        launcher.hotseat?.let { hs ->
            hs.visibility = View.VISIBLE
            hs.translationX = 0f; hs.scaleX = 1f; hs.scaleY = 1f
        }
        tracking = false
        draggingPanel = false
        recycleVelocityTracker()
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
        if (!prefs.chairliftAppLibraryEnabled.get() || !launcher.isInState(LauncherState.NORMAL)) {
            if (isOpen) {
                resetToClosed()
            } else {
                tracking = false
                draggingPanel = false
                recycleVelocityTracker()
            }
            return false
        }
        if (AbstractFloatingView.getTopOpenView(launcher) != null) {
            tracking = false
            draggingPanel = false
            recycleVelocityTracker()
            return false
        }

        val workspace = launcher.workspace ?: run {
            tracking = false
            draggingPanel = false
            recycleVelocityTracker()
            return false
        }
        val onLastPage = workspace.currentPage + workspace.panelCount >= workspace.pageCount

        if (!isOpen && !onLastPage) {
            tracking = false
            draggingPanel = false
            recycleVelocityTracker()
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                tracking = true
                draggingPanel = false
                recycleVelocityTracker()
                if (!isOpen && !ChairliftSpotlightOverlay.isOpen) { resetToClosed(); tracking = true; draggingPanel = false }; velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
                refreshData()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                velocityTracker?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                val shouldIntercept = if (isOpen) {
                    dx > touchSlop && abs(dx) > abs(dy) * 1.1f
                } else {
                    dx < -touchSlop && abs(dx) > abs(dy) * 1.1f
                }
                if (shouldIntercept) {
                    val panel = ensurePanel()
                    cancelAnim()
                    val wasVisible = panel.visibility == View.VISIBLE
                    panel.visibility = View.VISIBLE
                    panel.isClickable = true
                    panel.isFocusable = true
                    if (isOpen) {
                        launcher.workspace?.visibility = View.VISIBLE
                        launcher.hotseat?.visibility = View.VISIBLE
                    }
                    val liveWidth = screenWidth()
                    startTranslationX = if (wasVisible) {
                        panel.translationX.coerceIn(0f, liveWidth)
                    } else {
                        liveWidth
                    }
                    draggingPanel = true
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                recycleVelocityTracker()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
                draggingPanel = false
                recycleVelocityTracker()
            }
        }
        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        if (!draggingPanel) {
            recycleVelocityTracker()
            return false
        }
        val panel = panelContainer ?: run {
            tracking = false
            draggingPanel = false
            recycleVelocityTracker()
            return false
        }
        val width = screenWidth()

        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                val dx = ev.x - downX
                panel.translationX = (startTranslationX + dx).coerceIn(0f, width)
                applyDim(panel, width)
                val offset = panel.translationX - width
                launcher.workspace?.translationX = offset
                launcher.hotseat?.translationX = offset
            }
            MotionEvent.ACTION_POINTER_UP -> {
                recycleVelocityTracker()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                animatePanel(open = false)
                tracking = false
                draggingPanel = false
                recycleVelocityTracker()
            }
            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(ev)
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                val shouldOpen = when {
                    vx < -minFlingVelocity * 3 -> true
                    vx > minFlingVelocity * 3 -> false
                    else -> panel.translationX < width * 0.5f
                }
                animatePanel(open = shouldOpen, velocityX = vx)
                tracking = false
                draggingPanel = false
                recycleVelocityTracker()
            }
        }
        return true
    }

    private fun animatePanel(open: Boolean, velocityX: Float = 0f) {
        val panel = ensurePanel()
        cancelAnim()
        val width = screenWidth()
        val target = if (open) 0f else width
        isOpen = open
        isAppLibraryOpen = open
        panel.visibility = View.VISIBLE
        panel.isClickable = open
        panel.isFocusable = open
        if (!open) {
            launcher.workspace?.visibility = View.VISIBLE
            launcher.hotseat?.visibility = View.VISIBLE
        }
        val gen = animGen
        if (open && panel.parent == null) {
            launcher.dragLayer.addView(panel, com.android.launcher3.views.BaseDragLayer.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { ignoreInsets = true })
        }
        val spring = SpringAnimation(FloatValueHolder(panel.translationX)).apply {
            spring = SpringForce(target).apply {
                stiffness = 440f
                dampingRatio = 0.90f
            }
            setStartVelocity(velocityX.coerceIn(-8000f, 8000f))
            setMinimumVisibleChange(1f)
            addUpdateListener { _, value, _ ->
                if (gen == animGen) {
                    panel.translationX = value
                    val liveWidth = screenWidth()
                    applyDim(panel, liveWidth)
                    val offset = value - liveWidth
                    launcher.workspace?.translationX = offset
                    launcher.hotseat?.translationX = offset
                }
            }
            addEndListener { _, _, _, _ ->
                if (gen != animGen) return@addEndListener
                activeSpring = null
                if (!open) {
                    isOpen = false
                    isAppLibraryOpen = false
                    clearBackdrop()
                    panel.visibility = View.GONE
                    panel.isClickable = false
                    panel.isFocusable = false
                    panel.translationX = screenWidth()
            panel.setBackgroundColor(AndroidColor.TRANSPARENT)
                    (panel.parent as? ViewGroup)?.removeView(panel)
                    launcher.workspace?.let { ws ->
                        ws.visibility = View.VISIBLE
                        ws.translationX = 0f; ws.scaleX = 1f; ws.scaleY = 1f
                    }
                    launcher.hotseat?.let { hs ->
                        hs.visibility = View.VISIBLE
                        hs.translationX = 0f; hs.scaleX = 1f; hs.scaleY = 1f
                    }
                } else {
                    panel.translationX = 0f
                    launcher.workspace?.visibility = View.INVISIBLE
                    launcher.hotseat?.visibility = View.INVISIBLE
                }
            }
        }
        activeSpring = spring
        spring.start()
    }
}
