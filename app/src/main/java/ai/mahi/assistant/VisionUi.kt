package ai.mahi.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.Executors

/*
 * v2.36: "Camera Vision" and "Chat" pages.
 * v2.41: Camera Vision is now LIVE: CameraX Preview + ImageAnalysis (no ImageCapture), frames go to the running Gemini Live session about once
 * per second while Live Vision is ON (see LiveVision.kt). The Chat page below is unchanged.
 */

private val uiHandler = Handler(Looper.getMainLooper())

private fun cleanForSpeech(s: String): String =
    s.replace(Regex("[*#`_>]+"), " ").replace(Regex("(?m)^\\s*-\\s+"), "").replace(Regex("\\s+"), " ").trim()

@Composable
private fun VCard(content: @Composable () -> Unit) {
    GlassCard(Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } }
}

/** One camera frame (runs on the analysis thread). Frames of an old binding are dropped; work is done only when a frame is due. */
private fun processFrame(image: ImageProxy, gen: Int, back: Boolean) {
    try {
        if (!LiveVision.isCurrent(gen)) return
        val now = SystemClock.uptimeMillis()
        LiveVision.markActive(gen, back)     // the first frame of THIS binding is what makes the camera "ready"
        val wantLive = LiveVision.streaming.value && LiveVision.due(now, LiveVision.lastAttemptAt, LiveVision.intervalMs)
        val still = LiveVision.takeStill()
        if (!wantLive && still == null) return
        val raw = image.toBitmap()
        val bmp = VisionAi.rotate(raw, image.imageInfo.rotationDegrees)
        if (bmp !== raw) raw.recycle()
        if (still != null) {
            val stillBmp = if (wantLive) bmp.copy(bmp.config ?: Bitmap.Config.ARGB_8888, false) else bmp
            still(stillBmp)
        }
        if (wantLive) {
            LiveVision.lastAttemptAt = now
            val jpg = VisionAi.toJpeg(bmp, LiveVision.FRAME_MAX_SIDE, LiveVision.FRAME_QUALITY)
            // re-check right before sending: a lens switch or "end" may have happened while the picture was being encoded
            if (LiveVision.isCurrent(gen) && LiveVision.streaming.value) LiveVision.deliverFrame(jpg)
        }
    } catch (_: Throwable) {
    } finally { image.close() }
}

// =================================================================================================== Camera Vision

@Composable
fun VisionPage(onStartAssistant: () -> Unit = {}, onStopAssistant: () -> Unit = {}, onClose: () -> Unit = {}) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasPerm by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val askPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasPerm = ok
        if (!ok) {
            VisionBridge.request.value?.let { VisionBridge.deliver(it.id, "The camera permission is not allowed. Ask him to allow the camera for Mahi in the phone settings.", false) }
            LiveVision.stopStreaming()
        }
    }
    val scanReq by VisionBridge.request.collectAsState()
    val stopSig by VisionBridge.stopSignal.collectAsState()
    val stopAtEntry = remember { VisionBridge.stopSignal.value }

    val running by AppState.running.collectAsState()
    val online by AppState.online.collectAsState()
    val muted by AppState.muted.collectAsState()
    val modeNow by AppState.mode.collectAsState()
    val assistantStatus by AppState.status.collectAsState()
    val cam by LiveVision.cam.collectAsState()
    val camMsg by LiveVision.camMessage.collectAsState()
    val camBack by LiveVision.facingBack.collectAsState()
    val frames by LiveVision.framesSent.collectAsState()
    val streaming by LiveVision.streaming.collectAsState()

    var lensBack by remember { mutableStateOf(true) }
    var retry by remember { mutableStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var startedByVision by remember { mutableStateOf(false) }
    var intervalMs by remember { mutableStateOf(LiveVision.loadInterval(ctx)) }
    var auto by remember { mutableStateOf(false) }
    var speakOn by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Bitmap?>(null) }

    // COMPATIBLE (TextureView) draws correctly inside the scrolling column with rounded corners; the default SurfaceView mode can glitch there
    val previewView = remember { PreviewView(ctx).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val analysis = remember {
        ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val stillTimeoutRef = remember { arrayOfNulls<Runnable>(1) }

    LaunchedEffect(intervalMs) { LiveVision.intervalMs = intervalMs }
    LaunchedEffect(streaming) { previewView.keepScreenOn = streaming }   // the screen must stay on while the camera is looking

    // ---- text to speech (only for the one-shot buttons; while the live voice is connected Gemini speaks, so this stays silent: no double speech, no echo)
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember { TextToSpeech(ctx) { st -> ttsReady = (st == TextToSpeech.SUCCESS) } }
    DisposableEffect(Unit) { onDispose { try { tts.stop(); tts.shutdown() } catch (_: Throwable) {} } }
    fun speak(text: String) {
        if (!ttsReady) return
        val loc = when (BrainLanguage.detect(text).reply) {
            ReplyLanguage.BENGALI -> Locale("bn", "IN")
            ReplyLanguage.HINDI -> Locale("hi", "IN")
            else -> Locale("en", "IN")
        }
        try {
            if (tts.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) tts.language = loc
            tts.speak(cleanForSpeech(text), TextToSpeech.QUEUE_FLUSH, null, "vision")
        } catch (_: Throwable) {}
    }

    // ---- leaving the page in ANY way (back button, menu, end): no more frames, camera released, executor stopped
    DisposableEffect(Unit) {
        onDispose {
            stillTimeoutRef[0]?.let { uiHandler.removeCallbacks(it); stillTimeoutRef[0] = null }
            LiveVision.release()
            try { analysis.clearAnalyzer() } catch (_: Throwable) {}
            try { val f = ProcessCameraProvider.getInstance(ctx); if (f.isDone) f.get().unbindAll() } catch (_: Throwable) {}
            try { analysisExecutor.shutdown() } catch (_: Throwable) {}
        }
    }

    // ---- app goes to the background: Android closes the camera by itself, so frames stop; the model is told once
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_STOP) {
                paused = true
                if (LiveVision.streaming.value) LiveVision.notice(LiveVision.NOTICE_PAUSED)
            } else if (ev == Lifecycle.Event.ON_START && paused) {
                paused = false
                if (LiveVision.streaming.value) LiveVision.notice(LiveVision.NOTICE_RESUMED)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // ---- camera binding. Every (re)bind gets a new generation; the camera is "ready" only when a real frame of THIS binding arrives
    DisposableEffect(hasPerm, lensBack, retry) {
        if (!hasPerm) {
            LiveVision.release()
            return@DisposableEffect onDispose { }
        }
        val back = lensBack
        val gen = LiveVision.newGeneration()
        val future = ProcessCameraProvider.getInstance(ctx)
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            try {
                val provider = future.get()
                val selector = if (back) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                if (!provider.hasCamera(selector)) {
                    LiveVision.fail(gen, if (back) "This phone has no back camera." else "This phone has no front camera.")
                    return@addListener
                }
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                analysis.clearAnalyzer()
                analysis.setAnalyzer(analysisExecutor) { image -> processFrame(image, gen, back) }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            } catch (e: Throwable) {
                LiveVision.fail(gen, "Camera error: " + (e.message ?: "could not start the camera"))
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            disposed = true
            LiveVision.invalidate()          // frames of this binding are stale from now on
            try { analysis.clearAnalyzer() } catch (_: Throwable) {}
            try { if (future.isDone) future.get().unbindAll() } catch (_: Throwable) {}
        }
    }

    // ---- watchdog: bound but no frame for 7 s (camera used by another app, hardware problem)
    LaunchedEffect(cam, lensBack, retry, hasPerm) {
        if (hasPerm && cam == LiveVision.Cam.STARTING) {
            delay(7000)
            LiveVision.failStuck("The camera is not delivering pictures. Another app may be using it. Close that app and press RETRY.")
        }
    }

    fun endLive(closePage: Boolean) {
        val was = LiveVision.streaming.value
        LiveVision.stopStreaming()
        if (was) LiveVision.notice(LiveVision.NOTICE_OFF)
        VisionBridge.request.value?.let { VisionBridge.deliver(it.id, "The camera session was ended.", false) }
        if (startedByVision && AppState.running.value) { onStopAssistant(); startedByVision = false }
        if (closePage) onClose()
    }

    fun startLive() {
        if (!hasPerm) { askPerm.launch(Manifest.permission.CAMERA); return }
        if (Prefs.get(ctx, Prefs.KEY, "").isBlank()) { Toast.makeText(ctx, "Paste your API key first (menu > API Key)", Toast.LENGTH_LONG).show(); return }
        if (cam == LiveVision.Cam.ERROR) retry++
        if (!AppState.running.value) { startedByVision = true; onStartAssistant() }
        LiveVision.startStreaming(announce = true)
    }

    fun switchLens() {
        lensBack = !lensBack
        if (LiveVision.streaming.value) LiveVision.notice(LiveVision.cameraNote(lensBack))
    }

    fun analyze(bmp: Bitmap, prompt: String) {
        busy = true
        Thread {
            try {
                val jpg = VisionAi.toJpeg(bmp)
                val ans = VisionAi.ask(ctx, listOf(VisionAi.Turn(true, prompt, jpg)))
                uiHandler.post { result = ans; if (speakOn && !AppState.online.value) speak(ans) }
            } catch (e: Exception) {
                uiHandler.post { result = "Error: " + (e.message ?: "something went wrong") }
            } finally { uiHandler.post { busy = false } }
        }.start()
    }

    /** One picture for the written answer on this page (the live stream is not needed for it). */
    fun lookNow() {
        if (busy) return
        if (!hasPerm) { askPerm.launch(Manifest.permission.CAMERA); return }
        if (cam != LiveVision.Cam.ACTIVE) { result = "The camera is not ready yet."; return }
        busy = true
        stillTimeoutRef[0]?.let { uiHandler.removeCallbacks(it) }
        val timeoutRun = Runnable { stillTimeoutRef[0] = null; if (LiveVision.cancelStill()) { busy = false; result = "No camera picture arrived. Try again." } }
        stillTimeoutRef[0] = timeoutRun
        LiveVision.requestStill { bmp -> uiHandler.post { stillTimeoutRef[0]?.let { uiHandler.removeCallbacks(it); stillTimeoutRef[0] = null }; busy = false; picked = null; analyze(bmp, VisionAi.PROMPT_LIVE) } }
        uiHandler.postDelayed(timeoutRun, 4000)
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            busy = true
            Thread {
                val bmp = VisionAi.loadUri(ctx, uri)
                uiHandler.post {
                    if (bmp == null) { busy = false; Toast.makeText(ctx, "Could not open that picture", Toast.LENGTH_SHORT).show() }
                    else { busy = false; picked = bmp; analyze(bmp, VisionAi.PROMPT_REPORT) }
                }
            }.start()
        }
    }

    // ---- the voice assistant asked for the camera ("Yasmin, camera kholo"): Live Vision starts, the tool is answered after the FIRST live frame
    LaunchedEffect(scanReq?.id, hasPerm) {
        val r = scanReq ?: return@LaunchedEffect
        if (!hasPerm) { askPerm.launch(Manifest.permission.CAMERA); return@LaunchedEffect }
        val wantBack = !r.front
        lensBack = wantBack
        LiveVision.startStreaming(announce = false)    // the tool result already tells the model which camera it is
        var waited = 0
        while (waited < 15000) {
            if (LiveVision.cam.value == LiveVision.Cam.ERROR) {
                LiveVision.stopStreaming()
                VisionBridge.deliver(r.id, LiveVision.camMessage.value.ifBlank { "The camera could not start." }, false)
                return@LaunchedEffect
            }
            if (LiveVision.cam.value == LiveVision.Cam.ACTIVE && LiveVision.facingBack.value == wantBack && LiveVision.framesSent.value > 0) {
                VisionBridge.deliverReady(r.id, wantBack)
                return@LaunchedEffect
            }
            delay(100); waited += 100
        }
        LiveVision.stopStreaming()
        VisionBridge.deliver(r.id, "No picture reached the live voice session in time. The voice connection may be offline or asleep.", false)
    }

    // ---- "camera band karo" by voice
    LaunchedEffect(stopSig) { if (stopSig != stopAtEntry) endLive(true) }

    // ---- automatic one-shot mode (kept from v2.36; switched off while the live stream is on)
    LaunchedEffect(auto, hasPerm) {
        while (auto && hasPerm) {
            if (!busy && !LiveVision.streaming.value) lookNow()
            delay(8000)
        }
    }

    // ---- truthful status lines
    val camLine = when {
        !hasPerm -> "Camera: permission needed"
        paused -> "Camera: paused (app in the background)"
        cam == LiveVision.Cam.STARTING -> "Camera: starting..."
        cam == LiveVision.Cam.ACTIVE -> "Camera: active (" + (if (camBack) "back" else "front") + ")"
        cam == LiveVision.Cam.ERROR -> "Camera: " + camMsg
        else -> "Camera: off"
    }
    val voiceLine = when {
        !running -> "Voice: assistant is off"
        modeNow == AssistantMode.SLEEP -> "Voice: sleeping (nothing is sent)"
        !online -> "Voice: connecting..."
        muted -> "Voice: connected, microphone muted"
        else -> "Voice: connected - " + assistantStatus
    }
    val sendLine = when {
        !streaming -> "Live vision: OFF (no pictures are sent)"
        frames == 0 -> "Live vision: ON, waiting for the first picture"
        else -> "Live vision: ON - " + frames + " pictures sent, 1 every " + (intervalMs / 1000L) + " s"
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(2.dp))

        Box(Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(22.dp)).background(YasminUi.Card), contentAlignment = Alignment.Center) {
            if (hasPerm) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(20.dp)) {
                    Text("Camera permission is needed to see.", color = YasminUi.Muted, fontSize = 14.sp)
                    MChip("ALLOW CAMERA") { askPerm.launch(Manifest.permission.CAMERA) }
                }
            }
        }

        VCard {
            if (streaming) Text("CAMERA ON" + (if (running && online && !muted && modeNow != AssistantMode.SLEEP) "  -  MICROPHONE ON" else ""), fontSize = 13.sp, color = YasminUi.Red)
            Text(camLine, fontSize = 13.sp, color = YasminUi.Text)
            Text(voiceLine, fontSize = 13.sp, color = YasminUi.Text)
            Text(sendLine, fontSize = 13.sp, color = if (streaming) YasminUi.Green else YasminUi.Muted)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MChip(if (streaming) "LIVE VISION: ON" else if (cam == LiveVision.Cam.ERROR) "RETRY" else "START LIVE VISION", if (streaming) YasminUi.Green else YasminUi.Cyan, enabled = !streaming) { startLive() }
            MChip("END CAMERA", YasminUi.Red) { endLive(true) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MChip(if (lensBack) "FRONT CAMERA" else "BACK CAMERA") { switchLens() }
            MChip("PICTURES: 1 / " + (intervalMs / 1000L) + " s") {
                intervalMs = when (intervalMs) { 1000L -> 2000L; 2000L -> 3000L; 3000L -> 5000L; else -> 1000L }
                LiveVision.saveInterval(ctx, intervalMs)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MChip(if (busy) "LOOKING..." else "WHAT DO YOU SEE?", enabled = !busy) { lookNow() }
            MChip("PICK IMAGE", enabled = !busy) { pickImage.launch("image/*") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MChip(if (auto) "AUTO: ON" else "AUTO: OFF", if (auto) YasminUi.Green else YasminUi.Cyan, enabled = !streaming) { auto = !auto }
            MChip(if (speakOn) "VOICE: ON" else "VOICE: OFF", if (speakOn) YasminUi.Green else YasminUi.Muted) { speakOn = !speakOn; if (!speakOn) try { tts.stop() } catch (_: Throwable) {} }
            MChip("STOP VOICE", YasminUi.Amber) { try { tts.stop() } catch (_: Throwable) {} }
        }

        picked?.let { b ->
            Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp)))
        }

        VCard {
            Text("What Mahi sees", fontSize = 15.sp, color = YasminUi.Cyan)
            Text(
                if (result.isBlank()) (if (streaming) "Live: just talk. Mahi answers from the live picture." else if (busy) "Looking..." else "Tap START LIVE VISION and ask Mahi what she sees, or tap \"What do you see?\" for a written answer, or pick an image for a full report.") else result,
                fontSize = 14.sp, color = if (result.isBlank()) YasminUi.Muted else YasminUi.Text, lineHeight = 21.sp
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

// =================================================================================================== Chat

private class ChatMsg(val fromUser: Boolean, val text: String, val jpeg: ByteArray? = null, val thumb: Bitmap? = null)

@Composable
fun ChatTextPage() {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val charId by AppState.characterId.collectAsState()
    val activeChar = remember(charId) { CharacterCatalog.find(charId) }
    val msgs = remember { mutableStateListOf<ChatMsg>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var attached by remember { mutableStateOf<Bitmap?>(null) }
    var dotStep by remember { mutableStateOf(0) }
    val listState = rememberLazyListState()

    LaunchedEffect(msgs.size, busy) { if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1) }
    LaunchedEffect(busy) {
        while (busy) {
            delay(320)
            dotStep = (dotStep + 1) % 3
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) Thread {
            val b = VisionAi.loadUri(ctx, uri)
            uiHandler.post { if (b != null) attached = b else Toast.makeText(ctx, "Could not open that picture", Toast.LENGTH_SHORT).show() }
        }.start()
    }

    fun sendText(override: String? = null) {
        val text = (override ?: input).trim()
        val img = attached
        if ((text.isEmpty() && img == null) || busy) return
        if (Prefs.get(ctx, Prefs.KEY, "").isBlank()) {
            Toast.makeText(ctx, "Add your Gemini API key in Settings first", Toast.LENGTH_LONG).show()
            return
        }
        input = ""; attached = null; busy = true
        val history = msgs.takeLast(20).map { VisionAi.Turn(it.fromUser, if (it.thumb != null) "(photo sent) " + it.text else it.text) }
        val thumbBmp = img?.let { b ->
            val maxSide = 480f
            val sc = maxSide / maxOf(b.width, b.height)
            if (sc < 1f) Bitmap.createScaledBitmap(b, maxOf(1, (b.width * sc).toInt()), maxOf(1, (b.height * sc).toInt()), true) else b
        }
        msgs.add(ChatMsg(true, text, null, thumbBmp))
        Thread {
            try {
                val jpg = img?.let { VisionAi.toJpeg(it) }
                val ask = text.ifBlank { VisionAi.PROMPT_REPORT }
                val ans = VisionAi.ask(ctx, history + VisionAi.Turn(true, ask, jpg))
                uiHandler.post { msgs.add(ChatMsg(false, ans)) }
            } catch (e: Exception) {
                uiHandler.post { msgs.add(ChatMsg(false, "Error: " + (e.message ?: "something went wrong"))) }
            } finally { uiHandler.post { busy = false } }
        }.start()
    }

    Column(Modifier.fillMaxSize().background(SetUi.Bg).imePadding().padding(horizontal = 16.dp)) {
        // Subtle status / clear bar
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(SetUi.Card).border(1.dp, SetUi.CardBorder, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(SetUi.Accent))
                Spacer(Modifier.width(7.dp))
                Text("${activeChar.name} • ${msgs.size} msg", fontSize = 11.sp, color = SetUi.Sub)
            }
            if (msgs.isNotEmpty()) {
                MChip("NEW CHAT", SetUi.Accent, enabled = !busy) { msgs.clear() }
            }
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (msgs.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 42.dp, bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CharacterThumb(activeChar, Modifier.size(82.dp), CircleShape, SetUi.Accent.copy(alpha = 0.6f), 2.dp)
                        Text("Chat with Mahi", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = SetUi.Text)
                        Text(
                            "Ask anything in Hindi or English, or attach a photo for instant analysis.",
                            color = SetUi.Sub, fontSize = 13.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        listOf(
                            "Aaj kya khaas kar sakte ho?",
                            "Write a short polite message",
                            "Explain something simply"
                        ).forEach { prompt ->
                            Box(
                                Modifier.clip(RoundedCornerShape(16.dp))
                                    .background(SetUi.Card)
                                    .border(1.dp, SetUi.CardBorder, RoundedCornerShape(16.dp))
                                    .clickable { sendText(prompt) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Text(prompt, fontSize = 13.sp, color = SetUi.Accent)
                            }
                        }
                    }
                }
            }
            items(msgs) { m ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start,
                    verticalAlignment = Alignment.Bottom
                ) {
                    if (!m.fromUser) {
                        CharacterThumb(activeChar, Modifier.size(28.dp), CircleShape, SetUi.Accent.copy(alpha = 0.45f), 1.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    val shape = if (m.fromUser) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
                    Column(
                        Modifier.widthIn(max = 290.dp)
                            .clip(shape)
                            .background(if (m.fromUser) Brush.horizontalGradient(listOf(Color(0xFF0B6C8F), Color(0xFF0E4D75))) else SolidColor(SetUi.Card))
                            .border(1.dp, if (m.fromUser) SetUi.Accent.copy(alpha = 0.45f) else SetUi.CardBorder, shape)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        m.thumb?.let {
                            Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.widthIn(max = 240.dp).height(150.dp).clip(RoundedCornerShape(14.dp)))
                        }
                        if (m.text.isNotBlank()) {
                            Text(m.text, fontSize = 14.sp, color = SetUi.Text, lineHeight = 21.sp)
                        }
                        if (!m.fromUser && m.text.isNotBlank()) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Text(
                                    "Copy",
                                    fontSize = 11.sp,
                                    color = SetUi.HeroSub,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                        clipboard.setText(AnnotatedString(m.text))
                                        Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                                    }.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
            if (busy) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        CharacterThumb(activeChar, Modifier.size(28.dp), CircleShape, SetUi.Accent.copy(alpha = 0.45f), 1.dp)
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.clip(RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp))
                                .background(SetUi.Card).border(1.dp, SetUi.CardBorder, RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp))
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (i in 0..2) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(SetUi.Accent.copy(alpha = if (i == dotStep) 1f else 0.30f)))
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(6.dp)) }
        }

        // Attached photo preview strip
        attached?.let { b ->
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp)
                    .clip(RoundedCornerShape(16.dp)).background(SetUi.Card).border(1.dp, SetUi.CardBorder, RoundedCornerShape(16.dp))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(50.dp).clip(RoundedCornerShape(10.dp)))
                Text("Photo attached", Modifier.weight(1f), fontSize = 13.sp, color = SetUi.Text)
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(YasminUi.Red.copy(alpha = 0.18f)).clickable { attached = null },
                    contentAlignment = Alignment.Center
                ) { Text("✕", color = YasminUi.Red, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }
        }

        // Modern floating pill composer
        val canSend = (input.isNotBlank() || attached != null) && !busy
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(SetUi.Card)
                .border(1.dp, if (canSend) SetUi.Accent.copy(alpha = 0.55f) else SetUi.CardBorder, RoundedCornerShape(28.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(SetUi.IconBg).clickable(enabled = !busy) { pick.launch("image/*") },
                contentAlignment = Alignment.Center
            ) { MIcon(Ic.CAMERA, SetUi.Accent, 19.dp) }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f).padding(vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
                if (input.isEmpty()) Text("Message Mahi...", color = SetUi.Sub, fontSize = 15.sp)
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    textStyle = TextStyle(color = SetUi.Text, fontSize = 15.sp, lineHeight = 20.sp),
                    cursorBrush = SolidColor(SetUi.Accent),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(if (canSend) SetUi.Accent else SetUi.SwitchOff)
                    .clickable(enabled = canSend) { sendText() },
                contentAlignment = Alignment.Center
            ) {
                Text("↑", color = if (canSend) Color(0xFF04141F) else SetUi.Sub, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
