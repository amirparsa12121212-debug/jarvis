package com.jarvis.assistant

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import org.vosk.Model

object VoskModelStore {
    private const val MODEL_DIR = "vosk-model-fa"
    @Volatile private var cachedModel: Model? = null

    fun modelDirectory(context: Context): File = File(context.filesDir, MODEL_DIR)

    fun isInstalled(context: Context): Boolean {
        val dir = modelDirectory(context)
        return File(dir, "am").isDirectory &&
            File(dir, "conf").isDirectory &&
            File(dir, "graph").isDirectory
    }

    @Synchronized
    fun load(context: Context): Model {
        cachedModel?.let { return it }
        check(isInstalled(context)) { "مدل فارسی Vosk هنوز وارد نشده است." }
        return Model(modelDirectory(context).absolutePath).also { cachedModel = it }
    }

    fun importFolder(context: Context, uri: Uri) {
        val selected = DocumentFile.fromTreeUri(context, uri)
            ?: throw IllegalArgumentException("پوشه انتخاب‌شده قابل خواندن نیست.")
        val modelRoot = findModelRoot(selected, 2)
            ?: throw IllegalArgumentException("پوشه مدل معتبر نیست؛ باید پوشه‌های am، conf و graph داخل آن باشند.")
        val destination = modelDirectory(context)
        val staging = File(context.filesDir, "$MODEL_DIR-importing")
        staging.deleteRecursively()
        if (!staging.mkdirs()) throw IllegalStateException("ساخت پوشه داخلی مدل ناموفق بود.")
        copyTree(context, modelRoot, staging)
        if (!File(staging, "am").isDirectory ||
            !File(staging, "conf").isDirectory ||
            !File(staging, "graph").isDirectory
        ) {
            staging.deleteRecursively()
            throw IllegalArgumentException("فایل‌های مدل ناقص هستند.")
        }
        cachedModel?.let { runCatching { it.close() } }
        cachedModel = null
        destination.deleteRecursively()
        if (!staging.renameTo(destination)) {
            staging.copyRecursively(destination, overwrite = true)
            staging.deleteRecursively()
        }
    }

    private fun findModelRoot(folder: DocumentFile, depth: Int): DocumentFile? {
        val names = folder.listFiles().mapNotNull { it.name }.toSet()
        if (setOf("am", "conf", "graph").all { it in names }) return folder
        if (depth <= 0) return null
        return folder.listFiles().firstOrNull { it.isDirectory }?.let { child ->
            findModelRoot(child, depth - 1)
        } ?: folder.listFiles().asSequence().filter { it.isDirectory }
            .mapNotNull { findModelRoot(it, depth - 1) }.firstOrNull()
    }

    private fun copyTree(context: Context, source: DocumentFile, target: File) {
        source.listFiles().forEach { child ->
            val name = child.name ?: return@forEach
            val out = File(target, name)
            if (child.isDirectory) {
                if (!out.exists() && !out.mkdirs()) throw IllegalStateException("ساخت پوشه $name ناموفق بود.")
                copyTree(context, child, out)
            } else {
                context.contentResolver.openInputStream(child.uri)?.use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("خواندن فایل $name ناموفق بود.")
            }
        }
    }
}
