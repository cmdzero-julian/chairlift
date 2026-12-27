package app.lawnchair.chairlift

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import app.lawnchair.preferences.PreferenceManager
import com.hoko.blur.HokoBlur
import kotlin.math.roundToInt
import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Build
import android.view.ViewGroup
import android.widget.ImageView
import java.lang.ref.WeakReference
object ChairliftFolderBlur {
    private var cachedBitmap: Bitmap? = null
    private var cachedWidth: Int = 0
    private var cachedHeight: Int = 0
    private var cachedRadius: Int = -1
    private var lastAttemptTimeMs: Long = 0L
    private var cachedLibraryBitmap: Bitmap? = null
    private var cachedLibraryWidth: Int = 0
    private var cachedLibraryHeight: Int = 0
    private var lastLibraryAttemptTimeMs: Long = 0L
    private var sharedBackdropRef: WeakReference<ImageView>? = null
    
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tempLoc = IntArray(2)
    private val tempSrc = Rect()
    private val tempDst = RectF()
    private val tempPath = Path()

    @JvmStatic
    fun invalidateCache() {
        cachedBitmap = null
        cachedRadius = -1
        cachedLibraryBitmap = null
        cachedLibraryWidth = 0
        cachedLibraryHeight = 0
    }

    @JvmStatic
    fun getBlurRadius(context: Context): Int {
        return runCatching {
            PreferenceManager.getInstance(context).folderBackgroundBlur.get()
        }.getOrDefault(0)
    }

    private fun getBlurredWallpaper(
        context: Context,
        screenW: Int,
        screenH: Int,
        radius: Int,
    ): Bitmap? {
        if (screenW <= 0 || screenH <= 0 || radius <= 0) return null
        val existing = cachedBitmap
        if (existing != null && !existing.isRecycled &&
            cachedWidth == screenW && cachedHeight == screenH && cachedRadius == radius
        ) {
            return existing
        }
        val now = System.currentTimeMillis()
        if (existing == null && cachedRadius == radius && now - lastAttemptTimeMs < 3000L) {
            return null
        }
        lastAttemptTimeMs = now
        cachedWidth = screenW
        cachedHeight = screenH
        cachedRadius = radius

        val wallpaperDrawable = runCatching {
            WallpaperManager.getInstance(context).drawable
        }.getOrNull() ?: return null

        val targetW = (screenW / 2).coerceAtLeast(1)
        val targetH = (screenH / 2).coerceAtLeast(1)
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
            HokoBlur.with(context)
                .forceCopy(true)
                .scheme(HokoBlur.SCHEME_NATIVE)
                .sampleFactor(2f)
                .radius(r)
                .blur(base)
        }.getOrElse {
            runCatching {
                HokoBlur.with(context)
                    .forceCopy(true)
                    .scheme(HokoBlur.SCHEME_JAVA)
                    .sampleFactor(2f)
                    .radius(r)
                    .blur(base)
            }.getOrNull()
        }
        if (blurred != null && blurred !== base) {
            base.recycle()
        }
        cachedBitmap = blurred
        return blurred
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
        val blurred = getBlurredWallpaper(hostView.context, screenW, screenH, radius) ?: return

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
    fun getAppLibraryBlurredWallpaper(
        context: Context,
        screenW: Int,
        screenH: Int,
    ): Bitmap? {
        if (screenW <= 0 || screenH <= 0) return null
        val existing = cachedLibraryBitmap
        if (existing != null && !existing.isRecycled &&
            cachedLibraryWidth == screenW && cachedLibraryHeight == screenH
        ) {
            return existing
        }
        val now = System.currentTimeMillis()
        if (existing == null && cachedLibraryWidth == screenW && cachedLibraryHeight == screenH &&
            now - lastLibraryAttemptTimeMs < 3000L
        ) {
            return null
        }
        lastLibraryAttemptTimeMs = now
        cachedLibraryWidth = screenW
        cachedLibraryHeight = screenH

        val wallpaperDrawable = runCatching {
            WallpaperManager.getInstance(context).drawable
        }.getOrNull() ?: return null

        val targetW = (screenW / 3).coerceAtLeast(1)
        val targetH = (screenH / 3).coerceAtLeast(1)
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

        val blurred = runCatching {
            HokoBlur.with(context)
                .forceCopy(true)
                .scheme(HokoBlur.SCHEME_NATIVE)
                .sampleFactor(4f)
                .radius(25)
                .blur(base)
        }.getOrElse {
            runCatching {
                HokoBlur.with(context)
                    .forceCopy(true)
                    .scheme(HokoBlur.SCHEME_JAVA)
                    .sampleFactor(4f)
                    .radius(25)
                    .blur(base)
            }.getOrNull()
        }
        if (blurred != null && blurred !== base) {
            base.recycle()
        }
        cachedLibraryBitmap = blurred
        return blurred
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
