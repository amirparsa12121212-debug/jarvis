package com.jarvis.assistant

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * One process-wide owner for the offline language model.
 * All Engine and Conversation operations run on one dedicated thread.
 */
object LocalBrain {
    data class Snapshot(
        val title: String = "مغز آفلاین هنوز بررسی نشده",
        val progress: Int = 0,
        val ready: Boolean = false,
        val downloading: Boolean = false,
        val canDownload: Boolean = false,
        val error: String? = null
    )

    private data class ModelSpec(
        val title: String,
        val fileName: String,
        val url: String,
        val expectedBytes: Long,
        val minimumBytes: Long,
        val minimumRamBytes: Long,
        val minimumAvailableRamBytes: Long
    )

    private val gemma = ModelSpec(
        title = "Gemma 4 E2B",
        fileName = "gemma-4-E2B-it.litertlm",
        url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        expectedBytes = 2_580_000_000L,
        minimumBytes = 2_300_000_000L,
        minimumRamBytes = 7_500_000_000L,
        minimumAvailableRamBytes = 2_300_000_000L
    )
    private val qwen = ModelSpec(
        title = "Qwen3 0.6B",
        fileName = "Qwen3-0.6B.litertlm",
        url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
        expectedBytes = 600_000_000L,
        minimumBytes = 500_000_000L,
        minimumRamBytes = 3_000_000_000L,
        minimumAvailableRamBytes = 850_000_000L
    )

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Jarvis-LocalBrain").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var current = Snapshot()
    @Volatile private var busy = false
    private var engine: Engine? = null
    private var conversation: Conversation? = null

    fun snapshot(): Snapshot = current

    fun prepare(context: Context, onState: (Snapshot) -> Unit = {}) {
        val app = context.applicationContext
        executor.execute {
            if (engine != null) {
                publish(current.copy(ready = true, downloading = false), onState)
                return@execute
            }
            if (busy) return@execute
            val choice = chooseModel(app)
            val spec = choice.first
            if (spec == null) {
                publish(Snapshot(title = choice.second ?: "این گوشی برای مدل آفلاین پشتیبانی‌شده حافظه کافی ندارد."), onState)
                return@execute
            }
            val modelFile = File(app.filesDir, spec.fileName)
            if (!modelFile.isFile || modelFile.length() < spec.minimumBytes) {
                publish(
                    Snapshot(
                        title = "مدل آماده دانلود: ${spec.title} (حدود ${formatSize(spec.expectedBytes)})",
                        canDownload = true
                    ), onState
                )
                return@execute
            }
            busy = true
            try {
                initialize(app, spec, modelFile, onState)
            } catch (e: OutOfMemoryError) {
                System.gc()
                publish(
                    Snapshot(
                        title = "RAM آزاد برای راه‌اندازی مدل کافی نیست",
                        canDownload = true,
                        error = "مدل سبک‌تر را می‌توان با تشخیص خودکار انتخاب کرد؛ برنامه را ببند و دوباره امتحان کن."
                    ), onState
                )
            } catch (e: Exception) {
                publish(
                    Snapshot(
                        title = "راه‌اندازی مغز آفلاین ناموفق بود",
                        canDownload = true,
                        error = e.message ?: "خطای ناشناخته"
                    ), onState
                )
            } finally {
                busy = false
            }
        }
    }

    fun downloadAndLoad(context: Context, onState: (Snapshot) -> Unit = {}) {
        val app = context.applicationContext
        executor.execute {
            if (engine != null) {
                publish(current.copy(ready = true, downloading = false), onState)
                return@execute
            }
            if (busy) return@execute
            busy = true
            try {
                val choice = chooseModel(app)
                val spec = choice.first
                if (spec == null) {
                    publish(Snapshot(title = choice.second ?: "حافظه کافی برای مدل آفلاین وجود ندارد."), onState)
                    return@execute
                }
                val modelFile = File(app.filesDir, spec.fileName)
                if (!modelFile.isFile || modelFile.length() < spec.minimumBytes) {
                    downloadModel(spec, modelFile, onState)
                }
                initialize(app, spec, modelFile, onState)
            } catch (e: OutOfMemoryError) {
                System.gc()
                publish(
                    current.copy(
                        title = "RAM آزاد برای اجرای مدل کافی نیست",
                        ready = false,
                        downloading = false,
                        canDownload = true,
                        error = "مدل روی این وضعیت حافظه اجرا نشد. برنامه را ببند و دوباره امتحان کن."
                    ), onState
                )
            } catch (e: Exception) {
                publish(
                    current.copy(
                        title = "آماده‌سازی مغز آفلاین ناموفق بود",
                        ready = false,
                        downloading = false,
                        canDownload = true,
                        error = e.message ?: "خطای ناشناخته"
                    ), onState
                )
            } finally {
                busy = false
            }
        }
    }

    fun send(
        text: String,
        memoryContext: String = "",
        onResult: (String?, String?) -> Unit
    ) {
        if (busy) {
            main.post { onResult(null, "مغز آفلاین هنوز در حال آماده‌سازی است.") }
            return
        }
        executor.execute {
            val activeConversation = conversation
            if (activeConversation == null) {
                main.post { onResult(null, "مدل آفلاین هنوز آماده نیست. از تنظیمات، دانلود مغز آفلاین را شروع کن.") }
                return@execute
            }
            try {
                val prompt = if (memoryContext.isBlank()) text else """
                    اطلاعات ذخیره‌شده‌ای که فقط برای پاسخ به این گفت‌وگو در اختیار داری:
                    $memoryContext

                    درخواست فعلی کاربر:
                    $text
                """.trimIndent()
                val answer = StringBuilder()
                runBlocking {
                    activeConversation.sendMessageAsync(prompt).collect { chunk ->
                        answer.append(chunk.toString())
                    }
                }
                val result = answer.toString().trim()
                main.post {
                    if (result.isBlank()) onResult(null, "مدل آفلاین پاسخی تولید نکرد.")
                    else onResult(result, null)
                }
            } catch (e: Exception) {
                main.post { onResult(null, e.message ?: "خطا در اجرای مدل آفلاین") }
            }
        }
    }

    private fun chooseModel(context: Context): Pair<ModelSpec?, String?> {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)
        val totalRam = memory.totalMem
        val freeStorage = StatFs(context.filesDir.absolutePath).availableBytes

        val gemmaFits = totalRam >= gemma.minimumRamBytes &&
            memory.availMem >= gemma.minimumAvailableRamBytes &&
            freeStorage >= gemma.expectedBytes + 450_000_000L
        if (gemmaFits) return gemma to null

        val qwenFits = totalRam >= qwen.minimumRamBytes &&
            memory.availMem >= qwen.minimumAvailableRamBytes &&
            freeStorage >= qwen.expectedBytes + 200_000_000L
        if (qwenFits) return qwen to null

        return null to "حافظه RAM یا فضای خالی گوشی برای مدل آفلاین کافی نیست. جارویس همچنان فرمان‌های محلی ساده را اجرا می‌کند."
    }

    private fun downloadModel(
        spec: ModelSpec,
        destination: File,
        onState: (Snapshot) -> Unit
    ) {
        val part = File(destination.parentFile, destination.name + ".part")
        val existing = if (part.exists()) part.length() else 0L
        val connection = (URL(spec.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
        }

        try {
            val response = connection.responseCode
            if (response != HttpURLConnection.HTTP_OK && response != HttpURLConnection.HTTP_PARTIAL) {
                throw IllegalStateException("سرور مدل پاسخ HTTP $response داد.")
            }
            val append = existing > 0L && response == HttpURLConnection.HTTP_PARTIAL
            val startBytes = if (append) existing else 0L
            val remaining = connection.contentLengthLong
            val total = if (remaining > 0L) startBytes + remaining else spec.expectedBytes
            val available = StatFs(part.parentFile!!.absolutePath).availableBytes
            if (total > 0L && available < (total - startBytes) + 150_000_000L) {
                throw IllegalStateException("فضای خالی کافی برای دانلود مدل وجود ندارد.")
            }

            publish(
                Snapshot(
                    title = "در حال دانلود ${spec.title}",
                    progress = ((startBytes * 100L) / total.coerceAtLeast(1L)).toInt(),
                    downloading = true,
                    canDownload = false
                ), onState
            )

            connection.inputStream.use { input ->
                FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var downloaded = startBytes
                    var lastPublished = downloaded
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        if (downloaded - lastPublished >= 4L * 1024L * 1024L) {
                            lastPublished = downloaded
                            val percent = ((downloaded * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                            publish(
                                Snapshot(
                                    title = "در حال دانلود ${spec.title}",
                                    progress = percent,
                                    downloading = true,
                                    canDownload = false
                                ), onState
                            )
                        }
                    }
                    output.fd.sync()
                }
            }

            if (part.length() < spec.minimumBytes) {
                throw IllegalStateException("فایل مدل ناقص دریافت شد؛ دوباره دانلود را بزن تا ادامه پیدا کند.")
            }
            if (destination.exists()) destination.delete()
            if (!part.renameTo(destination)) {
                throw IllegalStateException("ذخیره فایل مدل در حافظه گوشی انجام نشد.")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun initialize(
        context: Context,
        spec: ModelSpec,
        modelFile: File,
        onState: (Snapshot) -> Unit
    ) {
        publish(
            Snapshot(
                title = "در حال راه‌اندازی ${spec.title} روی گوشی",
                progress = 100,
                downloading = false
            ), onState
        )

        val instruction = """
            تو جارویس هستی؛ یک دستیار فارسی‌زبان دقیق، مودب، باهوش و خوش‌برخورد.
            پاسخ‌ها را طبیعی، روشن و متناسب با سؤال کاربر بده. بی‌دلیل ادعا نکن کاری را انجام داده‌ای.
            اگر درخواست نیازمند اینترنت یا دسترسی سیستمی است، محدودیت را صادقانه توضیح بده.
        """.trimIndent()

        var loaded: Engine? = null
        try {
            val gpuEngine = Engine(
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.GPU(),
                    cacheDir = context.cacheDir.absolutePath
                )
            )
            try {
                gpuEngine.initialize()
                loaded = gpuEngine
            } catch (_: Throwable) {
                // Some phones do not expose a compatible OpenCL runtime. Retry safely on CPU.
            }
        } catch (_: Throwable) {
            // Fall through to the CPU backend.
        }

        if (loaded == null) {
            val cpuEngine = Engine(
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.CPU(),
                    cacheDir = context.cacheDir.absolutePath
                )
            )
            cpuEngine.initialize()
            loaded = cpuEngine
        }

        val readyEngine = checkNotNull(loaded)
        val newConversation = readyEngine.createConversation(
            ConversationConfig(systemInstruction = Contents.of(instruction))
        )
        engine = readyEngine
        conversation = newConversation
        publish(
            Snapshot(
                title = "مغز آفلاین آماده است: ${spec.title}",
                progress = 100,
                ready = true,
                downloading = false,
                canDownload = false
            ), onState
        )
    }

    private fun publish(next: Snapshot, onState: (Snapshot) -> Unit) {
        current = next
        main.post { onState(next) }
    }

    private fun formatSize(bytes: Long): String =
        String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
}
