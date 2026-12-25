package com.aroet.arousik

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aroet.arousik.data.PreferencesManager
import com.aroet.arousik.ui.components.InterstitialAdManager
import com.aroet.arousik.ui.components.MiniPlayer
import com.aroet.arousik.ui.screen.HomeScreen
import com.aroet.arousik.ui.screen.NowPlayingScreen
import com.aroet.arousik.ui.screen.OnboardingScreen
import com.aroet.arousik.ui.screen.SplashScreen
import com.aroet.arousik.ui.theme.ArousikTheme
import com.aroet.arousik.viewmodel.MusicViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            val viewModel: MusicViewModel = viewModel()
            val appTheme by viewModel.appTheme.collectAsState()

            ArousikTheme(appTheme = appTheme) {
                val currentSong by viewModel.currentSong.collectAsState()
                val isPlaying by viewModel.isPlaying.collectAsState()
                var showNowPlaying by remember { mutableStateOf(false) }
                val playerVisibility = remember { MutableTransitionState(false) }
                playerVisibility.targetState = showNowPlaying
                val isPlayerOverlayActive = playerVisibility.currentState ||
                    playerVisibility.targetState || !playerVisibility.isIdle
                var showExitDialog by remember { mutableStateOf(false) }

                val context = LocalContext.current
                val prefs = remember { PreferencesManager(context) }
                var showOnboarding by remember { mutableStateOf(!prefs.isOnboardingCompleted()) }

                val permissionsToRequest = remember {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
                    } else {
                        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                    }
                }

                fun checkPermissionsGranted(): Boolean {
                    val readPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Manifest.permission.READ_MEDIA_AUDIO
                    } else {
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    }
                    return ContextCompat.checkSelfPermission(context, readPerm) == PackageManager.PERMISSION_GRANTED
                }

                var hasAudioPermission by remember { mutableStateOf(checkPermissionsGranted()) }

                val launcher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { permissions ->
                    hasAudioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissions[Manifest.permission.READ_MEDIA_AUDIO] == true
                    } else {
                        permissions[Manifest.permission.READ_EXTERNAL_STORAGE] == true
                    }
                }

                // Android 13+: without this the playback notification (and its controls) stays hidden.
                val notificationLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { }

                var showSplash by remember { mutableStateOf(true) }

                // Handle Back press navigation
                BackHandler(enabled = showNowPlaying) {
                    showNowPlaying = false
                }

                BackHandler(enabled = !showNowPlaying && !showOnboarding && !showSplash) {
                    showExitDialog = true
                }

                LaunchedEffect(showSplash, showOnboarding, hasAudioPermission) {
                    if (!showSplash && !showOnboarding) {
                        if (hasAudioPermission) {
                            viewModel.loadSongs()
                        } else {
                            launcher.launch(permissionsToRequest)
                        }
                    }
                }

                LaunchedEffect(showSplash, showOnboarding, hasAudioPermission) {
                    if (!showSplash && !showOnboarding && hasAudioPermission &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !prefs.hasAskedNotificationPermission() &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        prefs.setAskedNotificationPermission()
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner, showSplash, showOnboarding) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME && !showSplash && !showOnboarding) {
                            hasAudioPermission = checkPermissionsGranted()
                            // Pick up songs that were added while the app was in the background.
                            if (hasAudioPermission) viewModel.refreshLibraryIfStale()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                // Shake Gesture Listener for Extending Sleep Timer (+10 mins)
                val sleepTimerMillis by viewModel.sleepTimerMillis.collectAsState()
                DisposableEffect(sleepTimerMillis) {
                    val sensorManager = context.getSystemService(android.content.Context.SENSOR_SERVICE) as? android.hardware.SensorManager
                    val accelerometer = sensorManager?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
                    var lastShakeTime = 0L

                    val listener = object : android.hardware.SensorEventListener {
                        override fun onSensorChanged(event: android.hardware.SensorEvent?) {
                            if (event != null && sleepTimerMillis > 0) {
                                val x = event.values[0]
                                val y = event.values[1]
                                val z = event.values[2]
                                val acceleration = kotlin.math.sqrt((x * x + y * y + z * z).toDouble()) - android.hardware.SensorManager.GRAVITY_EARTH
                                val currentTime = System.currentTimeMillis()

                                if (acceleration > 12.0 && currentTime - lastShakeTime > 2000) {
                                    lastShakeTime = currentTime
                                    val currentMinutes = ((sleepTimerMillis / 1000) / 60).toInt()
                                    val newMinutes = (currentMinutes + 10).coerceAtMost(120)
                                    viewModel.setSleepTimer(newMinutes)
                                    android.widget.Toast.makeText(context, "Sleep Timer extended by 10 mins! 💤", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        }

                        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
                    }

                    if (sleepTimerMillis > 0 && accelerometer != null) {
                        sensorManager.registerListener(listener, accelerometer, android.hardware.SensorManager.SENSOR_DELAY_UI)
                    }

                    onDispose {
                        if (accelerometer != null) {
                            sensorManager?.unregisterListener(listener)
                        }
                    }
                }

                if (showExitDialog) {
                    AlertDialog(
                        onDismissRequest = { showExitDialog = false },
                        title = {
                            Text(
                                text = "Exit App",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(
                                text = "Are you sure you want to exit Arousik?",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showExitDialog = false
                                    (context as? Activity)?.finish()
                                }
                            ) {
                                Text(
                                    text = "Exit",
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { showExitDialog = false }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }

                if (showSplash) {
                    SplashScreen(
                        currentTheme = appTheme,
                        onSplashFinished = {
                            showSplash = false
                        }
                    )
                } else if (showOnboarding) {
                    OnboardingScreen(
                        onFinishOnboarding = {
                            prefs.setOnboardingCompleted(true)
                            showOnboarding = false
                        }
                    )
                } else {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        contentWindowInsets = WindowInsets(0.dp),
                        bottomBar = {
                            if (currentSong != null && !isPlayerOverlayActive) {
                                MiniPlayer(
                                    song = currentSong!!,
                                    isPlaying = isPlaying,
                                    positionFlow = viewModel.currentPosition,
                                    durationFlow = viewModel.currentDuration,
                                    onPlayPauseClick = { viewModel.togglePlayPause() },
                                    onNextClick = { viewModel.nextSong() },
                                    onOpenPlayer = { showNowPlaying = true }
                                )
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            HomeScreen(
                                viewModel = viewModel,
                                hasAudioPermission = hasAudioPermission,
                                onRequestPermission = {
                                    launcher.launch(permissionsToRequest)
                                },
                                onSongClick = { song, queue ->
                                    if (!showNowPlaying && !isPlayerOverlayActive) {
                                        (context as? Activity)?.let {
                                            InterstitialAdManager.onSongClicked(it)
                                        }
                                        viewModel.playSongFromList(song, queue)
                                        showNowPlaying = true
                                    }
                                }
                            )

                            if (isPlayerOverlayActive) {
                                // Keep the touch barrier stationary while the player slides.
                                // Material Surface blocks input from reaching the library below.
                                Surface(
                                    modifier = Modifier.fillMaxSize(),
                                    color = Color.Transparent
                                ) {
                                    AnimatedVisibility(
                                        visibleState = playerVisibility,
                                        modifier = Modifier.fillMaxSize(),
                                        enter = slideInVertically(
                                            initialOffsetY = { it },
                                            animationSpec = tween(380, easing = FastOutSlowInEasing)
                                        ) + fadeIn(animationSpec = tween(300)),
                                        exit = slideOutVertically(
                                            targetOffsetY = { it },
                                            animationSpec = tween(320, easing = FastOutSlowInEasing)
                                        ) + fadeOut(animationSpec = tween(250))
                                    ) {
                                        NowPlayingScreen(
                                            viewModel = viewModel,
                                            onBack = { showNowPlaying = false }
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
}
