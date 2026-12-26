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
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.delay

class RingActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        Ringing.onScreen = true
    }

    override fun onStop() {
        super.onStop()
        Ringing.onScreen = false
    }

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
                val alarms = Ringing.alarms.value
                LaunchedEffect(alarms.isEmpty()) { if (alarms.isEmpty()) finish() }
                // Back should not hide a ringing alarm.
                BackHandler {}
                RingScreen(
                    alarms = alarms,
                    onSnooze = { startService(serviceIntent(this@RingActivity, snooze = true, id = it)) },
                    onDismiss = { startService(serviceIntent(this@RingActivity, snooze = false, id = it)) },
                )
            }
        }
    }
}

@Composable
private fun RingScreen(alarms: List<Alarm>, onSnooze: (Int) -> Unit, onDismiss: (Int) -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = Date()
        }
    }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 1f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "size",
    )
    val background = Brush.verticalGradient(listOf(Color(0xFF3B1D73), Color(0xFF141218), Color(0xFF0B0A0F)))

    Column(
        Modifier.fillMaxSize().background(background).safeDrawingPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        Icon(
            painterResource(R.drawable.ic_alarm),
            contentDescription = null,
            tint = Color(0xFFD0BCFF),
            modifier = Modifier.size(56.dp).scale(pulse),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            DateFormat.getTimeFormat(context).format(now),
            color = Color.White,
            fontSize = 72.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now),
            color = Color(0xFFCAC4D0),
            fontSize = 20.sp,
        )
        Spacer(Modifier.height(24.dp))
        val single = alarms.singleOrNull()
        if (single != null) {
            Box(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (single.label.isNotEmpty()) Description(single.label)
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = { onSnooze(single.id) }, modifier = Modifier.fillMaxWidth().height(112.dp)) {
                Text("Snooze ${single.snoozeMinutes} min", fontSize = 28.sp)
            }
            Spacer(Modifier.height(20.dp))
            OutlinedButton(onClick = { onDismiss(single.id) }, modifier = Modifier.fillMaxWidth().height(80.dp)) {
                Text("Dismiss", color = Color.White, fontSize = 22.sp)
            }
        } else {
            // Several at once: stacked, each with its own buttons.
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                alarms.forEach { alarm ->
                    Column(
                        Modifier.fillMaxWidth().background(Color(0x22FFFFFF), RoundedCornerShape(24.dp)).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            alarm.label.ifEmpty { "Alarm" },
                            color = Color.White,
                            fontSize = 22.sp,
                            lineHeight = 30.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = { onSnooze(alarm.id) },
                                modifier = Modifier.weight(1f).height(64.dp),
                                // Narrower padding so the label fits on one line.
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            ) {
                                Text("Snooze ${alarm.snoozeMinutes} min", fontSize = 17.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { onDismiss(alarm.id) },
                                modifier = Modifier.weight(1f).height(64.dp),
                            ) { Text("Dismiss", color = Color.White, fontSize = 18.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Description(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
            .background(Color(0x22FFFFFF), RoundedCornerShape(24.dp))
            .padding(20.dp),
    )
}
