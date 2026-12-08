# Ripple

A music and video player for Android, with live visualizers and a built-in sound tuner.

**[Download the latest APK](../../releases/latest)**

## Features

**Music**
- Plays every song on your phone, with lock-screen and notification controls
- Queue: drag to reorder, swipe to remove
- Eight live visualizers that move with the music: Halo, Shoreline, Aurora, Rainfall, Ridgeline, Fireflies, Murmuration and Jellyfish

**Sound**
- 10-band equalizer laid out like a studio EQ: named regions (Sub, Bass, Low mids, Mids, High mids, Presence, Air) over the song's live spectrum
- Raise or lower a whole region at once, or solo it to hear only that slice of the song
- Ready-made profiles: Bass boost, Pop, Rock, Hip-hop, EDM, Bollywood, Jazz, Classical, Movie and more
- Auto mode picks a profile from each song's genre
- Save your own profiles, and adjust preamp, stereo width and balance

**Video**
- Swipe for brightness and volume, double-tap to skip
- Subtitles: picks up built-in tracks, or load your own `.srt` / `.vtt` file
- Picture-in-picture, playback speed, screen lock, and resume where you left off

## Install

1. Download `Ripple.apk` from [Releases](../../releases/latest).
2. Open it on your phone. If asked, allow installing apps from this source.
3. Open Ripple and allow access to your music and videos.

Requires Android 8.0 or newer.

## Build from source

Open the project in Android Studio, or run:

```
./gradlew assembleRelease
```

The APK is created in `app/build/outputs/apk/release/`. The release build is optimized (R8, baseline profiles), so lists scroll smoothly at high refresh rates; `assembleDebug` builds a slower debug version.
