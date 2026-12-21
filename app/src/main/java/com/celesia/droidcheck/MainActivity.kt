package com.celesia.droidcheck

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private const val CHANNEL_ID = "droidcheck_test"
private const val CALL_CHANNEL_ID = "droidcheck_incoming_call"
private const val CALL_NOTIFICATION_ID = 2001
private const val EXTRA_SHOW_FAKE_CALL = "show_fake_call"
private const val EXTRA_CALL_MODE = "call_mode"
private const val CALL_MODE_NOTIFICATION = "notification"

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        createNotificationChannel()

        val openCall = intent?.getBooleanExtra(EXTRA_SHOW_FAKE_CALL, false) == true

        setContent {
            val preferences = getSharedPreferences("droidcheck_settings", MODE_PRIVATE)
            var themePreference by remember {
                mutableStateOf(preferences.getString("theme", "System") ?: "System")
            }

            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (themePreference) {
                "Dark" -> true
                "Light" -> false
                else -> systemDark
            }

            DroidCheckTheme(darkTheme = useDarkTheme) {
                DroidCheckApp(
                    initialFakeCall = openCall,
                    themePreference = themePreference,
                    onThemePreferenceChanged = { newTheme ->
                        themePreference = newTheme
                        preferences.edit().putString("theme", newTheme).apply()
                    },
                    onKeepScreenOnChanged = { enabled ->
                        preferences.edit().putBoolean("keep_screen_on", enabled).apply()
                        if (enabled) {
                            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    }
                )
            }
        }

        if (getSharedPreferences("droidcheck_settings", MODE_PRIVATE)
                .getBoolean("keep_screen_on", false)) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "DroidCheck notifications",
            NotificationManager.IMPORTANCE_DEFAULT
        )

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }
}

/**
 * Keeps the simulated call ringtone playing while the app is in the background.
 * This is only a local simulation; it does not place or receive a telephone call.
 */
class CallRingtoneService : Service() {

    private var ringtone: Ringtone? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createCallNotificationChannel()

        val notificationMode =
            intent?.getStringExtra(EXTRA_CALL_MODE) == CALL_MODE_NOTIFICATION

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_SHOW_FAKE_CALL, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }

        val contentPendingIntent = PendingIntent.getActivity(
            this,
            3001,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CALL_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle(
                if (notificationMode) "Incoming simulated call"
                else "Call simulation running"
            )
            .setContentText(
                if (notificationMode) "Tap to open the Celesia test call."
                else "Celesia DroidCheck is simulating an incoming call."
            )
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSound(null)
            .setVibrate(null)
            .build()

        startForeground(CALL_NOTIFICATION_ID, notification)
        startRingtone()

        return START_NOT_STICKY
    }

    private fun createCallNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CALL_CHANNEL_ID,
                "Simulated incoming calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for Celesia DroidCheck call simulations"
                // The ringtone is played by this service, so the notification itself is silent.
                setSound(null, null)
                enableVibration(false)
            }

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun startRingtone() {
        stopRingtone()

        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        ringtone = ringtoneUri?.let {
            RingtoneManager.getRingtone(applicationContext, it)
        }

        ringtone?.let { player ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                player.isLooping = true
            }
            player.play()
        }
    }

    private fun stopRingtone() {
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
    }

    override fun onDestroy() {
        stopRingtone()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

@Composable
fun DroidCheckTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme(),
        content = content
    )
}

data class Diagnostic(
    val title: String,
    val description: String,
    val icon: ImageVector
)

data class GuidedResult(
    val status: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class BatteryInfo(
    val level: Int,
    val status: String,
    val temperature: String,
    val voltage: String,
    val plugged: String
)

fun readBattery(context: Context): BatteryInfo {

    val intent = context.registerReceiver(
        null,
        IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    )

    val level = intent?.getIntExtra(
        BatteryManager.EXTRA_LEVEL, -1
    ) ?: -1

    val scale = intent?.getIntExtra(
        BatteryManager.EXTRA_SCALE, 100
    ) ?: 100

    val percentage =
        if (level >= 0 && scale > 0) level * 100 / scale
        else 0

    val batteryStatus = intent?.getIntExtra(
        BatteryManager.EXTRA_STATUS, -1
    ) ?: -1

    val status = when (batteryStatus) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
        BatteryManager.BATTERY_STATUS_FULL -> "Fully charged"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
        else -> "Unknown"
    }

    val temperature = intent?.getIntExtra(
        BatteryManager.EXTRA_TEMPERATURE, -1
    ) ?: -1

    val voltage = intent?.getIntExtra(
        BatteryManager.EXTRA_VOLTAGE, -1
    ) ?: -1

    val plugged = intent?.getIntExtra(
        BatteryManager.EXTRA_PLUGGED, 0
    ) ?: 0

    val powerSource = when (plugged) {
        BatteryManager.BATTERY_PLUGGED_AC -> "AC charger"
        BatteryManager.BATTERY_PLUGGED_USB -> "USB"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
        else -> "Battery"
    }

    return BatteryInfo(
        percentage,
        status,
        if (temperature >= 0)
            String.format(Locale.getDefault(), "%.1f °C", temperature / 10f)
        else "Unavailable",
        if (voltage >= 0) "$voltage mV" else "Unavailable",
        powerSource
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DroidCheckApp(
    initialFakeCall: Boolean = false,
    themePreference: String = "System",
    onThemePreferenceChanged: (String) -> Unit = {},
    onKeepScreenOnChanged: (Boolean) -> Unit = {}
) {

    val context = LocalContext.current
    val preferences = remember {
        context.getSharedPreferences("droidcheck_settings", Context.MODE_PRIVATE)
    }
    var keepScreenOn by remember {
        mutableStateOf(preferences.getBoolean("keep_screen_on", false))
    }
    var settingsOpen by remember { mutableStateOf(false) }

    var selectedTest by remember {
        mutableStateOf<Diagnostic?>(null)
    }

    var guidedActive by remember { mutableStateOf(false) }
    var guidedIndex by remember { mutableStateOf(0) }
    var guidedResults by remember { mutableStateOf<Map<String, GuidedResult>>(emptyMap()) }

    var fakeCall by remember {
        mutableStateOf(initialFakeCall)
    }

    var notificationStatus by remember {
        mutableStateOf("Not tested")
    }

    var showAbout by remember {
        mutableStateOf(false)
    }

    val notificationPermission =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                sendTestNotification(context)
                notificationStatus = "Notification sent"
            } else {
                notificationStatus = "Permission denied"
            }
        }

    val simulatedCallNotificationPermission =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                startFakeCallService(context, notificationMode = true)
            } else {
                Toast.makeText(
                    context,
                    "Notification permission is required for notification call mode.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    val microphonePermission =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (!granted) {
                Toast.makeText(
                    context,
                    "Microphone permission denied",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    val tests = listOf(
        Diagnostic("Touchscreen", "Touch and multi-touch detection", Icons.Default.TouchApp),
        Diagnostic("Display", "Screen color and pixel test", Icons.Default.Monitor),
        Diagnostic("Flashlight", "LED flash and torch control", Icons.Default.FlashlightOn),
        Diagnostic("Battery", "Battery and charging", Icons.Default.BatteryChargingFull),
        Diagnostic("Calls", "Telephone functionality", Icons.Default.Call),
        Diagnostic("Notifications", "Notification delivery", Icons.Default.Notifications),
        Diagnostic("Microphone", "Audio input", Icons.Default.Mic),
        Diagnostic("Speakers", "Audio output", Icons.Default.VolumeUp),
        Diagnostic("Vibration", "Vibration motor", Icons.Default.Vibration),
        Diagnostic("Sensors", "Hardware sensors", Icons.Default.Sensors),
        Diagnostic("Camera", "Camera functionality", Icons.Default.CameraAlt),
        Diagnostic("Device info", "Hardware and software information", Icons.Default.PhoneAndroid)
    )

    BackHandler(enabled = settingsOpen && !fakeCall) {
        settingsOpen = false
    }

    BackHandler(enabled = fakeCall) {
        stopFakeCallService(context)
        fakeCall = false
    }

    BackHandler(enabled = selectedTest != null && !fakeCall) {
        selectedTest = null
    }

    BackHandler(enabled = guidedActive && selectedTest == null && !fakeCall) {
        guidedActive = false
        guidedIndex = 0
        guidedResults = emptyMap()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if ((selectedTest != null && !fakeCall) || (guidedActive && selectedTest == null && !fakeCall) || settingsOpen) {
                        IconButton(onClick = {
                            when {
                                settingsOpen -> settingsOpen = false
                                selectedTest != null -> selectedTest = null
                                else -> {
                                    guidedActive = false
                                    guidedIndex = 0
                                    guidedResults = emptyMap()
                                }
                            }
                        }) {
                            Icon(
                                Icons.Default.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            when {
                                fakeCall -> "Incoming call"
                                selectedTest != null -> selectedTest!!.title
                                guidedActive -> "Test All"
                                settingsOpen -> "Settings"
                                else -> "Celesia DroidCheck"
                            },
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            when {
                                fakeCall -> "Call simulation"
                                selectedTest != null -> "Diagnostic module"
                                guidedActive -> "Guided diagnostic session"
                                settingsOpen -> "App preferences"
                                else -> "Device diagnostics"
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                },
                actions = {
                    if (selectedTest == null && !guidedActive && !settingsOpen && !fakeCall) {
                        IconButton(onClick = { settingsOpen = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                        IconButton(onClick = { showAbout = true }) {
                            Icon(Icons.Default.Info, contentDescription = "About")
                        }
                    }
                }
            )
        }
    ) { padding ->

        when {
            fakeCall -> {
                FakeIncomingCallScreen(
                    modifier = Modifier.padding(padding),
                    onAnswer = {
                        stopFakeCallService(context)
                        fakeCall = false
                        Toast.makeText(
                            context,
                            "Simulated call answered",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onDecline = {
                        stopFakeCallService(context)
                        fakeCall = false
                    }
                )
            }

            settingsOpen -> {
                SettingsScreen(
                    themePreference = themePreference,
                    keepScreenOn = keepScreenOn,
                    modifier = Modifier.padding(padding),
                    onThemeChanged = onThemePreferenceChanged,
                    onKeepScreenOnChanged = { enabled ->
                        keepScreenOn = enabled
                        onKeepScreenOnChanged(enabled)
                    }
                )
            }

            selectedTest == null && guidedActive -> {
                GuidedTestScreen(
                    tests = tests,
                    currentIndex = guidedIndex,
                    results = guidedResults,
                    modifier = Modifier.padding(padding),
                    onOpenTest = { selectedTest = it },
                    onRecordResult = { test, status ->
                        guidedResults = guidedResults + (test.title to GuidedResult(status))
                        guidedIndex = (guidedIndex + 1).coerceAtMost(tests.size)
                    },
                    onRestart = {
                        guidedResults = emptyMap()
                        guidedIndex = 0
                    },
                    onExit = {
                        guidedActive = false
                        guidedResults = emptyMap()
                        guidedIndex = 0
                    }
                )
            }

            selectedTest == null -> {
                DashboardScreen(
                    tests = tests,
                    modifier = Modifier.padding(padding),
                    onTestSelected = {
                        selectedTest = it
                    },
                    onTestAll = {
                        guidedResults = emptyMap()
                        guidedIndex = 0
                        guidedActive = true
                    }
                )
            }

            else -> {
                DiagnosticScreen(
                    test = selectedTest!!,
                    notificationStatus = notificationStatus,
                    modifier = Modifier.padding(padding),
                    onNotificationTest = {
                        if (
                            Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermission.launch(
                                Manifest.permission.POST_NOTIFICATIONS
                            )
                        } else {
                            sendTestNotification(context)
                            notificationStatus = "Notification sent"
                        }
                    },
                    onOpenDialer = {
                        openDialer(context)
                    },
                    onFakeCallFullScreen = {
                        startFakeCallService(context, notificationMode = false)
                        fakeCall = true
                    },
                    onFakeCallNotification = {
                        if (
                            Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            simulatedCallNotificationPermission.launch(
                                Manifest.permission.POST_NOTIFICATIONS
                            )
                        } else {
                            startFakeCallService(context, notificationMode = true)
                        }
                    },
                    onMicrophonePermission = {
                        if (
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            microphonePermission.launch(
                                Manifest.permission.RECORD_AUDIO
                            )
                        }
                    }
                )
            }
        }
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("About Celesia DroidCheck") },
            text = {
                Text(
                    "Celesia DroidCheck\nVersion 0.2.0\n\n" +
                            "A native Android diagnostic toolkit."
                )
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) {
                    Text("OK")
                }
            }
        )
    }
}

@Composable
fun SettingsScreen(
    themePreference: String,
    keepScreenOn: Boolean,
    modifier: Modifier = Modifier,
    onThemeChanged: (String) -> Unit,
    onKeepScreenOnChanged: (Boolean) -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text("Appearance", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Theme", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Choose how Celesia DroidCheck looks.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf("System", "Light", "Dark").forEach { option ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onThemeChanged(option) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = themePreference == option, onClick = { onThemeChanged(option) })
                        Spacer(Modifier.width(8.dp))
                        Text(option)
                    }
                }
            }
        }

        Text("Display", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Keep screen on", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Prevent the display from turning off while using the app.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = keepScreenOn, onCheckedChange = onKeepScreenOnChanged)
            }
        }

        Text("Test safety", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Audio confirmations", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Confirmation pop-ups are always enabled before audio-related guided tests, including calls, notifications, microphone and speakers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))
        Text("Celesia DroidCheck · Version 0.2.0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun DashboardScreen(
    tests: List<Diagnostic>,
    modifier: Modifier = Modifier,
    onTestSelected: (Diagnostic) -> Unit,
    onTestAll: () -> Unit
) {

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {

        Spacer(Modifier.height(2.dp))

        BatterySummary()

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Diagnostic tests",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.weight(1f))

            Text(
                "${tests.size} tests",
                color = MaterialTheme.colorScheme.primary
            )
        }

        Button(
            onClick = onTestAll,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Test all")
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            items(tests) { test ->
                DiagnosticCard(test) {
                    onTestSelected(test)
                }
            }
        }
    }
}

@Composable
fun GuidedTestScreen(
    tests: List<Diagnostic>,
    currentIndex: Int,
    results: Map<String, GuidedResult>,
    modifier: Modifier = Modifier,
    onOpenTest: (Diagnostic) -> Unit,
    onRecordResult: (Diagnostic, String) -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit
) {
    val completedCount = results.size
    val finished = currentIndex >= tests.size
    val currentTest = tests.getOrNull(currentIndex)
    var showAudioWarning by remember(currentTest?.title) { mutableStateOf(false) }
    var pendingTest by remember(currentTest?.title) { mutableStateOf<Diagnostic?>(null) }

    Column(
        modifier = modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            if (finished) "Diagnostic complete" else "Guided diagnostic",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text("$completedCount of ${tests.size} tests completed")
        LinearProgressIndicator(
            progress = { if (tests.isEmpty()) 1f else completedCount.toFloat() / tests.size },
            modifier = Modifier.fillMaxWidth()
        )

        if (finished) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Final report", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    val passed = results.values.count { it.status == "Passed" }
                    val failed = results.values.count { it.status == "Failed" }
                    val skipped = results.values.count { it.status == "Skipped" }
                    Text("Passed: $passed")
                    Text("Failed: $failed")
                    Text("Skipped: $skipped")
                    Text("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                    Text("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                    HorizontalDivider()
                    tests.forEach { test ->
                        val result = results[test.title]
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(test.title, modifier = Modifier.weight(1f))
                                Text(result?.status ?: "Not tested", fontWeight = FontWeight.SemiBold)
                            }
                            if (result != null) {
                                Text(
                                    "Recorded: ${java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(result.timestamp))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Button(onClick = onRestart, modifier = Modifier.fillMaxWidth()) { Text("Run again") }
            OutlinedButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) { Text("Back to dashboard") }
        } else if (currentTest != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Test ${currentIndex + 1} of ${tests.size}", color = MaterialTheme.colorScheme.primary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(currentTest.icon, contentDescription = null, modifier = Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(currentTest.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(currentTest.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            Text("Open the test, check the result, then return here to record it.")
            Button(
                onClick = {
                    val audioSensitive = currentTest.title in setOf("Calls", "Notifications", "Microphone", "Speakers")
                    if (audioSensitive) {
                        pendingTest = currentTest
                        showAudioWarning = true
                    } else {
                        onOpenTest(currentTest)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open ${currentTest.title} test")
            }

            Text("After checking the test:", fontWeight = FontWeight.SemiBold)
            Button(onClick = { onRecordResult(currentTest, "Passed") }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Mark as passed")
            }
            OutlinedButton(onClick = { onRecordResult(currentTest, "Failed") }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Close, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Mark as failed")
            }
            TextButton(onClick = { onRecordResult(currentTest, "Skipped") }, modifier = Modifier.fillMaxWidth()) {
                Text("Skip this test")
            }
        }

        Spacer(Modifier.height(4.dp))
        Text("Session overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            items(tests.size) { index ->
                val test = tests[index]
                val status = results[test.title]?.status ?: if (index == currentIndex && !finished) "Current" else "Not tested"
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(test.title, modifier = Modifier.weight(1f))
                    Text(status, style = MaterialTheme.typography.labelMedium, color = when (status) {
                        "Passed" -> MaterialTheme.colorScheme.primary
                        "Failed" -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    })
                }
            }
        }
    }

    if (showAudioWarning && pendingTest != null) {
        val warningText = when (pendingTest!!.title) {
            "Microphone" -> "This test may request microphone permission and will record a short audio sample. Continue only if you are comfortable recording audio."
            "Speakers" -> "This test will play a test tone through your device speakers. Check your volume before continuing."
            "Notifications" -> "A test notification may make a sound depending on your notification settings. Continue?"
            else -> "The call simulation plays your configured ringtone. It is a simulation only and will not place or receive a real call. Continue?"
        }
        AlertDialog(
            onDismissRequest = { showAudioWarning = false; pendingTest = null },
            title = { Text("Audio test warning") },
            text = { Text(warningText) },
            confirmButton = {
                TextButton(onClick = {
                    val test = pendingTest
                    showAudioWarning = false
                    pendingTest = null
                    if (test != null) onOpenTest(test)
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showAudioWarning = false; pendingTest = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun DiagnosticCard(
    test: Diagnostic,
    onClick: () -> Unit
) {

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(130.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(
                test.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )

            Column {
                Text(
                    test.title,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    test.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun DiagnosticScreen(
    test: Diagnostic,
    notificationStatus: String,
    modifier: Modifier = Modifier,
    onNotificationTest: () -> Unit,
    onOpenDialer: () -> Unit,
    onFakeCallFullScreen: () -> Unit,
    onFakeCallNotification: () -> Unit,
    onMicrophonePermission: () -> Unit
) {

    if (test.title == "Touchscreen") {
        TouchscreenTestScreen(modifier = modifier)
        return
    }

    if (test.title == "Display") {
        DisplayTestScreen(modifier = modifier)
        return
    }

    if (test.title == "Flashlight") {
        FlashlightTestScreen(modifier = modifier)
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {

        Icon(
            test.icon,
            contentDescription = null,
            modifier = Modifier.size(44.dp),
            tint = MaterialTheme.colorScheme.primary
        )

        Column {
            Text(
                test.title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                test.description,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider()

        when (test.title) {

            "Battery" -> BatteryDetails()

            "Calls" -> CallMenu(
                onOpenDialer = onOpenDialer,
                onFakeCallFullScreen = onFakeCallFullScreen,
                onFakeCallNotification = onFakeCallNotification
            )

            "Notifications" -> NotificationTestScreen(
                status = notificationStatus,
                onTest = onNotificationTest
            )

            "Microphone" -> MicrophoneTestScreen(
                onPermissionNeeded = onMicrophonePermission
            )

            "Speakers" -> SpeakerTestScreen()

            "Vibration" -> VibrationTestScreen()

            "Sensors" -> SensorTestScreen()

            "Camera" -> CameraTestScreen()

            "Device info" -> DeviceDetails()
        }
    }
}

@Composable
fun TouchscreenTestScreen(
    modifier: Modifier = Modifier
) {
    val points = remember { mutableStateListOf<Offset>() }
    var activeTouches by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("Ready to test") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Touchscreen diagnostics",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Draw across the test area. Try using more than one finger " +
                    "at the same time to check multi-touch."
        )

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(20.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF202530))
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                do {
                                    val event = awaitPointerEvent()
                                    activeTouches = event.changes.count { it.pressed }

                                    event.changes
                                        .filter { it.pressed }
                                        .forEach { change ->
                                            if (points.size < 2000) {
                                                points.add(change.position)
                                            }
                                        }
                                } while (event.changes.any { it.pressed })

                                activeTouches = 0
                            }
                        }
                ) {
                    points.forEach { point ->
                        drawCircle(
                            color = Color.Cyan,
                            radius = 12f,
                            center = point
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "TOUCH TEST AREA",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Touch and draw here",
                        color = Color.LightGray,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Text(
                    "Active fingers: $activeTouches",
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        DetailLine("Recorded touch points", points.size.toString())
        DetailLine("Active fingers", activeTouches.toString())

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    points.clear()
                    status = "Drawing cleared"
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Clear")
            }

            Button(
                onClick = { status = "Passed" },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Check, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Pass")
            }
        }

        OutlinedButton(
            onClick = { status = "Failed" },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Close, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Mark as failed")
        }

        DetailLine("Result", status)
    }
}

@Composable
fun DisplayTestScreen(
    modifier: Modifier = Modifier
) {
    val colors = listOf(
        "Black" to Color.Black,
        "White" to Color.White,
        "Red" to Color.Red,
        "Green" to Color.Green,
        "Blue" to Color.Blue,
        "Yellow" to Color.Yellow,
        "Cyan" to Color.Cyan,
        "Magenta" to Color.Magenta
    )

    var currentColor by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("Ready to test") }

    val selectedColor = colors[currentColor]

    val textColor = when (currentColor) {
        0, 2, 4, 6 -> Color.White
        else -> Color.Black
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "Display diagnostics",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Inspect each color for dead pixels, discoloration, " +
                    "uneven brightness or other visible problems."
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(selectedColor.second)
                .clickable {
                    currentColor = (currentColor + 1) % colors.size
                },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    selectedColor.first.uppercase(),
                    color = textColor,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(8.dp))

                Text("Tap the screen to change color", color = textColor)

                Spacer(Modifier.height(8.dp))

                Text(
                    "${currentColor + 1} / ${colors.size}",
                    color = textColor
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    currentColor = (currentColor - 1 + colors.size) % colors.size
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Previous")
            }

            Button(
                onClick = {
                    currentColor = (currentColor + 1) % colors.size
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Next")
            }
        }

        Button(
            onClick = { status = "Passed" },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Check, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Display looks good")
        }

        OutlinedButton(
            onClick = { status = "Failed" },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Close, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Report a problem")
        }

        DetailLine("Result", status)
    }
}


@Composable
fun FlashlightTestScreen(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cameraManager = remember {
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    }

    val hasFlash = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
    }

    var torchOn by remember { mutableStateOf(false) }
    var status by remember {
        mutableStateOf(if (hasFlash) "Ready to test" else "No flashlight detected")
    }
    var activeCameraId by remember { mutableStateOf<String?>(null) }

    fun changeTorch(enabled: Boolean) {
        if (!hasFlash) {
            status = "This device does not report a camera flash"
            return
        }

        try {
            val cameraId = activeCameraId ?: cameraManager.cameraIdList.firstOrNull { id ->
                val characteristics = cameraManager.getCameraCharacteristics(id)
                characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                        characteristics.get(CameraCharacteristics.LENS_FACING) ==
                        CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (cameraId == null) {
                status = "No compatible flashlight camera found"
                return
            }

            cameraManager.setTorchMode(cameraId, enabled)
            activeCameraId = cameraId
            torchOn = enabled
            status = if (enabled) "Flashlight is ON" else "Flashlight is OFF"
        } catch (e: SecurityException) {
            status = "Camera permission is required"
        } catch (e: Exception) {
            status = "Could not control flashlight: ${e.message ?: "Unknown error"}"
            torchOn = false
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            changeTorch(true)
        } else {
            status = "Camera permission denied"
        }
    }

    val latestTorchOn by rememberUpdatedState(torchOn)
    val latestCameraId by rememberUpdatedState(activeCameraId)

    DisposableEffect(cameraManager) {
        onDispose {
            if (latestTorchOn && latestCameraId != null &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                try {
                    cameraManager.setTorchMode(latestCameraId!!, false)
                } catch (_: Exception) {
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Default.FlashlightOn,
            contentDescription = null,
            modifier = Modifier.size(52.dp),
            tint = if (torchOn) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            "Flashlight diagnostics",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Turn the rear LED flash on and off to check that the flashlight works."
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (torchOn)
                    MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    if (torchOn) Icons.Default.Lightbulb
                    else Icons.Default.Lightbulb,
                    contentDescription = null,
                    modifier = Modifier.size(42.dp)
                )
                Text(
                    if (torchOn) "ON" else "OFF",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(if (hasFlash) "Flash hardware detected" else "No flash hardware detected")
            }
        }

        Button(
            onClick = {
                if (!hasFlash) {
                    status = "This device does not report a camera flash"
                } else if (!torchOn) {
                    val permissionGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED

                    if (permissionGranted) {
                        changeTorch(true)
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                } else {
                    changeTorch(false)
                }
            },
            enabled = hasFlash,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                if (torchOn) Icons.Default.FlashlightOff
                else Icons.Default.FlashlightOn,
                contentDescription = null
            )
            Spacer(Modifier.width(8.dp))
            Text(if (torchOn) "Turn flashlight OFF" else "Turn flashlight ON")
        }

        DetailLine("Hardware", if (hasFlash) "Flash detected" else "Not available")
        DetailLine("Flashlight", if (torchOn) "ON" else "OFF")
        DetailLine("Status", status)

        Spacer(Modifier.weight(1f))

        Button(
            onClick = { status = "Passed" },
            modifier = Modifier.fillMaxWidth(),
            enabled = hasFlash && !torchOn
        ) {
            Icon(Icons.Default.Check, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Pass")
        }

        OutlinedButton(
            onClick = {
                if (torchOn) changeTorch(false)
                status = "Failed"
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Close, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Mark as failed")
        }
    }
}

@Composable
fun CallMenu(
    onOpenDialer: () -> Unit,
    onFakeCallFullScreen: () -> Unit,
    onFakeCallNotification: () -> Unit
) {

    Text(
        "Choose a call test",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold
    )

    Card(
        onClick = onOpenDialer,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Phone,
                modifier = Modifier.size(32.dp),
                contentDescription = null
            )

            Spacer(Modifier.width(16.dp))

            Column(Modifier.weight(1f)) {
                Text("Open default dialer", fontWeight = FontWeight.Bold)
                Text(
                    "Launch your phone application.",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }

    Card(
        onClick = onFakeCallFullScreen,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.CallReceived,
                modifier = Modifier.size(32.dp),
                contentDescription = null
            )

            Spacer(Modifier.width(16.dp))

            Column(Modifier.weight(1f)) {
                Text("Simulate incoming call", fontWeight = FontWeight.Bold)
                Text(
                    "Open the full-screen call interface (default).",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }

    Card(
        onClick = onFakeCallNotification,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Notifications,
                modifier = Modifier.size(32.dp),
                contentDescription = null
            )

            Spacer(Modifier.width(16.dp))

            Column(Modifier.weight(1f)) {
                Text("Simulate via notification", fontWeight = FontWeight.Bold)
                Text(
                    "Ring in the background; tap the notification to open the call.",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
fun FakeIncomingCallScreen(
    modifier: Modifier = Modifier,
    onAnswer: () -> Unit,
    onDecline: () -> Unit
) {

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.AccountCircle,
                contentDescription = null,
                modifier = Modifier.size(100.dp),
                tint = MaterialTheme.colorScheme.primary
            )

            Text(
                "Celesia Test Call",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Simulated incoming call",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                "This is not a real telephone call.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            FilledTonalButton(
                onClick = onDecline,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Icon(Icons.Default.CallEnd, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Decline")
            }

            Button(
                onClick = onAnswer,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Default.Call, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Answer")
            }
        }
    }
}

@Composable
fun NotificationTestScreen(
    status: String,
    onTest: () -> Unit
) {

    Text(
        "Notification diagnostics",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )

    Text("Send a notification to verify notification delivery.")

    Button(
        onClick = onTest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.Notifications, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Send test notification")
    }

    DetailLine("Last result", status)
}

@Composable
fun BatterySummary() {

    val context = LocalContext.current
    var battery by remember {
        mutableStateOf(readBattery(context))
    }

    LaunchedEffect(Unit) {
        while (true) {
            battery = readBattery(context)
            delay(3000)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.BatteryChargingFull,
                modifier = Modifier.size(36.dp),
                contentDescription = null
            )

            Spacer(Modifier.width(16.dp))

            Column {
                Text(
                    "${battery.level}%",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(battery.status)
            }
        }
    }
}

@Composable
fun BatteryDetails() {

    val context = LocalContext.current
    var battery by remember {
        mutableStateOf(readBattery(context))
    }

    LaunchedEffect(Unit) {
        while (true) {
            battery = readBattery(context)
            delay(2000)
        }
    }

    Text(
        "Battery information",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )

    Text(
        "${battery.level}%",
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary
    )

    LinearProgressIndicator(
        progress = { battery.level.coerceIn(0, 100) / 100f },
        modifier = Modifier.fillMaxWidth()
    )

    DetailLine("Status", battery.status)
    DetailLine("Temperature", battery.temperature)
    DetailLine("Voltage", battery.voltage)
    DetailLine("Power source", battery.plugged)

    Text(
        "Battery health and actual capacity are not universally " +
                "available through Android APIs.",
        style = MaterialTheme.typography.bodySmall
    )
}

@Composable
fun MicrophoneTestScreen(
    onPermissionNeeded: () -> Unit
) {

    val context = LocalContext.current

    var recording by remember { mutableStateOf(false) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var status by remember { mutableStateOf("Ready to test") }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }

    fun stopRecording() {
        try {
            recorder?.stop()
            status = "Recording saved"
        } catch (_: Exception) {
            status = "Recording was too short or failed"
        }

        try {
            recorder?.release()
        } catch (_: Exception) {
        }

        recorder = null
        recording = false
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                recorder?.stop()
            } catch (_: Exception) {
            }
            try {
                recorder?.release()
            } catch (_: Exception) {
            }
            recorder = null
        }
    }

    Text(
        "Microphone test",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )

    Text("Record a short sample and play it back to check your microphone.")

    Button(
        onClick = {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            if (!granted) {
                onPermissionNeeded()
            } else {
                try {
                    val file = File(
                        context.cacheDir,
                        "droidcheck_recording.m4a"
                    )

                    val newRecorder = MediaRecorder()

                    newRecorder.setAudioSource(
                        MediaRecorder.AudioSource.MIC
                    )
                    newRecorder.setOutputFormat(
                        MediaRecorder.OutputFormat.MPEG_4
                    )
                    newRecorder.setAudioEncoder(
                        MediaRecorder.AudioEncoder.AAC
                    )
                    newRecorder.setOutputFile(file.absolutePath)
                    newRecorder.prepare()
                    newRecorder.start()

                    recorder = newRecorder
                    recordingFile = file
                    recording = true
                    status = "Recording..."
                } catch (e: Exception) {
                    status = "Could not start recording: ${e.message}"
                    try {
                        recorder?.release()
                    } catch (_: Exception) {
                    }
                    recorder = null
                    recording = false
                }
            }
        },
        enabled = !recording,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.Mic, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Start recording")
    }

    Button(
        onClick = { stopRecording() },
        enabled = recording,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.Stop, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Stop recording")
    }

    Button(
        onClick = {
            val file = recordingFile
            if (file != null && file.exists()) {
                try {
                    MediaPlayer().apply {
                        setDataSource(file.absolutePath)
                        setOnCompletionListener {
                            it.release()
                            status = "Playback finished"
                        }
                        setOnErrorListener { player, _, _ ->
                            player.release()
                            status = "Playback failed"
                            true
                        }
                        prepare()
                        start()
                    }
                    status = "Playing recording..."
                } catch (e: Exception) {
                    status = "Playback error: ${e.message}"
                }
            } else {
                status = "Record something first"
            }
        },
        enabled = !recording && recordingFile?.exists() == true,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Play recording")
    }

    DetailLine("Status", status)
}

@Composable
fun SpeakerTestScreen() {

    var status by remember { mutableStateOf("Ready to test") }
    var tone by remember { mutableStateOf<ToneGenerator?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            tone?.release()
            tone = null
        }
    }

    Text(
        "Speaker test",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )

    Text("Play a short test tone through your device's audio output.")

    Button(
        onClick = {
            try {
                tone?.release()
                val generator = ToneGenerator(
                    AudioManager.STREAM_MUSIC,
                    80
                )
                tone = generator
                generator.startTone(
                    ToneGenerator.TONE_PROP_BEEP,
                    1000
                )
                status = "Playing test tone"
            } catch (e: Exception) {
                status = "Could not play tone: ${e.message}"
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.VolumeUp, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Play test tone")
    }

    DetailLine("Status", status)

    Text(
        "Check that sound comes from your device. Volume depends on " +
                "your current media volume setting.",
        style = MaterialTheme.typography.bodySmall
    )
}

@Composable
fun VibrationTestScreen() {

    val context = LocalContext.current
    var status by remember { mutableStateOf("Ready to test") }

    Text(
        "Vibration test",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )

    Button(
        onClick = {
            try {
                val vibrator: Vibrator =
                    if (Build.VERSION.SDK_INT >= 31) {
                        context.getSystemService(
                            VibratorManager::class.java
                        ).defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        context.getSystemService(
                            Context.VIBRATOR_SERVICE
                        ) as Vibrator
                    }

                if (vibrator.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= 26) {
                        vibrator.vibrate(
                            VibrationEffect.createOneShot(
                                500,
                                VibrationEffect.DEFAULT_AMPLITUDE
                            )
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(500)
                    }
                    status = "Vibration command sent"
                } else {
                    status = "No vibration motor detected"
                }
            } catch (e: Exception) {
                status = "Vibration test failed: ${e.message}"
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.Vibration, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Test vibration")
    }

    DetailLine("Status", status)
}

@Composable
fun SensorTestScreen() {

    val context = LocalContext.current

    val sensorManager = remember {
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    val sensors = remember {
        sensorManager.getSensorList(Sensor.TYPE_ALL)
    }

    val accelerometer = remember {
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }

    var readings by remember {
        mutableStateOf("Waiting for sensor data...")
    }

    DisposableEffect(accelerometer) {

        if (accelerometer != null) {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    event ?: return

                    readings = String.format(
                        Locale.getDefault(),
                        "X: %.2f\nY: %.2f\nZ: %.2f m/s²",
                        event.values[0],
                        event.values[1],
                        event.values[2]
                    )
                }

                override fun onAccuracyChanged(
                    sensor: Sensor?,
                    accuracy: Int
                ) {
                }
            }

            sensorManager.registerListener(
                listener,
                accelerometer,
                SensorManager.SENSOR_DELAY_UI
            )

            onDispose {
                sensorManager.unregisterListener(listener)
            }
        } else {
            onDispose {}
        }
    }

    Text(
        "Sensor diagnostics",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )

    DetailLine("Available sensors", sensors.size.toString())

    Text(
        "Accelerometer",
        fontWeight = FontWeight.SemiBold
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Text(
            readings,
            modifier = Modifier.padding(16.dp)
        )
    }

    Text(
        "Installed sensors",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 350.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(sensors.size) { index ->
            val sensor = sensors[index]

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp)
                ) {
                    Text(
                        sensor.name,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        sensor.vendor,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
fun CameraTestScreen() {

    val context = LocalContext.current
    var status by remember { mutableStateOf("Ready to test") }

    Text(
        "Camera diagnostics",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )

    Text(
        "Launch your installed camera application to test camera operation."
    )

    Button(
        onClick = {
            try {
                val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)

                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    status = "Camera application launched"
                } else {
                    status = "No compatible camera application found"
                }
            } catch (e: Exception) {
                status = "Could not open camera: ${e.message}"
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.CameraAlt, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Open camera")
    }

    DetailLine("Status", status)
}

@Composable
fun DeviceDetails() {

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            DetailLine("Manufacturer", Build.MANUFACTURER)
            DetailLine("Brand", Build.BRAND)
            DetailLine("Model", Build.MODEL)
            DetailLine("Device", Build.DEVICE)
            DetailLine("Product", Build.PRODUCT)
            DetailLine("Android", Build.VERSION.RELEASE)
            DetailLine("SDK", Build.VERSION.SDK_INT.toString())
            DetailLine("Build", Build.DISPLAY)
            DetailLine("Hardware", Build.HARDWARE)
            DetailLine("Board", Build.BOARD)
        }
    }
}

@Composable
fun DetailLine(
    label: String,
    value: String
) {

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            value,
            fontWeight = FontWeight.Medium
        )
    }
}

fun startFakeCallService(context: Context, notificationMode: Boolean) {
    val serviceIntent = Intent(context, CallRingtoneService::class.java).apply {
        putExtra(
            EXTRA_CALL_MODE,
            if (notificationMode) CALL_MODE_NOTIFICATION else "fullscreen"
        )
    }

    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(context, serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
    } catch (e: Exception) {
        Toast.makeText(
            context,
            "Could not start call simulation: ${e.message}",
            Toast.LENGTH_LONG
        ).show()
    }
}

fun stopFakeCallService(context: Context) {
    context.stopService(Intent(context, CallRingtoneService::class.java))
}

fun openDialer(context: Context) {
    try {
        context.startActivity(
            Intent(
                Intent.ACTION_DIAL,
                Uri.parse("tel:")
            )
        )
    } catch (e: Exception) {
        Toast.makeText(
            context,
            "No compatible dialer found",
            Toast.LENGTH_SHORT
        ).show()
    }
}

fun sendTestNotification(context: Context) {

    val notification = NotificationCompat.Builder(
        context,
        CHANNEL_ID
    )
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Celesia DroidCheck")
        .setContentText(
            "Your test notification was delivered successfully!"
        )
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .build()

    NotificationManagerCompat
        .from(context)
        .notify(1001, notification)
}