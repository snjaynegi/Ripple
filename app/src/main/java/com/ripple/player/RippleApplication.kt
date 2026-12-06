package com.ripple.player

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder

class RippleApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        com.ripple.player.audio.SoundEngine.init(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(VideoFrameDecoder.Factory()) }
            .crossfade(true)
            .build()
}
