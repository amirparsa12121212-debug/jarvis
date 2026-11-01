package com.jarvis.assistant

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val vm: JarvisViewModel by viewModels()
    private var floating by mutableStateOf(FloatingService.running)
    private var permsDone = false
    private var shuttingDown = false
    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permsDone = true
            startWake()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppControl.shutdown = { shutdownAll() }
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        permLauncher.launch(perms.toTypedArray())
        setContent { JarvisApp(vm, floating) { toggleFloating() } }
        handleIntent(intent)
    }

    private fun shutdownAll() {
        shuttingDown = true
        AvatarState.speaking = false
        WakeService.instance?.pause()
        stopService(Intent(this, WakeService::class.java))
        stopService(Intent(this, FloatingService::class.java))
        floating = false
        finishAndRemoveTask()
    }

    private fun startWake() {
        if (shuttingDown) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            && WakeService.instance == null
        ) {
            // استفاده از startForegroundService برای اجرای دائمی
            ContextCompat.startForegroundService(this, Intent(this, WakeService::class.java))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra("listen", false) == true) {
            i.removeExtra("listen")
            vm.startListening()
        }
    }

    private fun toggleFloating() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val svc = Intent(this, FloatingService::class.java)
        if (floating) { stopService(svc); floating = false }
        else { ContextCompat.startForegroundService(this, svc); floating = true }
    }

    private fun nextSetupStep() {
        val sp = getSharedPreferences("jarvis_prefs", MODE_PRIVATE)
        var step = sp.getInt("setup_step", 0)
        while (step < 3) {
            val s = step
            step++
            sp.edit().putInt("setup_step", step).apply()
            val launched = when (s) {
                0 -> askBattery()
                1 -> askOverlay()
                else -> askAdmin()
            }
            if (launched) return
        }
    }

    private fun askBattery(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) return false
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        return true
    }

    private fun askOverlay(): Boolean {
        if (Settings.canDrawOverlays(this)) return false
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        return true
    }

    private fun askAdmin(): Boolean {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val cn = ComponentName(this, AdminReceiver::class.java)
        if (dpm.isAdminActive(cn)) return false
        startActivity(
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, cn)
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "برای دستور «جارویس خاموش شو»")
        )
        return true
    }

    override fun onResume() {
        super.onResume()
        floating = FloatingService.running
        // فقط وقتی اپ بازه، سرویس پس‌زمینه رو متوقف نکن
        if (permsDone) nextSetupStep()
    }

    // تغییر مهم: وقتی از اپ خارج میشی، سرویس متوقف نشه
    override fun onPause() {
        super.onPause()
    }

    override fun onDestroy() {
        AppControl.shutdown = null
        super.onDestroy()
    }
}
