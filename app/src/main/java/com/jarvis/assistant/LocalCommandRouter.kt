package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import java.util.Locale

enum class LocalCommandAction {
    NONE, SHOW_AVATAR, HIDE_AVATAR, FULL_SCREEN, EXIT_FULL_SCREEN
}

data class LocalCommandResult(
    val response: String,
    val action: LocalCommandAction = LocalCommandAction.NONE
)

/**
 * Fast, deterministic commands that never call the network or an API.
 * Keep phrase matching narrow so ordinary app-navigation requests are not
 * mistaken for avatar visibility commands.
 */
class LocalCommandRouter(
    private val context: Context,
    private val memory: Memory = Memory(context),
    private val actions: Actions = Actions(context)
) {
    fun execute(rawText: String): LocalCommandResult? {
        var text = normalize(rawText)
        if (text.isBlank()) return null

        val wakePrefix = Regex("^(?:هی\\s+جارویس|جارویس)(?:\\s+|[،,:؛-]+)?")
        val hasWakePrefix = wakePrefix.containsMatchIn(text)
        if (hasWakePrefix) text = text.replaceFirst(wakePrefix, "").trim()
        if (hasWakePrefix && text.isBlank()) {
            return LocalCommandResult("بفرمایید، گوش می‌دهم.")
        }

        if (matches(text, "بزرگ شو", "تمام صفحه شو", "حالت تمام صفحه")) {
            openMainActivity(true)
            return LocalCommandResult("حالت تمام‌صفحه فعال شد.", LocalCommandAction.FULL_SCREEN)
        }

        if (matches(text, "کوچک شو", "حالت شناور", "از تمام صفحه خارج شو")) {
            openMainActivity(false)
            return LocalCommandResult("به حالت شناور برگشتم.", LocalCommandAction.EXIT_FULL_SCREEN)
        }

        if (matches(text, "بیا", "ظاهر شو")) {
            return LocalCommandResult("اینجام. آماده‌ام.", LocalCommandAction.SHOW_AVATAR)
        }

        if (matches(text, "مخفی شو", "ناپدید شو", "پنهان شو", "برو کنار")) {
            return LocalCommandResult("پنهان شدم. هر وقت خواستی صدایم کن.", LocalCommandAction.HIDE_AVATAR)
        }

        if (text.startsWith("برو تو ") || text.startsWith("برو به ")) {
            val appName = text.removePrefix("برو تو ").removePrefix("برو به ").trim()
            if (appName.isNotBlank()) {
                val result = actions.openApp(appName)
                return LocalCommandResult(result.second)
            }
        }

        val openMatch = Regex("^(?:برنامه )?(.+?)\\s*(?:رو|را)\\s*باز\\s*کن$").find(text)
        if (openMatch != null) {
            val appName = openMatch.groupValues[1].trim()
            if (appName.isNotBlank()) return LocalCommandResult(actions.openApp(appName).second)
        }

        if (text.contains("آلارم") || text.contains("زنگ بیدارباش") || text.contains("بیدارباش")) {
            val time = Regex("(\\d{1,2})\\s*[:٫.]\\s*(\\d{1,2})").find(text)
            if (time != null) {
                val hour = time.groupValues[1].toIntOrNull()
                val minute = time.groupValues[2].toIntOrNull()
                if (hour != null && minute != null && hour in 0..23 && minute in 0..59) {
                    val label = text.substringBefore(time.value).trim().ifBlank { "جارویس" }
                    return LocalCommandResult(actions.setAlarm(hour, minute, label).second)
                }
                return LocalCommandResult("زمان آلارم معتبر نیست. ساعت و دقیقه را دوباره بگو.")
            }
        }

        val notePrefix = listOf("یادداشت کن", "یادداشت بنویس", "یک یادداشت", "ثبت یادداشت")
            .firstOrNull { text.startsWith(it) }
        if (notePrefix != null) {
            val note = text.removePrefix(notePrefix).trim().trimStart(':', '،', ' ')
            if (note.isBlank()) return LocalCommandResult("متن یادداشت را هم بگو.")
            memory.addNote(note)
            return LocalCommandResult("یادداشتت ذخیره شد.")
        }

        if (text.contains("یادداشت هام") || text.contains("یادداشت های من") || text == "یادداشت ها") {
            val notes = memory.notes().takeLast(5)
            return LocalCommandResult(
                if (notes.isEmpty()) "هنوز یادداشتی ذخیره نکرده‌ای."
                else "آخرین یادداشت‌هایت: " + notes.joinToString("؛ ")
            )
        }

        val learnPrefix = listOf("یاد بگیر", "به خاطر بسپار", "این را ذخیره کن", "یادت باشد")
            .firstOrNull { text.startsWith(it) }
        if (learnPrefix != null) {
            val fact = text.removePrefix(learnPrefix).trim().trimStart(':', '،', ' ')
            if (fact.isBlank()) return LocalCommandResult("اطلاعاتی را که باید به خاطر بسپارم بگو.")
            memory.addFact(fact)
            return LocalCommandResult("این اطلاعات را در حافظه محلی ذخیره کردم.")
        }

        if (text.contains("چی یادت") || text.contains("چی می دونی") || text.contains("چه چیزهایی می دونی")) {
            val facts = memory.facts().takeLast(8)
            return LocalCommandResult(
                if (facts.isEmpty()) "هنوز اطلاعات آموزشی یا شخصی ذخیره‌شده‌ای ندارم."
                else "چیزهایی که در حافظه محلی دارم: " + facts.joinToString("؛ ")
            )
        }

        return null
    }

    private fun openMainActivity(fullScreen: Boolean) {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("jarvis_full_screen", fullScreen)
        context.startActivity(intent)
    }

    private fun matches(text: String, vararg phrases: String): Boolean =
        phrases.any { text == normalize(it) }

    private fun normalize(value: String): String {
        val digits = value.map { ch ->
            when (ch) {
                '۰' -> '0'; '۱' -> '1'; '۲' -> '2'; '۳' -> '3'; '۴' -> '4'
                '۵' -> '5'; '۶' -> '6'; '۷' -> '7'; '۸' -> '8'; '۹' -> '9'
                '٠' -> '0'; '١' -> '1'; '٢' -> '2'; '٣' -> '3'; '٤' -> '4'
                '٥' -> '5'; '٦' -> '6'; '٧' -> '7'; '٨' -> '8'; '٩' -> '9'
                else -> ch
            }
        }
        return digits.joinToString("").lowercase(Locale.ROOT)
            .replace('ي', 'ی')
            .replace('ك', 'ک')
            .replace(Regex("[\\u200c\\s]+"), " ")
            .trim()
    }
}
