package ai.mahi.assistant

import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal object SetUi {
    val Bg = Color(0xFF060E1A)
    val Card = Color(0xFF0F1A2A)
    val CardBorder = Color(0xFF1E2D43)
    val Divider = Color(0xFF1A273B)
    val IconBg = Color(0xFF0D2D3F)
    val Accent = Color(0xFF00D2F2)
    val HeroTop = Color(0xFF0D2842)
    val HeroBot = Color(0xFF0A1A2D)
    val HeroBorder = Color(0xFF28739B)
    val BackFill = Color(0xFF121D2D)
    val BackBorder = Color(0xFF1F2F47)
    val Text = Color(0xFFF2F6FC)
    val Sub = Color(0xFF7D93AE)
    val HeroSub = Color(0xFF60BBD9)
    val Chevron = Color(0xFF6B809B)
    val SwitchOff = Color(0xFF1E2C42)
}

@Composable
internal fun SettingsHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(SetUi.BackFill)
                .border(1.dp, SetUi.BackBorder, CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            MIcon(Ic.BACK, SetUi.Text, 19.dp)
        }
        Spacer(Modifier.width(16.dp))
        Text(
            title,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = SetUi.Text,
            letterSpacing = 0.2.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = SetUi.Sub,
        modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SetUi.Card)
            .border(1.dp, SetUi.CardBorder, shape),
        content = content
    )
}

@Composable
private fun SettingsDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(1.dp)
            .background(SetUi.Divider)
    )
}

@Composable
private fun SettingsIconBadge(icon: Ic) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SetUi.IconBg),
        contentAlignment = Alignment.Center
    ) {
        MIcon(icon, SetUi.Accent, 20.dp)
    }
}

@Composable
private fun SettingsRow(
    icon: Ic,
    title: String,
    value: String? = null,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Text(
            title,
            Modifier.weight(1f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = SetUi.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!value.isNullOrBlank()) {
            Text(
                value,
                fontSize = 14.sp,
                color = SetUi.Sub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = if (showChevron) 8.dp else 0.dp)
            )
        }
        if (showChevron) MIcon(Ic.CHEVRON, SetUi.Chevron, 16.dp)
    }
}

@Composable
private fun SettingsToggleRow(
    icon: Ic,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Text(
            title,
            Modifier.weight(1f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = SetUi.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(10.dp))
        CyanPillSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun CyanPillSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val track by animateColorAsState(if (checked) SetUi.Accent else SetUi.SwitchOff, label = "sw-track")
    val thumbX by animateDpAsState(if (checked) 24.dp else 4.dp, label = "sw-thumb")
    Box(
        Modifier
            .width(52.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(track)
            .border(1.dp, if (checked) SetUi.Accent else SetUi.CardBorder, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .offset(x = thumbX)
                .size(22.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else SetUi.Sub)
        )
    }
}

/**
 * Low-memory square face-cropped thumbnail for any [CharacterProfile].
 * Crops around the character's eye midpoint using the real inter-ocular distance so every face
 * is framed consistently regardless of the source image's aspect ratio.
 */
@Composable
internal fun CharacterThumb(
    profile: CharacterProfile,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    borderColor: Color = Color.Transparent,
    borderWidth: Dp = 0.dp
) {
    val ctx = LocalContext.current
    val bmp = remember(profile.resName) {
        val id = CharacterCatalog.resIdOf(ctx, profile)
        if (id == 0) null else try {
            BitmapFactory.decodeResource(
                ctx.resources,
                id,
                BitmapFactory.Options().apply {
                    inScaled = false
                    inSampleSize = if (profile.isDefault) 2 else 4
                }
            )
        } catch (_: OutOfMemoryError) {
            try {
                BitmapFactory.decodeResource(
                    ctx.resources,
                    id,
                    BitmapFactory.Options().apply { inScaled = false; inSampleSize = 8 }
                )
            } catch (_: Throwable) { null }
        } catch (_: Throwable) { null }
    }
    Box(
        modifier
            .clip(shape)
            .background(SetUi.HeroTop)
            .then(if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, shape) else Modifier)
    ) {
        if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            val img = remember(bmp) { bmp.asImageBitmap() }
            Canvas(Modifier.fillMaxSize()) {
                val w = bmp.width.toFloat()
                val h = bmp.height.toFloat()
                val midX = (profile.eyeLX + profile.eyeRX) * 0.5f * w
                val midY = ((profile.eyeLY + profile.eyeRY) * 0.5f + (profile.mouthY - (profile.eyeLY + profile.eyeRY) * 0.5f) * 0.25f) * h
                val iod = hypot((profile.eyeRX - profile.eyeLX) * w, (profile.eyeRY - profile.eyeLY) * h)
                val side = (iod * 4.2f).coerceIn(w * 0.22f, minOf(w, h))
                val srcSide = side.roundToInt().coerceIn(1, minOf(bmp.width, bmp.height))
                val srcX = (midX - side * 0.5f).roundToInt().coerceIn(0, (bmp.width - srcSide).coerceAtLeast(0))
                val srcY = (midY - side * 0.48f).roundToInt().coerceIn(0, (bmp.height - srcSide).coerceAtLeast(0))
                drawImage(
                    image = img,
                    srcOffset = IntOffset(srcX, srcY),
                    srcSize = IntSize(srcSide, srcSide),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                )
            }
        }
    }
}

/** Main Settings screen styled after the dark navy grouped-card layout. Holds all app & assistant controls in one place. */
@Composable
internal fun SettingsHubScreen(
    onBack: () -> Unit,
    onOpen: (Page) -> Unit,
    onShareScreen: () -> Unit
) {
    val ctx = LocalContext.current
    val charId by AppState.characterId.collectAsState()
    val activeChar = remember(charId) { CharacterCatalog.find(charId) }
    val msgAccess by MessageAccess.state.collectAsState()
    val liveModel by AppState.model.collectAsState()
    val liveEngine by AppState.engine.collectAsState()
    val switching by AppState.switching.collectAsState()
    var selectedModel by remember(liveModel) { mutableStateOf(Prefs.liveModel(ctx)) }
    var selectedEngine by remember(liveEngine) { mutableStateOf(VoiceEngine.saved(ctx)) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showEnginePicker by remember { mutableStateOf(false) }
    val edgeOn = remember { EdgeGlow.load(ctx).on }
    val lockOn = remember { LockCredentialManager.isEnabled(ctx) }
    val autoOn = remember { AutoReplySettings.masterOn(ctx) && !AutoReplySettings.paused(ctx) }
    val autoPaused = remember { AutoReplySettings.paused(ctx) }
    val usedBytes = remember { ChatMemory.usedBytes(ctx) }
    val memText = remember(usedBytes) {
        if (usedBytes < 1_048_576L) "${usedBytes / 1024} KB" else "%.1f MB".format(usedBytes / 1_048_576.0)
    }
    val voiceText = remember(selectedEngine) {
        if (VoiceEngine.effective(ctx) == VoiceEngine.ELEVEN) VoiceEngine.elevenVoiceName(ctx) else Voice.saved(ctx)
    }
    val modelText = remember(selectedModel) { LiveModels.rules(selectedModel).label }
    val engineText = if (selectedEngine == VoiceEngine.ELEVEN) "ElevenLabs" else "Gemini"
    val personaText = remember {
        when (PersonaMode.saved(ctx)) {
            PersonaMode.BOSS -> "Boss"
            PersonaMode.FRIEND -> "Friend"
            else -> "Care"
        }
    }
    var announce by remember { mutableStateOf(Prefs.getBool(ctx, Prefs.ANNOUNCE, true)) }
    var watch by remember { mutableStateOf(Prefs.getBool(ctx, Prefs.WATCH, false)) }
    var wakeSleep by remember { mutableStateOf(Prefs.getBool(ctx, Prefs.WAKE_SLEEP, Prefs.WAKE_SLEEP_DEFAULT)) }
    var askBefore by remember { mutableStateOf(Prefs.getBool(ctx, Prefs.ASK_BEFORE_ACTIONS, false)) }

    Column(
        Modifier
            .fillMaxSize()
            .background(SetUi.Bg)
    ) {
        SettingsHeader("Settings", onBack = onBack)

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top glowing hero card for character appearance & avatar
            val heroShape = RoundedCornerShape(24.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(heroShape)
                    .background(Brush.horizontalGradient(listOf(SetUi.HeroTop, SetUi.HeroBot)))
                    .border(1.2.dp, SetUi.HeroBorder, heroShape)
                    .clickable { onOpen(Page.AVATAR) }
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CharacterThumb(
                    profile = activeChar,
                    modifier = Modifier.size(66.dp),
                    shape = CircleShape,
                    borderColor = SetUi.Accent.copy(alpha = 0.55f),
                    borderWidth = 1.5.dp
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Mahi",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = SetUi.Text
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Appearance & avatar",
                        fontSize = 14.sp,
                        color = SetUi.HeroSub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                MIcon(Ic.CHEVRON, SetUi.Chevron, 18.dp)
            }

            // Assistant section
            SettingsSectionLabel("Assistant")
            SettingsGroup {
                SettingsRow(Ic.STAR, "Voice engine", value = engineText) { showEnginePicker = !showEnginePicker; showModelPicker = false }
                if (showEnginePicker) {
                    listOf(
                        Triple(VoiceEngine.GEMINI, "Gemini voice", "Fastest, built into Gemini"),
                        Triple(VoiceEngine.ELEVEN, "ElevenLabs voice", "Female voice (needs API key)")
                    ).forEach { (id, label, note) ->
                        SettingsDivider()
                        val on = selectedEngine == id
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (on) SetUi.HeroTop.copy(alpha = 0.65f) else Color.Transparent)
                                .clickable {
                                    if (VoicePick.apply(ctx, id)) {
                                        selectedEngine = id
                                        showEnginePicker = false
                                    } else {
                                        Toast.makeText(ctx, "Add your ElevenLabs API key in API key settings first", Toast.LENGTH_LONG).show()
                                    }
                                }
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) SetUi.Accent else SetUi.Text)
                                Text(note, fontSize = 11.sp, color = SetUi.Sub)
                            }
                            if (on) MIcon(Ic.CHECK, SetUi.Accent, 18.dp)
                        }
                    }
                }
                SettingsDivider()
                SettingsRow(Ic.BRAIN, "AI model", value = modelText) { showModelPicker = !showModelPicker; showEnginePicker = false }
                if (showModelPicker) {
                    LiveModels.ALL.forEach { m ->
                        SettingsDivider()
                        val on = selectedModel == m.id
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (on) SetUi.HeroTop.copy(alpha = 0.65f) else Color.Transparent)
                                .clickable(enabled = !switching) {
                                    selectedModel = m.id
                                    ModelPick.apply(ctx, m.id)
                                    showModelPicker = false
                                }
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(m.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) SetUi.Accent else SetUi.Text)
                                Text(m.note, fontSize = 11.sp, color = SetUi.Sub)
                            }
                            if (on) MIcon(Ic.CHECK, SetUi.Accent, 18.dp)
                        }
                    }
                }
                SettingsDivider()
                SettingsRow(Ic.MIC, "Voice pack", value = voiceText) { onOpen(Page.VOICE) }
                SettingsDivider()
                SettingsRow(Ic.HEART, "Personality", value = personaText) { onOpen(Page.PERSONA) }
                SettingsDivider()
                SettingsRow(Ic.BOOKMARK, "Memory", value = memText) { onOpen(Page.MEMORY) }
                SettingsDivider()
                SettingsRow(Ic.CHAT, "Conversation") { onOpen(Page.CHAT) }
            }

            // Features section
            SettingsSectionLabel("Features")
            SettingsGroup {
                SettingsRow(Ic.CAMERA, "Camera Vision") { onOpen(Page.VISION) }
                SettingsDivider()
                SettingsRow(Ic.CHAT, "Chat") { onOpen(Page.CHATTXT) }
                SettingsDivider()
                SettingsRow(Ic.SCREEN, "Screen Share") { onShareScreen() }
                SettingsDivider()
                SettingsRow(Ic.PHONE_FRAME, "Edge light", value = if (edgeOn) "On" else "Off") { onOpen(Page.EDGE) }
                SettingsDivider()
                SettingsRow(
                    Ic.BELL,
                    "Notification reader",
                    value = if (msgAccess == MessageAccess.State.CONNECTED) "On" else "Off"
                ) { onOpen(Page.EXTRA) }
                SettingsDivider()
                SettingsRow(
                    Ic.BOLT,
                    "Automation",
                    value = when {
                        autoPaused -> "Paused"
                        autoOn -> "On"
                        else -> "Off"
                    }
                ) { onOpen(Page.AUTOMATION) }
                SettingsDivider()
                SettingsRow(Ic.LOCK, "Custom Lock", value = if (lockOn) "On" else "Off") { onOpen(Page.LOCK) }
                SettingsDivider()
                SettingsRow(Ic.SLIDERS, "Additional settings") { onOpen(Page.EXTRA) }
                SettingsDivider()
                SettingsToggleRow(Ic.SHIELD, "Ask before actions", askBefore) {
                    askBefore = it
                    Prefs.putBool(ctx, Prefs.ASK_BEFORE_ACTIONS, it)
                }
                SettingsDivider()
                SettingsToggleRow(Ic.CHAT, "Announce messages", announce) {
                    announce = it
                    Prefs.putBool(ctx, Prefs.ANNOUNCE, it)
                }
                SettingsDivider()
                SettingsToggleRow(Ic.SCREEN, "Watch my screen", watch) {
                    watch = it
                    Prefs.putBool(ctx, Prefs.WATCH, it)
                }
                SettingsDivider()
                SettingsToggleRow(Ic.WAVE, "Sleep & wake by voice", wakeSleep) {
                    wakeSleep = it
                    Prefs.putBool(ctx, Prefs.WAKE_SLEEP, it)
                    if (AppState.running.value) {
                        try { ctx.startService(Intent(ctx, AssistantService::class.java).setAction(AssistantService.ACTION_WAKEPREF)) } catch (_: Throwable) {}
                    }
                }
            }

            // System section
            SettingsSectionLabel("System")
            SettingsGroup {
                SettingsRow(Ic.SHIELD, "Permissions") { onOpen(Page.PERMS) }
                SettingsDivider()
                SettingsRow(Ic.KEY, "API key") { onOpen(Page.KEY) }
                SettingsDivider()
                SettingsRow(Ic.LOCK, "Privacy") { onOpen(Page.PRIVACY) }
                SettingsDivider()
                SettingsRow(Ic.INFO, "About") { onOpen(Page.ABOUT) }
            }

            Spacer(Modifier.height(22.dp))
        }
    }
}

/** Appearance & avatar screen: live animated preview with lip-sync test + grid of all 11 characters. */
@Composable
internal fun CharacterAvatarScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val charId by AppState.characterId.collectAsState()
    val active = remember(charId) { CharacterCatalog.find(charId) }
    val resId = remember(active.resName) { CharacterCatalog.resIdOf(ctx, active) }
    var testingLipSync by remember { mutableStateOf(false) }
    var testLevel by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(testingLipSync) {
        if (!testingLipSync) {
            testLevel = 0f
            return@LaunchedEffect
        }
        var start = -1L
        while (testingLipSync) {
            withFrameNanos { n ->
                if (start < 0L) start = n
                val sec = (n - start) / 1_000_000_000f
                if (sec > 3.6f) {
                    testingLipSync = false
                    testLevel = 0f
                } else {
                    // natural syllable-like wave to preview lip-sync placement clearly
                    val v = (0.5f + 0.5f * sin(sec * 11f)) * (0.4f + 0.6f * abs(sin(sec * 4.3f)))
                    testLevel = v.coerceIn(0f, 1f)
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(SetUi.Bg)) {
        SettingsHeader("Appearance & avatar", onBack = onBack)

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Live animated preview using the exact same AnimeCharacter composable and lip-sync engine
            val previewShape = RoundedCornerShape(24.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(310.dp)
                    .clip(previewShape)
                    .background(SetUi.Card)
                    .border(1.2.dp, SetUi.HeroBorder, previewShape)
            ) {
                if (resId != 0) {
                    AnimeCharacter(
                        resId = resId,
                        modifier = Modifier.fillMaxSize(),
                        speech = { if (testingLipSync) testLevel else AppState.speechLevel() },
                        emotion = "calm",
                        fade = SetUi.Card,
                        profile = active
                    )
                }
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(active.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SetUi.Text)
                        Text(active.subtitle, fontSize = 12.sp, color = SetUi.HeroSub)
                    }
                    MChip(
                        text = if (testingLipSync) "STOP" else "TEST LIP-SYNC",
                        color = SetUi.Accent
                    ) {
                        testingLipSync = !testingLipSync
                    }
                }
            }

            SettingsSectionLabel("Choose character (${CharacterCatalog.ALL.size})")

            CharacterCatalog.ALL.chunked(3).forEach { rowItems ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { profile ->
                        val selected = profile.id == active.id
                        val cardShape = RoundedCornerShape(18.dp)
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(cardShape)
                                .background(if (selected) SetUi.HeroTop else SetUi.Card)
                                .border(
                                    width = if (selected) 1.6.dp else 1.dp,
                                    color = if (selected) SetUi.Accent else SetUi.CardBorder,
                                    shape = cardShape
                                )
                                .clickable {
                                    CharacterCatalog.select(ctx, profile.id)
                                    testingLipSync = false
                                }
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                                CharacterThumb(
                                    profile = profile,
                                    modifier = Modifier.fillMaxSize(),
                                    shape = RoundedCornerShape(14.dp),
                                    borderColor = if (selected) SetUi.Accent.copy(alpha = 0.6f) else Color.Transparent,
                                    borderWidth = if (selected) 1.dp else 0.dp
                                )
                                if (selected) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(5.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(SetUi.Accent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        MIcon(Ic.CHECK, Color(0xFF03121E), 13.dp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                profile.name,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) SetUi.Text else SetUi.Text.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                profile.subtitle,
                                fontSize = 10.sp,
                                color = SetUi.Sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    repeat(3 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Personality, Wake Word model, Reply Delay/Limit, Name, Languages & Country code (all former Preferences controls). */
@Composable
internal fun PersonalitySettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(Prefs.get(ctx, Prefs.NAME, "")) }
    var lang by remember { mutableStateOf(Prefs.get(ctx, Prefs.LANG, "Hindi and English - mirror whatever the user speaks")) }
    var country by remember { mutableStateOf(Prefs.get(ctx, Prefs.COUNTRY, "")) }
    var persona by remember { mutableStateOf(PersonaMode.saved(ctx)) }
    val wakeState by WakeModel.status.collectAsState()
    val wakeReady = wakeState == "Ready" || WakeModel.installed(ctx)

    Column(Modifier.fillMaxSize().background(SetUi.Bg)) {
        SettingsHeader("Personality", onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsSectionLabel("Mode")
            SettingsGroup {
                PersonaMode.ALL.forEachIndexed { idx, m ->
                    val on = persona == m
                    if (idx > 0) SettingsDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { persona = m; PersonaMode.apply(ctx, m) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SettingsIconBadge(if (m == PersonaMode.CARE) Ic.HEART else if (m == PersonaMode.BOSS) Ic.STAR else Ic.CHAT)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(PersonaMode.label(m), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (on) SetUi.Accent else SetUi.Text)
                            Text(PersonaMode.note(m), fontSize = 12.sp, color = SetUi.Sub)
                        }
                        if (on) MIcon(Ic.CHECK, SetUi.Accent, 20.dp)
                    }
                }
            }

            SettingsSectionLabel("Wake word model")
            SettingsGroup {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Say \"Hey Mahi\" or \"Hey Pari\" to wake (hands-free when the app opens). Say \"Bye\" to sleep. Wake detection stays on this phone.",
                        fontSize = 13.sp,
                        color = SetUi.Sub
                    )
                    Text(
                        if (wakeReady) "Voice model ready" else wakeState.ifEmpty { "Voice model not downloaded (36 MB)" },
                        fontSize = 13.sp,
                        color = if (wakeReady) YasminUi.Green else YasminUi.Amber
                    )
                    if (!wakeReady && !wakeState.startsWith("Downloading")) {
                        MChip("Download voice model", SetUi.Accent) {
                            kotlin.concurrent.thread { try { WakeModel.get(ctx.applicationContext) } catch (_: Throwable) {} }
                        }
                    }
                }
            }

            SettingsSectionLabel("Reply delay & limit")
            SettingsGroup {
                Column(Modifier.padding(16.dp)) {
                    ReplySettingsSelectors()
                }
            }

            SettingsSectionLabel("Profile")
            SettingsGroup {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsTextField(name, { name = it; Prefs.put(ctx, Prefs.NAME, it) }, "Your name")
                    SettingsTextField(lang, { lang = it; Prefs.put(ctx, Prefs.LANG, it) }, "Languages", singleLine = false)
                    SettingsTextField(
                        country,
                        { country = it.filter { c -> c.isDigit() }.take(4); Prefs.put(ctx, Prefs.COUNTRY, country) },
                        "Country code for WhatsApp numbers (e.g. 880 or 91)"
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SettingsTextField(value: String, onChange: (String) -> Unit, label: String, singleLine: Boolean = true) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = singleLine,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = SetUi.Accent,
            unfocusedBorderColor = SetUi.CardBorder,
            focusedTextColor = SetUi.Text,
            unfocusedTextColor = SetUi.Text,
            cursorColor = SetUi.Accent,
            focusedLabelColor = SetUi.Accent,
            unfocusedLabelColor = SetUi.Sub
        )
    )
}

/** Memory screen: storage usage, clear memory, and shortcut to Conversation log. */
@Composable
internal fun MemorySettingsScreen(onBack: () -> Unit, onOpenChatLog: () -> Unit) {
    val ctx = LocalContext.current
    var used by remember { mutableStateOf(ChatMemory.usedBytes(ctx)) }
    val usedFormatted = if (used < 1_048_576L) "${used / 1024} KB" else "%.1f MB".format(used / 1_048_576.0)

    Column(Modifier.fillMaxSize().background(SetUi.Bg)) {
        SettingsHeader("Memory", onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsGroup {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Saved memory: $usedFormatted of ${ChatMemory.MAX_BYTES / 1_048_576L} MB",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SetUi.Text
                    )
                    Text(
                        "Every chat is saved automatically on this phone (oldest is deleted first). Whenever Mahi starts or restarts, it reads the saved chats and remembers everything. No login needed.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = SetUi.Sub
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, YasminUi.Red.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            .clickable {
                                ChatMemory.clear(ctx)
                                used = ChatMemory.usedBytes(ctx)
                                Toast.makeText(ctx, "Memory cleared", Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Clear memory", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = YasminUi.Red)
                    }
                }
            }
            SettingsGroup {
                SettingsRow(Ic.CHAT, "Conversation history", value = usedFormatted) { onOpenChatLog() }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Privacy overview screen with shortcut to chat blocking / lifecycle controls in Additional settings. */
@Composable
internal fun PrivacySettingsScreen(onBack: () -> Unit, onOpenExtra: () -> Unit) {
    Column(Modifier.fillMaxSize().background(SetUi.Bg)) {
        SettingsHeader("Privacy", onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsGroup {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Local-first storage", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = SetUi.Text)
                    Text(
                        "Your API keys, chat memory, voice profile, and saved messages stay only in this app's private storage on your phone.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = SetUi.Sub
                    )
                    Text(
                        "Audio, images, or message text are sent to Google Gemini / ElevenLabs only when you actively talk, use Camera Vision, or turn on message announcement / AI reply drafting.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = SetUi.Sub
                    )
                }
            }
            SettingsGroup {
                SettingsRow(Ic.SHIELD, "Manage blocked chats & privacy guard") { onOpenExtra() }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** About screen displaying app version, active model, and selected character. */
@Composable
internal fun AboutSettingsScreen(version: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val charId by AppState.characterId.collectAsState()
    val activeChar = remember(charId) { CharacterCatalog.find(charId) }
    val modelName = remember { LiveModels.rules(Prefs.liveModel(ctx)).label }

    Column(Modifier.fillMaxSize().background(SetUi.Bg)) {
        SettingsHeader("About", onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsGroup {
                Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CharacterThumb(activeChar, Modifier.size(72.dp), CircleShape, SetUi.Accent.copy(alpha = 0.55f), 1.5.dp)
                    Text("Mahi AI", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = SetUi.Text)
                    Text("Version ${version.ifBlank { "2.41" }}", fontSize = 13.sp, color = SetUi.HeroSub)
                }
            }
            SettingsGroup {
                SettingsRow(Ic.BRAIN, "Active model", value = modelName, showChevron = false)
                SettingsDivider()
                SettingsRow(Ic.STAR, "Active character", value = activeChar.name, showChevron = false)
                SettingsDivider()
                SettingsRow(Ic.MIC, "Voice engine", value = if (VoiceEngine.effective(ctx) == VoiceEngine.ELEVEN) "ElevenLabs" else "Gemini", showChevron = false)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
