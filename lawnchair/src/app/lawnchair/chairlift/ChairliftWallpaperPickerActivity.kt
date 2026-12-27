package app.lawnchair.chairlift

import android.app.Activity
import android.app.WallpaperManager
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Bridges Google Photos image selection straight into Samsung One UI's native
 * Wallpaper & Style cropper so Galaxy Z Fold users can pull cloud/local images
 * from Google Photos while keeping Cover/Main x Lock/Home wallpapers separate.
 */
class ChairliftWallpaperPickerActivity : Activity() {

    private var launchedPicker = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launchedPicker = savedInstanceState?.getBoolean(KEY_LAUNCHED, false) ?: false
        if (!launchedPicker) {
            launchedPicker = true
            launchGooglePhotosPicker()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LAUNCHED, launchedPicker)
    }

    @Suppress("DEPRECATION")
    private fun launchGooglePhotosPicker() {
        val candidates = mutableListOf<Intent>()

        // 1. Google Photos direct pick (includes cloud library)
        candidates.add(
            Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
                type = "image/*"
                setPackage(GOOGLE_PHOTOS_PKG)
            },
        )
        candidates.add(
            Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                setPackage(GOOGLE_PHOTOS_PKG)
            },
        )
        // 2. Android Photo Picker (Android 13+, supports Google Photos cloud provider)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            candidates.add(
                Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                    type = "image/*"
                },
            )
        }
        // 3. Generic image picker fallback
        candidates.add(
            Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            },
        )

        for (intent in candidates) {
            try {
                if (intent.resolveActivity(packageManager) != null) {
                    startActivityForResult(intent, REQ_PICK_PHOTO)
                    return
                }
            } catch (_: Throwable) {
            }
        }

        Toast.makeText(this, "No photo picker available", Toast.LENGTH_SHORT).show()
        finish()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_PHOTO) {
            finish()
            return
        }
        val pickedUri = data?.data
        if (resultCode != RESULT_OK || pickedUri == null) {
            finish()
            return
        }

        executor.execute {
            val localUri = copyToLocalCacheUri(pickedUri)
            runOnUiThread {
                if (localUri == null) {
                    Toast.makeText(this, "Could not load selected photo", Toast.LENGTH_SHORT).show()
                    finish()
                    return@runOnUiThread
                }
                ChairliftFolderBlur.invalidateCache()
                launchSamsungWallpaperCropper(localUri)
                finish()
            }
        }
    }

    private fun copyToLocalCacheUri(sourceUri: Uri): Uri? {
        return try {
            val dir = File(cacheDir, "wallpapers").apply { mkdirs() }
            // Keep cache tidy by removing older temporary wallpaper picks
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith("chairlift_wall_")) {
                    file.delete()
                }
            }
            val outFile = File(dir, "chairlift_wall_${System.currentTimeMillis()}.jpg")
            contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            if (outFile.length() <= 0L) return null
            FileProvider.getUriForFile(this, "${packageName}.fileprovider", outFile)
        } catch (_: Throwable) {
            null
        }
    }

    private fun launchSamsungWallpaperCropper(contentUri: Uri) {
        val actions = listOf(
            WallpaperManager.ACTION_CROP_AND_SET_WALLPAPER,
            Intent.ACTION_ATTACH_DATA,
        )

        // First pass: explicitly target Samsung's native Wallpaper & Style / system cropper
        // so Google Photos does not intercept and overwrite both Fold displays.
        for (action in actions) {
            val baseIntent = buildCropIntent(action, contentUri)
            val resolved = packageManager.queryIntentActivities(baseIntent, 0)
            val samsungMatch = resolved.firstOrNull {
                it.activityInfo.packageName == SAMSUNG_DRESSROOM_PKG
            } ?: resolved.firstOrNull {
                val pkg = it.activityInfo.packageName
                pkg.startsWith("com.samsung.") || pkg.startsWith("com.sec.")
            }
            if (samsungMatch != null) {
                val targetPkg = samsungMatch.activityInfo.packageName
                val targetIntent = buildCropIntent(action, contentUri).apply {
                    setClassName(targetPkg, samsungMatch.activityInfo.name)
                }
                if (startWithGrant(targetIntent, targetPkg, contentUri)) return
            }
        }

        // Second pass: system default crop-and-set if it is NOT Google Photos
        try {
            val sysIntent = WallpaperManager.getInstance(this).getCropAndSetWallpaperIntent(contentUri)
            val resolved = sysIntent.resolveActivity(packageManager)
            if (resolved != null && resolved.packageName != GOOGLE_PHOTOS_PKG) {
                sysIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                sysIntent.clipData = ClipData.newRawUri("wallpaper", contentUri)
                if (startWithGrant(sysIntent, resolved.packageName, contentUri)) return
            }
        } catch (_: Throwable) {
        }

        // Last resort: chooser for ACTION_ATTACH_DATA
        try {
            val attach = buildCropIntent(Intent.ACTION_ATTACH_DATA, contentUri)
            startActivity(Intent.createChooser(attach, "Set wallpaper"))
        } catch (_: Throwable) {
            Toast.makeText(this, "Could not open wallpaper editor", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildCropIntent(action: String, contentUri: Uri): Intent {
        return Intent(action).apply {
            setDataAndType(contentUri, "image/*")
            putExtra("mimeType", "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newRawUri("wallpaper", contentUri)
        }
    }

    private fun startWithGrant(intent: Intent, targetPkg: String, contentUri: Uri): Boolean {
        return try {
            grantUriPermission(targetPkg, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val REQ_PICK_PHOTO = 9411
        private const val KEY_LAUNCHED = "chairlift_launched_picker"
        private const val GOOGLE_PHOTOS_PKG = "com.google.android.apps.photos"
        private const val SAMSUNG_DRESSROOM_PKG = "com.samsung.android.app.dressroom"
        private val executor = Executors.newSingleThreadExecutor()
    }
}
