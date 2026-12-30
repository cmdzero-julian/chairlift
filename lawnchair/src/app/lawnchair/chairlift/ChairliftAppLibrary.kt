package app.lawnchair.chairlift

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import app.lawnchair.LawnchairLauncher
import app.lawnchair.override.CustomizeAppDialog
import app.lawnchair.views.ComposeBottomSheet
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Utilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.preferenceManager
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.firstCached
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.theme.isSelectedThemeDark
import app.lawnchair.util.categorizeAppsWithSystemAndGoogle
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.CellLayout
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherSettings
import com.android.launcher3.model.data.AppInfo

data class ChairliftAppLibraryStyle(
    val cornerRadiusDp: Int = 24,
    val opacityPercent: Int = 55,
    val topPaddingDp: Int = 24,
    val columnsFolded: Int = 2,
    val columnsUnfolded: Int = 4,
    val isUnfolded: Boolean = false,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChairliftAppLibrary(
    apps: List<AppInfo>,
    style: ChairliftAppLibraryStyle,
    onLaunchApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = preferenceManager()
    val prefs2 = preferenceManager2()
    var expandedCategoryName by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            expandedCategoryName = null
        }
    }

    val hiddenAppsAdapter = prefs2.hiddenApps.getAdapter()
    val hiddenApps by hiddenAppsAdapter.state
    val rootScope = rememberCoroutineScope()
    val onToggleHideApp: (String, Boolean) -> Unit = { componentKeyStr, currentlyHidden ->
        val updated = hiddenApps.toMutableSet().apply {
            if (currentlyHidden) remove(componentKeyStr) else add(componentKeyStr)
        }
        rootScope.launch {
            delay(100)
            runCatching { hiddenAppsAdapter.onChange(updated) }
        }
    }
    val visibleApps = remember(apps, hiddenApps) {
        apps.asSequence()
            .filter { it.toComponentKey().toString() !in hiddenApps }
            .distinctBy { it.toComponentKey().toString() }
            .toList()
    }
    val groupFolders = prefs.chairliftAppLibraryGroupFolders.getAdapter().state.value
    val sortedApps = remember(visibleApps) {
        visibleApps.sortedBy { it.title?.toString().orEmpty().lowercase() }
    }

    val categories = remember(visibleApps, context) {
        categorizeChairliftApps(visibleApps, context)
    }

    val expandedCategory = remember(expandedCategoryName, categories) {
        expandedCategoryName?.let { name -> categories.firstOrNull { it.key == name }?.let { it.key to it.value } }
    }

    LaunchedEffect(categories) {
        val current = expandedCategoryName ?: return@LaunchedEffect
        if (categories.none { it.key == current }) {
            expandedCategoryName = null
        }
    }

    val columns = if (style.isUnfolded) style.columnsUnfolded else style.columnsFolded
    val isDark = isSelectedThemeDark
    val colorEntry = prefs2.hotseatBackgroundColor.firstCached().colorPreferenceEntry
    val baseColor = if (isDark) colorEntry.darkColor(context) else colorEntry.lightColor(context)
    val alphaValue = (prefs.hotseatBGAlpha.get().coerceIn(0, 100) * 255) / 100
    val dockCornerRadius = prefs2.hotseatBackgroundCornerRadius.firstCached().dp
    val cardColor = Color(android.graphics.Color.argb(alphaValue, android.graphics.Color.red(baseColor), android.graphics.Color.green(baseColor), android.graphics.Color.blue(baseColor)))
    val cardShape = RoundedCornerShape(dockCornerRadius)

    val density = LocalDensity.current
    val launcher = remember(context) { runCatching { Launcher.getLauncher(context) }.getOrNull() }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val homeTopPadding = remember(launcher, density, statusBarTop) {
        val dragLayer = launcher?.dragLayer
        val ws = launcher?.workspace
        val dp = launcher?.deviceProfile
        val cl = ws?.getChildAt(ws.currentPage) as? CellLayout
        val topPx = if (dragLayer != null && cl != null) {
            val dragLoc = IntArray(2)
            val clLoc = IntArray(2)
            dragLayer.getLocationInWindow(dragLoc)
            cl.getLocationInWindow(clLoc)
            (clLoc[1] - dragLoc[1]) + cl.paddingTop
        } else if (ws != null && dp != null) {
            dp.insets.top + ws.paddingTop + dp.cellLayoutPaddingPx.top
        } else {
            0
        }
        val measured = if (topPx > 0) with(density) { topPx.toDp() } else statusBarTop + 12.dp
        maxOf(measured, statusBarTop + 12.dp)
    }

    val dp = InvariantDeviceProfile.INSTANCE.get(context).getDeviceProfile(context)
    val homeIconSize = with(LocalDensity.current) { dp.iconSizePx.toDp() }

    Box(modifier = modifier.fillMaxSize().background(Color.Transparent)) {
        val activeCategory = if (groupFolders) expandedCategory else null
        if (!groupFolders) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = if (style.isUnfolded) 28.dp else 16.dp, end = if (style.isUnfolded) 28.dp else 16.dp),
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (style.isUnfolded) 6 else 4),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = homeTopPadding,
                        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 36.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (style.isUnfolded) 20.dp else 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (style.isUnfolded) 16.dp else 12.dp),
                ) {
                    items(sortedApps, key = { it.toComponentKey().toString() }) { app ->
                        var showMenu by remember(app.toComponentKey()) { mutableStateOf(false) }
                        Box(contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = { onLaunchApp(app) },
                                        onLongClick = { showMenu = true },
                                    ),
                            ) {
                                ChairliftAppIcon(app = app, iconSize = homeIconSize)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = app.title?.toString().orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.92f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            AppLongPressMenu(
                                expanded = showMenu,
                                app = app,
                                hiddenApps = hiddenApps,
                                onToggleHideApp = onToggleHideApp,
                                onDismiss = { showMenu = false },
                            )
                        }
                    }
                }
            }
        } else if (activeCategory != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .clickable { expandedCategoryName = null }
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(cardColor)
                        .clickable(enabled = false) {}
                        .padding(20.dp),
                ) {
                    Text(
                        text = activeCategory.first,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(activeCategory.second, key = { it.toComponentKey().toString() }) { app ->
                            var showMenu by remember(app.toComponentKey()) { mutableStateOf(false) }
                            Box {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.combinedClickable(
                                    onClick = {
                                        expandedCategoryName = null
                                        onLaunchApp(app)
                                    },
                                    onLongClick = {
                                        showMenu = true
                                    },
                                ),
                            ) {
                                ChairliftAppIcon(app = app, iconSize = homeIconSize)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = app.title?.toString().orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            AppLongPressMenu(
                                expanded = showMenu,
                                app = app,
                                hiddenApps = hiddenApps,
                                onToggleHideApp = onToggleHideApp,
                                onDismiss = { showMenu = false },
                            )
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = if (style.isUnfolded) 28.dp else 16.dp, end = if (style.isUnfolded) 28.dp else 16.dp),
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns.coerceAtLeast(1)),
                    modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    top = homeTopPadding,
                                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 36.dp,
                                ),
                    verticalArrangement = Arrangement.spacedBy(if (style.isUnfolded) 22.dp else 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (style.isUnfolded) 22.dp else 14.dp),
                ) {
                    items(categories, key = { it.key }) { (categoryName, categoryApps) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(cardShape)
                                    .background(cardColor)
                                    .clickable { expandedCategoryName = categoryName }
                                    .padding(12.dp),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                    ) {
                                        CategoryAppTile(
                                            app = categoryApps.getOrNull(0),
                                            iconSize = homeIconSize,
                                            hiddenApps = hiddenApps,
                                            onToggleHideApp = onToggleHideApp,
                                            onLaunch = onLaunchApp,
                                            modifier = Modifier.weight(1f).fillMaxSize(),
                                        )
                                        CategoryAppTile(
                                            app = categoryApps.getOrNull(1),
                                            iconSize = homeIconSize,
                                            hiddenApps = hiddenApps,
                                            onToggleHideApp = onToggleHideApp,
                                            onLaunch = onLaunchApp,
                                            modifier = Modifier.weight(1f).fillMaxSize(),
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                    ) {
                                        CategoryAppTile(
                                            app = categoryApps.getOrNull(2),
                                            iconSize = homeIconSize,
                                            hiddenApps = hiddenApps,
                                            onToggleHideApp = onToggleHideApp,
                                            onLaunch = onLaunchApp,
                                            modifier = Modifier.weight(1f).fillMaxSize(),
                                        )
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color.White.copy(alpha = 0.08f))
                                                .clickable { expandedCategoryName = categoryName },
                                        ) {
                                            Text(
                                                text = if (categoryApps.size > 3) "+${categoryApps.size - 3}" else "",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White.copy(alpha = 0.92f),
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = categoryName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.92f),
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

private fun categorizeChairliftApps(
    apps: List<AppInfo>,
    context: android.content.Context,
): List<Map.Entry<String, List<AppInfo>>> {
    val baseline = categorizeAppsWithSystemAndGoogle(apps, context)
    val result = linkedMapOf<String, MutableList<AppInfo>>()
    val reclassifyBuckets = setOf("Other", "Google Apps", "System Apps")

    val tokenSplitRegex = Regex("[^a-z0-9]+")
    val financePackages = setOf(
        "au.com.ingdirect.android", "au.gov.ato.mygovid.droid", "au.gov.ato.atoapp",
        "au.com.nab.mobile", "com.anz.android.gomoney", "com.anz.android",
        "com.commbank.netbank", "org.westpac.bank", "au.com.up.money",
    )
    val financeTokens = setOf(
        "bank", "commbank", "anz", "nab", "westpac", "upbank", "ing", "paypal",
        "wallet", "pay", "finance", "super", "ato", "mygov", "hcf", "medibank", "bupa",
    )
    val shoppingPackages = setOf(
        "com.jbhifi.app", "au.com.jbhifi",
    )
    val shoppingTokens = setOf(
        "shop", "shopping", "amazon", "ebay", "alibaba", "aliexpress", "kmart", "target",
        "bunnings", "jbhifi", "coles", "woolworths", "carsales", "gumtree", "marketplace",
    )
    val foodTokens = setOf(
        "uber", "ubereats", "eats", "doordash", "menulog", "deliveroo", "mcdonalds", "kfc",
        "dominos", "starbucks", "food", "coffee",
    )
    val commTokens = setOf(
        "phone", "dialer", "messaging", "messages", "sms", "mail", "gmail", "outlook",
        "whatsapp", "telegram", "discord", "messenger", "slack", "teams", "contacts", "meet",
    )
    val photoTokens = setOf(
        "camera", "gallery", "photos", "lens", "snapseed", "lightroom",
    )
    val utilityTokens = setOf(
        "settings", "clock", "calc", "calculator", "calendar", "files", "myfiles", "notes", "keep",
        "browser", "chrome", "firefox", "brave", "goodlock", "navstar", "play",
        "vending", "galaxy", "samsung", "find", "home",
    )

    for ((baselineCategory, bucketApps) in baseline) {
        for (app in bucketApps) {
            val targetCategory = if (baselineCategory in reclassifyBuckets) {
                val pkg = app.targetComponent?.packageName.orEmpty()
                val pkgLower = pkg.lowercase()
                val titleLower = app.title?.toString().orEmpty().lowercase()
                val tokens = (pkgLower.split(tokenSplitRegex) + titleLower.split(tokenSplitRegex))
                    .filterTo(HashSet()) { it.isNotEmpty() }

                val nativeCategory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && pkg.isNotEmpty()) {
                    when (runCatching { context.packageManager.getApplicationInfo(pkg, 0).category }.getOrDefault(ApplicationInfo.CATEGORY_UNDEFINED)) {
                        ApplicationInfo.CATEGORY_GAME -> "Games"
                        ApplicationInfo.CATEGORY_SOCIAL -> "Social"
                        ApplicationInfo.CATEGORY_VIDEO -> "Entertainment"
                        ApplicationInfo.CATEGORY_AUDIO -> "Music & Audio"
                        ApplicationInfo.CATEGORY_IMAGE -> "Photo & Video"
                        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity"
                        ApplicationInfo.CATEGORY_MAPS -> "Travel & Maps"
                        ApplicationInfo.CATEGORY_NEWS -> "News & Reading"
                        else -> null
                    }
                } else {
                    null
                }

                nativeCategory ?: when {
                    pkgLower in financePackages || tokens.any { it in financeTokens } -> "Finance & Health"
                    pkgLower in shoppingPackages || tokens.any { it in shoppingTokens } -> "Shopping"
                    tokens.any { it in foodTokens } -> "Food & Drink"
                    tokens.any { it in commTokens } -> "Communication"
                    tokens.any { it in photoTokens } -> "Photo & Video"
                    tokens.any { it in utilityTokens } -> "Utilities"
                    else -> "Other"
                }
            } else {
                baselineCategory
            }
            result.getOrPut(targetCategory) { mutableListOf() }.add(app)
        }
    }

    return result.entries
        .map { (name, list) ->
            java.util.AbstractMap.SimpleEntry(
                name,
                list.sortedBy { it.title?.toString()?.lowercase() ?: "" },
            )
        }
        .sortedWith(
            compareBy<Map.Entry<String, List<AppInfo>>> { it.key == "Other" }
                .thenByDescending { it.value.size }
                .thenBy { it.key },
        )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryAppTile(
    app: AppInfo?,
    iconSize: Dp,
    hiddenApps: Set<String>,
    onToggleHideApp: (String, Boolean) -> Unit,
    onLaunch: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMenu by remember(app?.toComponentKey()) { mutableStateOf(false) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (app != null) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .combinedClickable(
                enabled = app != null,
                onClick = { app?.let(onLaunch) },
                onLongClick = {
                    if (app != null) showMenu = true
                },
            ),
    ) {
        if (app != null) {
            ChairliftAppIcon(app = app, iconSize = iconSize)
            AppLongPressMenu(
                expanded = showMenu,
                app = app,
                hiddenApps = hiddenApps,
                onToggleHideApp = onToggleHideApp,
                onDismiss = { showMenu = false },
            )
        }
    }
}

internal fun addAppToHomeScreen(context: android.content.Context, app: AppInfo): Boolean {
    val launcher = runCatching { Launcher.getLauncher(context) }.getOrNull() ?: return false
    val workspace = launcher.workspace ?: return false
    val cellXY = IntArray(2)
    var targetScreenId = -1
    for (i in 0 until workspace.pageCount) {
        val cl = workspace.getChildAt(i) as? CellLayout ?: continue
        if (cl.findCellForSpan(cellXY, 1, 1)) {
            targetScreenId = workspace.getScreenIdForPageIndex(i)
            break
        }
    }
    if (targetScreenId == -1) return false
    val wsItem = app.makeWorkspaceItem(context)
    launcher.modelWriter.addItemToDatabase(
        wsItem,
        LauncherSettings.Favorites.CONTAINER_DESKTOP,
        targetScreenId,
        cellXY[0],
        cellXY[1],
    )
    launcher.bindItemsAdded(listOf(wsItem))
    return true
}

@Composable
internal fun AppLongPressMenu(
    expanded: Boolean,
    app: AppInfo,
    hiddenApps: Set<String>,
    onToggleHideApp: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!expanded) return
    val context = LocalContext.current
    val pkg = app.targetComponent?.packageName
    val isSystemApp = remember(pkg, context) {
        if (pkg == null) true
        else runCatching {
            (context.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM) != 0
        }.getOrDefault(true)
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text("Add to Home Screen") },
            onClick = {
                val added = addAppToHomeScreen(context, app)
                Toast.makeText(
                    context,
                    if (added) "Added to Home Screen" else "No empty space on Home Screen",
                    Toast.LENGTH_SHORT,
                ).show()
                onDismiss()
            },
        )
        DropdownMenuItem(
            text = { Text("Customize") },
            onClick = {
                onDismiss()
                val launcher = runCatching { Launcher.getLauncher(context) as? LawnchairLauncher }.getOrNull()
                if (launcher != null) {
                    val outObj = Array<Any?>(1) { null }
                    val icon = Utilities.loadFullDrawableWithoutTheme(launcher, app, 0, 0, outObj)
                    val defaultTitle = (outObj[0] as? LauncherActivityInfo)?.label?.toString()
                        ?: app.title?.toString().orEmpty()
                    val key = app.toComponentKey()
                    // Defer closing overlays & opening ComposeBottomSheet until DropdownMenu finishes dismissing
                    launcher.dragLayer?.postDelayed({
                        if (launcher.isDestroyed || launcher.isFinishing) return@postDelayed
                        ChairliftSpotlightOverlay.hide(launcher)
                        ChairliftAppLibraryTouchController.forceClose(launcher)
                        AbstractFloatingView.closeAllOpenViews(launcher)
                        ComposeBottomSheet.show(
                            context = launcher,
                            contentPaddings = PaddingValues(bottom = 64.dp),
                        ) {
                            CustomizeAppDialog(
                                icon = icon,
                                defaultTitle = defaultTitle,
                                componentKey = key,
                            ) { close(true) }
                        }
                    }, 80L)
                }
            },
        )
        val componentKeyStr = app.toComponentKey().toString()
        val isHidden = hiddenApps.contains(componentKeyStr)
        DropdownMenuItem(
            text = { Text(if (isHidden) "Unhide app" else "Hide app") },
            onClick = {
                onDismiss()
                onToggleHideApp(componentKeyStr, isHidden)
                Toast.makeText(
                    context,
                    if (isHidden) "App unhidden" else "Hidden from App Library",
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )
        DropdownMenuItem(
            text = { Text("App Info") },
            onClick = {
                val comp = app.targetComponent
                if (comp != null) {
                    val launcherApps = context.getSystemService(android.content.pm.LauncherApps::class.java)
                    val started = runCatching {
                        launcherApps?.startAppDetailsActivity(comp, app.user, null, null)
                        launcherApps != null
                    }.getOrDefault(false)
                    if (!started && pkg != null) {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)),
                            )
                        }
                    }
                } else if (pkg != null) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)),
                        )
                    }
                }
                onDismiss()
            },
        )
        if (!isSystemApp && pkg != null) {
            DropdownMenuItem(
                text = { Text("Uninstall") },
                onClick = {
                    runCatching {
                        val uninstallIntent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null))
                            .putExtra(Intent.EXTRA_USER, app.user)
                        context.startActivity(uninstallIntent)
                    }
                    onDismiss()
                },
            )
        }
    }
}

@Composable
private fun ChairliftAppIcon(
    app: AppInfo,
    iconSize: Dp,
) {
    val rawBitmap = app.bitmap?.icon
    val iconBitmap = remember(app, rawBitmap) {
        if (rawBitmap != null && !rawBitmap.isRecycled) rawBitmap.asImageBitmap() else null
    }
    if (iconBitmap != null && rawBitmap != null && !rawBitmap.isRecycled) {
        Image(
            bitmap = iconBitmap,
            contentDescription = app.title?.toString(),
            modifier = Modifier
                .size(iconSize)
                .clip(RoundedCornerShape(12.dp)),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(iconSize)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.16f)),
        ) {
            Text(
                text = app.title?.toString().orEmpty().take(2).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}
