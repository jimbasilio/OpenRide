package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.Bowl
import dev.digitalducktape.openride.core.ride.JouleNews
import dev.digitalducktape.openride.core.ride.NewRecord
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h480dp-land-hdpi")
class JouleCadenceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun hasDirtyView(view: View): Boolean {
        if (view.isDirty) return true
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hasDirtyView(view.getChildAt(i))) return true
            }
        }
        return false
    }

    /**
     * Pumps [frames] 60 Hz vsyncs and flushes [view] only on frames where Compose invalidated it
     * (mirroring Android's ViewRootImpl traversal). Returns how many frames actually required a draw.
     */
    private fun pumpDirtyFrames(frames: Int, view: View = compose.activity.window.decorView): Int {
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        var dirty = 0
        repeat(frames) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle {
                if (hasDirtyView(view)) {
                    dirty++
                    view.draw(canvas)
                }
            }
        }
        return dirty
    }

    @Test
    fun `JouleScene invalidates at about 30 fps during acts and 0 times while idle`() {
        compose.mainClock.autoAdvance = false
        val news = Channel<JouleNews>(Channel.UNLIMITED)
        val stage = JouleStage(stays = true)
        var idleReads = 0
        var measuringIdle = false

        compose.setContent {
            LaunchedEffect(stage) { stage.follow(news.receiveAsFlow()) { null } }
            val act = stage.act
            if (act != null) {
                JouleScene(
                    act = act,
                    sec = {
                        if (measuringIdle) idleReads++
                        stage.sec
                    },
                )
            }
        }
        // Flush initial composition.
        pumpDirtyFrames(1)

        // Kick off ARRIVE (1.4 s with no hello cheer): 100 60 Hz frames (~1.6 s) should produce ~42..46 dirty frames.
        news.trySend(JouleNews(Bowl(0.4f, 40)))
        val arriveDirty = pumpDirtyFrames(100)
        assertTrue("expected ~30 fps (~35..52 dirty frames) during 1.4s ARRIVE, got $arriveDirty", arriveDirty in 35..52)

        // Sit idle for ~3.0 s (well below IDLE_MS = 6 s before BLINK): zero invalidations and zero sec() reads.
        measuringIdle = true
        idleReads = 0
        val idleAfterArrive = pumpDirtyFrames(180)
        assertEquals("idle Joule must not invalidate between acts", 0, idleAfterArrive)
        assertEquals("idle Joule must not execute Canvas draw", 0, idleReads)

        // Trigger a 1 kJ SNACK (1.9 s): 130 60 Hz frames should produce ~57..62 dirty frames.
        measuringIdle = false
        news.trySend(JouleNews(Bowl(0.41f, 41)))
        val snackDirty = pumpDirtyFrames(130)
        assertTrue("expected ~30 fps (~50..68 dirty frames) during 1.9s SNACK, got $snackDirty", snackDirty in 50..68)

        // Idle again for ~2.0 s -> zero invalidations and zero sec() reads.
        measuringIdle = true
        idleReads = 0
        val idleAfterSnack = pumpDirtyFrames(120)
        assertEquals("idle Joule must not invalidate after SNACK", 0, idleAfterSnack)
        assertEquals("idle Joule must not execute Canvas draw after SNACK", 0, idleReads)
    }

    @Test
    fun `Celebration drives Fireworks and HappyCrown at 30 fps then stops while BannerPlane crosses at 30 fps`() {
        compose.mainClock.autoAdvance = false
        val record = NewRecord(kj = 300.0, overClass = 10.0, overLength = 15.0, bestEver = true)
        lateinit var crownHost: ComposeView
        lateinit var planeHost: ComposeView

        compose.setContent {
            val show = rememberCelebration(play = true, record = record)
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        ComposeView(ctx).also { view ->
                            crownHost = view
                            view.setContent {
                                Box(Modifier.fillMaxSize()) {
                                    Fireworks(record, show, centerY = 0.2f, modifier = Modifier.fillMaxSize())
                                    HappyCrown(show)
                                }
                            }
                        }
                    },
                )
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        ComposeView(ctx).also { view ->
                            planeHost = view
                            view.setContent {
                                BannerPlane("YOUR BEST 30 MIN RIDE EVER!", show)
                            }
                        }
                    },
                )
            }
        }
        // Flush initial composition.
        val root = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { root.draw(canvas) }

        fun pumpBoth(frames: Int): Pair<Int, Int> {
            var crownDirty = 0
            var planeDirty = 0
            repeat(frames) {
                compose.mainClock.advanceTimeByFrame()
                compose.runOnIdle {
                    if (hasDirtyView(crownHost)) {
                        crownDirty++
                        crownHost.draw(canvas)
                    }
                    if (hasDirtyView(planeHost)) {
                        planeDirty++
                        planeHost.draw(canvas)
                    }
                }
            }
            return crownDirty to planeDirty
        }

        // First ~2.5 s (before PLANE_SEC = 2.9 s): Crown/Fireworks at ~30 fps, BannerPlane completely idle (0).
        val (crownEarly, planeEarly) = pumpBoth(156)
        assertTrue("expected ~30 fps (~65..90 dirty frames) for Crown+Fireworks in 2.5s, got $crownEarly", crownEarly in 65..90)
        assertEquals("BannerPlane must not invalidate before PLANE_SEC", 0, planeEarly)

        // Advance past SHOW_SEC (~6.1 s) to ~7.0 s, then measure ~3.0 s while BannerPlane crosses alone.
        pumpBoth(282)
        val (crownLate, planeLate) = pumpBoth(188)
        assertEquals("Crown and Fireworks must stop invalidating after SHOW_SEC", 0, crownLate)
        assertTrue("expected ~30 fps (~80..105 dirty frames) for BannerPlane over 3.0s, got $planeLate", planeLate in 80..105)

        // Advance past crossing end (11.4 s) to ~12.5 s, then verify both are 100% idle.
        pumpBoth(160)
        val (crownAfter, planeAfter) = pumpBoth(120)
        assertEquals("Crown and Fireworks must stay idle after show", 0, crownAfter)
        assertEquals("BannerPlane must stay idle after crossing", 0, planeAfter)
    }

    @Test
    fun `JouleScene renders BLINK act cleanly`() {
        val bowl = Bowl(0.5f, 146)
        compose.setContent {
            JouleScene(Act(Act.Kind.BLINK, bowl, bowl), { 0.28f })
        }
        compose.waitForIdle()
    }
}
