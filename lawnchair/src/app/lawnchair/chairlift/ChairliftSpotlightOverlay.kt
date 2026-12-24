package app.lawnchair.chairlift

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Process
import android.provider.ContactsContract
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences.PreferenceManager
import com.android.launcher3.model.ItemInstallQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * In-launcher pre-warmed top-down Spotlight Search overlay attached directly to launcher.dragLayer.
 * Closes reliably on swipe-up anywhere, Home bar/button, Back key, tap outside, or result launch.
 */
object ChairliftSpotlightOverlay {

    private var overlayView: FrameLayout? = null
    private var activeLauncher: LawnchairLauncher? = null
    private val openVersion = mutableIntStateOf(0)
    private val focusVersion = mutableIntStateOf(0)
    private val cornerRadiusState = mutableIntStateOf(24)
    private val opacityState = mutableIntStateOf(94)
    private val topPaddingState = mutableIntStateOf(24)
    private val searchAppsState = mutableStateOf(true)
    private val searchShortcutsState = mutableStateOf(true)
    private val searchContactsState = mutableStateOf(true)
    private val searchFilesState = mutableStateOf(true)
    private val searchWebState = mutableStateOf(true)

    @Volatile
    private var openFlag: Boolean = false

    val isOpen: Boolean
        get() = openFlag && overlayView?.visibility == View.VISIBLE

    fun show(launcher: LawnchairLauncher) {
        prepareForDrag(launcher)
        finishDrag(open = true)
    }

    fun prepareForDrag(launcher: LawnchairLauncher) {
        activeLauncher = launcher
        val prefs = PreferenceManager.getInstance(launcher)
        cornerRadiusState.intValue = prefs.chairliftSpotlightCornerRadius.get()
        opacityState.intValue = prefs.chairliftSpotlightOpacity.get()
        topPaddingState.intValue = prefs.chairliftSpotlightTopPadding.get()
        searchAppsState.value = prefs.chairliftSpotlightSearchApps.get()
        searchShortcutsState.value = prefs.chairliftSpotlightSearchShortcuts.get()
        searchContactsState.value = prefs.chairliftSpotlightSearchContacts.get()
        searchFilesState.value = prefs.chairliftSpotlightSearchFiles.get()
        searchWebState.value = prefs.chairliftSpotlightSearchWeb.get()

        val container = ensureOverlay(launcher)
        container.animate().setListener(null).cancel()
        container.setBackgroundColor(AndroidColor.TRANSPARENT)
        if (!isOpen) {
            openVersion.intValue += 1
        }
        container.isClickable = true
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.visibility = View.VISIBLE
    }

    fun setDragTranslationY(translationY: Float) {
        val container = overlayView ?: return
        container.animate().setListener(null).cancel()
        container.translationY = translationY
    }

    fun finishDrag(open: Boolean) {
        val container = overlayView ?: return
        container.animate().setListener(null).cancel()
        val launcher = activeLauncher
        if (open) {
            openFlag = true
            container.isClickable = true
            container.isFocusable = true
            container.isFocusableInTouchMode = true
            container.visibility = View.VISIBLE
            container.animate()
                .translationY(0f)
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    if (openFlag) {
                        container.requestFocus()
                        focusVersion.intValue += 1
                        launcher?.let { l ->
                            container.findFocus()?.let { view ->
                                val imm = l.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
                            }
                        }
                    }
                }
                .start()
        } else {
            openFlag = false
            hideKeyboard(container)
            container.clearFocus()
            container.isClickable = false
            container.isFocusable = false
            container.isFocusableInTouchMode = false
            val travelPx = (container.resources.displayMetrics.density * 220f).coerceAtLeast(300f)
            container.animate()
                .translationY(-travelPx)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    if (!openFlag) {
                        hideKeyboard(container)
                        container.clearFocus()
                        container.isClickable = false
                        container.isFocusable = false
                        container.isFocusableInTouchMode = false
                        container.visibility = View.GONE
                        container.translationY = 0f
                    }
                }
                .start()
        }
    }

    fun hide() {
        openFlag = false
        val container = overlayView ?: return
        container.animate().setListener(null).cancel()
        hideKeyboard(container)
        container.clearFocus()
        container.isClickable = false
        container.isFocusable = false
        container.isFocusableInTouchMode = false
        container.visibility = View.GONE
        container.translationY = 0f
    }

    fun dismiss(launcher: LawnchairLauncher) {
        activeLauncher = launcher
        hide()
    }

    private fun hideKeyboard(container: View) {
        val ctx = activeLauncher ?: container.context
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val token = container.findFocus()?.windowToken ?: container.windowToken
        if (token != null) {
            imm?.hideSoftInputFromWindow(token, 0)
        }
    }

    private fun ensureOverlay(launcher: LawnchairLauncher): FrameLayout {
        val existing = overlayView
        if (existing != null && existing.parent === launcher.dragLayer) {
            existing.setBackgroundColor(AndroidColor.TRANSPARENT)
            return existing
        }

        val container = FrameLayout(launcher).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(AndroidColor.TRANSPARENT)
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            visibility = View.GONE
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss(launcher)
                    true
                } else {
                    false
                }
            }
        }

        val composeView = ComposeView(launcher).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewTreeLifecycleOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                ChairliftSpotlightContent(
                    openKey = openVersion.intValue,
                    focusKey = focusVersion.intValue,
                    cornerRadiusDp = cornerRadiusState.intValue,
                    opacityPercent = opacityState.intValue,
                    topPaddingDp = topPaddingState.intValue,
                    searchApps = searchAppsState.value,
                    searchShortcuts = searchShortcutsState.value,
                    searchContacts = searchContactsState.value,
                    searchFiles = searchFilesState.value,
                    searchWeb = searchWebState.value,
                    onLaunchIntent = { intent ->
                        dismiss(launcher)
                        runCatching { launcher.startActivity(intent) }
                    },
                    onLaunchApp = { info ->
                        dismiss(launcher)
                        val la = launcher.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                        runCatching { la?.startMainActivity(info.componentName, info.user, null, null) }
                    },
                    onLaunchShortcut = { info ->
                        dismiss(launcher)
                        val la = launcher.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                        runCatching { la?.startShortcut(info, null, null) }
                    },
                    onDismiss = { dismiss(launcher) },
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
        overlayView = container
        return container
    }
}

private data class SpotlightAppResult(
    val info: LauncherActivityInfo,
    val label: String,
    val icon: ImageBitmap?,
)

private data class SpotlightShortcutResult(
    val info: ShortcutInfo,
    val label: String,
    val subtitle: String,
    val icon: ImageBitmap?,
)

private data class SpotlightContactResult(
    val id: String,
    val name: String,
)

private data class SpotlightFileResult(
    val uri: Uri,
    val name: String,
    val mimeType: String?,
)

private data class SpotlightResults(
    val apps: List<SpotlightAppResult> = emptyList(),
    val shortcuts: List<SpotlightShortcutResult> = emptyList(),
    val contacts: List<SpotlightContactResult> = emptyList(),
    val files: List<SpotlightFileResult> = emptyList(),
    val webQuery: String? = null,
) {
    val isEmpty: Boolean
        get() = apps.isEmpty() &&
            shortcuts.isEmpty() &&
            contacts.isEmpty() &&
            files.isEmpty() &&
            webQuery.isNullOrBlank()
}

private fun drawableToImageBitmap(drawable: Drawable?, sizePx: Int = 96): ImageBitmap? {
    if (drawable == null) return null
    return runCatching {
        val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth.coerceAtMost(sizePx) else sizePx
        val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight.coerceAtMost(sizePx) else sizePx
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        bitmap.asImageBitmap()
    }.getOrNull()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChairliftSpotlightContent(
    openKey: Int,
    focusKey: Int,
    cornerRadiusDp: Int,
    opacityPercent: Int,
    topPaddingDp: Int,
    searchApps: Boolean,
    searchShortcuts: Boolean,
    searchContacts: Boolean,
    searchFiles: Boolean,
    searchWeb: Boolean,
    onLaunchIntent: (Intent) -> Unit,
    onLaunchApp: (LauncherActivityInfo) -> Unit,
    onLaunchShortcut: (ShortcutInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember(openKey) { mutableStateOf("") }
    var results by remember(openKey) { mutableStateOf(SpotlightResults()) }
    val focusRequester = remember { FocusRequester() }
    val shape = RoundedCornerShape(cornerRadiusDp.dp)
    val bubbleFill = Color(0xFF1C1C1E).copy(alpha = opacityPercent.coerceIn(10, 100) / 100f)
    val bubbleBorder = Color.White.copy(alpha = 0.14f)
    val dividerColor = Color.White.copy(alpha = 0.08f)

    LaunchedEffect(focusKey) {
        if (focusKey > 0) {
            focusRequester.requestFocus()
        }
    }

    LaunchedEffect(query, searchApps, searchShortcuts, searchContacts, searchFiles, searchWeb) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = SpotlightResults()
            return@LaunchedEffect
        }
        val fetched = withContext(Dispatchers.IO) {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            val userHandle = Process.myUserHandle()

            val appMatches = if (searchApps && launcherApps != null) {
                runCatching {
                    launcherApps.getActivityList(null, userHandle)
                        .filter { it.label?.toString()?.contains(q, ignoreCase = true) == true }
                        .sortedBy { it.label?.toString()?.lowercase() }
                        .take(6)
                        .map { info ->
                            SpotlightAppResult(
                                info = info,
                                label = info.label?.toString().orEmpty(),
                                icon = drawableToImageBitmap(info.getIcon(0)),
                            )
                        }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            val shortcutMatches = if (searchShortcuts && launcherApps != null) {
                try {
                    val shortcutQuery = LauncherApps.ShortcutQuery().apply {
                        setQueryFlags(
                            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
                        )
                    }
                    launcherApps.getShortcuts(shortcutQuery, userHandle)
                        .orEmpty()
                        .filter { s ->
                            val shortLbl = s.shortLabel?.toString().orEmpty()
                            val longLbl = s.longLabel?.toString().orEmpty()
                            shortLbl.contains(q, ignoreCase = true) || longLbl.contains(q, ignoreCase = true)
                        }
                        .sortedBy { (it.shortLabel ?: it.longLabel)?.toString()?.lowercase() }
                        .take(4)
                        .map { info ->
                            val iconDrawable = runCatching {
                                launcherApps.getShortcutIconDrawable(info, 0)
                            }.getOrNull()
                            SpotlightShortcutResult(
                                info = info,
                                label = (info.shortLabel ?: info.longLabel)?.toString().orEmpty(),
                                subtitle = info.`package`,
                                icon = drawableToImageBitmap(iconDrawable),
                            )
                        }
                } catch (_: Throwable) {
                    emptyList()
                }
            } else {
                emptyList()
            }

            val contactMatches = if (
                searchContacts &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                try {
                    val list = mutableListOf<SpotlightContactResult>()
                    val projection = arrayOf(
                        ContactsContract.Contacts._ID,
                        ContactsContract.Contacts.DISPLAY_NAME,
                    )
                    context.contentResolver.query(
                        ContactsContract.Contacts.CONTENT_URI,
                        projection,
                        "${ContactsContract.Contacts.DISPLAY_NAME} LIKE ?",
                        arrayOf("%$q%"),
                        "${ContactsContract.Contacts.DISPLAY_NAME} ASC",
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
                        val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME)
                        while (cursor.moveToNext() && list.size < 4) {
                            val id = cursor.getString(idIdx) ?: continue
                            val name = cursor.getString(nameIdx) ?: continue
                            list.add(SpotlightContactResult(id = id, name = name))
                        }
                    }
                    list
                } catch (_: Throwable) {
                    emptyList()
                }
            } else {
                emptyList()
            }

            val fileMatches = if (searchFiles) {
                try {
                    val list = mutableListOf<SpotlightFileResult>()
                    val filesUri = MediaStore.Files.getContentUri("external")
                    val projection = arrayOf(
                        MediaStore.Files.FileColumns._ID,
                        MediaStore.Files.FileColumns.DISPLAY_NAME,
                        MediaStore.Files.FileColumns.MIME_TYPE,
                    )
                    context.contentResolver.query(
                        filesUri,
                        projection,
                        "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                        arrayOf("%$q%"),
                        "${MediaStore.Files.FileColumns.DISPLAY_NAME} ASC",
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                        val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                        val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                        while (cursor.moveToNext() && list.size < 4) {
                            val id = cursor.getLong(idIdx)
                            val name = cursor.getString(nameIdx) ?: continue
                            val mime = cursor.getString(mimeIdx)
                            val itemUri = ContentUris.withAppendedId(filesUri, id)
                            list.add(SpotlightFileResult(uri = itemUri, name = name, mimeType = mime))
                        }
                    }
                    list
                } catch (_: Throwable) {
                    emptyList()
                }
            } else {
                emptyList()
            }

            SpotlightResults(
                apps = appMatches,
                shortcuts = shortcutMatches,
                contacts = contactMatches,
                files = fileMatches,
                webQuery = if (searchWeb) q else null,
            )
        }
        results = fetched
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .clickable(onClick = onDismiss),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                        text = "Search",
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

            if (!results.isEmpty) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = shape,
                    color = bubbleFill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(width = 1.dp, color = bubbleBorder, shape = shape),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp),
                    ) {
                        var hasSectionBefore = false

                        if (results.apps.isNotEmpty()) {
                            SpotlightSectionHeader("APPS")
                            results.apps.forEachIndexed { index, app ->
                                if (index > 0) SpotlightDivider(dividerColor)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = { onLaunchApp(app.info) },
                                            onLongClick = {
                                                val pkg = app.info.componentName.packageName
                                                if (pkg.isNotBlank()) {
                                                    ItemInstallQueue.INSTANCE.get(context).queueItem(pkg, app.info.user)
                                                    Toast.makeText(context, "Added to Home Screen", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                        )
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                ) {
                                    if (app.icon != null) {
                                        Image(
                                            bitmap = app.icon,
                                            contentDescription = app.label,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                        )
                                    }
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            hasSectionBefore = true
                        }

                        if (results.shortcuts.isNotEmpty()) {
                            if (hasSectionBefore) SpotlightDivider(dividerColor)
                            SpotlightSectionHeader("SHORTCUTS")
                            results.shortcuts.forEachIndexed { index, shortcut ->
                                if (index > 0) SpotlightDivider(dividerColor)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onLaunchShortcut(shortcut.info) }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                ) {
                                    if (shortcut.icon != null) {
                                        Image(
                                            bitmap = shortcut.icon,
                                            contentDescription = shortcut.label,
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(RoundedCornerShape(7.dp)),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = shortcut.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = shortcut.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.5f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            hasSectionBefore = true
                        }

                        if (results.contacts.isNotEmpty()) {
                            if (hasSectionBefore) SpotlightDivider(dividerColor)
                            SpotlightSectionHeader("CONTACTS")
                            results.contacts.forEachIndexed { index, contact ->
                                if (index > 0) SpotlightDivider(dividerColor)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val contactUri = Uri.withAppendedPath(
                                                ContactsContract.Contacts.CONTENT_URI,
                                                contact.id,
                                            )
                                            onLaunchIntent(Intent(Intent.ACTION_VIEW, contactUri))
                                        }
                                        .padding(horizontal = 16.dp, vertical = 11.dp),
                                ) {
                                    Text(
                                        text = contact.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            hasSectionBefore = true
                        }

                        if (results.files.isNotEmpty()) {
                            if (hasSectionBefore) SpotlightDivider(dividerColor)
                            SpotlightSectionHeader("FILES")
                            results.files.forEachIndexed { index, file ->
                                if (index > 0) SpotlightDivider(dividerColor)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(file.uri, file.mimeType ?: "*/*")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            onLaunchIntent(viewIntent)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 11.dp),
                                ) {
                                    Text(
                                        text = file.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            hasSectionBefore = true
                        }

                        val webQ = results.webQuery
                        if (!webQ.isNullOrBlank()) {
                            if (hasSectionBefore) SpotlightDivider(dividerColor)
                            SpotlightSectionHeader("WEB")
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val webIntent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://www.google.com/search?q=" + Uri.encode(webQ)),
                                        )
                                        onLaunchIntent(webIntent)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                            ) {
                                Text(
                                    text = "Search web for \"$webQ\"",
                                    style = MaterialTheme.typography.bodyMedium,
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
}

@Composable
private fun SpotlightSectionHeader(title: String) {
    Text(
        text = title,
        style = TextStyle(
            color = Color.White.copy(alpha = 0.45f),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
        ),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun SpotlightDivider(color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(0.5.dp)
            .background(color),
    )
}
