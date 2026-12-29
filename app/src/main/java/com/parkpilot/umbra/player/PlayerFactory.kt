package com.parkpilot.umbra.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.parkpilot.umbra.data.smb.SmbDataSource
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class PlayerFactory @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val smb: SmbDataSource.Factory,
) {
    fun create(): ExoPlayer {
        val renderers = DefaultRenderersFactory(context)
            // Picks up an FFmpeg audio extension if one is added (docs/ARCHITECTURE.md).
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        // Bytes, not seconds, are the limit: 128 MB is about 10 s of a 100 Mbit/s remux.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 750,
                /* bufferForPlaybackAfterRebufferMs = */ 2_000,
            )
            .setTargetBufferBytes(128 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        // AC3, E-AC3, TrueHD and DTS go out as bitstream whenever the HDMI sink reports support for
        // them. That is ExoPlayer's default, so there is nothing to switch on here.
        val movieAudio = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(smb))
            .setLoadControl(loadControl)
            .setAudioAttributes(movieAudio, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
            // Jumping to the nearest keyframe avoids decoding a whole GOP before the first frame.
            .apply { setSeekParameters(SeekParameters.CLOSEST_SYNC) }
    }
}
