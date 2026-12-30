package app.lawnchair.chairlift

import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import androidx.lifecycle.lifecycleScope
import app.lawnchair.LawnchairLauncher
import app.lawnchair.gestures.config.GestureHandlerConfig
import app.lawnchair.preferences2.PreferenceManager2
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.LauncherState
import com.android.launcher3.util.TouchController
import kotlin.math.abs
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class ChairliftSpotlightTouchController(
    private val launcher: LawnchairLauncher,
) : TouchController {

    private val touchSlop: Float = ViewConfiguration.get(launcher).scaledTouchSlop.toFloat()

    private var velocityTracker: VelocityTracker? = null
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var intercepting: Boolean = false
    private var draggingToOpen: Boolean = false
    private var draggingToClose: Boolean = false
    private var spotlightSwipeEnabled: Boolean = true

    init {
        launcher.lifecycleScope.launch {
            PreferenceManager2.getInstance(launcher).swipeDownGestureHandler.get()
                .onEach { spotlightSwipeEnabled = it is GestureHandlerConfig.OpenAppSearch }
                .launchIn(this)
        }
    }

    private fun travelPx(): Float = (launcher.resources.displayMetrics.density * 220f).coerceAtLeast(300f)

    private val statusBarHeightPx: Int
        get() {
            val resId = launcher.resources.getIdentifier("status_bar_height", "dimen", "android")
            return if (resId > 0) launcher.resources.getDimensionPixelSize(resId) else 0
        }

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            resetTracking()
            return false
        }

        if (ev.actionMasked == MotionEvent.ACTION_POINTER_UP) {
            resetTracking()
            return false
        }

        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            // Safeguard: if open state disagrees with actual launcher state, hide cleanly
            if (ChairliftSpotlightOverlay.isOpen && !launcher.isInState(LauncherState.NORMAL)) {
                ChairliftSpotlightOverlay.hide()
            }; if (!ChairliftSpotlightOverlay.isOpen && !ChairliftAppLibraryTouchController.isAppLibraryOpen) { resetTracking(); launcher.workspace?.visibility = android.view.View.VISIBLE; launcher.workspace?.translationX = 0f; launcher.hotseat?.visibility = android.view.View.VISIBLE; launcher.hotseat?.translationX = 0f }
        }

        if (ChairliftSpotlightOverlay.isOpen && ev.actionMasked == MotionEvent.ACTION_DOWN) {
            resetTracking()
            if (ChairliftSpotlightOverlay.isInsideResults(ev.x, ev.y)) return false
            downX = ev.x
            downY = ev.y
            velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetTracking()
                downX = ev.x
                downY = ev.y

                if (!ChairliftSpotlightOverlay.isOpen) {
                    if (!spotlightSwipeEnabled) return false
                    if (ev.y < statusBarHeightPx) return false
                    if (ChairliftAppLibraryTouchController.isAppLibraryOpen) return false
                    if (AbstractFloatingView.getTopOpenView(launcher) != null) return false
                    if (!launcher.isInState(LauncherState.NORMAL)) return false
                }

                velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                val tracker = velocityTracker ?: return false
                tracker.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                val travel = travelPx()

                if (!ChairliftSpotlightOverlay.isOpen) {
                    // Strict downward angle gate (~26° cone around straight down)
                    if (dy > touchSlop * 2f && dy > abs(dx) * 2.0f) {
                        intercepting = true
                        draggingToOpen = true
                        draggingToClose = false
                        ChairliftSpotlightOverlay.prepareForDrag(launcher)
                        ChairliftSpotlightOverlay.setDragTranslationY(
                            (-travel + dy).coerceIn(-travel, 0f),
                        )
                        return true
                    }
                } else {
                    // When open, intercept upward swipes directly to drag Spotlight shut 1:1
                    if (dy < -touchSlop * 1.5f && abs(dy) > abs(dx) * 1.2f) {
                        intercepting = true
                        draggingToOpen = false
                        draggingToClose = true
                        ChairliftSpotlightOverlay.setDragTranslationY(
                            dy.coerceIn(-travel, 0f),
                        )
                        return true
                    }
                }
                return false
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                resetTracking()
                return false
            }
        }
        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        if (!intercepting) return false
        velocityTracker?.addMovement(ev)
        val dy = ev.y - downY
        val travel = travelPx()

        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_UP -> {
               return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (draggingToOpen) {
                    val translationY = (-travel + dy).coerceIn(-travel, 0f)
                    ChairliftSpotlightOverlay.setDragTranslationY(translationY)
                } else if (draggingToClose) {
                    val translationY = dy.coerceIn(-travel, 0f)
                    ChairliftSpotlightOverlay.setDragTranslationY(translationY)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val velocityY = velocityTracker?.let {
                    it.computeCurrentVelocity(1000)
                    it.yVelocity
                } ?: 0f

                if (draggingToOpen) {
                    val shouldOpen = ev.actionMasked != MotionEvent.ACTION_CANCEL &&
                        (velocityY > 900f || dy > travel * 0.35f)
                    ChairliftSpotlightOverlay.finishDrag(open = shouldOpen, velocityY = velocityY)
                } else if (draggingToClose) {
                    val shouldClose = ev.actionMasked != MotionEvent.ACTION_CANCEL &&
                        (velocityY < -700f || dy < -travel * 0.25f)
                    ChairliftSpotlightOverlay.finishDrag(open = !shouldClose, velocityY = velocityY)
                }

                resetTracking()
                return true
            }
        }
        return true
    }

    private fun resetTracking() {
        intercepting = false
        draggingToOpen = false
        draggingToClose = false
        downX = 0f
        downY = 0f
        velocityTracker?.recycle()
        velocityTracker = null
    }
}
