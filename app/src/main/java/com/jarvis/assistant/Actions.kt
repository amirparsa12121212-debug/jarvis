package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.telephony.SmsManager

data class Contact(val name: String, val number: String)

class Actions(private val ctx: Context) {

    private fun norm(s: String) = s.lowercase().trim()
        .replace('ي', 'ی').replace('ك', 'ک').replace(" ", "").replace("‌", "")

    private fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun findContact(name: String): Contact? {
        if (!granted(Manifest.permission.READ_CONTACTS)) throw Exception("مجوز مخاطبین داده نشده")
        val variants = listOf(
            name.trim(),
            name.trim().replace('ی', 'ي').replace('ک', 'ك'),
            name.trim().replace('ي', 'ی').replace('ك', 'ک')
        ).distinct()
        val P = ContactsContract.CommonDataKinds.Phone
        for (v in variants) {
            ctx.contentResolver.query(
                P.CONTENT_URI, arrayOf(P.DISPLAY_NAME, P.NUMBER),
                "${P.DISPLAY_NAME} LIKE ?", arrayOf("%$v%"), null
            )?.use { c ->
                if (c.moveToFirst()) return Contact(c.getString(0), c.getString(1))
            }
        }
        return null
    }

    fun call(number: String): Pair<Boolean, String> {
        if (!granted(Manifest.permission.CALL_PHONE)) return false to "مجوز تماس داده نشده."
        val i = Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return true to "در حال تماس."
    }

    fun sms(number: String, body: String): Pair<Boolean, String> {
        if (!granted(Manifest.permission.SEND_SMS)) return false to "مجوز ارسال پیامک داده نشده."
        @Suppress("DEPRECATION")
        val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        sm.sendMultipartTextMessage(number, null, sm.divideMessage(body), null, null)
        return true to "پیام ارسال شد."
    }

    fun openApp(vararg names: String): Pair<Boolean, String> {
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        for (n in names.filter { it.isNotBlank() }) {
            val q = norm(n)
            val m = apps.firstOrNull { norm(it.loadLabel(pm).toString()).contains(q) }
                ?: apps.firstOrNull { val l = norm(it.loadLabel(pm).toString()); l.isNotEmpty() && q.contains(l) }
                ?: continue
            val li = pm.getLaunchIntentForPackage(m.activityInfo.packageName) ?: continue
            li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(li)
            return true to "${m.loadLabel(pm)} باز شد."
        }
        return false to "اپ «${names.firstOrNull() ?: ""}» پیدا نشد."
    }

    fun setAlarm(hour: Int, minute: Int, label: String): Pair<Boolean, String> {
        val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(i)
        return true to "آلارم ساعت %d:%02d تنظیم شد.".format(hour, minute)
    }

    fun setTimer(seconds: Int, label: String): Pair<Boolean, String> {
        val i = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(i)
        return true to "تایمر ${seconds / 60} دقیقه و ${seconds % 60} ثانیه تنظیم شد."
    }
}
