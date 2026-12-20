package dev.digitalducktape.openride.ui.ride

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.ClassRideTelemetry
import dev.digitalducktape.openride.core.telemetry.MusicSurface
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.ui.classes.YouTubeEmbed
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.component.OrConfirmDialog
import dev.digitalducktape.openride.ui.music.MiniPlayer
import kotlinx.coroutines.launch

/**
 * The in-app class player (v2 spec, superseding the T10 YouTube-app handoff): a docked WebView
 * streaming the class through YouTube's own embedded player above a solid 96 dp
 * [VideoMetricsDock], with compact corner controls tucked into the left and right 16:9
 * pillarboxes so the video frame, instructor, and captions remain unobstructed.
 *
 * YouTube's native player surface is directly reachable at all times (no permanent full-screen
 * click interceptor), and the Hide HUD control collapses the dock and controls to expand the
 * player full-bleed without recreating the WebView. [RestoreHudButton] brings the HUD back.
 *
 * Ride state comes from the same [InRideViewModel] as the plain in-ride screen, and the
 * video tracks it: pausing the ride (Pause button or freewheel auto-pause) pauses the video
 * through the player API, resuming resumes it, and the video reaching its end finishes the
 * workout automatically.
 *
 * The rider can mute the class's own audio (#72) to ride to their music instead, which matters
 * most for scenic rides. It's a choice for this ride, not a setting: a class starts with its
 * sound on, so a coached class is never silent by surprise, unless the rider's music is already
 * playing as it opens, when it starts muted and the music carries on. While the class is muted
 * [MiniPlayer] sits beneath the left elapsed timer.
 *
 * The mute is the WebView's own (`WebViewCompat.setAudioMuted`) where it has one: the video
 * plays on untouched, and the WebView lets go of the sound, which Android gives to one app at a
 * time, so the music app can play without the class pausing. Unmuting takes the sound back, as
 * starting any class does. An older WebView falls back to the page's `openrideSetMuted`
 * ([YouTubeEmbed]), which has to restart the video where it was (a few seconds of black).
 */
@Composable
fun VideoRideScreen(
    viewModel: InRideViewModel,
    videoId: String,
    onRideEnded: (rideId: Long) -> Unit,
    modifier: Modifier = Modifier,
    classTelemetry: ClassRideTelemetry = remember { ClassRideTelemetry(NoOpTelemetry) },
    /** The rider's "hide class captions" setting, read when the class starts. */
    hideCaptions: Boolean = false,
) {
    val uiState by viewModel.uiState.collectAsState(initial = InRideUiState())
    val scope = rememberCoroutineScope()
    var overlayVisible by remember { mutableStateOf(true) }
    var showEndConfirmation by remember { mutableStateOf(false) }
    // A class started over the rider's own music starts muted: they chose the music first
    // (rider, 2026-11-12). Asked once, as the screen opens, before the class makes any sound.
    val context = LocalContext.current
    var classMuted by rememberSaveable { mutableStateOf(riderMusicPlaying(context)) }

    // Shared by the End Ride dialog and the video-completion auto-end. endRide() is a no-op
    // once the ride is over, and the summary follows from ShowSummaryWhenFinished either way,
    // as it does for a ride ended from the floating metrics card (#100).
    val currentElapsedSec by rememberUpdatedState(uiState.elapsedSec)
    LaunchedEffect(classMuted) { classTelemetry.muteState(classMuted) }
    // Any other way the class ends still closes it out, once (ClassRideTelemetry.end is idempotent):
    // the ride finishing or stopping without our buttons (sensor-driven or elsewhere), and the
    // screen being left (back, navigation). Disposal during a configuration change is
    // recreation, not leaving, so it is skipped; the new composition carries on with the same
    // ride and the same ClassRideTelemetry.
    val activity = context as? android.app.Activity
    var sawLive by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.sessionState) {
        when (uiState.sessionState) {
            RideSessionState.Active, RideSessionState.Paused -> sawLive = true
            is RideSessionState.Finished -> classTelemetry.end(currentElapsedSec.toLong(), false)
            RideSessionState.Idle -> if (sawLive) classTelemetry.end(currentElapsedSec.toLong(), false)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (activity?.isChangingConfigurations != true) {
                classTelemetry.end(currentElapsedSec.toLong(), false)
            }
        }
    }
    val endRideAndShowSummary: (finished: Boolean) -> Unit = { finished ->
        // class_end fires once however the ride ends (End ride button, or the video finishing):
        // ClassRideTelemetry ignores the second call.
        classTelemetry.end(currentElapsedSec.toLong(), finished)
        scope.launch { viewModel.endRide() }
    }
    ShowSummaryWhenFinished(uiState.sessionState, onRideEnded)

    Column(modifier = modifier.fillMaxSize().background(Color.Black)) {
        // Goal progress runs across the very top edge, clear of the video.
        uiState.goalProgress?.let { GoalHairline(it) }

        Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
            ClassPlayer(
                videoId = videoId,
                paused = uiState.isPaused,
                muted = classMuted,
                hideCaptions = hideCaptions,
                onVideoEnded = { endRideAndShowSummary(true) },
                onDuration = classTelemetry::videoDuration,
                onPlayerError = classTelemetry::playerError,
                modifier = Modifier.fillMaxSize(),
            )

            if (overlayVisible) {
                VideoElapsedPanel(
                    uiState = uiState,
                    modifier = Modifier.align(Alignment.TopStart),
                )

                if (classMuted) {
                    // The rider's music in the class's place (#72), tucked under the left clock
                    // so the center instructor area remains unobstructed.
                    MiniPlayer(
                        surface = MusicSurface.VIDEO_RIDE,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 8.dp, top = 96.dp)
                            .clip(OrShapes.Small)
                            .background(OrColors.Surface),
                    )
                }

                VideoRideControls(
                    classMuted = classMuted,
                    isPaused = uiState.isPaused,
                    onToggleMute = { classMuted = !classMuted },
                    onPauseResume = { if (uiState.isPaused) viewModel.resume() else viewModel.pause() },
                    onEndRide = { showEndConfirmation = true },
                    onHideHud = { overlayVisible = false },
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            } else {
                RestoreHudButton(
                    onClick = { overlayVisible = true },
                    modifier = Modifier.align(Alignment.TopStart),
                )
            }
        }

        AnimatedVisibility(
            visible = overlayVisible,
            enter = expandVertically(animationSpec = tween(HUD_ANIM_MS)) + fadeIn(animationSpec = tween(HUD_ANIM_MS)),
            exit = shrinkVertically(animationSpec = tween(HUD_ANIM_MS)) + fadeOut(animationSpec = tween(HUD_ANIM_MS)),
        ) {
            VideoMetricsDock(uiState = uiState)
        }
    }

    if (showEndConfirmation) {
        OrConfirmDialog(
            title = "End ride?",
            text = "This will stop and save your ride.",
            confirmText = "End ride",
            // The rider's colour, not red (rider's ask, 2026-10-21).
            destructive = false,
            onConfirm = {
                showEndConfirmation = false
                endRideAndShowSummary(false)
            },
            onDismiss = { showEndConfirmation = false },
        )
    }
}

/**
 * The WebView hosting YouTube's embedded player. Created once per [videoId]. [paused]
 * mirrors the *ride's* paused state into the player (see [YouTubeEmbed] for the page-side
 * functions), [muted] silences the class's own audio (#72), and [onVideoEnded] fires — already
 * on the UI thread — when playback completes.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ClassPlayer(
    videoId: String,
    paused: Boolean,
    muted: Boolean,
    hideCaptions: Boolean,
    onVideoEnded: () -> Unit,
    onDuration: (Double) -> Unit,
    onPlayerError: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    val currentOnVideoEnded by rememberUpdatedState(onVideoEnded)
    val currentOnDuration by rememberUpdatedState(onDuration)
    val currentOnPlayerError by rememberUpdatedState(onPlayerError)

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                // The class should start without the rider reaching for the screen mid-mount.
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                addJavascriptInterface(
                    // JS-interface methods arrive on a WebView-internal thread; hop to the
                    // UI thread before touching Compose/navigation state.
                    VideoEndBridge(
                        onEnded = { post { currentOnVideoEnded() } },
                        onDuration = { seconds -> post { currentOnDuration(seconds) } },
                        onError = { code -> post { currentOnPlayerError(code) } },
                    ),
                    YouTubeEmbed.BRIDGE_NAME,
                )
                // H.264 for the class (#73), set before the page loads so it is in place when
                // the player first asks what the tablet can decode. A WebView too old for
                // document-start scripts plays as before.
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    WebViewCompat.addDocumentStartJavaScript(
                        this,
                        YouTubeEmbed.H264_PREFERENCE_SCRIPT,
                        YouTubeEmbed.PLAYER_ORIGINS,
                    )
                }
                // Silent before the first frame when the class starts muted, so it never
                // takes the sound from the rider's music.
                val webViewMute = WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)
                if (webViewMute) WebViewCompat.setAudioMuted(this, muted)
                loadDataWithBaseURL(
                    YouTubeEmbed.BASE_URL,
                    YouTubeEmbed.html(videoId, startMuted = muted && !webViewMute, hideCaptions = hideCaptions),
                    "text/html",
                    "utf-8",
                    null,
                )
                webView = this
            }
        },
    )

    LaunchedEffect(webView, paused) {
        webView?.evaluateJavascript(if (paused) "openridePause()" else "openrideResume()", null)
    }

    LaunchedEffect(webView, muted) {
        val view = webView ?: return@LaunchedEffect
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) {
            WebViewCompat.setAudioMuted(view, muted)
        } else {
            view.evaluateJavascript(YouTubeEmbed.muteScript(muted), null)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                // Stop audio immediately on navigation away (End Ride → summary) rather
                // than whenever the view happens to be garbage collected.
                loadUrl("about:blank")
                destroy()
            }
        }
    }
}

/** Whether something is already playing music as the class opens: the rider's own app. */
private fun riderMusicPlaying(context: Context): Boolean =
    (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMusicActive == true

/** Page → app callback surface injected as `window.OpenRideBridge` (see [YouTubeEmbed]). */
private class VideoEndBridge(
    private val onEnded: () -> Unit,
    private val onDuration: (Double) -> Unit,
    private val onError: (Int) -> Unit,
) {
    @JavascriptInterface
    fun onVideoEnded() = onEnded()

    /** The video's length in seconds, once the player knows it. */
    @JavascriptInterface
    fun onDuration(seconds: Double) = onDuration.invoke(seconds)

    /** YouTube's numeric IFrame error code; nothing else crosses over. */
    @JavascriptInterface
    fun onPlayerError(code: Int) = onError(code)
}

private const val HUD_ANIM_MS = 180
