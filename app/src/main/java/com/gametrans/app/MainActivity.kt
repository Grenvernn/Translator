package com.gametrans.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gametrans.app.service.FloatingBubbleService
import com.gametrans.app.ui.theme.*

class MainActivity : ComponentActivity() {

    private var hasOverlayPermission by mutableStateOf(false)
    private var sourceLanguage by mutableStateOf("ja")
    private var autoStopOnExit by mutableStateOf(true)
    private var displayMode by mutableStateOf(FloatingBubbleService.DEFAULT_DISPLAY_MODE)
    private var overlayOpacity by mutableStateOf(45)

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startFloatingService(result.resultCode, result.data!!)
        } else {
            Toast.makeText(this, "Izin tangkapan layar diperlukan untuk menerjemahkan game.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
        autoStopOnExit = prefs.getBoolean("auto_stop_on_exit", true)
        sourceLanguage = prefs.getString("source_lang", "ja") ?: "ja"
        displayMode = prefs.getString("display_mode", FloatingBubbleService.DEFAULT_DISPLAY_MODE)
            ?: FloatingBubbleService.DEFAULT_DISPLAY_MODE
        overlayOpacity = prefs.getInt("overlay_opacity", 45).coerceIn(0, 100)

        checkPermissions()

        setContent {
            val isServiceRunning by FloatingBubbleService.isRunning.collectAsState()
            GameTransTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = DarkBackground
                ) {
                    MainScreen(
                        isServiceRunning = isServiceRunning,
                        hasOverlayPermission = hasOverlayPermission,
                        sourceLang = sourceLanguage,
                        autoStopOnExit = autoStopOnExit,
                        displayMode = displayMode,
                        overlayOpacity = overlayOpacity,
                        onSourceLangChange = {
                            sourceLanguage = it
                            getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
                                .edit()
                                .putString("source_lang", it)
                                .apply()
                        },
                        onAutoStopChange = {
                            autoStopOnExit = it
                            getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
                                .edit()
                                .putBoolean("auto_stop_on_exit", it)
                                .apply()
                        },
                        onDisplayModeChange = {
                            displayMode = it
                            getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
                                .edit()
                                .putString("display_mode", it)
                                .apply()
                        },
                        onOverlayOpacityChange = {
                            overlayOpacity = it
                            getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
                                .edit()
                                .putInt("overlay_opacity", it)
                                .apply()
                        },
                        onRequestOverlayPermission = { requestOverlayPermission() },
                        onToggleService = { toggleService() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        checkPermissions()
    }

    override fun onDestroy() {
        super.onDestroy()
        val prefs = getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
        val stopOnExit = prefs.getBoolean("auto_stop_on_exit", true)
        if (isFinishing && stopOnExit) {
            stopFloatingService()
        }
    }

    private fun checkPermissions() {
        hasOverlayPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

    private fun toggleService() {
        if (FloatingBubbleService.isRunning.value) {
            stopFloatingService()
        } else {
            if (!hasOverlayPermission) {
                requestOverlayPermission()
                return
            }
            val mediaProjectionManager =
                getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                mediaProjectionManager.createScreenCaptureIntent(
                    MediaProjectionConfig.createConfigForDefaultDisplay()
                )
            } else {
                mediaProjectionManager.createScreenCaptureIntent()
            }
            screenCaptureLauncher.launch(captureIntent)
        }
    }

    private fun startFloatingService(resultCode: Int, resultData: Intent) {
        val serviceIntent = Intent(this, FloatingBubbleService::class.java).apply {
            putExtra(FloatingBubbleService.EXTRA_RESULT_CODE, resultCode)
            putExtra(FloatingBubbleService.EXTRA_RESULT_DATA, resultData)
        }

        try {
            ContextCompat.startForegroundService(this, serviceIntent)
        } catch (e: IllegalStateException) {
            Toast.makeText(this, R.string.capture_start_failed, Toast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, R.string.capture_start_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun stopFloatingService() {
        val serviceIntent = Intent(this, FloatingBubbleService::class.java)
        stopService(serviceIntent)
    }
}

private val sourceLanguages = listOf(
    "ja" to "Jepang",
    "en" to "Inggris",
    "zh" to "Mandarin",
    "ko" to "Korea"
)

@Composable
fun MainScreen(
    isServiceRunning: Boolean,
    hasOverlayPermission: Boolean,
    sourceLang: String,
    autoStopOnExit: Boolean,
    displayMode: String,
    overlayOpacity: Int,
    onSourceLangChange: (String) -> Unit,
    onAutoStopChange: (Boolean) -> Unit,
    onDisplayModeChange: (String) -> Unit,
    onOverlayOpacityChange: (Int) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onToggleService: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val cardShape = RoundedCornerShape(24.dp)
    val inPlace = displayMode == "inplace"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_background),
                        contentDescription = null,
                        modifier = Modifier.matchParentSize()
                    )
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.requiredSize(68.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("GameTrans", style = type.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Penerjemah layar game", style = type.bodyMedium, color = colors.onSurfaceVariant)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF1A3837), DarkSurface)))
                    .border(1.dp, Color(0xFF355350), cardShape)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val statusColor = if (isServiceRunning) colors.primary else colors.onSurfaceVariant
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isServiceRunning) "Gelembung aktif" else "Gelembung nonaktif",
                        style = type.labelLarge,
                        color = statusColor
                    )
                }
                Text(
                    if (isServiceRunning) "Siap menerjemahkan" else "Terjemahkan saat bermain",
                    style = type.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    if (isServiceRunning) {
                        "Buka game dan ketuk gelembung saat dialog muncul."
                    } else if (!hasOverlayPermission) {
                        "Izinkan GameTrans tampil di atas game untuk menggunakan gelembung."
                    } else {
                        "Mulai sesi dan izinkan GameTrans mengambil tangkapan layar."
                    },
                    style = type.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                Button(
                    onClick = if (isServiceRunning || hasOverlayPermission) {
                        onToggleService
                    } else {
                        onRequestOverlayPermission
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = if (isServiceRunning) {
                        ButtonDefaults.buttonColors(
                            containerColor = colors.surfaceVariant,
                            contentColor = colors.onSurface
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    }
                ) {
                    Icon(
                        when {
                            isServiceRunning -> Icons.Default.Stop
                            hasOverlayPermission -> Icons.Default.PlayArrow
                            else -> Icons.Default.Settings
                        },
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            isServiceRunning -> "Hentikan gelembung"
                            hasOverlayPermission -> "Mulai gelembung"
                            else -> "Beri izin overlay"
                        }
                    )
                }
            }

            Card(shape = cardShape, colors = CardDefaults.cardColors(containerColor = colors.surface)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Bahasa game", style = type.titleMedium)
                    Text("Terjemahan ke Bahasa Indonesia", style = type.bodyMedium, color = colors.onSurfaceVariant)
                    Column(
                        modifier = Modifier.selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        sourceLanguages.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { (code, name) ->
                                    SettingOption(name, sourceLang == code, { onSourceLangChange(code) }, Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            Card(shape = cardShape, colors = CardDefaults.cardColors(containerColor = colors.surface)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Tampilan terjemahan", style = type.titleMedium)
                    Row(
                        modifier = Modifier.selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SettingOption("Di atas teks", inPlace, { onDisplayModeChange("inplace") }, Modifier.weight(1f))
                        SettingOption("Subtitle", !inPlace, { onDisplayModeChange("subtitle") }, Modifier.weight(1f))
                    }
                    if (inPlace) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Opasitas latar", modifier = Modifier.weight(1f), style = type.bodyMedium)
                            Text("$overlayOpacity%", color = colors.primary, style = type.labelLarge)
                        }
                        Slider(
                            value = overlayOpacity.toFloat(),
                            onValueChange = { onOverlayOpacityChange(it.toInt()) },
                            valueRange = 0f..100f,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider(color = colors.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Hentikan saat ditutup", style = type.titleSmall)
                            Text(
                                "Gelembung berhenti saat GameTrans ditutup.",
                                style = type.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(checked = autoStopOnExit, onCheckedChange = onAutoStopChange)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surfaceVariant)
            .border(1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant
        )
    }
}
