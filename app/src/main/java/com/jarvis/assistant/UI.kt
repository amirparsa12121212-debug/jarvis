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
    var requestMic: (() -> Unit)? = null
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
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ArcReactor(
            mode = mode,
            modifier = Modifier
                .size(248.dp)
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
    val micActive by vm.micActive.collectAsState()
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
                        Mode.LISTENING -> if (micActive) "میکروفون فعال است؛ صحبت کن…" else "در حال آماده‌سازی میکروفون…"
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

    Column(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF07151B), Bg, Color(0xFF020509)))
        )
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("J.A.R.V.I.S", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 22.sp)
                Text("PERSONAL AI ASSISTANT", color = Soft.copy(alpha = 0.48f), fontSize = 9.sp, letterSpacing = 2.sp)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showSettings = true }) { Text("تنظیمات", color = Cyan) }
            TextButton(onClick = { AppControl.shutdown?.invoke() }) { Text("خاموش", color = Color(0xFFFF8A80)) }
        }
        Box(
            Modifier.fillMaxWidth().height(310.dp).padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.radialGradient(
                        listOf(Color(0xFF103A35), Color(0xFF07151B), Color(0xFF03090D))
                    )
                )
                .clickable { vm.toggleListening() },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    color = Cyan.copy(alpha = 0.12f),
                    radius = size.minDimension * 0.43f,
                    style = Stroke(width = 1.dp.toPx())
                )
                drawCircle(
                    color = Cyan.copy(alpha = 0.07f),
                    radius = size.minDimension * 0.49f,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            AvatarBox(mode)
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF0A1B20),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (err.isNotEmpty()) Color(0xFF9B4242) else Cyan.copy(alpha = 0.22f))
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(
                    when {
                        err.isNotEmpty() -> Color(0xFFFF7777)
                        micActive -> Color(0xFF00E676)
                        mode == Mode.THINKING -> Color(0xFFFFC857)
                        mode == Mode.SPEAKING -> Color(0xFF40C4FF)
                        else -> Color(0xFF53636B)
                    }
                ))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (err.isNotEmpty()) err else when (mode) {
                        Mode.IDLE -> "آماده‌ام؛ برای شروع صحبت لمس کن"
                        Mode.LISTENING -> "در حال گوش دادن…"
                        Mode.THINKING -> "در حال پردازش درخواست…"
                        Mode.SPEAKING -> "در حال پاسخ‌گویی…"
                    },
                    color = if (err.isNotEmpty()) Color(0xFFFFA0A0) else Soft,
                    fontSize = 12.sp
                )
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp),
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (msgs.isEmpty()) {
                item {
                    Text(
                        "گفت‌وگوهای شما با جارویس اینجا نمایش داده می‌شوند.",
                        color = Soft.copy(alpha = 0.38f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp)
                    )
                }
            }
            items(msgs) { Bubble(it) }
        }

        Surface(color = Color(0xFF071116), tonalElevation = 8.dp) {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("پیامت را بنویس…", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp)
                )
                Button(
                    onClick = {
                        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                        if (intent.resolveActivity(context.packageManager) != null) cameraLauncher.launch(null)
                        else vm.error.value = "دوربین در دسترس نیست"
                    },
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 14.dp)
                ) { Text("عکس", fontSize = 12.sp) }
                Button(
                    onClick = { if (input.isNotBlank()) { vm.send(input); input = "" } },
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                ) { Text("ارسال", fontSize = 12.sp) }
                Button(
                    onClick = { vm.toggleListening() },
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 14.dp)
                ) { Text("صدا", fontSize = 12.sp) }
            }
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
    val modelFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.importVoskModel(uri)
    }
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
                Text("تشخیص گفتار فارسی آفلاین (Vosk)", color = Cyan)
                Text(vm.voskStatus, color = Soft, fontSize = 12.sp)
                Button(
                    onClick = { modelFolderPicker.launch(null) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("انتخاب پوشه مدل فارسی") }
                Text(
                    "پوشه vosk-model-small-fa-0.42 را انتخاب کن؛ همان پوشه‌ای که داخلش am، conf و graph قرار دارند. پس از وارد کردن، مدل داخل خود جارویس ذخیره می‌شود.",
                    color = Soft.copy(alpha = 0.65f),
                    fontSize = 11.sp
                )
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
