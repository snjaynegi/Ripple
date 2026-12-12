<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.png">
    <img src="docs/images/logo-light.png" alt="Ripple" width="190">
  </picture>
</p>

<p align="center"><b>A music and video player for Android that you can see, shape and feel.</b></p>

<p align="center">
  <a href="../../releases/latest"><img alt="Latest release: 0.4.6" src="https://img.shields.io/badge/release-v0.4.6-9D8CFF?style=flat-square"></a>
  <img alt="Android 8.0 or newer" src="https://img.shields.io/badge/Android-8.0%2B-3CE6D6?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin and Jetpack Compose" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="Playback by Media3" src="https://img.shields.io/badge/playback-Media3-FF3AA6?style=flat-square">
</p>

<p align="center">
  <a href="../../releases/latest"><b>Download the latest APK</b></a>
</p>

<p align="center">
  <img src="docs/images/splash.gif" width="250" alt="Ripple's logo builds itself, ripples out and flies into the home screen header">
  &nbsp;&nbsp;
  <img src="docs/images/home.png" width="250" alt="The Listen screen: songs, each with a colour bar for how it sounds, and the resume player at the bottom">
  &nbsp;&nbsp;
  <img src="docs/images/now-playing.png" width="250" alt="Now Playing with the Solaris visualizer">
</p>

---

## What makes Ripple different

### An equalizer laid out like a music studio

<table>
  <tr>
    <td width="300"><img src="docs/images/equalizer.png" width="280" alt="Ripple's equalizer: named regions from Sub to Air over the song's live spectrum"></td>
    <td>
      <p>Most players give you ten sliders labelled with numbers. Ripple lays the sound out the way producers see it in a studio app such as FL Studio or Ableton:</p>
      <ul>
        <li><b>Named regions</b>: Sub, Bass, Low mids, Mids, High mids, Presence and Air. Tap one to read what it does to the song.</li>
        <li><b>The song's live spectrum</b> moves behind the curve, so you can see where its sound actually sits.</li>
        <li><b>Whole region</b>: one slider raises or lowers every band in a region together.</li>
        <li><b>Hear only this region</b>: solo a region, like in a studio app, and hear just that slice of the song.</li>
        <li>Ripple processes the sound itself, so the equalizer works the same on every phone, for music and videos.</li>
      </ul>
      <img src="docs/images/equalizer-solo.png" width="420" alt="Bass soloed: only the 60 to 250 Hz part of the spectrum is left">
      <br><sub>Bass soloed: everything outside 60–250 Hz drops out of the spectrum.</sub>
    </td>
  </tr>
</table>

### Nine visualizers that move with the music

<p align="center">
  <img src="docs/images/visualizers.png" alt="The nine visualizers: Shoreline, Aurora, Rainfall, Ridgeline, Fireflies, Murmuration, Jellyfish, Solaris and Falling Meteor">
</p>

Each one listens to the song in its own way. In Shoreline the bass rolls in as waves that break into foam on the sand; in Solaris the sun flares with the bass and comets fly on the snare; in Falling Meteor a shooting star burns toward Earth, its trail growing with the bass, sparkling on the hi-hats and shedding pieces on the snare, until it bursts into smoke. Each scene is painted to look like the real thing, from moon jellies to an aurora over a mountain lake. Swipe left or right on the visual to switch, and swipe the Solaris card in the picker to choose one of its five styles, the Ridgeline card to pick morning, evening or night, or the Falling Meteor card to watch it fall over the night side, at dawn or over a storm.

### Songs fly, screens grow

<table>
  <tr>
    <td width="300"><img src="docs/images/song-to-player.gif" width="280" alt="Tapping a song: its cover flies into the player at the bottom, then the player grows into Now Playing"></td>
    <td>
      <ul>
        <li><b>Tap a song</b> and its cover flies down into the player at the bottom while it starts. The list stays where you were.</li>
        <li><b>Tap or swipe up</b> on the player and Now Playing grows out of it: the visualizer rises into place, then the title, seek bar and controls fade in.</li>
        <li>Tap the arrow and it shrinks back into the player.</li>
      </ul>
    </td>
  </tr>
</table>

### A home screen built around listening

- **Listen and Watch**, one tap apart. Songs get an A–Z index down the side.
- **Every song has a colour** that says how it sounds: Ripple listens to each track and measures how much of it is bass, giving warm colours to bass-heavy songs and cool ones to bright songs.
- **Voice notes and clips** (WhatsApp audio, recordings, clips under 30 seconds) are kept apart from your music.
- **Pick up where you left off**: the player at the bottom remembers your last song and position.
- **Videos are grouped by folder**, and each shows three frames (start, middle and end), so similar clips are easy to tell apart.

---

## All features

**Music**
- Plays every song on your phone, with lock-screen and notification controls
- Queue: drag to reorder, swipe to remove
- Nine live visualizers: Shoreline, Aurora, Rainfall, Ridgeline, Fireflies, Murmuration, Jellyfish, Solaris and Falling Meteor

**Sound**
- Studio-style 10-band equalizer with named regions, live spectrum, whole-region control and solo
- Ready-made profiles: Bass boost, Pop, Rock, Hip-hop, EDM, Bollywood, Jazz, Classical, Movie and more
- Auto mode picks a profile from each song's genre
- Save your own profiles, and adjust preamp, stereo width and balance

**Video**
- Swipe for brightness and volume, double-tap to skip
- Subtitles: picks up built-in tracks, or load your own `.srt` / `.vtt` file
- Picture-in-picture, playback speed, screen lock, and resume where you left off

**Smooth**
- Lists scroll at the full rate of 90 and 120 Hz screens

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

## Built with

[Kotlin](https://kotlinlang.org) · [Jetpack Compose](https://developer.android.com/compose) · [Media3 / ExoPlayer](https://developer.android.com/media/media3) · [Coil](https://coil-kt.github.io/coil/)
