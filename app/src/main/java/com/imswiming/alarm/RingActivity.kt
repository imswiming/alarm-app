package com.imswiming.alarm

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date

class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Set in code as well as in the manifest: some phones only honour one.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val alarm = Ringing.current.value
                LaunchedEffect(alarm) { if (alarm == null) finish() }
                // Back should not hide a ringing alarm.
                BackHandler {}
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(DateFormat.getTimeFormat(this@RingActivity).format(Date()), fontSize = 64.sp)
                        Box(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Text(
                                alarm?.label.orEmpty(),
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                        Button(
                            onClick = { startService(serviceIntent(this@RingActivity, snooze = true)) },
                            modifier = Modifier.fillMaxWidth().height(96.dp),
                        ) { Text("Snooze ${alarm?.snoozeMinutes ?: 10} min", fontSize = 24.sp) }
                        Spacer(Modifier.height(24.dp))
                        OutlinedButton(
                            onClick = { startService(serviceIntent(this@RingActivity, snooze = false)) },
                            modifier = Modifier.fillMaxWidth().height(72.dp),
                        ) { Text("Dismiss", fontSize = 20.sp) }
                    }
                }
            }
        }
    }
}
