package com.ripple.player.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

private fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(
        Manifest.permission.READ_MEDIA_AUDIO,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.POST_NOTIFICATIONS,
    ) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

private fun hasMediaPermission(context: Context): Boolean {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        granted(Manifest.permission.READ_MEDIA_AUDIO) || granted(Manifest.permission.READ_MEDIA_VIDEO)
    else granted(Manifest.permission.READ_EXTERNAL_STORAGE)
}

@Composable
fun RippleApp(vm: MusicViewModel = viewModel()) {
    // The opening animation plays once each time the app starts fresh, not again after a rotation.
    var splashPlayed by rememberSaveable { mutableStateOf(false) }
    val splash = remember { SplashState(active = !splashPlayed) }
    LaunchedEffect(splash.active) { if (!splash.active) splashPlayed = true }
    val rise = with(LocalDensity.current) { 18.dp.toPx() }

    CompositionLocalProvider(LocalSplash provides splash) {
        Box(Modifier.fillMaxSize()) {
            // The app fades up beneath the splash as the logo lands in the header.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val r = splash.reveal()
                        alpha = r
                        translationY = (1f - r) * rise
                    }
            ) {
                RippleScreens(vm)
            }
            if (splash.active) SplashOverlay(splash)
        }
    }
}

@Composable
private fun RippleScreens(vm: MusicViewModel) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasMediaPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasMediaPermission(context)
        if (granted) vm.refresh()
    }
    LaunchedEffect(Unit) {
        if (granted) vm.refresh() else launcher.launch(requiredPermissions())
    }

    var showNowPlaying by rememberSaveable { mutableStateOf(false) }

    if (!granted) {
        PermissionScreen { launcher.launch(requiredPermissions()) }
        return
    }

    var showSound by rememberSaveable { mutableStateOf(false) }
    var showFragments by rememberSaveable { mutableStateOf(false) }

    val anchors = remember { DockAnchors() }
    // Now Playing grows out of the dock and shrinks back into it.
    val wantNowPlaying = showNowPlaying && vm.nowPlaying.hasItem
    val open = remember { Animatable(if (wantNowPlaying) 1f else 0f) }
    var nowPlayingShown by remember { mutableStateOf(wantNowPlaying) }
    LaunchedEffect(wantNowPlaying) {
        if (wantNowPlaying) {
            nowPlayingShown = true
            open.animateTo(1f, tween(550, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)))
        } else {
            open.animateTo(0f, tween(400, easing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)))
            nowPlayingShown = false
        }
    }
    val dockRadius = with(LocalDensity.current) { 35.dp.toPx() }
    var origin by remember { mutableStateOf(Offset.Zero) }

    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        TidelineHome(
            vm,
            anchors = anchors,
            onOpenNowPlaying = { showNowPlaying = true },
            onOpenSound = { showSound = true },
            onOpenFragments = { showFragments = true },
        )
        AnimatedVisibility(
            visible = showFragments,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
        ) {
            FragmentsScreen(vm, anchors, onOpenNowPlaying = { showNowPlaying = true }, onClose = { showFragments = false })
        }
        if (nowPlayingShown) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        clip = true
                        shape = GrowFromDockShape(anchors.dock, origin, open.value, dockRadius)
                    }
            ) {
                NowPlayingScreen(vm, onClose = { showNowPlaying = false }, onOpenSound = { showSound = true })
            }
        }
        AnimatedVisibility(
            visible = showSound,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            SoundScreen(vm.controller, onClose = { showSound = false })
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.MusicNote, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(
            "Ripple needs access to your music and videos to show your library.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("Allow access") }
    }
}
