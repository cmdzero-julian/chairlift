package app.lawnchair.chairlift

import android.app.Dialog
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences.PreferenceManager
import com.android.launcher3.LauncherState
import com.android.launcher3.util.TouchController
import kotlin.math.abs

/**
 * Intercepts a left-swipe past the far-right home screen page and opens the
 * blurred frosted-glass Chairlift App Library dialog.
 */
class ChairliftAppLibraryTouchController(
    private val launcher: LawnchairLauncher,
) : TouchController {

    private val prefs = PreferenceManager.getInstance(launcher)
    private val touchSlop = ViewConfiguration.get(launcher).scaledTouchSlop

    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var activeDialog: Dialog? = null

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!prefs.chairliftAppLibraryEnabled.get()) return false
        if (!launcher.isInState(LauncherState.NORMAL)) return false
        if (activeDialog?.isShowing == true) return false

        val workspace = launcher.workspace ?: return false
        val onLastPage = workspace.currentPage + workspace.panelCount >= workspace.pageCount
        if (!onLastPage) {
            tracking = false
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                tracking = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (dx < -touchSlop * 2 && abs(dx) > abs(dy) * 1.5f) {
                    tracking = false
                    showAppLibrary()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
            }
        }
        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean = true

    private fun showAppLibrary() {
        val apps = launcher.appsView.appsStore.apps.toList()
        val isUnfolded = launcher.deviceProfile.deviceProperties.isTablet
        val style = ChairliftAppLibraryStyle(
            cornerRadiusDp = prefs.chairliftAppLibraryCornerRadius.get(),
            opacityPercent = prefs.chairliftAppLibraryOpacity.get(),
            topPaddingDp = prefs.chairliftAppLibraryTopPadding.get(),
            columnsFolded = prefs.chairliftAppLibraryColumnsFolded.get(),
            columnsUnfolded = prefs.chairliftAppLibraryColumnsUnfolded.get(),
            isUnfolded = isUnfolded,
        )

        val dialog = Dialog(launcher, android.R.style.Theme_Translucent_NoTitleBar)
        val composeView = ComposeView(launcher).apply {
            setViewTreeLifecycleOwner(launcher)
            setViewTreeViewModelStoreOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                ChairliftAppLibrary(
                    apps = apps,
                    style = style,
                    onLaunchApp = { app ->
                        dialog.dismiss()
                        app.intent?.let { runCatching { launcher.startActivity(it) } }
                    },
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
            setBackgroundDrawable(ColorDrawable(AndroidColor.argb(90, 12, 12, 14)))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                setBackgroundBlurRadius(60)
            }
        }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }
}
