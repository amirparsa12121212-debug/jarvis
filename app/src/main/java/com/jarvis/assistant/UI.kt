package com.jarvis.assistant

import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin

val Cyan = Color(0xFF00E676)
val Bg = Color(0xFF02070D)
val Panel = Color(0xFF08251B)
val Soft = Color(0xFFD8FFE8)

object AppControl {
    var shutdown: (() -> Unit)? = null
}

@Composable
fun JarvisApp(vm: JarvisViewModel, floatingOn: Boolean, onToggleFloating: () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Cyan, background = Bg, surface = Panel,
            onSurface = Soft, onBackground = Soft, onPrimary = Color.Black
        )
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            MainScreen(vm, floatingOn, onToggleFloating)
        }
    }
}

@Composable
fun AvatarBox(mode: Mode = Mode.IDLE) {
    val rotationDuration = when (mode) {
        Mode.IDLE -> 9000
        Mode.LISTENING -> 2800
        Mode.THINKING -> 1700
        Mode.SPEAKING -> 1200
    }
    val transition = rememberInfiniteTransition(label = "jarvis_particle_orb")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(rotationDuration, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rotation"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = when (mode) {
            Mode.SPEAKING -> 1.12f
            Mode.THINKING -> 1.07f
            Mode.LISTENING -> 1.04f
            Mode.IDLE -> 1.015f
        },
        animationSpec = infiniteRepeatable(
            animation = tween(if (mode == Mode.IDLE) 2400 else 650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )
    val tilt by transition.animateFloat(
        initialValue = -0.10f,
        targetValue = 0.10f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (mode == Mode.IDLE) 4200 else 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_tilt"
    )

    Canvas(Modifier.fillMaxSize()) {
        val c = center
        val radius = size.minDimension * 0.34f
        val glowAlpha = if (mode == Mode.SPEAKING) 0.34f else 0.22f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Cyan.copy(alpha = glowAlpha * pulse),
                    Color(0xFF00A86B).copy(alpha = 0.13f),
                    Color.Transparent
                ),
                center = c,
                radius = radius * 1.75f
            ),
            radius = radius * 1.75f,
            center = c
        )

        rotate(rotation * 0.24f, c) {
            drawOval(
                color = Cyan.copy(alpha = 0.24f),
                topLeft = Offset(c.x - radius * 1.18f, c.y - radius * 0.40f),
                size = Size(radius * 2.36f, radius * 0.80f),
                style = Stroke(width = 1.2.dp.toPx())
            )
        }
        rotate(-rotation * 0.17f, c) {
            drawOval(
                color = Color(0xFF9CFFB5).copy(alpha = 0.30f),
                topLeft = Offset(c.x - radius * 1.08f, c.y - radius * 0.52f),
                size = Size(radius * 2.16f, radius * 1.04f),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        val angle = rotation * (Math.PI.toFloat() / 180f)
        for (latStep in -6..6) {
            val latitude = latStep * 0.235f
            val cosLatitude = cos(latitude)
            val sinLatitude = sin(latitude)
            for (lonStep in 0 until 28) {
                val longitude = lonStep * (2f * Math.PI.toFloat() / 28f) + angle
                val x3 = cosLatitude * sin(longitude)
                val z3 = cosLatitude * cos(longitude)
                val y3 = sinLatitude + z3 * tilt
                val depth = ((z3 + 1f) / 2f).coerceIn(0f, 1f)
                val perspective = 0.80f + depth * 0.20f
                val px = c.x + x3 * radius * perspective * pulse
                val py = c.y + y3 * radius * perspective * pulse
                val alpha = (0.16f + depth * 0.80f).coerceIn(0.12f, 0.96f)
                val dotSize = (0.9f + depth * 2.2f) *
                    if (mode == Mode.SPEAKING) 1.18f else 1f
                val dotColor = if ((latStep + lonStep) % 6 == 0) {
                    Color(0xFFB7FFC8)
                } else {
                    Cyan
                }
                drawCircle(
                    color = dotColor.copy(alpha = alpha),
                    radius = dotSize.dp.toPx(),
                    center = Offset(px, py)
                )
            }
        }

        drawCircle(
            color = Color.White.copy(alpha = if (mode == Mode.SPEAKING) 0.18f else 0.09f),
            radius = radius * 0.13f * pulse,
            center = c
        )
    }
}

@Composable
fun MainScreen(vm: JarvisViewModel, floatingOn: Boolean, onToggleFloating: () -> Unit) {
    val context = LocalContext.current
    val msgs by vm.messages.collectAsState()
    val mode by vm.mode.collectAsState()
    val err by vm.error.collectAsState()
    val fullScreen by vm.isFullScreen.collectAsState()
    val pending by vm.pending.collectAsState()
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1) }
    if (fullScreen) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            AvatarBox(mode)
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("J.A.R.V.I.S", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 23.sp)
                Text("ADVANCED OFFLINE ASSISTANT", color = Cyan.copy(alpha = 0.65f), fontSize = 10.sp)
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    when (mode) {
                        Mode.IDLE -> "آماده‌ام، فرمان بده"
                        Mode.LISTENING -> "در حال گوش دادن…"
                        Mode.THINKING -> "در حال پردازش…"
                        Mode.SPEAKING -> "در حال صحبت…"
                    },
                    color = Cyan, fontSize = 15.sp
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { vm.setFullScreen(false) }) {
                    Text("کوچک شو", color = Cyan)
                }
            }
        }
        return
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 70, stream)
            val base64Image = Base64.encodeToString(stream.toByteArray(), Base64.DEFAULT)
            vm.sendImage(base64Image)
        }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("J.A.R.V.I.S", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 20.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showSettings = true }) { Text("⚙ تنظیمات") }
            TextButton(onClick = { AppControl.shutdown?.invoke() }) { Text("⏻ خاموش", color = Color(0xFFFF8A80)) }
        }
        Box(
            Modifier.fillMaxWidth().height(280.dp).clickable { vm.toggleListening() },
            contentAlignment = Alignment.Center
        ) { AvatarBox(mode) }
        Text(
            if (err.isNotEmpty()) err else when (mode) {
                Mode.IDLE -> "برای صحبت روی تصویر لمس کن"
                Mode.LISTENING -> "در حال گوش دادن…"
                Mode.THINKING -> "در حال پردازش…"
                Mode.SPEAKING -> "در حال صحبت…"
            },
            color = if (err.isNotEmpty()) Color(0xFFFF8A80) else Cyan.copy(alpha = 0.8f),
            fontFamily = FontFamily.Monospace, fontSize = 13.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(8.dp)
        )
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 12.dp), state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) { items(msgs) { Bubble(it) } }
        
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text("به جارویس بگو…") }, singleLine = true
            )
            Button(onClick = { 
                val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                if (intent.resolveActivity(context.packageManager) != null) {
                    cameraLauncher.launch(null)
                } else {
                    vm.error.value = "دوربین در دسترس نیست"
                }
            }) { Text("📷") }
            
            Button(onClick = { vm.send(input); input = "" }) { Text("➤") }
            Button(onClick = { vm.toggleListening() }) { Text("🎤") }
        }
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { vm.cancelPending() },
            title = { Text(p.title) },
            text = { Text(if (p.kind == "sms") "«${p.body}»\nشماره: ${p.number}" else "شماره: ${p.number}") },
            confirmButton = { TextButton(onClick = { vm.confirmPending() }) { Text("تأیید") } },
            dismissButton = { TextButton(onClick = { vm.cancelPending() }) { Text("لغو") } }
        )
    }

    if (vm.askFaceName) {
        var faceName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vm.cancelSaveFace() },
            title = { Text("این شخص کیه؟") },
            text = {
                Column {
                    Text("اسم این شخص رو وارد کن تا به خاطر بسپارم.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = faceName,
                        onValueChange = { faceName = it },
                        placeholder = { Text("مثلاً: علی، مادرم، ...") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { if (faceName.isNotBlank()) vm.saveFace(faceName) }) {
                    Text("ذخیره")
                }
            },
            dismissButton = { TextButton(onClick = { vm.cancelSaveFace() }) { Text("انصراف") } }
        )
    }

    if (showSettings) SettingsDialog(vm, floatingOn, onToggleFloating) { showSettings = false }
}

@Composable
fun Bubble(m: Msg) {
    val me = m.role == "user"
    Box(Modifier.fillMaxWidth(), contentAlignment = if (me) Alignment.CenterStart else Alignment.CenterEnd) {
        val shape = RoundedCornerShape(14.dp)
        Box(
            Modifier.widthIn(max = 300.dp).clip(shape)
                .background(if (me) Panel else Color(0xFF06222B))
                .border(1.dp, if (me) Color(0xFF1B3A4A) else Cyan.copy(alpha = 0.6f), shape)
                .padding(10.dp)
        ) { Text(m.text, color = if (me) Soft else Cyan, fontSize = 15.sp) }
    }
}

@Composable
fun SettingsDialog(vm: JarvisViewModel, floatingOn: Boolean, onToggleFloating: () -> Unit, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf(vm.apiKey) }
    var model by remember { mutableStateOf(vm.model) }
    var lang by remember { mutableStateOf(vm.lang) }
    var voiceOn by remember { mutableStateOf(vm.voiceOn) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تنظیمات") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(key, { key = it }, label = { Text("API Key (OpenRouter)") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                OutlinedTextField(model, { model = it }, label = { Text("مدل") }, singleLine = true)
                OutlinedTextField(lang, { lang = it }, label = { Text("زبان (fa-IR / en-US)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("صدای جارویس"); Spacer(Modifier.weight(1f)); Switch(voiceOn, { voiceOn = it })
                }
                Divider()
                Text("مغز هوش مصنوعی آفلاین", color = Cyan)
                Text(vm.offlineBrain.title, color = Soft, fontSize = 13.sp)
                if (vm.offlineBrain.downloading) {
                    LinearProgressIndicator(
                        progress = vm.offlineBrain.progress / 100f,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("${vm.offlineBrain.progress}٪", color = Cyan, fontSize = 12.sp)
                }
                vm.offlineBrain.error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp) }
                Button(
                    onClick = { vm.downloadOfflineBrain() },
                    enabled = vm.offlineBrain.canDownload && !vm.offlineBrain.downloading && !vm.offlineBrain.ready,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (vm.offlineBrain.ready) "مغز آفلاین آماده است" else "دانلود و فعال‌سازی مغز آفلاین")
                }
                Text(
                    "مدل متناسب با RAM و فضای خالی گوشی به‌صورت خودکار انتخاب می‌شود؛ حجم دانلود ممکن است حدود ۰٫۶ تا ۲٫۶ گیگابایت باشد.",
                    color = Soft.copy(alpha = 0.65f),
                    fontSize = 11.sp
                )
                Button(onClick = onToggleFloating) { Text(if (floatingOn) "خاموش کردن دکمه شناور" else "روشن کردن دکمه شناور") }
                TextButton(onClick = { vm.clearMemory() }) { Text("پاک کردن حافظه مکالمات") }
            }
        },
        confirmButton = { TextButton(onClick = { vm.saveSettings(key, model, lang, voiceOn); onDismiss() }) { Text("ذخیره") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("بستن") } }
    )
}

@Composable
fun ArcReactor(mode: Mode, modifier: Modifier = Modifier) {
    val dur = when (mode) { Mode.IDLE -> 9000; Mode.LISTENING -> 3500; Mode.THINKING -> 1500; Mode.SPEAKING -> 2800 }
    val t = rememberInfiniteTransition(label = "reactor")
    val rot1 by t.animateFloat(0f, 360f, infiniteRepeatable(tween(dur, easing = LinearEasing)), label = "r1")
    val rot2 by t.animateFloat(0f, 360f, infiniteRepeatable(tween(dur * 2, easing = LinearEasing)), label = "r2")
    val pulse by t.animateFloat(
        0.88f, 1.12f,
        infiniteRepeatable(tween(if (mode == Mode.IDLE) 2200 else 700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "p"
    )
    Canvas(modifier) {
        val c = center
        val R = size.minDimension / 2
        drawCircle(
            Brush.radialGradient(listOf(Cyan.copy(alpha = 0.30f * pulse), Color.Transparent), center = c, radius = R),
            radius = R
        )
        drawCircle(Cyan.copy(alpha = 0.5f), radius = R * 0.95f, style = Stroke(2.dp.toPx()))
        for (i in 0 until 36) {
            rotate(i * 10f, c) {
                drawLine(Cyan.copy(alpha = 0.45f), Offset(c.x, c.y - R * 0.95f), Offset(c.x, c.y - R * 0.88f), 2.dp.toPx())
            }
        }
        rotate(rot1, c) {
            for (a in listOf(0f, 120f, 240f)) drawArc(
                Cyan, a, 80f, false,
                topLeft = Offset(c.x - R * 0.8f, c.y - R * 0.8f), size = Size(R * 1.6f, R * 1.6f),
                style = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        rotate(-rot2, c) {
            for (a in listOf(0f, 180f)) drawArc(
                Cyan.copy(alpha = 0.8f), a, 110f, false,
                topLeft = Offset(c.x - R * 0.6f, c.y - R * 0.6f), size = Size(R * 1.2f, R * 1.2f),
                style = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        drawCircle(Cyan, radius = R * 0.30f * pulse, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White.copy(alpha = 0.92f), radius = R * 0.14f * pulse)
    }
}
