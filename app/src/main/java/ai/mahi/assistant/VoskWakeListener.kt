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
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private var model: Model? = null
    val status = MutableStateFlow("")
    private fun dir(c: Context) = File(c.filesDir, NAME)
    fun installed(c: Context) = File(dir(c), "am/final.mdl").exists()

    /** Blocking: call off the main thread. Throws if the download or load fails. */
    @Synchronized fun get(c: Context): Model {
        model?.let { return it }
        if (!installed(c)) download(c)
        return try { Model(dir(c).absolutePath).also { model = it; status.value = "Ready" } }
        catch (e: Exception) { dir(c).deleteRecursively(); throw e }   // damaged: fetch again next time
    }

    private fun download(c: Context) {
        val tmp = File(c.filesDir, "vosk-tmp").apply { deleteRecursively(); mkdirs() }
        try {
            status.value = "Downloading voice model"
            val req = Request.Builder().url("https://alphacephei.com/vosk/models/$NAME.zip").build()
            http.newCall(req).execute().use { r ->
                check(r.isSuccessful) { "HTTP ${r.code}" }
                ZipInputStream(r.body!!.byteStream().buffered()).use { z ->
                    var files = 0
                    while (true) {
                        val e = z.nextEntry ?: break
                        val f = File(tmp, e.name)
                        check(f.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) { "Bad zip" }
                        if (e.isDirectory) f.mkdirs() else {
                            f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) }
                            status.value = "Downloading voice model (${++files} files)"
                        }
                    }
                }
            }
            dir(c).deleteRecursively()
            check(File(tmp, NAME).renameTo(dir(c)) && installed(c)) { "Incomplete model" }
        } catch (e: Exception) { status.value = "Download failed: ${e.message}"; throw e }
        finally { tmp.deleteRecursively() }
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

    private fun info(t: String) = main.post { if (run) onInfo?.invoke("Sleeping: $t") }

    override fun start() {
        if (run) return
        run = true
        worker = thread(name = "yasmin-vosk", isDaemon = true) {
            var model: Model? = null
            var backoffMs = 15_000L
            while (run && model == null) {
                if (!WakeModel.installed(ctx)) info("downloading voice model, please wait")
                model = try { WakeModel.get(ctx) } catch (e: Throwable) {
                    info("voice model unavailable, tap Mic or wait")
                    pause(backoffMs)
                    backoffMs = (backoffMs * 2L).coerceAtMost(60_000L)
                    null
                }
            }
            if (run && model != null) try { listen(model) }
            catch (e: Throwable) { main.post { if (run) onProblem("Listener failed: ${e.message}", true) } }
        }
    }

    private fun pause(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord? {
        val size = maxOf(AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 6400) * 2
        for (i in 0 until 10) {
            if (!run) return null
            var r: AudioRecord? = null
            var ok = false
            try {
                r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                if (r.state == AudioRecord.STATE_INITIALIZED) {
                    r.startRecording()
                    if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) { ok = true; return r }
                }
            } catch (_: Exception) {} finally {
                if (!ok) try { r?.release() } catch (_: Exception) {}
            }
            pause(400)
        }
        return null
    }

    private fun listen(model: Model) {
        val asciiWake = WakeCommandParser.wakePhrases.filter { p -> p.all { it.code < 128 } }
        val grammar = org.json.JSONArray(asciiWake + "[unk]").toString()
        val vosk = Recognizer(model, 16000f, grammar)
        var r: AudioRecord? = null
        try {
            r = open()
            if (r == null) { main.post { if (run) onProblem("Microphone permission is missing or the microphone is busy.", true) }; return }
            rec = r
            info("say \"Hey Mahi\"")
            val buf = ByteArray(1600)   // 50 ms
            var errors = 0
            while (run) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) { if (++errors > 20) error("Microphone stopped"); pause(50); continue }
                errors = 0
                val final = vosk.acceptWaveForm(buf, n)
                val text = try { JSONObject(if (final) vosk.result else vosk.partialResult).optString(if (final) "text" else "partial") } catch (_: Exception) { continue }
                if (WakeCommandParser.heardWake(text)) {
                    main.post { if (run) onResult(listOf("hey pari"), null) }
                    vosk.reset()
                }
            }
        } finally {
            rec = null
            try { r?.release() } catch (_: Exception) {}
            vosk.close()
        }
    }

    override fun stop() {
        run = false
        try { rec?.stop() } catch (_: Exception) {}
        worker?.interrupt()
        if (Looper.myLooper() != Looper.getMainLooper()) try { worker?.join(700) } catch (_: Exception) {}
        worker = null
    }
}
