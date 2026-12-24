package app.lawnchair.chairlift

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
import com.android.launcher3.model.ItemInstallQueue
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
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.combinedClickable(
                                    onClick = {
                                        expandedCategory = null
                                        onLaunchApp(app)
                                    },
                                    onLongClick = {
                                        val pkg = app.targetComponent?.packageName ?: return@combinedClickable
                                        runCatching {
                                            ItemInstallQueue.INSTANCE.get(context).queueItem(pkg, app.user)
                                            Toast.makeText(context, "Added to Home Screen", Toast.LENGTH_SHORT).show()
                                        }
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
                                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + (style.topPaddingDp + 16).dp,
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
    val context = LocalContext.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (app != null) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .combinedClickable(
                enabled = app != null,
                onClick = { app?.let(onLaunch) },
                onLongClick = {
                    val target = app ?: return@combinedClickable
                    val pkg = target.targetComponent?.packageName ?: return@combinedClickable
                    runCatching {
                        ItemInstallQueue.INSTANCE.get(context).queueItem(pkg, target.user)
                        Toast.makeText(context, "Added to Home Screen", Toast.LENGTH_SHORT).show()
                    }
                },
            ),
    ) {
        if (app != null) {
            ChairliftAppIcon(app = app, iconSize = iconSize)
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
