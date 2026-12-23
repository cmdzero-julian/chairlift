package app.lawnchair.chairlift

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lawnchair.util.categorizeAppsWithSystemAndGoogle
import com.android.launcher3.model.data.AppInfo

data class ChairliftAppLibraryStyle(
    val cornerRadiusDp: Int = 24,
    val opacityPercent: Int = 55,
    val topPaddingDp: Int = 24,
    val columnsFolded: Int = 2,
    val columnsUnfolded: Int = 3,
    val isUnfolded: Boolean = false,
)

@Composable
fun ChairliftAppLibrary(
    apps: List<AppInfo>,
    style: ChairliftAppLibraryStyle,
    onLaunchApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var expandedCategory by remember { mutableStateOf<Pair<String, List<AppInfo>>?>(null) }

    val categories = remember(apps, context) {
        categorizeAppsWithSystemAndGoogle(apps, context)
            .entries
            .sortedByDescending { it.value.size }
    }

    val filteredApps = remember(apps, searchQuery) {
        if (searchQuery.isBlank()) {
            emptyList()
        } else {
            apps.filter {
                it.title?.toString()?.contains(searchQuery.trim(), ignoreCase = true) == true
            }.sortedBy { it.title?.toString()?.lowercase() }
        }
    }

    val columns = if (style.isUnfolded) style.columnsUnfolded else style.columnsFolded
    val cardShape = RoundedCornerShape(style.cornerRadiusDp.dp)
    val baseAlpha = (style.opacityPercent.coerceIn(10, 100) / 100f)
    val cardBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF242426).copy(alpha = (baseAlpha + 0.10f).coerceAtMost(1f)),
            Color(0xFF141416).copy(alpha = baseAlpha),
        ),
    )
    val frostedBorder = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.28f),
            Color.White.copy(alpha = 0.06f),
        ),
    )

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = style.topPaddingDp.dp, start = if (style.isUnfolded) 28.dp else 16.dp, end = if (style.isUnfolded) 28.dp else 16.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("App Library") },
                singleLine = true,
                shape = RoundedCornerShape(style.cornerRadiusDp.coerceAtLeast(16).dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (searchQuery.isNotBlank()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns.coerceAtLeast(1)),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filteredApps) { app ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .background(cardBrush)
                                .border(width = 1.dp, brush = frostedBorder, shape = cardShape)
                                .clickable { onLaunchApp(app) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            ChairliftAppIcon(app = app, sizeDp = 36)
                            Text(
                                text = app.title?.toString().orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns.coerceAtLeast(1)),
                    contentPadding = PaddingValues(bottom = 24.dp),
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
                                    .background(cardBrush)
                                    .border(width = 1.dp, brush = frostedBorder, shape = cardShape)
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
                                            onLaunch = onLaunchApp,
                                            modifier = Modifier.weight(1f).fillMaxSize(),
                                        )
                                        CategoryAppTile(
                                            app = categoryApps.getOrNull(1),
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

        val activeCategory = expandedCategory
        if (activeCategory != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable { expandedCategory = null }
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(cardBrush)
                        .border(width = 1.dp, brush = frostedBorder, shape = cardShape)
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
                                modifier = Modifier.clickable {
                                    expandedCategory = null
                                    onLaunchApp(app)
                                },
                            ) {
                                ChairliftAppIcon(app = app, sizeDp = 48)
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
        }
    }
}

@Composable
private fun CategoryAppTile(
    app: AppInfo?,
    onLaunch: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (app != null) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(enabled = app != null) { app?.let(onLaunch) },
    ) {
        if (app != null) {
            ChairliftAppIcon(app = app, sizeDp = 44)
        }
    }
}

@Composable
private fun ChairliftAppIcon(
    app: AppInfo,
    sizeDp: Int,
) {
    val iconBitmap = remember(app) {
        val raw = app.bitmap?.icon
        if (raw != null && !raw.isRecycled) raw.asImageBitmap() else null
    }
    if (iconBitmap != null) {
        Image(
            bitmap = iconBitmap,
            contentDescription = app.title?.toString(),
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(12.dp)),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(sizeDp.dp)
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
