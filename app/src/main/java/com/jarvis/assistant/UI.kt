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

val Cyan = Color(0xFF00E5FF)
val Bg = Color(0xFF02070D)
val Panel = Color(0xFF0A1822)
val Soft = Color(0xFFCFF8FF)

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
fun AvatarBox() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("J.A.R.V.I.S", color = Cyan, fontFamily = FontFamily.Monospace)
    }
}

@Composable
fun MainScreen(vm: JarvisViewModel, floatingOn: Boolean, onToggleFloating: () -> Unit) {
    val context = LocalContext.current
    val msgs by vm.messages.collectAsState()
    val mode by vm.mode.collectAsState()
    val err by vm.error.collectAsState()
    val pending by vm.pending.collectAsState()
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1) }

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
        ) { AvatarBox() }
        Text(
            if (err.isNotEmpty()) err else
