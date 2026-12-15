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
import android.view.View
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

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) vm.startListening() else vm.showMicPermissionError()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppControl.shutdown = { shutdownAll() }
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        AppControl.requestMic = {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                vm.startListening()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        setContent { JarvisApp(vm, floating) { toggleFloating() } }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            permsDone = true
            startWake()
        } else {
            permLauncher.launch(perms.toTypedArray())
        }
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
            ContextCompat.startForegroundService(this, Intent(this, WakeService::class.java))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.hasExtra("jarvis_full_screen") == true) {
            val enabled = i.getBooleanExtra("jarvis_full_screen", false)
            vm.setFullScreen(enabled)
            applyImmersiveMode(enabled)
            i.removeExtra("jarvis_full_screen")
        }
        if (i?.getBooleanExtra("listen", false) == true) {
            i.removeExtra("listen")
            vm.startListening()
        }
    }

    private fun applyImmersiveMode(enabled: Boolean) {
        window.decorView.systemUiVisibility = if (enabled) {
            (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        } else {
            View.SYSTEM_UI_FLAG_VISIBLE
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
        if (permsDone) nextSetupStep()
    }

    override fun onPause() {
        if (!shuttingDown) WakeService.instance?.resume()
        super.onPause()
    }

    override fun onDestroy() {
        AppControl.shutdown = null
        AppControl.requestMic = null
        super.onDestroy()
    }
}
