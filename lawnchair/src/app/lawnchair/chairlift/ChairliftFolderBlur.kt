package app.lawnchair.chairlift

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import app.lawnchair.preferences.PreferenceManager
import com.hoko.blur.HokoBlur
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

object ChairliftFolderBlur {
    private data class BlurSnapshot(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val radius: Int,
    )

    private val blurExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var folderSnapshot: BlurSnapshot? = null
    private val folderBuildInFlight = AtomicBoolean(false)
    @Volatile
    private var lastFolderFailureMs: Long = 0L

    @Volatile
    private var librarySnapshot: BlurSnapshot? = null
    private val libraryBuildInFlight = AtomicBoolean(false)
    @Volatile
    private var lastLibraryFailureMs: Long = 0L

    private var sharedBackdropRef: WeakReference<ImageView>? = null

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tempLoc = IntArray(2)
    private val tempSrc = Rect()
    private val tempDst = RectF()
    private val tempPath = Path()

    private const val FAILURE_BACKOFF_MS = 30_000L

    @JvmStatic
    fun invalidateCache() {
        folderSnapshot = null
        librarySnapshot = null
        lastFolderFailureMs = 0L
        lastLibraryFailureMs = 0L
    }

    @JvmStatic
    fun getBlurRadius(context: Context): Int {
        return runCatching {
            PreferenceManager.getInstance(context).folderBackgroundBlur.get()
        }.getOrDefault(0)
    }

    private fun buildBlurredBitmap(
        appContext: Context,
        screenW: Int,
        screenH: Int,
        downscale: Int,
        sampleFactor: Float,
        radius: Int,
    ): Bitmap? {
        val wallpaperDrawable = runCatching {
            WallpaperManager.getInstance(appContext).drawable
        }.getOrNull() ?: return null

        val targetW = (screenW / downscale).coerceAtLeast(1)
        val targetH = (screenH / downscale).coerceAtLeast(1)
        val base = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val c = Canvas(base)

        val dw = wallpaperDrawable.intrinsicWidth
        val dh = wallpaperDrawable.intrinsicHeight
        if (dw > 0 && dh > 0) {
            val scale = maxOf(targetW.toFloat() / dw, targetH.toFloat() / dh)
            val scaledW = (dw * scale).roundToInt()
            val scaledH = (dh * scale).roundToInt()
            val left = (targetW - scaledW) / 2
            val top = (targetH - scaledH) / 2
            wallpaperDrawable.setBounds(left, top, left + scaledW, top + scaledH)
        } else {
            wallpaperDrawable.setBounds(0, 0, targetW, targetH)
        }
        wallpaperDrawable.draw(c)

        val r = radius.coerceIn(1, 25)
        val blurred = runCatching {
            HokoBlur.with(appContext)
                .forceCopy(true)
                .scheme(HokoBlur.SCHEME_NATIVE)
                .sampleFactor(sampleFactor)
                .radius(r)
                .blur(base)
        }.getOrElse {
            runCatching {
                HokoBlur.with(appContext)
                    .forceCopy(true)
                    .scheme(HokoBlur.SCHEME_JAVA)
                    .sampleFactor(sampleFactor)
                    .radius(r)
                    .blur(base)
            }.getOrNull()
        }
        if (blurred != null && blurred !== base) {
            base.recycle()
        } else if (blurred == null) {
            base.recycle()
        }
        return blurred
    }

    private fun getBlurredWallpaper(
        context: Context,
        screenW: Int,
        screenH: Int,
        radius: Int,
        hostViewToInvalidate: View? = null,
    ): Bitmap? {
        if (screenW <= 0 || screenH <= 0 || radius <= 0) return null
        val snap = folderSnapshot
        if (snap != null && !snap.bitmap.isRecycled &&
            snap.width == screenW && snap.height == screenH && snap.radius == radius
        ) {
            return snap.bitmap
        }
        val now = System.currentTimeMillis()
        if (now - lastFolderFailureMs < FAILURE_BACKOFF_MS) {
            return snap?.bitmap?.takeIf { !it.isRecycled }
        }
        if (folderBuildInFlight.compareAndSet(false, true)) {
            val appCtx = context.applicationContext
            val viewRef = hostViewToInvalidate?.let { WeakReference(it) }
            blurExecutor.execute {
                try {
                    val bmp = buildBlurredBitmap(appCtx, screenW, screenH, downscale = 2, sampleFactor = 2f, radius = radius)
                    if (bmp != null && !bmp.isRecycled) {
                        folderSnapshot = BlurSnapshot(bmp, screenW, screenH, radius)
                        lastFolderFailureMs = 0L
                        mainHandler.post {
                            viewRef?.get()?.invalidate()
                        }
                    } else {
                        lastFolderFailureMs = System.currentTimeMillis()
                    }
                } catch (_: Throwable) {
                    lastFolderFailureMs = System.currentTimeMillis()
                } finally {
                    folderBuildInFlight.set(false)
                }
            }
        }
        return snap?.bitmap?.takeIf { !it.isRecycled }
    }

    @JvmStatic
    fun drawBlurredBackdrop(
        canvas: Canvas,
        hostView: View,
        clipPath: Path,
        localLeft: Float,
        localTop: Float,
        localRight: Float,
        localBottom: Float,
    ) {
        val radius = getBlurRadius(hostView.context)
        if (radius <= 0) return
        val dm = hostView.resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels
        val blurred = getBlurredWallpaper(hostView.context, screenW, screenH, radius, hostView) ?: return

        hostView.getLocationOnScreen(tempLoc)
        val scaleX = blurred.width.toFloat() / screenW.toFloat()
        val scaleY = blurred.height.toFloat() / screenH.toFloat()

        val sx1 = ((tempLoc[0] + localLeft) * scaleX).roundToInt().coerceIn(0, blurred.width)
        val sy1 = ((tempLoc[1] + localTop) * scaleY).roundToInt().coerceIn(0, blurred.height)
        val sx2 = ((tempLoc[0] + localRight) * scaleX).roundToInt().coerceIn(sx1, blurred.width)
        val sy2 = ((tempLoc[1] + localBottom) * scaleY).roundToInt().coerceIn(sy1, blurred.height)
        if (sx2 <= sx1 || sy2 <= sy1) return

        tempSrc.set(sx1, sy1, sx2, sy2)
        tempDst.set(localLeft, localTop, localRight, localBottom)

        val saveCount = canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawBitmap(blurred, tempSrc, tempDst, bitmapPaint)
        canvas.restoreToCount(saveCount)
    }

    @JvmStatic
    fun drawBlurredRoundedBackdrop(
        canvas: Canvas,
        hostView: View,
        cornerRadius: Float,
    ) {
        val w = hostView.width.toFloat()
        val h = hostView.height.toFloat()
        if (w <= 0f || h <= 0f) return
        tempPath.reset()
        tempPath.addRoundRect(0f, 0f, w, h, cornerRadius, cornerRadius, Path.Direction.CW)
        drawBlurredBackdrop(canvas, hostView, tempPath, 0f, 0f, w, h)
    }

    @JvmStatic
    fun drawBlurredRoundedRectWithRadius(
        canvas: Canvas,
        hostView: View,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        cornerRadius: Float,
        radius: Int,
    ) {
        if (radius <= 0 || right <= left || bottom <= top) return
        val dm = hostView.resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels
        val blurred = getBlurredWallpaper(hostView.context, screenW, screenH, radius, hostView) ?: return

        hostView.getLocationOnScreen(tempLoc)
        val scaleX = blurred.width.toFloat() / screenW.toFloat()
        val scaleY = blurred.height.toFloat() / screenH.toFloat()

        val sx1 = ((tempLoc[0] + left) * scaleX).roundToInt().coerceIn(0, blurred.width)
        val sy1 = ((tempLoc[1] + top) * scaleY).roundToInt().coerceIn(0, blurred.height)
        val sx2 = ((tempLoc[0] + right) * scaleX).roundToInt().coerceIn(sx1, blurred.width)
        val sy2 = ((tempLoc[1] + bottom) * scaleY).roundToInt().coerceIn(sy1, blurred.height)
        if (sx2 <= sx1 || sy2 <= sy1) return

        tempSrc.set(sx1, sy1, sx2, sy2)
        tempDst.set(left, top, right, bottom)
        tempPath.reset()
        tempPath.addRoundRect(left, top, right, bottom, cornerRadius, cornerRadius, Path.Direction.CW)

        val saveCount = canvas.save()
        canvas.clipPath(tempPath)
        canvas.drawBitmap(blurred, tempSrc, tempDst, bitmapPaint)
        canvas.restoreToCount(saveCount)
    }

    @JvmStatic
    fun getAppLibraryBlurredWallpaper(
        context: Context,
        screenW: Int,
        screenH: Int,
    ): Bitmap? {
        if (screenW <= 0 || screenH <= 0) return null
        val snap = librarySnapshot
        if (snap != null && !snap.bitmap.isRecycled &&
            snap.width == screenW && snap.height == screenH
        ) {
            return snap.bitmap
        }
        val now = System.currentTimeMillis()
        if (now - lastLibraryFailureMs < FAILURE_BACKOFF_MS) {
            return snap?.bitmap?.takeIf { !it.isRecycled }
        }
        if (libraryBuildInFlight.compareAndSet(false, true)) {
            val appCtx = context.applicationContext
            blurExecutor.execute {
                try {
                    val bmp = buildBlurredBitmap(appCtx, screenW, screenH, downscale = 3, sampleFactor = 4f, radius = 25)
                    if (bmp != null && !bmp.isRecycled) {
                        librarySnapshot = BlurSnapshot(bmp, screenW, screenH, 25)
                        lastLibraryFailureMs = 0L
                        mainHandler.post {
                            sharedBackdropRef?.get()?.let { bg ->
                                if (bg.visibility == View.VISIBLE && !bmp.isRecycled) {
                                    bg.setImageBitmap(bmp)
                                    bg.colorFilter = PorterDuffColorFilter(AndroidColor.argb(105, 0, 0, 0), PorterDuff.Mode.SRC_OVER)
                                    bg.setBackgroundColor(AndroidColor.TRANSPARENT)
                                }
                            }
                        }
                    } else {
                        lastLibraryFailureMs = System.currentTimeMillis()
                    }
                } catch (_: Throwable) {
                    lastLibraryFailureMs = System.currentTimeMillis()
                } finally {
                    libraryBuildInFlight.set(false)
                }
            }
        }
        return snap?.bitmap?.takeIf { !it.isRecycled }
    }

    private fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return ctx as? Activity
    }

    @JvmStatic
    fun setFullScreenBlur(
        context: Context,
        dragLayer: ViewGroup?,
        targetView: View?,
        progress: Float,
    ) {
        val p = progress.coerceIn(0f, 1f)
        val activity = findActivity(context)
        if (dragLayer != null) {
            if (p > 0.005f) {
                val dm = context.resources.displayMetrics
                val blurred = getAppLibraryBlurredWallpaper(context, dm.widthPixels, dm.heightPixels)
                val existing = sharedBackdropRef?.get()
                val view = if (existing != null && existing.context === dragLayer.context) {
                    existing
                } else {
                    (existing?.parent as? ViewGroup)?.removeView(existing)
                    ImageView(dragLayer.context).apply {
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
                val lp = com.android.launcher3.views.BaseDragLayer.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply { ignoreInsets = true }
                val targetIdx = if (targetView != null) dragLayer.indexOfChild(targetView) else -1
                if (view.parent == null) {
                    if (targetIdx >= 0) dragLayer.addView(view, targetIdx, lp) else dragLayer.addView(view, lp)
                } else if (view.parent !== dragLayer) {
                    (view.parent as? ViewGroup)?.removeView(view)
                    if (targetIdx >= 0) dragLayer.addView(view, targetIdx, lp) else dragLayer.addView(view, lp)
                } else if (targetIdx >= 0 && dragLayer.indexOfChild(view) > targetIdx) {
                    dragLayer.removeView(view)
                    dragLayer.addView(view, targetIdx, lp)
                }
                view.visibility = View.VISIBLE
                view.alpha = p
                sharedBackdropRef = WeakReference(view)
            } else {
                sharedBackdropRef?.get()?.let { bg ->
                    bg.alpha = 0f
                    bg.visibility = View.GONE
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { activity?.window?.setBackgroundBlurRadius((p * 90f).toInt()) }
        }
    }

    @JvmStatic
    fun clearFullScreenBlur(context: Context, dragLayer: ViewGroup?) {
        sharedBackdropRef?.get()?.let { bg ->
            if (dragLayer == null || bg.parent === dragLayer || bg.context === dragLayer.context) {
                bg.alpha = 0f
                bg.visibility = View.GONE
                (bg.parent as? ViewGroup)?.removeView(bg)
                dragLayer?.removeView(bg)
                sharedBackdropRef = null
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { findActivity(context)?.window?.setBackgroundBlurRadius(0) }
        }
    }

    @JvmStatic
    fun resetForLauncher(activity: Activity) {
        sharedBackdropRef?.get()?.let { bg ->
            if (bg.context === activity) {
                bg.alpha = 0f
                bg.visibility = View.GONE
                (bg.parent as? ViewGroup)?.removeView(bg)
                sharedBackdropRef = null
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { activity.window?.setBackgroundBlurRadius(0) }
        }
        invalidateCache()
    }
}
