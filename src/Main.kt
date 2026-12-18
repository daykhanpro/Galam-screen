package com.cotka

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) { Home() }
        }
    }
}

@Composable
fun Home() {
    val ctx = LocalContext.current
    var ov by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ov = Settings.canDrawOverlays(ctx) }

    val cap = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode == Activity.RESULT_OK && d != null) {
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, CapService::class.java).putExtra("c", r.resultCode).putExtra("d", d)
            )
            (ctx as? Activity)?.moveTaskToBack(true)
        }
    }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Scaffold { p ->
        Column(
            Modifier.padding(p).padding(24.dp).fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Çotka", style = MaterialTheme.typography.displayMedium)
            Spacer(Modifier.height(12.dp))
            Text(
                "Ekranyň gyrasynda kiçijik çotka nyşany peýda bolar. Oňa basyp islendik zadyň daşyny çyz, soň skrinşut al we görkez.",
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))
            OutlinedButton(
                onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
                    )
                },
                enabled = !ov,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (ov) "1. Rugsat berildi ✓" else "1. Ekranyň ýüzünde görkezmäge rugsat ber") }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val m = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    cap.launch(m.createScreenCaptureIntent())
                },
                enabled = ov,
                modifier = Modifier.fillMaxWidth()
            ) { Text("2. Başla") }
            Spacer(Modifier.height(12.dp))
            Text("Rugsat soralanda «Ähli ekran» saýla.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
