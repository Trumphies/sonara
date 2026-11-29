package com.sonara.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonara.app.data.PlayEvents
import com.sonara.app.data.StatsCard
import com.sonara.app.data.YearAggregatesLogic
import com.sonara.app.data.YearCardDesign
import com.sonara.app.data.mostPlayedArtists
import com.sonara.app.data.mostPlayedTracks
import com.sonara.app.ui.ArusBackButton
import com.sonara.app.ui.ContentMargin
import com.sonara.app.ui.PrimaryButton
import com.sonara.app.ui.SonaraState
import com.sonara.app.ui.showToast
import com.sonara.app.ui.theme.Corners
import com.sonara.app.ui.theme.CurrentTokens
import com.sonara.app.ui.theme.InkBlack
import com.sonara.app.ui.theme.InkMuted
import com.sonara.app.ui.theme.PaperOutline
import com.sonara.app.ui.theme.PaperSurface
import com.sonara.app.ui.theme.Type
import com.sonara.app.ui.theme.displayCased
import kotlinx.coroutines.launch

@Composable
fun StatsScreen(
    state: SonaraState,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playCounts = remember { state.store.playCounts() }
    val likedCount = remember { state.store.likedTracks().size }
    val syncState by state.sync.uiState.collectAsState()
    val aggregates = remember(syncState.lastSyncedAtMs, syncState.pending) {
        state.store.yearAggregates()
    }
    val year = PlayEvents.yearOf(System.currentTimeMillis())
    val yearStats = remember(aggregates, year) {
        YearAggregatesLogic.buildYearStats(aggregates, year)
    }
    val streak = remember(aggregates) {
        YearAggregatesLogic.streaks(aggregates, System.currentTimeMillis())
    }
    val sinceLabel = remember(aggregates) { YearAggregatesLogic.sinceLabel(aggregates) }
    val dominantPart = remember(aggregates, year) {
        YearAggregatesLogic.dominantDayPart(aggregates, year)
    }
    var design by remember { mutableStateOf(state.store.yearCardDesign) }
    val totalPlays = remember(playCounts) { playCounts.sumOf { it.count } }
    val topTracks = remember(playCounts) { mostPlayedTracks(playCounts, 5) }
    val topArtists = remember(playCounts) { mostPlayedArtists(playCounts, 5) }
    val tasteProfile = remember { state.tasteProfileNow() }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ContentMargin, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArusBackButton(onClick = onBack)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Your stats",
                    fontSize = Type.screenTitle,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = InkBlack,
                    modifier = Modifier.weight(1f),
                )
                if (yearStats.hasData) {
                    IconButton(onClick = {
                        scope.launch {
                            val ok = StatsCard.share(context, yearStats, year, streak, design)
                            if (!ok) showToast(context, "Couldn't share the year card.")
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = "Share year card",
                            tint = InkBlack,
                        )
                    }
                }
            }
        }
        item {
            StatsSectionHeader("Your taste")
            if (!tasteProfile.hasData) {
                Text(
                    "No taste yet — play a few songs, like some, or follow " +
                        "artists, and your taste will show up here. " +
                        "Based on your last 2,000 plays on this device.",
                    fontSize = 14.sp,
                    color = InkMuted,
                    modifier = Modifier.padding(horizontal = ContentMargin, vertical = 8.dp),
                )
            } else {
                for (artist in tasteProfile.topArtists) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ContentMargin, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            artist.artist,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkBlack,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (artist.plays == 1) "1 play" else "${artist.plays} plays",
                            fontSize = 13.sp,
                            color = InkMuted,
                        )
                    }
                }
                if (tasteProfile.clusters.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    for (cluster in tasteProfile.clusters) {
                        Text(
                            "Artist cluster — ${cluster.artist}" +
                                if (cluster.topTracks.isEmpty()) "" else
                                    ": " + cluster.topTracks.joinToString(", "),
                            fontSize = 13.sp,
                            color = InkMuted,
                            modifier = Modifier.padding(horizontal = ContentMargin, vertical = 2.dp),
                        )
                    }
                    Text(
                        "Clusters group an artist with its most-played songs. " +
                            "SONARA does not detect genres.",
                        fontSize = 13.sp,
                        color = InkMuted,
                        modifier = Modifier.padding(horizontal = ContentMargin, vertical = 2.dp),
                    )
                }
                tasteProfile.topEra?.let { era ->
                    Text(
                        "Most-played era: $era",
                        fontSize = 14.sp,
                        color = InkMuted,
                        modifier = Modifier.padding(horizontal = ContentMargin, vertical = 2.dp),
                    )
                }
                tasteProfile.dominantDayPart?.let { part ->
                    Text(
                        "You mostly listen in the $part",
                        fontSize = 14.sp,
                        color = InkMuted,
                        modifier = Modifier.padding(horizontal = ContentMargin, vertical = 2.dp),
                    )
                }
                tasteProfile.freshnessLine?.let { line ->
                    Text(
                        line,
                        fontSize = 14.sp,
                        color = InkMuted,
                        modifier = Modifier.padding(horizontal = ContentMargin, vertical = 2.dp),
                    )
                }
                Text(
                    "Based on your last 2,000 plays on this device. " +
                        "Your taste stays on this device — it is not synced.",
                    fontSize = 13.sp,
                    color = InkMuted,
                    modifier = Modifier.padding(horizontal = ContentMargin, vertical = 8.dp),
                )
            }
        }
        item {
            Text(
                displayCased("Your $year", CurrentTokens),
                fontSize = 20.sp,
                fontFamily = CurrentTokens.displayFont,
                letterSpacing = CurrentTokens.displayLetterSpacing,
                fontWeight = FontWeight.Black,
                color = InkBlack,
                modifier = Modifier.padding(
                    start = ContentMargin,
                    end = ContentMargin,
                    top = 8.dp,
                    bottom = 6.dp,
                ),
            )
        }
        if (!yearStats.hasData) {
            item {
                val restoring = syncState.signedIn && syncState.lastSyncedAtMs == null
                Text(
                    if (restoring) {
                        "Restoring your listening history — your year " +
                            "card will appear once sync finishes."
                    } else {
                        "No plays recorded yet in $year. Plays count here from " +
                            "v1.0.6 onward — play a song and it will show up."
                    },
                    fontSize = 14.sp,
                    color = InkMuted,
                    modifier = Modifier.padding(horizontal = ContentMargin, vertical = 8.dp),
                )
            }
        } else {
            item {
                Row(Modifier.padding(horizontal = ContentMargin)) {
                    StatTile(
                        value = "${yearStats.plays}",
                        label = if (yearStats.plays == 1) "play" else "plays",
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    StatTile(
                        value = "${yearStats.minutes}",
                        label = "minutes",
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (yearStats.knownDurationPlays < yearStats.plays) {
                    Text(
                        "Listening time counts only the ${yearStats.knownDurationPlays} of " +
                            "${yearStats.plays} plays with known lengths.",
                        fontSize = 13.sp,
                        color = InkMuted,
                        modifier = Modifier.padding(horizontal = ContentMargin),
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    "${streak.current}-day streak · longest ${streak.longest} days",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkBlack,
                    modifier = Modifier.padding(horizontal = ContentMargin),
                )
                if (sinceLabel != null) {
                    Text(
                        "Plays recorded since $sinceLabel.",
                        fontSize = 13.sp,
                        color = InkMuted,
                        modifier = Modifier.padding(horizontal = ContentMargin, vertical = 2.dp),
                    )
                }
                if (dominantPart != null) {
                    Text(
                        "You mostly listen in the $dominantPart",
                        fontSize = 13.sp,
                        color = InkMuted,
                        modifier = Modifier.padding(horizontal = ContentMargin, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = ContentMargin),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (d in YearCardDesign.entries) {
                        val picked = design == d
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (picked) InkBlack else PaperSurface)
                                .border(
                                    1.dp,
                                    if (picked) InkBlack else PaperOutline,
                                    RoundedCornerShape(99.dp),
                                )
                                .clickable {
                                    design = d
                                    state.store.yearCardDesign = d
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                d.displayName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (picked) PaperSurface else InkBlack,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    text = "Share year card",
                    onClick = {
                        scope.launch {
                            val ok = StatsCard.share(context, yearStats, year, streak, design)
                            if (!ok) showToast(context, "Couldn't share the year card.")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ContentMargin),
                )
                Spacer(Modifier.height(4.dp))
            }
            if (yearStats.topArtists.isNotEmpty()) {
                item {
                    StatsSectionHeader("Top artists this year")
                }
                items(yearStats.topArtists.size) { i ->
                    val a = yearStats.topArtists[i]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ContentMargin, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${i + 1}.",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkMuted,
                            modifier = Modifier.width(28.dp),
                        )
                        Text(
                            a.artist,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkBlack,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (a.plays == 1) "1 play" else "${a.plays} plays",
                            fontSize = 13.sp,
                            color = InkMuted,
                        )
                    }
                }
            }
            if (yearStats.topTracks.isNotEmpty()) {
                item {
                    StatsSectionHeader("Top songs this year")
                }
                items(yearStats.topTracks.size) { i ->
                    val t = yearStats.topTracks[i]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ContentMargin, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${i + 1}.",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkMuted,
                            modifier = Modifier.width(28.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                t.title,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = InkBlack,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (t.artist.isNotBlank()) {
                                Text(
                                    t.artist,
                                    fontSize = 13.sp,
                                    color = InkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            if (t.plays == 1) "1 play" else "${t.plays} plays",
                            fontSize = 13.sp,
                            color = InkMuted,
                        )
                    }
                }
            }
        }
        item {
            StatsSectionHeader("All time")
            if (totalPlays == 0) {
                Text(
                    "No plays counted yet — play a song and it will show up here.",
                    fontSize = 14.sp,
                    color = InkMuted,
                    modifier = Modifier.padding(horizontal = ContentMargin, vertical = 8.dp),
                )
            } else {
                Row(Modifier.padding(horizontal = ContentMargin)) {
                    StatTile(
                        value = "$totalPlays",
                        label = if (totalPlays == 1) "play" else "plays",
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    StatTile(
                        value = "$likedCount",
                        label = if (likedCount == 1) "liked song" else "liked songs",
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (topTracks.isNotEmpty()) {
            item {
                StatsSectionHeader("Most played")
            }
            items(topTracks.size) { i ->
                val pc = topTracks[i]
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ContentMargin, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}.",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkMuted,
                        modifier = Modifier.width(28.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            pc.track.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkBlack,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val artist = com.sonara.app.data.displayArtist(pc.track.artist)
                        if (artist.isNotBlank()) {
                            Text(
                                artist,
                                fontSize = 13.sp,
                                color = InkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        if (pc.count == 1) "1 play" else "${pc.count} plays",
                        fontSize = 13.sp,
                        color = InkMuted,
                    )
                }
            }
        }
        if (topArtists.isNotEmpty()) {
            item {
                StatsSectionHeader("Top artists")
            }
            items(topArtists.size) { i ->
                val a = topArtists[i]
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ContentMargin, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}.",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkMuted,
                        modifier = Modifier.width(28.dp),
                    )
                    Text(
                        a.artist,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkBlack,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (a.plays == 1) "1 play" else "${a.plays} plays",
                        fontSize = 13.sp,
                        color = InkMuted,
                    )
                }
            }
        }
        item {
            Row(
                Modifier.padding(horizontal = ContentMargin, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.BarChart,
                    contentDescription = null,
                    tint = InkMuted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Stats come only from plays on this device. " +
                        "Play counts started with v1.10.16; yearly plays with v1.0.6.",
                    fontSize = 13.sp,
                    color = InkMuted,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(Corners.card))
            .background(PaperSurface)
            .border(
                CurrentTokens.cardBorderWidth,
                PaperOutline,
                RoundedCornerShape(Corners.card),
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            value,
            fontSize = 28.sp,
            fontWeight = FontWeight.Black,
            color = InkBlack,
            maxLines = 1,
        )
        Text(
            label,
            fontSize = 13.sp,
            color = InkMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatsSectionHeader(title: String) {
    Text(
        displayCased(title, CurrentTokens),
        fontSize = 20.sp,
        fontFamily = CurrentTokens.displayFont,
        letterSpacing = CurrentTokens.displayLetterSpacing,
        fontWeight = FontWeight.Black,
        color = InkBlack,
        modifier = Modifier.padding(
            start = ContentMargin,
            end = ContentMargin,
            top = 16.dp,
            bottom = 2.dp,
        ),
    )
}
