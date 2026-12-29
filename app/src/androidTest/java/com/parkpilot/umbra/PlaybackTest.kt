package com.parkpilot.umbra

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Connects, browses, plays and seeks on an Android TV emulator. The host's Samba is at 10.0.2.2. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PlaybackTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun <T> onPlayer(block: ExoPlayer.() -> T): T =
        rule.runOnUiThread<T> { rule.activity.viewModel.player.block() }

    private fun waitForPlayer(what: String, condition: ExoPlayer.() -> Boolean) {
        val deadline = System.currentTimeMillis() + 60_000
        while (!onPlayer(condition)) {
            assertTrue("Timed out: $what. ${onPlayer { describe() }}", System.currentTimeMillis() < deadline)
            rule.waitForIdle() // Compose only recomposes in tests when asked to
            Thread.sleep(100)
        }
    }

    private fun ExoPlayer.describe() = buildString {
        append("state=$playbackState position=$currentPosition error=$playerError size=${videoSize.width}x${videoSize.height}")
        append(" surface=$surfaceSize decoded=${videoDecoderCounters?.renderedOutputBufferCount}")
        for (group in currentTracks.groups) for (i in 0 until group.length) {
            append("\n  ${Format.toLogString(group.getTrackFormat(i))}")
            append(" support=${group.getTrackSupport(i)} selected=${group.isTrackSelected(i)}")
        }
    }

    private fun screenshot(name: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("screencap -p /sdcard/Download/$name.png").use { pipe ->
                android.os.ParcelFileDescriptor.AutoCloseInputStream(pipe).readBytes()
            }
    }

    @Test
    fun connectsAndPlaysOverSmb() {
        rule.onNodeWithTag("host").performTextInput("10.0.2.2")
        rule.onNodeWithTag("share").performTextInput("media")
        rule.onNodeWithTag("user").performTextInput("smbtest")
        rule.onNodeWithTag("password").performTextInput("smbtest")
        screenshot("1-form")
        rule.onNodeWithTag("connect").requestFocus().performKeyInput { pressKey(Key.DirectionCenter) }

        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("entry:sample.mkv")).fetchSemanticsNodes().isNotEmpty() }
        screenshot("2-folder")
        rule.onNodeWithTag("entry:sample.mkv").requestFocus().performKeyInput { pressKey(Key.DirectionCenter) }

        waitForPlayer("playback start") { isPlaying && currentPosition > 1_500 }
        assertEquals(120.0, onPlayer { duration } / 1000.0, 1.0)
        waitForPlayer("first video frame") { videoSize.width == 1920 && (videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 0 }
        screenshot("3-playing")

        for (target in listOf(100_000L, 20_000L, 60_000L)) {
            onPlayer { seekTo(target) }
            waitForPlayer("seek to $target") {
                playbackState == Player.STATE_READY && isPlaying && currentPosition in target - 1_500..target + 10_000
            }
        }
        assertEquals(null, onPlayer { playerError })
        screenshot("4-after-seeks")
    }
}
