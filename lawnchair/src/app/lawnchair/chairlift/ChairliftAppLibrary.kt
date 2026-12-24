package app.lawnchair.chairlift

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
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
import androidx.compose.runtime.setValue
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
import app.lawnchair.preferences2.firstCached
import app.lawnchair.preferences2.preferenceManager2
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
    val columnsUnfolded: Int = 3,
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
    var expandedCategory by remember { mutableStateOf<Pair<String, List<AppInfo>>?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            expandedCategory = null
        }
    }

    val categories = remember(apps, context) {
        categorizeAppsWithSystemAndGoogle(apps, context)
            .entries
            .sortedByDescending { it.value.size }
    }

    LaunchedEffect(categories) {
        val current = expandedCategory ?: return@LaunchedEffect
        if (categories.none { it.key == current.first }) {
            expandedCategory = null
        }
    }

    val columns = if (style.isUnfolded) style.columnsUnfolded else style.columnsFolded
    val baseColor = prefs2.hotseatBackgroundColor.firstCached().colorPreferenceEntry.lightColor(context)
    val alphaValue = (prefs.hotseatBGAlpha.get().coerceIn(0, 100) * 255) / 100
    val dockCornerRadius = prefs2.hotseatBackgroundCornerRadius.firstCached().dp
    val cardColor = Color(android.graphics.Color.argb(alphaValue, android.graphics.Color.red(baseColor), android.graphics.Color.green(baseColor), android.graphics.Color.blue(baseColor)))
    val cardShape = RoundedCornerShape(dockCornerRadius)

    val density = LocalDensity.current
    val launcher = remember(context) { runCatching { Launcher.getLauncher(context) }.getOrNull() }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val homeTopPadding = remember(launcher, density, statusBarTop) {
        val dp = launcher?.deviceProfile
        if (dp != null) {
            val topPx = dp.workspacePadding.top + dp.cellLayoutPaddingPx.top + dp.insets.top
            with(density) { topPx.toDp() }
        } else {
            statusBarTop + 12.dp
        }
    }

    val dp = InvariantDeviceProfile.INSTANCE.get(context).getDeviceProfile(context)
    val homeIconSize = with(LocalDensity.current) { dp.iconSizePx.toDp() }

    Box(modifier = modifier.fillMaxSize().background(Color.Transparent)) {
        val activeCategory = expandedCategory
        if (activeCategory != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .clickable { expandedCategory = null }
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
                        items(activeCategory.second) { app ->
                            var showMenu by remember { mutableStateOf(false) }
                            Box {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.combinedClickable(
                                    onClick = {
                                        expandedCategory = null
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
                            AppLongPressMenu(expanded = showMenu, app = app, onDismiss = { showMenu = false })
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
                                    .clickable { expandedCategory = categoryName to categoryApps }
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
                                            onLaunch = onLaunchApp,
                                            modifier = Modifier.weight(1f).fillMaxSize(),
                                        )
                                        CategoryAppTile(
                                            app = categoryApps.getOrNull(1),
                                            iconSize = homeIconSize,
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
                                                .clickable { expandedCategory = categoryName to categoryApps },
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryAppTile(
    app: AppInfo?,
    iconSize: Dp,
    onLaunch: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMenu by remember { mutableStateOf(false) }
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
                onDismiss = { showMenu = false },
            )
        }
    }
}

private fun addAppToHomeScreen(context: android.content.Context, app: AppInfo): Boolean {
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
private fun AppLongPressMenu(
    expanded: Boolean,
    app: AppInfo,
    onDismiss: () -> Unit,
) {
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
            text = { Text("App Info") },
            onClick = {
                if (pkg != null) {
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
                        context.startActivity(
                            Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)),
                        )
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
