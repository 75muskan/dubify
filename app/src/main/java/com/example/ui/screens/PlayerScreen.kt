package com.example.ui.screens

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.core.DubbingTtsController
import com.example.core.DubifyStrings
import com.example.core.OutputMode
import com.example.data.model.DubbedMediaItem
import com.example.data.model.SubtitleCue
import com.example.data.model.TimestampBookmark
import com.example.data.model.formatDurationClock
import com.example.ui.components.LanguagePillBadge
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    item: DubbedMediaItem,
    strings: DubifyStrings,
    onBack: () -> Unit,
    onUpdatePosition: (String, Long) -> Unit,
    onAddBookmark: (String, Long, String) -> Unit,
    onRemoveBookmark: (String, String) -> Unit,
    onDownloadPackage: (DubbedMediaItem) -> Unit,
    onShareSrt: (DubbedMediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val hasPlayableVideo = !item.playableMediaUri.isNullOrBlank()

    val ttsController = remember(item.id) {
        DubbingTtsController(context).apply {
            setTargetLanguage(item.targetLanguage)
        }
    }

    var dubbingEnabled by remember(item.id) {
        mutableStateOf(item.outputMode == OutputMode.DUBBED_AND_SUBTITLES)
    }
    var muteOriginalAudio by remember(item.id) {
        mutableStateOf(item.outputMode == OutputMode.DUBBED_AND_SUBTITLES)
    }
    var speechRate by remember { mutableFloatStateOf(1.0f) }

    val totalDurationMs = remember(item.id, item.durationMs, item.cues) {
        maxOf(item.durationMs, item.cues.lastOrNull()?.endMs ?: 16_000L).coerceAtLeast(1_000L)
    }

    var currentPositionMs by remember(item.id) {
        mutableLongStateOf(item.lastPositionMs.coerceIn(0L, totalDurationMs))
    }
    var isPlaying by remember(item.id) { mutableStateOf(false) }
    var selectedTabIndex by remember { mutableIntStateOf(0) }

    val exoPlayer = remember(item.id, item.playableMediaUri) {
        if (hasPlayableVideo) {
            ExoPlayer.Builder(context).build().apply {
                val mediaUri = Uri.parse(item.playableMediaUri)
                setMediaItem(MediaItem.fromUri(mediaUri))
                prepare()
                if (item.lastPositionMs in 1500L until (totalDurationMs - 1000L)) {
                    seekTo(item.lastPositionMs)
                }
            }
        } else {
            null
        }
    }

    LaunchedEffect(exoPlayer, dubbingEnabled, muteOriginalAudio) {
        exoPlayer?.volume = if (dubbingEnabled && muteOriginalAudio) 0.05f else 1.0f
    }

    DisposableEffect(item.id) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    ttsController.stop()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                    ttsController.resetCueTracking()
                }
            }
        }
        exoPlayer?.addListener(listener)

        onDispose {
            val finalPos = exoPlayer?.currentPosition ?: currentPositionMs
            onUpdatePosition(item.id, finalPos)
            exoPlayer?.removeListener(listener)
            exoPlayer?.release()
            ttsController.release()
        }
    }

    // Playback position ticker & TTS synchronization
    LaunchedEffect(item.id, exoPlayer, isPlaying, dubbingEnabled, speechRate) {
        var ticksSinceSave = 0
        while (true) {
            if (exoPlayer != null) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                currentPositionMs = pos
                val playingNow = exoPlayer.isPlaying
                isPlaying = playingNow
                ttsController.onPlaybackPosition(
                    positionMs = pos,
                    isPlaying = playingNow,
                    dubbingEnabled = dubbingEnabled,
                    speechRate = speechRate,
                    cues = item.cues
                )
            } else if (isPlaying) {
                val next = (currentPositionMs + 150L).coerceAtMost(totalDurationMs)
                currentPositionMs = next
                ttsController.onPlaybackPosition(
                    positionMs = next,
                    isPlaying = true,
                    dubbingEnabled = dubbingEnabled,
                    speechRate = speechRate,
                    cues = item.cues
                )
                if (next >= totalDurationMs) {
                    isPlaying = false
                    ttsController.resetCueTracking()
                }
            }
            ticksSinceSave++
            if (ticksSinceSave >= 20 && isPlaying) {
                ticksSinceSave = 0
                onUpdatePosition(item.id, currentPositionMs)
            }
            delay(150L)
        }
    }

    val activeCue: SubtitleCue? = remember(currentPositionMs, item.cues) {
        item.cues.firstOrNull { currentPositionMs in it.startMs..it.endMs }
            ?: item.cues.lastOrNull { currentPositionMs >= it.startMs }
                ?.takeIf { currentPositionMs <= it.endMs + 1200L }
    }

    fun seekToPosition(targetMs: Long, speakCueNow: Boolean = false) {
        val clamped = targetMs.coerceIn(0L, totalDurationMs)
        currentPositionMs = clamped
        exoPlayer?.seekTo(clamped)
        ttsController.resetCueTracking()
        if (speakCueNow && dubbingEnabled) {
            val targetCue = item.cues.firstOrNull { clamped in it.startMs..it.endMs }
            if (targetCue != null) {
                ttsController.speakSingleCue(targetCue, speechRate)
            }
        }
    }

    fun togglePlayPause() {
        if (exoPlayer != null) {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            } else {
                if (exoPlayer.playbackState == Player.STATE_ENDED) {
                    exoPlayer.seekTo(0L)
                    ttsController.resetCueTracking()
                }
                exoPlayer.play()
            }
        } else {
            if (isPlaying) {
                isPlaying = false
                ttsController.stop()
            } else {
                if (currentPositionMs >= totalDurationMs - 200L) {
                    currentPositionMs = 0L
                    ttsController.resetCueTracking()
                }
                isPlaying = true
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top bar with back arrow & saved badge
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("player_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    LanguagePillBadge(
                        code = item.targetLanguage.badgeCode,
                        label = item.targetLanguage.nativeLabel
                    )
                }
            }

            // Video / Narrator Stage with Live Synchronized Subtitles
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .aspectRatio(16f / 9f)
                        .clip(MaterialTheme.shapes.large)
                        .background(Color(0xFF0A0F1E))
                ) {
                    if (exoPlayer != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = exoPlayer
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                }
                            },
                            update = { view ->
                                if (view.player !== exoPlayer) {
                                    view.player = exoPlayer
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // Web content / article narrator stage
                        if (!item.posterUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = item.posterUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Image(
                                painter = painterResource(id = R.drawable.img_sample_poster),
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0x990A0F1E), Color(0xCC0A0F1E))
                                    )
                                )
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.9f),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = strings.webArticleReaderBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    // Center Play/Pause overlay button
                    Surface(
                        onClick = { togglePlayPause() },
                        shape = CircleShape,
                        color = Color(0x990F172A),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(56.dp)
                            .testTag("player_play_pause_overlay")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    // Live Dubbed Indicator Top-Right
                    if (dubbingEnabled) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.92f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = strings.dubbedVoiceActive,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    // Real-time Synchronized Subtitle Overlay
                    AnimatedVisibility(
                        visible = activeCue != null,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        if (activeCue != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xD9090D16),
                                modifier = Modifier.testTag("live_subtitle_overlay")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = activeCue.translatedText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        textAlign = TextAlign.Center
                                    )
                                    if (activeCue.originalText.isNotBlank() &&
                                        activeCue.originalText != activeCue.translatedText
                                    ) {
                                        Text(
                                            text = activeCue.originalText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFCBD5E1),
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Custom Studio Controls Card
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Slider(
                            value = currentPositionMs.toFloat().coerceIn(0f, totalDurationMs.toFloat()),
                            onValueChange = { seekToPosition(it.toLong()) },
                            valueRange = 0f..totalDurationMs.toFloat(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("player_seek_slider")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatDurationClock(currentPositionMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatDurationClock(totalDurationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Playback transport + bookmark row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = { seekToPosition(currentPositionMs - 5_000L) },
                                    modifier = Modifier.testTag("player_rewind_5s")
                                ) {
                                    Icon(Icons.Rounded.Replay5, contentDescription = "Rewind 5s")
                                }
                                Surface(
                                    onClick = { togglePlayPause() },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("player_play_pause_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlaying) "Pause" else "Play",
                                            tint = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { seekToPosition(currentPositionMs + 5_000L) },
                                    modifier = Modifier.testTag("player_forward_5s")
                                ) {
                                    Icon(Icons.Rounded.Forward5, contentDescription = "Forward 5s")
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    val label = activeCue?.translatedText?.take(42)
                                        ?: "Moment ${formatDurationClock(currentPositionMs)}"
                                    onAddBookmark(item.id, currentPositionMs, label)
                                },
                                modifier = Modifier.testTag("add_bookmark_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(strings.addBookmark)
                            }
                        }

                        // Audio Dubbing, Mute Original, and Voice Speed toggles
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = dubbingEnabled,
                                onClick = {
                                    dubbingEnabled = !dubbingEnabled
                                    if (!dubbingEnabled) ttsController.stop()
                                },
                                label = {
                                    Text(
                                        if (dubbingEnabled) strings.dubbedVoiceActive else strings.subtitlesOnlyActive
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (dubbingEnabled) Icons.Rounded.RecordVoiceOver else Icons.Rounded.Subtitles,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier.testTag("toggle_dubbing_chip")
                            )

                            if (hasPlayableVideo && dubbingEnabled) {
                                FilterChip(
                                    selected = muteOriginalAudio,
                                    onClick = { muteOriginalAudio = !muteOriginalAudio },
                                    label = { Text(strings.muteOriginalAudio) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (muteOriginalAudio) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }

                            FilterChip(
                                selected = speechRate != 1.0f,
                                onClick = {
                                    speechRate = when (speechRate) {
                                        1.0f -> 1.15f
                                        1.15f -> 0.85f
                                        else -> 1.0f
                                    }
                                },
                                label = { Text("${speechRate}x") }
                            )
                        }
                    }
                }
            }

            // Download Package + Share SRT + Saved to Library indicator
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = strings.savedToLibraryBadge,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onDownloadPackage(item) },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("download_package_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.downloadPackage, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = { onShareSrt(item) },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.testTag("share_srt_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.shareSrt)
                        }
                    }
                }
            }

            // Tabbed Synced Transcript & Bookmarks
            item {
                TabRow(
                    selectedTabIndex = selectedTabIndex,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(MaterialTheme.shapes.medium)
                ) {
                    Tab(
                        selected = selectedTabIndex == 0,
                        onClick = { selectedTabIndex = 0 },
                        text = { Text("${strings.cuesTabTitle} (${item.cues.size})") }
                    )
                    Tab(
                        selected = selectedTabIndex == 1,
                        onClick = { selectedTabIndex = 1 },
                        text = { Text("${strings.bookmarksTabTitle} (${item.bookmarks.size})") }
                    )
                }
            }

            if (selectedTabIndex == 0) {
                items(item.cues, key = { "cue_${it.index}" }) { cue ->
                    val isActive = activeCue?.index == cue.index
                    CueTimelineRow(
                        cue = cue,
                        isActive = isActive,
                        onClick = { seekToPosition(cue.startMs, speakCueNow = true) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            } else {
                if (item.bookmarks.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Text(
                                text = strings.noBookmarksYet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                } else {
                    items(item.bookmarks, key = { it.id }) { bm ->
                        BookmarkRow(
                            bookmark = bm,
                            onSeek = { seekToPosition(bm.positionMs, speakCueNow = true) },
                            onDelete = { onRemoveBookmark(item.id, bm.id) },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CueTimelineRow(
    cue: SubtitleCue,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("cue_row_${cue.index}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = formatDurationClock(cue.startMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = cue.translatedText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (cue.originalText.isNotBlank()) {
                    Text(
                        text = cue.originalText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarkRow(
    bookmark: TimestampBookmark,
    onSeek: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onSeek)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = formatDurationClock(bookmark.positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = bookmark.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete bookmark",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
