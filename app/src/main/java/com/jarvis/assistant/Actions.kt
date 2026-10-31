package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.bluetooth.BluetoothAdapter
import android.net.wifi.WifiManager
import android.telephony.SmsManager
import android.app.Activity

class Actions(private val ctx: Context) {

    fun openApp(name: String, alt: String = ""): Pair<Boolean, String> {
        val pm = ctx.packageManager
        val packages = pm.getInstalledApplications(0)
        val target = packages.find {
            val label = pm.getApplicationLabel(it).toString().lowercase()
            label.contains(name.lowercase()) || (alt.isNotBlank() && label.contains(alt.lowercase()))
        }
        return if (target != null) {
            val intent = pm.getLaunchIntentForPackage(target.packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                true to "برنامه ${pm.getApplicationLabel(target)} باز شد."
            } else false to "برنامه پیدا شد ولی قابل باز شدن نیست."
        } else false to "برنامه‌ای با این اسم پیدا نکردم."
    }

    fun setAlarm(hour: Int, minute: Int, label: String = ""): Pair<Boolean, String> {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true to "آلارم برای ساعت $hour:$minute تنظیم شد."
        } catch (e: Exception) { false to "خطا در تنظیم آلارم." }
    }

    fun setTimer(seconds: Int, label: String = ""): Pair<Boolean, String> {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true to "تایمر $seconds ثانیه‌ای تنظیم شد."
        } catch (e: Exception) { false to "خطا در تنظیم تایمر." }
    }

    fun toggleWifi(enable: Boolean): Pair<Boolean, String> {
        return try {
            val wifiManager = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiManager.isWifiEnabled = enable
            true to if (enable) "وای‌فای روشن شد." else "وای‌فای خاموش شد."
        } catch (e: Exception) {
            false to "برای کنترل وای‌فای، باید تنظیمات رو دستی باز کنی."
        }
    }

    fun toggleBluetooth(enable: Boolean): Pair<Boolean, String> {
        return try {
            val bluetoothAdapter = BluetoothAdapter.getDefaultAdapter()
            if (bluetoothAdapter == null) return false to "بلوتوث در دسترس نیست."
            @Suppress("DEPRECATION")
            if (enable) bluetoothAdapter.enable() else bluetoothAdapter.disable()
            true to if (enable) "بلوتوث روشن شد." else "بلوتوث خاموش شد."
        } catch (e: Exception) {
            false to "برای کنترل بلوتوث، باید تنظیمات رو دستی باز کنی."
        }
    }

    fun setBrightness(level: Int): Pair<Boolean, String> {
        return try {
            val resolver = ctx.contentResolver
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, level)
            true to "روشنایی صفحه تغییر کرد."
        } catch (e: Exception) {
            false to "اجازه تغییر روشنایی داده نشده."
        }
    }

    fun findContact(name: String): Contact? {
        val resolver = ctx.contentResolver
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val cursor = resolver.query(uri, projection, null, null, null)
        cursor?.use {
            while (it.moveToNext()) {
                val displayName = it.getString(0)
                val number = it.getString(1)
                if (displayName.contains(name, ignoreCase = true)) {
                    return Contact(displayName, number)
                }
            }
        }
        return null
    }

    fun call(number: String): Pair<Boolean, String> {
        return try {
            val intent = Intent(Intent.ACTION_CALL).apply {
                data = Uri.parse("tel:$number")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true to "در حال تماس..."
        } catch (e: Exception) { false to "خطا در تماس." }
    }

    fun sms(number: String, text: String): Pair<Boolean, String> {
        return try {
            val smsManager = SmsManager.getDefault()
            smsManager.sendTextMessage(number, null, text, null, null)
            true to "پیامک ارسال شد."
        } catch (e: Exception) { false to "خطا در ارسال پیامک." }
    }
}

data class Contact(val name: String, val number: String)
