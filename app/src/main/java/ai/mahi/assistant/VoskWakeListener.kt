package ai.mahi.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

interface WakeSource { fun start(); fun stop() }

/** Offline Vosk model: downloaded once (about 36 MB), loaded once. */
object WakeModel {
    private const val NAME = "vosk-model-small-en-in-0.4"
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(180, java.util.concurrent.TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    private var model: Model? = null
    val status = MutableStateFlow("")
    private fun dir(c: Context) = File(c.filesDir, NAME)
    fun installed(c: Context) = File(dir(c), "am/final.mdl").exists()

    /** Blocking: call off the main thread. Throws if the download or load fails. */
    @Synchronized fun get(c: Context, onProgress: ((String) -> Unit)? = null): Model {
        model?.let { return it }
        if (!installed(c)) download(c, onProgress)
        onProgress?.invoke("loading wake model…")
        return try { Model(dir(c).absolutePath).also { model = it; status.value = "Ready" } }
        catch (e: Throwable) {
            // Only delete the folder if it looks corrupt (not a native JNA/library issue)
            if (e !is UnsatisfiedLinkError && e !is NoClassDefFoundError) dir(c).deleteRecursively()
            throw e
        }
    }

    private fun download(c: Context, onProgress: ((String) -> Unit)? = null) {
        val tmp = File(c.filesDir, "vosk-tmp").apply { deleteRecursively(); mkdirs() }
        try {
            status.value = "Downloading voice model"
            onProgress?.invoke("downloading wake model…")
            val req = Request.Builder().url("https://alphacephei.com/vosk/models/$NAME.zip").build()
            http.newCall(req).execute().use { r ->
                check(r.isSuccessful) { "HTTP ${r.code}" }
                val body = r.body ?: error("Empty download body")
                val total = body.contentLength().coerceAtLeast(37_500_000L)
                var readBytes = 0L
                var lastPct = -1
                val counting = object : java.io.FilterInputStream(body.byteStream().buffered(65536)) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        val n = super.read(b, off, len)
                        if (n > 0) {
                            readBytes += n
                            val pct = ((readBytes * 100L) / total).toInt().coerceIn(0, 99)
                            if (pct != lastPct && (pct % 5 == 0 || pct > lastPct + 3)) {
                                lastPct = pct
                                val msg = "Downloading voice model ($pct%)"
                                status.value = msg
                                onProgress?.invoke("downloading wake model ($pct%)")
                            }
                        }
                        return n
                    }
                }
                ZipInputStream(counting).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        val f = File(tmp, e.name)
                        check(f.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) { "Bad zip" }
                        if (e.isDirectory) f.mkdirs() else {
                            f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) }
                        }
                    }
                }
            }
            dir(c).deleteRecursively()
            check(File(tmp, NAME).renameTo(dir(c)) && installed(c)) { "Incomplete model" }
            status.value = "Ready"
        } catch (e: Exception) {
            status.value = "Download failed: ${e.message}"
            onProgress?.invoke("wake model failed (${e.message?.take(40) ?: "network"})")
            throw e
        } finally { tmp.deleteRecursively() }
    }
}

/** The only microphone user while asleep. Fully on-device; fires on the first partial result. Single use. */
class VoskWakeListener(
    private val ctx: Context,
    private val onResult: (List<String>, FloatArray?) -> Unit,
    private val onProblem: (String, Boolean) -> Unit
) : WakeSource {
    var onInfo: ((String) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var run = false
    @Volatile private var rec: AudioRecord? = null
    private var worker: Thread? = null

    private fun info(t: String) = main.post { if (run) onInfo?.invoke("Sleeping • $t") }

    private fun rms(b: ByteArray, n: Int): Float {
        var s = 0.0
        var i = 0
        val cnt = n / 2
        if (cnt == 0) return 0f
        while (i + 1 < n) {
            val v = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xFF)).toShort().toInt() / 32768.0
            s += v * v
            i += 2
        }
        return kotlin.math.min(1f, (kotlin.math.sqrt(s / cnt) * 4.5).toFloat())
    }

    override fun start() {
        if (run) return
        run = true
        AppState.wakeHeard.value = ""
        worker = thread(name = "yasmin-vosk", isDaemon = true) {
            var model: Model? = null
            var backoffMs = 15_000L
            while (run && model == null) {
                model = try {
                    WakeModel.get(ctx) { msg -> info(msg) }
                } catch (e: Throwable) {
                    val reason = (e.message ?: e.javaClass.simpleName).take(50)
                    info("wake unavailable ($reason)")
                    AppState.wakeHeard.value = "Wake error: $reason"
                    pause(backoffMs)
                    backoffMs = (backoffMs * 2L).coerceAtMost(60_000L)
                    null
                }
            }
            if (run && model != null) try { listen(model) }
            catch (e: Throwable) {
                val reason = (e.message ?: e.javaClass.simpleName).take(60)
                AppState.wakeHeard.value = "Wake listener error: $reason"
                main.post { if (run) onProblem("Listener failed: $reason", false) }
            }
        }
    }

    private fun pause(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }

    @SuppressLint("MissingPermission")
    private fun open(sourceIndex: Int = 0): AudioRecord? {
        val size = maxOf(AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 6400) * 2
        // Cycle MIC -> DEFAULT -> VOICE_RECOGNITION so OEM ROMs that mute one source still capture full voice
        val sources = intArrayOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.DEFAULT, MediaRecorder.AudioSource.VOICE_RECOGNITION)
        for (i in 0 until 12) {
            if (!run) return null
            val src = sources[(sourceIndex + i) % sources.size]
            var r: AudioRecord? = null
            var ok = false
            try {
                r = AudioRecord(src, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                if (r.state == AudioRecord.STATE_INITIALIZED) {
                    r.startRecording()
                    if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) { ok = true; return r }
                }
            } catch (_: Exception) {} finally {
                if (!ok) try { r?.release() } catch (_: Exception) {}
            }
            pause(250)
        }
        return null
    }

    private fun listen(model: Model) {
        // Free-speech mode avoids dropping out-of-vocabulary words like "mahi" / "pari" as [unk].
        val vosk = Recognizer(model, 16000f)
        try { vosk.setPartialWords(false) } catch (_: Throwable) {}
        var srcAttempt = 0
        while (run) {
            var r: AudioRecord? = null
            try {
                r = open(srcAttempt)
                if (r == null) {
                    AppState.wakeHeard.value = "Mic busy or permission missing"
                    info("mic busy — retrying…")
                    pause(1000)
                    srcAttempt++
                    continue
                }
                rec = r
                info("say \"Hey Mahi\"")
                val buf = ByteArray(1280)   // 40 ms chunks for instant partial wake detection
                var errors = 0
                var silentReads = 0
                var lastWakeAt = 0L
                var lastHeardShown = ""
                while (run) {
                    val n = r.read(buf, 0, buf.size)
                    if (n <= 0) {
                        if (++errors > 25) break
                        pause(30)
                        continue
                    }
                    errors = 0
                    val lv = rms(buf, n)
                    AppState.level.value = lv
                    if (lv < 0.0001f) {
                        if (++silentReads > 125) { // ~5 seconds of literally pure zero samples -> switch audio source
                            srcAttempt++
                            break
                        }
                    } else silentReads = 0

                    val final = vosk.acceptWaveForm(buf, n)
                    val text = try {
                        JSONObject(if (final) vosk.result else vosk.partialResult).optString(if (final) "text" else "partial").trim()
                    } catch (_: Exception) { continue }
                    if (text.isNotEmpty() && text != lastHeardShown) {
                        lastHeardShown = text
                        AppState.wakeHeard.value = "Heard: \"$text\""
                    }
                    if (text.isNotEmpty() && WakeCommandParser.heardWakeLive(text)) {
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - lastWakeAt > 1200L) {
                            lastWakeAt = now
                            AppState.wakeHeard.value = ""
                            vosk.reset()
                            main.post { if (run) onResult(listOf("hey mahi"), null) }
                            return
                        }
                    }
                }
            } finally {
                rec = null
                try { r?.release() } catch (_: Exception) {}
                AppState.level.value = 0f
            }
            if (run) pause(250)
        }
        try { vosk.close() } catch (_: Throwable) {}
    }

    override fun stop() {
        run = false
        AppState.level.value = 0f
        AppState.wakeHeard.value = ""
        try { rec?.stop() } catch (_: Exception) {}
        worker?.interrupt()
        if (Looper.myLooper() != Looper.getMainLooper()) try { worker?.join(700) } catch (_: Exception) {}
        worker = null
    }
}
