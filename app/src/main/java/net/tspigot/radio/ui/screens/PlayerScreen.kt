package net.tspigot.radio.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.createBitmap
import net.tspigot.radio.ui.activities.BookmarksActivity
import net.tspigot.radio.ui.activities.HistoryActivity
import net.tspigot.radio.R
import net.tspigot.radio.ui.theme.TSpigotRadioTheme
import net.tspigot.radio.ui.viewmodel.PlayerUiState
import net.tspigot.radio.ui.viewmodel.ChatUiState
import net.tspigot.radio.util.SongColors
import net.tspigot.radio.util.parseSongTitle
import net.tspigot.radio.ui.activities.SettingsActivity

private const val IMAGE_FADE_DURATION_MS = 5000
private val SONG_COVER_SIZE = 168.dp
private val SONG_COVER_CORNER_RADIUS = 12.dp
private const val COVER_MAX_ZOOM = 4f
private const val COVER_DOUBLE_TAP_ZOOM = 2.5f

@Composable
private fun SongCoverDisplay(
    coverArt: Bitmap?,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var displayedCover by remember { mutableStateOf(coverArt) }
    if (coverArt != null) {
        displayedCover = coverArt
    }

    AnimatedVisibility(
        visible = coverArt != null,
        enter = fadeIn(tween(800)) + expandVertically(
            animationSpec = tween(500),
            expandFrom = Alignment.CenterVertically
        ),
        exit = fadeOut(tween(600)) + shrinkVertically(
            animationSpec = tween(500),
            shrinkTowards = Alignment.CenterVertically
        ),
        modifier = modifier
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                onClick = onClick,
                enabled = coverArt != null,
                shape = RoundedCornerShape(SONG_COVER_CORNER_RADIUS),
                color = Color.Transparent,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                modifier = Modifier.size(SONG_COVER_SIZE)
            ) {
                AnimatedContent(
                    targetState = displayedCover,
                    transitionSpec = {
                        fadeIn(tween(600)).togetherWith(fadeOut(tween(400)))
                    },
                    label = "songCover"
                ) { bitmap ->
                    if (bitmap != null) {
                        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = stringResource(R.string.content_desc_song_cover, title),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun FullScreenCoverDialog(
    coverArt: Bitmap,
    title: String,
    artist: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        FullScreenCoverContent(
            coverArt = coverArt,
            title = title,
            artist = artist,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun FullScreenCoverContent(
    coverArt: Bitmap,
    title: String,
    artist: String,
    onDismiss: () -> Unit,
) {
    val imageBitmap = remember(coverArt) { coverArt.asImageBitmap() }
    val (parsedTitle, _) = remember(title) { parseSongTitle(title) }
    var scale by remember(coverArt) { mutableFloatStateOf(1f) }
    var offset by remember(coverArt) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.92f))
            .onSizeChanged { containerSize = it }
            .pointerInput(coverArt) {
                detectTapGestures(
                    onTap = {
                        if (scale <= 1f) {
                            onDismiss()
                        }
                    },
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = COVER_DOUBLE_TAP_ZOOM
                        }
                    }
                )
            }
            .pointerInput(coverArt) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, COVER_MAX_ZOOM)
                    scale = newScale
                    if (newScale <= 1f) {
                        offset = Offset.Zero
                    } else {
                        val maxOffsetX = (containerSize.width * (newScale - 1f)) / 2f
                        val maxOffsetY = (containerSize.height * (newScale - 1f)) / 2f
                        offset = Offset(
                            x = (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                            y = (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                        )
                    }
                }
            }
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = stringResource(R.string.content_desc_song_cover, title),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 64.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )

        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(12.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
        ) {
            Icon(
                painter = painterResource(id = R.drawable.close),
                contentDescription = stringResource(R.string.action_close),
                tint = Color.White
            )
        }

        AnimatedVisibility(
            visible = scale <= 1.05f,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = parsedTitle,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontStyle = FontStyle.Italic,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (artist.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.track_by_artist, artist),
                        color = SongColors.Artist,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SongInfoDisplay(
    mainTitle: String,
    mainArtist: String,
    otherTracks: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    val (parsedTitle, bracketPart) = remember(mainTitle) { parseSongTitle(mainTitle) }

    Box(
        modifier = modifier
            .padding(horizontal = 24.dp)
    ) {
        SelectionContainer() {
            Column(
                horizontalAlignment = Alignment.Start,
                modifier = Modifier.animateContentSize()
            ) {
                AnimatedContent(
                    targetState = parsedTitle to bracketPart,
                    transitionSpec = { fadeTitleTransition() },
                    label = "mainTitle"
                ) { (title, bracket) ->
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                                append(title)
                            }
                            if (bracket != null) {
                                append(" ")
                                withStyle(
                                    SpanStyle(
                                        fontStyle = FontStyle.Italic, color = SongColors.Bracket
                                    )
                                ) {
                                    append(bracket)
                                }
                            }
                        },
                        fontSize = 20.sp,
                        textAlign = TextAlign.Start,
                        softWrap = true
                    )
                }

                AnimatedVisibility(
                    visible = mainArtist.isNotBlank(),
                    enter = fadeIn(tween(3000)),
                    exit = fadeOut(tween(2000))
                ) {
                    AnimatedContent(
                        targetState = mainArtist,
                        transitionSpec = { fadeTitleTransition() },
                        label = "mainArtist"
                    ) { artist ->
                        Text(
                            text = stringResource(R.string.track_by_artist, artist),
                            color = SongColors.Artist,
                            textAlign = TextAlign.Start,
                            softWrap = true
                        )
                    }
                }

                AnimatedVisibility(
                    visible = otherTracks.isNotEmpty(),
                    enter = fadeIn(tween(3000)) + expandVertically(tween(3000)),
                    exit = fadeOut(tween(2000)) + shrinkVertically(tween(2000))
                ) {

                    Column {
                        Text(
                            text = stringResource(R.string.track_with),
                            color = Color(0xFF888888),
                            softWrap = true,
                            modifier = Modifier.padding(start = 8.dp)
                        )

                        otherTracks.forEach { (otherTitle, otherArtist) ->
                            key(otherTitle, otherArtist) {
                                AnimatedContent(
                                    targetState = otherTitle to otherArtist,
                                    transitionSpec = { fadeTitleTransition() },
                                    label = "otherTrack"
                                ) { (title, artist) ->
                                    val byArtist = if (artist.isNotBlank()) {
                                        stringResource(R.string.track_by_artist, artist)
                                    } else {
                                        null
                                    }
                                    Text(
                                        text = buildAnnotatedString {
                                            withStyle(
                                                SpanStyle(
                                                    fontWeight = FontWeight.Bold,
                                                    fontStyle = FontStyle.Italic
                                                )
                                            ) {
                                                append(title)
                                            }
                                            if (byArtist != null) {
                                                append(" ")
                                                withStyle(
                                                    SpanStyle(
                                                        fontWeight = FontWeight.Normal,
                                                        fontStyle = FontStyle.Normal,
                                                        color = SongColors.Artist
                                                    )
                                                ) {
                                                    append(byArtist)
                                                }
                                            }
                                        },
                                        fontSize = 16.sp,
                                        textAlign = TextAlign.Start,
                                        softWrap = true
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun fadeTitleTransition(): ContentTransform =
    (fadeIn(tween(3000))
            + slideInVertically(tween(3000))
    { height -> height / 4 })
        .togetherWith(fadeOut(tween(2000))
                + slideOutVertically(tween(2000))
        { height -> -height / 4 })

@Composable
private fun BoxScope.FloatingBookmarkIcon(onFinished: () -> Unit) {
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        progress.animateTo(1f,
            animationSpec = tween(durationMillis = 1200, easing = LinearOutSlowInEasing))
        onFinished()
    }

    Icon(
        painter = painterResource(id = R.drawable.bookmark_add),
        contentDescription = null,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .graphicsLayer {
                val p = progress.value
                translationY = (-8f - (p * 40f)).dp.toPx()
                alpha = 1f - p
            }
    )
}

@Composable
private fun PlayerNavButtons(context: Context) {
    Row {
        IconButton(
            onClick = {
                context.startActivity(Intent(context, SettingsActivity::class.java))
            }
        ) {
            Icon(
                painter = painterResource(id = R.drawable.settings),
                contentDescription = stringResource(R.string.title_settings)
            )
        }

        IconButton(
            onClick = {
                context.startActivity(
                    Intent(context, HistoryActivity::class.java)
                )
            }
        ) {
            Icon(
                painter = painterResource(id = R.drawable.music_history),
                contentDescription = stringResource(R.string.title_history)
            )
        }

        IconButton(
            onClick = {
                context.startActivity(
                    Intent(context, BookmarksActivity::class.java)
                )
            }
        ) {
            Icon(
                painter = painterResource(id = R.drawable.bookmarks),
                contentDescription = stringResource(R.string.title_activity_bookmarks)
            )
        }
    }
}

@Composable
private fun PlayerContent(
    state: PlayerUiState,
    chatConnected: Boolean,
    sloganText: String,
    sloganAlpha: Animatable<Float, AnimationVector1D>,
    sloganBackgroundAlphaProvider: () -> Float,
    backgroundImage: Bitmap?,
    backgroundImageAlpha: Animatable<Float, AnimationVector1D>,
    blurRadius: Dp,
    floatingBookmarkIds: List<Long>,
    contentInsets: WindowInsets,
    onTogglePlayback: () -> Unit,
    onLike: () -> Unit,
    onCoverClick: () -> Unit,
    onFloatingBookmarkFinished: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Box(modifier = modifier.fillMaxSize()) {
        backgroundImage?.let { image ->
            val bitmap = remember(image) { image.asImageBitmap() }
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .graphicsLayer { alpha = backgroundImageAlpha.value }
                    .blur(blurRadius)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(contentInsets)
        ) {
            SloganWithFloatingNavButtons(
                sloganText = sloganText,
                sloganAlphaProvider = { sloganAlpha.value },
                sloganBackgroundAlphaProvider = sloganBackgroundAlphaProvider,
                blurRadius = blurRadius
            ) {
                PlayerNavButtons(context)
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    SongCoverDisplay(
                        coverArt = state.coverArt,
                        title = state.mainTitle,
                        onClick = onCoverClick
                    )

                    SongInfoDisplay(
                        mainTitle = state.mainTitle,
                        mainArtist = state.mainArtist,
                        otherTracks = state.otherTracks
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = state.connected,
                            onClick = onTogglePlayback
                        ) {
                            Text(
                                text = when {
                                    !state.connected -> stringResource(R.string.action_connecting)
                                    state.userWantsPlaying -> stringResource(R.string.action_pause)
                                    else -> stringResource(R.string.action_play)
                                }
                            )
                        }

                        Box {
                            IconButton(
                                enabled = chatConnected,
                                onClick = onLike
                            ) {
                                Icon(
                                    painter = painterResource(
                                        id = if (state.isFavorited) {
                                            R.drawable.favorite_filled
                                        } else {
                                            R.drawable.favorite
                                        }
                                    ),
                                    contentDescription = if (state.isFavorited) {
                                        stringResource(R.string.content_desc_liked)
                                    } else {
                                        stringResource(R.string.content_desc_like)
                                    }
                                )
                            }

                            floatingBookmarkIds.forEach { id ->
                                key(id) {
                                    FloatingBookmarkIcon(onFinished = { onFloatingBookmarkFinished(id) })
                                }
                            }
                        }
                    }

                    if (state.statusMessage != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = state.statusMessage)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    chatState: ChatUiState,
    onTogglePlayback: () -> Unit,
    onLike: () -> Boolean,
    onChatInputChange: (String) -> Unit,
    onSendChat: () -> Unit,
    onReconnectChat: () -> Unit,
    onToggleChatTts: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

    val keyboardVisible = WindowInsets.isImeVisible

    val blurRadius by animateDpAsState(
        targetValue = if (keyboardVisible) 16.dp else 0.dp,
        animationSpec = tween(durationMillis = 250),
        label = "keyboardBlur"
    )

    var sloganText by remember { mutableStateOf("") }

    val sloganBackgroundAlpha by animateFloatAsState(
        targetValue = if (keyboardVisible || sloganText.isBlank()) 0f else 0.35f,
        animationSpec = tween(durationMillis = 250),
        label = "sloganBackgroundAlpha"
    )

    val sloganAlpha = remember { Animatable(0f) }

    // Keep crossfade animation state local; image fetching belongs to the ViewModel.
    var backgroundImage by remember { mutableStateOf<Bitmap?>(null) }
    val backgroundImageAlpha = remember { Animatable(0f) }

    var floatingBookmarkIds by remember { mutableStateOf<List<Long>>(emptyList()) }

    LaunchedEffect(state.slogan) {
        sloganAlpha.animateTo(0f, animationSpec = tween(durationMillis = 3500))
        sloganText = state.slogan
        sloganAlpha.animateTo(1f, animationSpec = tween(durationMillis = 3500))
    }

    LaunchedEffect(state.backgroundImage) {
        state.backgroundImage?.let { image ->
            if (backgroundImage != null) {
                backgroundImageAlpha.animateTo(0f, animationSpec = tween(IMAGE_FADE_DURATION_MS))
            }
            backgroundImage = image
            backgroundImageAlpha.animateTo(0.5f, animationSpec = tween(IMAGE_FADE_DURATION_MS))
        }
    }

    var isChatExpanded by rememberSaveable { mutableStateOf(false) }
    var isCoverFullScreen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.coverArt) {
        if (state.coverArt == null) {
            isCoverFullScreen = false
        }
    }

    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val windowWidthDp = with(density) { windowSize.width.toDp() }
    val windowHeightDp = with(density) { windowSize.height.toDp() }
    val useSideBySideLayout = windowWidthDp >= 600.dp && windowWidthDp > windowHeightDp

    val rootModifier = modifier
        .fillMaxSize()
        .pointerInput(Unit) {
            detectTapGestures(onTap = {
                focusManager.clearFocus()
            })
        }

    val handleLike = {
        if (onLike()) {
            floatingBookmarkIds = floatingBookmarkIds + System.nanoTime()
        }
    }

    val handleCoverClick = {
        if (state.coverArt != null) {
            focusManager.clearFocus()
            isCoverFullScreen = true
        }
    }

    val handleFloatingBookmarkFinished: (Long) -> Unit = { id ->
        floatingBookmarkIds = floatingBookmarkIds - id
    }

    if (useSideBySideLayout) {
        Row(modifier = rootModifier) {
            AnimatedVisibility(
                visible = !isChatExpanded,
                enter = fadeIn(tween(300)) + expandHorizontally(tween(300)),
                exit = fadeOut(tween(300)) + shrinkHorizontally(tween(300)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                PlayerContent(
                    state = state,
                    chatConnected = chatState.connected,
                    sloganText = sloganText,
                    sloganAlpha = sloganAlpha,
                    sloganBackgroundAlphaProvider = { sloganBackgroundAlpha },
                    backgroundImage = backgroundImage,
                    backgroundImageAlpha = backgroundImageAlpha,
                    blurRadius = blurRadius,
                    floatingBookmarkIds = floatingBookmarkIds,
                    contentInsets = WindowInsets.systemBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Start),
                    onTogglePlayback = onTogglePlayback,
                    onLike = handleLike,
                    onCoverClick = handleCoverClick,
                    onFloatingBookmarkFinished = handleFloatingBookmarkFinished
                )
            }

            ChatPanel(
                state = chatState,
                onInputChange = onChatInputChange,
                onSend = onSendChat,
                onReconnect = onReconnectChat,
                onToggleTts = onToggleChatTts,
                isExpanded = isChatExpanded,
                onToggleExpand = { isChatExpanded = !isChatExpanded },
                fillAvailableHeight = true,
                windowInsets = if (isChatExpanded) {
                    WindowInsets.safeDrawing
                } else {
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            )
        }
    } else {
        Column(modifier = rootModifier) {
            AnimatedVisibility(
                visible = !isChatExpanded,
                enter = fadeIn(tween(300)) + expandVertically(tween(300)),
                exit = fadeOut(tween(300)) + shrinkVertically(tween(300)),
                modifier = Modifier.weight(1f, fill = true)
            ) {
                PlayerContent(
                    state = state,
                    chatConnected = chatState.connected,
                    sloganText = sloganText,
                    sloganAlpha = sloganAlpha,
                    sloganBackgroundAlphaProvider = { sloganBackgroundAlpha },
                    backgroundImage = backgroundImage,
                    backgroundImageAlpha = backgroundImageAlpha,
                    blurRadius = blurRadius,
                    floatingBookmarkIds = floatingBookmarkIds,
                    contentInsets = WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    ),
                    onTogglePlayback = onTogglePlayback,
                    onLike = handleLike,
                    onCoverClick = handleCoverClick,
                    onFloatingBookmarkFinished = handleFloatingBookmarkFinished
                )
            }

            ChatPanel(
                state = chatState,
                onInputChange = onChatInputChange,
                onSend = onSendChat,
                onReconnect = onReconnectChat,
                onToggleTts = onToggleChatTts,
                isExpanded = isChatExpanded,
                onToggleExpand = { isChatExpanded = !isChatExpanded },
                fillAvailableHeight = isChatExpanded,
                windowInsets = if (isChatExpanded) {
                    WindowInsets.safeDrawing
                } else {
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                    )
                },
                modifier = (if (isChatExpanded) Modifier.weight(1f) else Modifier)
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp)
            )
        }
    }

    val fullScreenCover = state.coverArt
    if (isCoverFullScreen && fullScreenCover != null) {
        FullScreenCoverDialog(
            coverArt = fullScreenCover,
            title = state.mainTitle,
            artist = state.mainArtist,
            onDismiss = { isCoverFullScreen = false }
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun FullScreenCoverPreview() {
    val previewCover = remember {
        createBitmap(256, 256).apply {
            eraseColor(android.graphics.Color.rgb(72, 118, 102))
        }
    }
    TSpigotRadioTheme {
        FullScreenCoverContent(
            coverArt = previewCover,
            title = "Put Everything Together (1972 Poland)",
            artist = "PLUS",
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PlayerScreenWithCoverPreview() {
    val previewCover = remember {
        createBitmap(64, 64).apply {
            eraseColor(android.graphics.Color.rgb(72, 118, 102))
        }
    }
    TSpigotRadioTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            PlayerScreen(
                state = PlayerUiState(
                    connected = true,
                    userWantsPlaying = true,
                    mainTitle = "Put Everything Together (1972 Poland)",
                    mainArtist = "PLUS",
                    slogan = "only real music, broadcast live",
                    coverArt = previewCover
                ),
                chatState = ChatUiState(connected = true),
                onTogglePlayback = {},
                onLike = { false },
                onChatInputChange = {},
                onSendChat = {},
                onReconnectChat = {},
                onToggleChatTts = {}
            )
        }
    }
}
