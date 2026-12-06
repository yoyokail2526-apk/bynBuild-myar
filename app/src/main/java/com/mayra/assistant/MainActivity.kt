package com.mayra.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private var permissionGranted by mutableStateOf(false)
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionGranted = result[Manifest.permission.RECORD_AUDIO] == true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        setContent {
            MayraScreen(
                hasPermission = permissionGranted,
                onRequestPermission = {
                    val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
                    permissionLauncher.launch(perms.toTypedArray())
                },
                onStart = {
                    val i = Intent(this, VoiceAssistantService::class.java).setAction(VoiceAssistantService.ACTION_START)
                    ContextCompat.startForegroundService(this, i)
                },
                onStop = {
                    startService(Intent(this, VoiceAssistantService::class.java).setAction(VoiceAssistantService.ACTION_STOP))
                }
            )
        }
    }
}

@Composable
private fun MayraScreen(
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showSettings by remember { mutableStateOf(false) }
    var apiKey by remember {
        mutableStateOf(context.getSharedPreferences("mayra", 0).getString("api_key", "") ?: "")
    }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("جاهزة عندما تكون أنت جاهزًا") }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF35E0C1),
            background = Color(0xFF080D14),
            surface = Color(0xFF111B25),
            onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFF101D2A), Color(0xFF070B11)))
            ).padding(24.dp)
        ) {
            IconButton(
                onClick = { showSettings = true },
                modifier = Modifier.align(Alignment.TopEnd)
            ) { Icon(Icons.Default.Settings, "الإعدادات", tint = Color(0xFF35E0C1)) }

            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("MAYRA", fontSize = 34.sp, fontWeight = FontWeight.Black, color = Color.White)
                Text("VOICE ASSISTANT", fontSize = 11.sp, letterSpacing = 4.sp, color = Color(0xFF35E0C1))
                Spacer(Modifier.height(52.dp))

                val infinite = rememberInfiniteTransition(label = "pulse")
                val pulse by infinite.animateFloat(
                    initialValue = 1f, targetValue = if (running) 1.13f else 1.04f,
                    animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
                    label = "scale"
                )
                Box(
                    Modifier.size(220.dp).scale(pulse)
                        .background(Color(0x2235E0C1), CircleShape)
                        .padding(15.dp)
                        .background(Color(0x3335E0C1), CircleShape)
                        .padding(15.dp)
                        .background(Color(0xFF132D35), CircleShape)
                        .clickable {
                            if (!hasPermission) onRequestPermission()
                            else if (running) { onStop(); running = false; status = "تم إيقاف الميكروفون" }
                            else if (apiKey.isBlank()) { showSettings = true }
                            else { onStart(); running = true; status = "أستمع إليك الآن" }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (running) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = "تشغيل أو إيقاف",
                        tint = Color(0xFF55F0D0),
                        modifier = Modifier.size(62.dp)
                    )
                }
                Spacer(Modifier.height(34.dp))
                Text(status, color = Color(0xFFD8E6EA), fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                Text(
                    "اضغط على الدائرة لبدء المحادثة الصوتية",
                    color = Color(0xFF8DA3AD), fontSize = 13.sp
                )
                Spacer(Modifier.height(42.dp))
                Text(
                    "يعمل الميكروفون فقط أثناء الجلسة التي تبدأها،\nويظهر إشعار دائم عند العمل في الخلفية.",
                    color = Color(0xFF718791), fontSize = 12.sp,
                    lineHeight = 19.sp
                )
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("إعدادات Mayra") },
                text = {
                    Column {
                        Text("مفتاح Gemini API", color = Color(0xFF35E0C1))
                        Spacer(Modifier.height(8.dp))
                        BasicTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                                .background(Color(0xFF1A2832), RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "أدخل مفتاحك الخاص. يُحفظ محليًا على الجهاز ولا يُضمّن داخل ملفات المشروع.",
                            color = Color(0xFF9BAEB6), fontSize = 12.sp
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        context.getSharedPreferences("mayra", 0).edit().putString("api_key", apiKey.trim()).apply()
                        showSettings = false
                    }) { Text("حفظ") }
                },
                dismissButton = {
                    TextButton(onClick = { showSettings = false }) { Text("إغلاق") }
                },
                containerColor = Color(0xFF111B25),
                titleContentColor = Color.White
            )
        }
    }
}
