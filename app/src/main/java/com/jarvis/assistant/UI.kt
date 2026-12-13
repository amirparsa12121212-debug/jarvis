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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
    val transition = rememberInfiniteTransition(label = "jarvis_robot")
    val pulse by transition.animateFloat(
        initialValue = 0.97f,
        targetValue = if (mode == Mode.SPEAKING) 1.045f else 1.025f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (mode == Mode.IDLE) 2200 else 650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "robot_pulse"
    )
    val bob by transition.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (mode == Mode.IDLE) 3000 else 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "robot_bob"
    )
    val mouth by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (mode == Mode.SPEAKING) 135 else 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "robot_lips"
    )
    val imageId = if (mode == Mode.SPEAKING && mouth > 0.48f) {
        R.drawable.jarvis_face
    } else {
        R.drawable.jarvis_face_closed
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension * 0.39f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Cyan.copy(alpha = if (mode == Mode.SPEAKING) 0.28f else 0.18f),
                        Color(0xFF00A86B).copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    radius = radius * 1.8f
                ),
                radius = radius * 1.8f
            )
        }
        Image(
            painter = painterResource(imageId),
            contentDescription = "ربات جارویس",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize(0.82f)
                .graphicsLayer {
                    scaleX = pulse
                    scaleY = pulse
                    translationY = bob
                }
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
