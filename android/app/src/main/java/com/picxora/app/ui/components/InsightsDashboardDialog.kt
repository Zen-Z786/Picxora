package com.picxora.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.model.ContentInsightItemDto
import com.picxora.app.data.model.InsightsSummaryDto

private enum class InsightsRange(val label: String) {
    LAST_30_DAYS("Last 30 Days"),
    ONE_DAY("1 Day"),
    ALL("All"),
    CUSTOM("Custom")
}

private enum class ContentSortBy(val label: String) {
    HIGHEST("Highest"),
    LOWEST("Lowest"),
    NEWEST("Newest")
}

private enum class ContentMetric(val label: String) {
    VIEWS("Views"),
    FOLLOWS("Follows"),
    SHARES("Shares"),
    VIEWERS("Viewers")
}

private enum class ContentTypeFilter(val label: String) {
    ALL("All"),
    REEL("Reels"),
    POST("Posts"),
    STORY("Stories")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsDashboardDialog(
    insights: InsightsSummaryDto?,
    resolveUrl: (String) -> String = { it },
    onDismiss: () -> Unit
) {
    var showContentDetail by remember { mutableStateOf(false) }
    var selectedRange by remember { mutableStateOf(InsightsRange.LAST_30_DAYS) }
    var customDays by remember { mutableStateOf(7) }
    var sortBy by remember { mutableStateOf(ContentSortBy.HIGHEST) }
    var selectedMetric by remember { mutableStateOf(ContentMetric.VIEWS) }
    var contentTypeFilter by remember { mutableStateOf(ContentTypeFilter.ALL) }

    val now = remember { System.currentTimeMillis() }
    val cutoffMillis = remember(selectedRange, customDays, now) {
        when (selectedRange) {
            InsightsRange.ONE_DAY -> now - 86_400_000L
            InsightsRange.LAST_30_DAYS -> now - 30L * 86_400_000L
            InsightsRange.CUSTOM -> now - customDays.toLong() * 86_400_000L
            InsightsRange.ALL -> 0L
        }
    }

    Dialog(
        onDismissRequest = {
            if (showContentDetail) showContentDetail = false else onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (showContentDetail) "Content You Shared" else "Insights",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (showContentDetail) showContentDetail = false else onDismiss()
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { innerPadding ->
            if (insights == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                val periodItems = remember(insights.contentItems, cutoffMillis) {
                    if (cutoffMillis <= 0L) insights.contentItems
                    else insights.contentItems.filter { it.createdAtMillis == 0L || it.createdAtMillis >= cutoffMillis }
                }

                if (!showContentDetail) {
                    val periodViews = periodItems.sumOf { it.viewsCount }
                    val periodReelViews = periodItems.filter { it.type == "reel" }.sumOf { it.viewsCount }
                    val periodPostViews = periodItems.filter { it.type == "post" }.sumOf { it.viewsCount }
                    val periodStoryViews = periodItems.filter { it.type == "story" }.sumOf { it.viewsCount }
                    val periodLikes = periodItems.sumOf { it.likesCount }
                    val periodComments = periodItems.sumOf { it.commentsCount }
                    val periodShares = periodItems.sumOf { it.sharesCount }
                    val periodInteractions = periodLikes + periodComments + periodShares
                    val periodNewFollowers = when (selectedRange) {
                        InsightsRange.ONE_DAY -> insights.newFollowers1d
                        InsightsRange.LAST_30_DAYS -> insights.newFollowers30d
                        InsightsRange.ALL -> insights.followersCount
                        InsightsRange.CUSTOM -> if (customDays <= 1) insights.newFollowers1d else insights.newFollowers30d
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            RangeChipsRow(
                                selectedRange = selectedRange,
                                customDays = customDays,
                                onSelectRange = { selectedRange = it },
                                onSelectCustomDays = { customDays = it }
                            )
                        }

                        item {
                            InsightSectionCard(
                                title = "Views",
                                icon = Icons.Outlined.Visibility,
                                headline = "$periodViews",
                                subtitle = "Reels: $periodReelViews  •  Posts: $periodPostViews  •  Stories: $periodStoryViews"
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MiniMetricBox("Reels", periodReelViews, Modifier.weight(1f))
                                    MiniMetricBox("Posts", periodPostViews, Modifier.weight(1f))
                                    MiniMetricBox("Stories", periodStoryViews, Modifier.weight(1f))
                                }
                            }
                        }

                        item {
                            InsightSectionCard(
                                title = "Interactions",
                                icon = Icons.Outlined.ThumbUp,
                                headline = "$periodInteractions",
                                subtitle = "Likes: $periodLikes  •  Comments: $periodComments  •  Shares: $periodShares"
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MiniMetricBox("Likes", periodLikes, Modifier.weight(1f))
                                    MiniMetricBox("Comments", periodComments, Modifier.weight(1f))
                                    MiniMetricBox("Shares", periodShares, Modifier.weight(1f))
                                }
                            }
                        }

                        item {
                            InsightSectionCard(
                                title = "Followers",
                                icon = Icons.Outlined.Group,
                                headline = "${insights.followersCount}",
                                subtitle = "+$periodNewFollowers new in ${
                                    if (selectedRange == InsightsRange.CUSTOM) "${customDays}d" else selectedRange.label
                                }  •  Close Friends: ${insights.closeFriendsCount}"
                            )
                        }

                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showContentDetail = true }
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(Icons.Outlined.BarChart, contentDescription = null)
                                            Column {
                                                Text(
                                                    text = "Content You Shared",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    text = "${periodItems.size} items (Reels, Posts & Stories) — Tap to filter & sort",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = "Open Content You Shared"
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        MiniMetricBox(
                                            "Reels",
                                            periodItems.count { it.type == "reel" },
                                            Modifier.weight(1f)
                                        )
                                        MiniMetricBox(
                                            "Posts",
                                            periodItems.count { it.type == "post" },
                                            Modifier.weight(1f)
                                        )
                                        MiniMetricBox(
                                            "Stories",
                                            periodItems.count { it.type == "story" },
                                            Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val filteredAndSorted = remember(
                        periodItems,
                        contentTypeFilter,
                        sortBy,
                        selectedMetric
                    ) {
                        val typeFiltered = when (contentTypeFilter) {
                            ContentTypeFilter.ALL -> periodItems
                            ContentTypeFilter.REEL -> periodItems.filter { it.type == "reel" }
                            ContentTypeFilter.POST -> periodItems.filter { it.type == "post" }
                            ContentTypeFilter.STORY -> periodItems.filter { it.type == "story" }
                        }
                        val metricValue: (ContentInsightItemDto) -> Int = { item ->
                            when (selectedMetric) {
                                ContentMetric.VIEWS -> item.viewsCount
                                ContentMetric.FOLLOWS -> item.followsCount
                                ContentMetric.SHARES -> item.sharesCount
                                ContentMetric.VIEWERS -> item.viewsCount
                            }
                        }
                        when (sortBy) {
                            ContentSortBy.HIGHEST -> typeFiltered.sortedByDescending(metricValue)
                            ContentSortBy.LOWEST -> typeFiltered.sortedBy(metricValue)
                            ContentSortBy.NEWEST -> typeFiltered.sortedByDescending { it.createdAtMillis }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            RangeChipsRow(
                                selectedRange = selectedRange,
                                customDays = customDays,
                                onSelectRange = { selectedRange = it },
                                onSelectCustomDays = { customDays = it }
                            )
                        }

                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.FilterList,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Content Type",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ContentTypeFilter.entries.forEach { filter ->
                                            FilterChip(
                                                selected = contentTypeFilter == filter,
                                                onClick = { contentTypeFilter = filter },
                                                label = { Text(filter.label) }
                                            )
                                        }
                                    }

                                    Text(
                                        text = "Sort by",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ContentSortBy.entries.forEach { option ->
                                            FilterChip(
                                                selected = sortBy == option,
                                                onClick = { sortBy = option },
                                                label = { Text(option.label) }
                                            )
                                        }
                                    }

                                    Text(
                                        text = "Metric",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ContentMetric.entries.forEach { metric ->
                                            FilterChip(
                                                selected = selectedMetric == metric,
                                                onClick = { selectedMetric = metric },
                                                label = { Text(metric.label) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (filteredAndSorted.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No shared content in this range yet.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            items(filteredAndSorted, key = { it.id }) { item ->
                                ContentInsightRow(
                                    item = item,
                                    highlightedMetric = selectedMetric,
                                    resolveUrl = resolveUrl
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
private fun RangeChipsRow(
    selectedRange: InsightsRange,
    customDays: Int,
    onSelectRange: (InsightsRange) -> Unit,
    onSelectCustomDays: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InsightsRange.entries.forEach { range ->
                FilterChip(
                    selected = selectedRange == range,
                    onClick = { onSelectRange(range) },
                    label = {
                        Text(
                            if (range == InsightsRange.CUSTOM && selectedRange == InsightsRange.CUSTOM) {
                                "Custom (${customDays}d)"
                            } else {
                                range.label
                            }
                        )
                    }
                )
            }
        }
        if (selectedRange == InsightsRange.CUSTOM) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Window:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                listOf(1, 7, 14, 60, 90).forEach { days ->
                    AssistChip(
                        onClick = { onSelectCustomDays(days) },
                        label = { Text("${days}d") },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = if (customDays == days) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun InsightSectionCard(
    title: String,
    icon: ImageVector,
    headline: String,
    subtitle: String,
    extra: @Composable (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = headline,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            extra?.invoke()
        }
    }
}

@Composable
private fun MiniMetricBox(label: String, value: Int, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ContentInsightRow(
    item: ContentInsightItemDto,
    highlightedMetric: ContentMetric,
    resolveUrl: (String) -> String
) {
    val primaryValue = when (highlightedMetric) {
        ContentMetric.VIEWS -> "${item.viewsCount} views"
        ContentMetric.FOLLOWS -> "${item.followsCount} follows"
        ContentMetric.SHARES -> "${item.sharesCount} shares"
        ContentMetric.VIEWERS -> "${item.viewsCount} viewers"
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (item.thumbUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageCompressor.toCoilModel(resolveUrl(item.thumbUrl)),
                        contentDescription = item.caption,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Outlined.PlayCircle, contentDescription = null)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = item.type.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = item.caption.ifBlank { "${item.type.replaceFirstChar { it.uppercase() }} item" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "Views: ${item.viewsCount}  ·  Follows: ${item.followsCount}  ·  Shares: ${item.sharesCount}  ·  Likes: ${item.likesCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = primaryValue,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
