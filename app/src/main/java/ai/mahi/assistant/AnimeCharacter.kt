package ai.mahi.assistant

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * v2.31, 2D anime character ("Live2D style") for the home page.
 *
 * The artwork (yasmin_character.webp, 768 x 1376) is one flat picture. To make it move like a 2D anime / VTuber model
 * without needing a Live2D runtime, the picture is drawn as a deformable mesh (Canvas.drawBitmapMesh) and every
 * frame the mesh vertices are pushed around by small, smooth "deformers", exactly the idea Live2D uses:
 *
 *   - body sway   : the whole upper body rocks gently around the hips
 *   - breathing   : chest rises and widens, head lifts a little
 *   - hair sway   : both long side tails swing like they are caught in a breeze (more at the tips)
 *   - arms        : (v2.34) both arms hang down, the waving hand is gone
 *   - emotions    : (v2.34) the face follows the AI's mood (set_emotion): eyebrows, eyelids, mouth, blush, hearts, tears, anger mark ...
 *   - ears        : the cat ears twitch (left and right at different times)
 *   - ahoge       : the little hair antenna wobbles
 *   - blinking    : eyelids close and open (two independent timers, so it never looks mechanical)
 *   - talking     : when the assistant speaks the mouth opens and closes with her voice (lip-sync) and the head nods
 *   - cherry petals and twinkling sparkles float over the scene
 *
 * Everything is cheap (about 1,900 vertices per frame), no extra libraries, no extra assets.
 */

// v2.37: the background around the character slowly drifts through soft colours (pink > lavender > sky > mint > peach > rose)
private val TINTS = arrayOf(Color(0xFFFF9EC8), Color(0xFFB69CFF), Color(0xFF7FD8FF), Color(0xFF8CF0C8), Color(0xFFFFC98A), Color(0xFFFF8FA3))
private const val TINT_HOLD = 8f      // seconds per colour, the change itself takes about 5 of them

private fun tintAt(time: Float): Color {
    val u = time / TINT_HOLD
    val i = u.toInt()
    val a = TINTS[i % TINTS.size]
    val b = TINTS[(i + 1) % TINTS.size]
    return colorLerp(a, b, sm(0.35f, 1f, u - i))
}

private const val IMG_W = 768f
private const val IMG_H = 1376f
private const val COLS = 32
private const val ROWS = 57
private const val TAU = 6.2831855f
private const val PI_F = 3.1415927f

// eyelid skin tones, sampled from the artwork around the eyes
private val SKIN_TOP = Color(0xFFFFE8D7)
private val SKIN_BOT = Color(0xFFFED6C6)
private val LASH = Color(0xFF6B3036)

private fun sm(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun bell(v: Float, c: Float, w: Float): Float {
    val d = (v - c) / w
    return exp(-d * d)
}

/** 1 inside the ellipse, smoothly 0 outside. */
private fun ell(x: Float, y: Float, cx: Float, cy: Float, rx: Float, ry: Float): Float {
    val a = (x - cx) / rx
    val b = (y - cy) / ry
    return 1f - sm(0.8f, 1.3f, sqrt(a * a + b * b))
}

/** Runtime-calibrated face geometry and skin tones (in bitmap pixels) for any character artwork. */
private class FaceRig(
    val imgW: Float,
    val imgH: Float,
    val eyeLX: Float,
    val eyeLY: Float,
    val eyeRX: Float,
    val eyeRY: Float,
    val eyeRxL: Float,
    val eyeRyL: Float,
    val eyeRxR: Float,
    val eyeRyR: Float,
    val eyeTiltL: Float,
    val eyeTiltR: Float,
    val mouthX: Float,
    val mouthY: Float,
    val mouthTiltDeg: Float,
    val cheekLX: Float,
    val cheekLY: Float,
    val cheekRX: Float,
    val cheekRY: Float,
    val browLX: Float,
    val browLY: Float,
    val browRX: Float,
    val browRY: Float,
    val gloomX: Float,
    val gloomY: Float,
    val tearLX: Float,
    val tearLY: Float,
    val tearRX: Float,
    val tearRY: Float,
    val sweatX: Float,
    val sweatY: Float,
    val angerX: Float,
    val angerY: Float,
    val earLPivotX: Float,
    val earLPivotY: Float,
    val earLCenterX: Float,
    val earLCenterY: Float,
    val earRPivotX: Float,
    val earRPivotY: Float,
    val earRCenterX: Float,
    val earRCenterY: Float,
    val ahogePivotX: Float,
    val ahogePivotY: Float,
    val ahogeCenterX: Float,
    val ahogeCenterY: Float,
    val bodyCenterX: Float,
    val hipsY: Float,
    val headTopY: Float,
    val headBotY: Float,
    val hairMinY: Float,
    val hairMaxY: Float,
    val faceScale: Float,
    val skinTop: Color,
    val skinBot: Color,
    val skinMouth: Color,
    val isDefault: Boolean
)

private fun lumaOf(p: Int): Float {
    val r = (p shr 16) and 255
    val g = (p shr 8) and 255
    val b = p and 255
    return 0.299f * r + 0.587f * g + 0.114f * b
}

private fun isPaleSkin(p: Int): Boolean {
    val r = (p shr 16) and 255
    val g = (p shr 8) and 255
    val b = p and 255
    return r >= 205 && g >= 165 && b >= 145 && r >= g && g >= b - 18
}

private fun avgColor(pixels: List<Int>, fallback: Color): Color {
    if (pixels.isEmpty()) return fallback
    var sr = 0L; var sg = 0L; var sb = 0L
    for (p in pixels) {
        sr += (p shr 16) and 255
        sg += (p shr 8) and 255
        sb += p and 255
    }
    val n = pixels.size.toFloat()
    return Color((sr / n).toInt().coerceIn(0, 255), (sg / n).toInt().coerceIn(0, 255), (sb / n).toInt().coerceIn(0, 255))
}

private fun defaultFaceRig(): FaceRig = FaceRig(
    imgW = IMG_W, imgH = IMG_H,
    eyeLX = 351f, eyeLY = 260f, eyeRX = 420f, eyeRY = 251f,
    eyeRxL = 16.5f, eyeRyL = 12.5f, eyeRxR = 17.5f, eyeRyR = 13.5f,
    eyeTiltL = 4f, eyeTiltR = -8f,
    mouthX = 390f, mouthY = 298f, mouthTiltDeg = -7f,
    cheekLX = 335f, cheekLY = 282f, cheekRX = 432f, cheekRY = 273f,
    browLX = 350f, browLY = 232f, browRX = 423f, browRY = 224f,
    gloomX = 333f, gloomY = 202f,
    tearLX = 349f, tearLY = 275f, tearRX = 421f, tearRY = 267f,
    sweatX = 455f, sweatY = 232f,
    angerX = 452f, angerY = 198f,
    earLPivotX = 330f, earLPivotY = 170f, earLCenterX = 308f, earLCenterY = 158f,
    earRPivotX = 425f, earRPivotY = 165f, earRCenterX = 435f, earRCenterY = 138f,
    ahogePivotX = 366f, ahogePivotY = 136f, ahogeCenterX = 368f, ahogeCenterY = 112f,
    bodyCenterX = 384f, hipsY = 1180f, headTopY = 200f, headBotY = 520f,
    hairMinY = 180f, hairMaxY = 600f,
    faceScale = 1f,
    skinTop = SKIN_TOP, skinBot = SKIN_BOT, skinMouth = SKIN_MOUTH,
    isDefault = true
)

/**
 * Calibrates exact eye/mouth positions and real skin colours directly from the character bitmap
 * around [profile]'s tight normalized anchors. Only reads small face patches (fast, low memory).
 */
private fun calibrateFace(bmp: android.graphics.Bitmap, profile: CharacterProfile): FaceRig {
    if (profile.isDefault) return defaultFaceRig()
    val w = bmp.width
    val h = bmp.height
    val wf = w.toFloat()
    val hf = h.toFloat()

    // 1. Nominal anchors in pixels
    var eLX = profile.eyeLX * wf
    var eLY = profile.eyeLY * hf
    var eRX = profile.eyeRX * wf
    var eRY = profile.eyeRY * hf
    val nomIod = max(24f, hypot(eRX - eLX, eRY - eLY))

    // Refine each eye center onto the dark/saturated iris + upper lash inside a bounded box
    fun refineEye(cx: Float, cy: Float): Pair<Float, Float> {
        val rx = (nomIod * 0.28f).toInt().coerceAtLeast(10)
        val ry = (nomIod * 0.22f).toInt().coerceAtLeast(8)
        val x0 = (cx.toInt() - rx).coerceIn(0, w - 1)
        val x1 = (cx.toInt() + rx).coerceIn(0, w - 1)
        val y0 = (cy.toInt() - ry).coerceIn(0, h - 1)
        val y1 = (cy.toInt() + ry).coerceIn(0, h - 1)
        var sx = 0f; var sy = 0f; var sw = 0f
        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                val p = bmp.getPixel(x, y)
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                val sat = max(r, max(g, b)) - minOf(r, minOf(g, b))
                if (lum < 185f && !isPaleSkin(p)) {
                    val dark = (190f - lum) / 190f
                    val dist = hypot(x - cx, y - cy) / max(rx, ry).toFloat()
                    val wt = (dark * dark + sat / 510f) * (1f - 0.55f * dist.coerceIn(0f, 1f))
                    if (wt > 0.08f) {
                        sx += x * wt
                        sy += y * wt
                        sw += wt
                    }
                }
                x += 2
            }
            y += 2
        }
        return if (sw > 4f) {
            val nx = (sx / sw).coerceIn(cx - rx * 0.65f, cx + rx * 0.65f)
            val ny = (sy / sw).coerceIn(cy - ry * 0.65f, cy + ry * 0.65f)
            nx to ny
        } else cx to cy
    }

    val rL = refineEye(eLX, eLY)
    val rR = refineEye(eRX, eRY)
    eLX = rL.first; eLY = rL.second
    eRX = rR.first; eRY = rR.second

    val iod = max(24f, hypot(eRX - eLX, eRY - eLY))
    val tiltRad = atan2(eRY - eLY, eRX - eLX)
    val tiltDeg = Math.toDegrees(tiltRad.toDouble()).toFloat().coerceIn(-18f, 18f)
    val ux = cos(tiltRad)
    val uy = sin(tiltRad)
    val dx = -uy   // points "down" perpendicular to eye line
    val dy = ux
    val midX = (eLX + eRX) * 0.5f
    val midY = (eLY + eRY) * 0.5f

    // 2. Sample real skin colours from the smooth cheeks and chin region
    val cheekSamples = mutableListOf<Int>()
    for (side in floatArrayOf(-0.38f, 0.38f)) {
        for (down in floatArrayOf(0.30f, 0.42f)) {
            val cx = midX + ux * (side * iod) + dx * (down * iod)
            val cy = midY + uy * (side * iod) + dy * (down * iod)
            for (oy in -4..4 step 2) for (ox in -4..4 step 2) {
                val px = (cx.toInt() + ox).coerceIn(0, w - 1)
                val py = (cy.toInt() + oy).coerceIn(0, h - 1)
                val p = bmp.getPixel(px, py)
                if (isPaleSkin(p)) cheekSamples.add(p)
            }
        }
    }
    val sampledSkin = avgColor(cheekSamples, SKIN_MOUTH)
    val skinLuma = 0.299f * sampledSkin.red * 255f + 0.587f * sampledSkin.green * 255f + 0.114f * sampledSkin.blue * 255f

    // 3. Snap mouth center precisely onto the thin dark painted smile line below the nose
    val predMX = profile.mouthX * wf
    val predMY = profile.mouthY * hf
    val mRx = (iod * 0.24f).toInt().coerceAtLeast(10)
    val mRy = (iod * 0.20f).toInt().coerceAtLeast(8)
    val minDown = iod * 0.42f   // skip the tiny nose dot above the mouth
    val maxDown = iod * 0.88f   // skip the chin outline below the mouth
    var mxSum = 0f; var mySum = 0f; var mWSum = 0f
    var bestRowScore = 0f; var bestRowY = predMY
    val mx0 = (predMX.toInt() - mRx).coerceIn(0, w - 1)
    val mx1 = (predMX.toInt() + mRx).coerceIn(0, w - 1)
    val my0 = (predMY.toInt() - mRy).coerceIn(0, h - 1)
    val my1 = (predMY.toInt() + mRy).coerceIn(0, h - 1)
    var yy = my0
    while (yy <= my1) {
        var rowDark = 0f
        var rowX = 0f
        var rowCount = 0
        var xx = mx0
        while (xx <= mx1) {
            val downProj = (xx - midX) * dx + (yy - midY) * dy
            if (downProj in minDown..maxDown) {
                val p = bmp.getPixel(xx, yy)
                val lum = lumaOf(p)
                val diff = skinLuma - lum
                if (diff > 20f) {
                    val dist = absFloat((yy - predMY) / max(1, mRy).toFloat())
                    val wt = (diff / 120f).coerceIn(0.1f, 1.5f) * (1f - 0.35f * dist)
                    rowDark += wt
                    rowX += xx * wt
                    rowCount++
                }
            }
            xx += 1
        }
        // Prefer real horizontal smile strokes (at least 3 dark pixels wide)
        if (rowCount >= 3 && rowDark > bestRowScore) {
            bestRowScore = rowDark
            bestRowY = yy.toFloat()
        }
        if (rowCount >= 2) {
            mxSum += rowX
            mySum += yy * rowDark
            mWSum += rowDark
        }
        yy += 1
    }
    val mouthX: Float
    val mouthY: Float
    if (mWSum > 1.8f && bestRowScore > 0.6f) {
        // Blend weighted centroid with the strongest horizontal smile row for pixel-tight accuracy
        mouthX = (mxSum / mWSum).coerceIn(predMX - mRx * 0.6f, predMX + mRx * 0.6f)
        mouthY = ((mySum / mWSum) * 0.45f + bestRowY * 0.55f).coerceIn(predMY - mRy * 0.65f, predMY + mRy * 0.65f)
    } else {
        mouthX = predMX
        mouthY = predMY
    }

    // Refine mouth skin patch directly around the final mouth position
    val mouthSkinSamples = mutableListOf<Int>()
    for (oy in floatArrayOf(-0.18f, 0.18f)) for (ox in floatArrayOf(-0.24f, 0.24f)) {
        val sx = (mouthX + ox * iod).toInt().coerceIn(0, w - 1)
        val sy = (mouthY + oy * iod).toInt().coerceIn(0, h - 1)
        val p = bmp.getPixel(sx, sy)
        if (isPaleSkin(p)) mouthSkinSamples.add(p)
    }
    val skinMouth = avgColor(mouthSkinSamples, sampledSkin)
    val skinTop = Color(
        (sampledSkin.red * 1.02f).coerceIn(0f, 1f),
        (sampledSkin.green * 1.01f).coerceIn(0f, 1f),
        (sampledSkin.blue * 1.00f).coerceIn(0f, 1f)
    )
    val skinBot = Color(
        (sampledSkin.red * 0.99f).coerceIn(0f, 1f),
        (sampledSkin.green * 0.95f).coerceIn(0f, 1f),
        (sampledSkin.blue * 0.94f).coerceIn(0f, 1f)
    )

    val fs = (iod / 69.6f).coerceIn(0.6f, 2.5f)
    fun pt(right: Float, down: Float) = (midX + ux * right * iod + dx * down * iod) to (midY + uy * right * iod + dy * down * iod)
    val chL = pt(-0.68f, 0.34f)
    val chR = pt(0.68f, 0.34f)
    val brL = pt(-0.48f, -0.34f)
    val brR = pt(0.48f, -0.34f)
    val gl = pt(-0.70f, -0.78f)
    val trL = pt(-0.48f, 0.22f)
    val trR = pt(0.48f, 0.22f)
    val sw = pt(0.95f, -0.25f)
    val an = pt(0.90f, -0.75f)
    val earLP = pt(-0.75f, -1.25f)
    val earLC = pt(-1.05f, -1.45f)
    val earRP = pt(0.75f, -1.25f)
    val earRC = pt(1.05f, -1.45f)
    val ahP = pt(-0.15f, -1.55f)
    val ahC = pt(-0.10f, -1.90f)

    return FaceRig(
        imgW = wf, imgH = hf,
        eyeLX = eLX, eyeLY = eLY, eyeRX = eRX, eyeRY = eRY,
        eyeRxL = 17.5f * fs, eyeRyL = 13.5f * fs, eyeRxR = 17.5f * fs, eyeRyR = 13.5f * fs,
        eyeTiltL = tiltDeg + 3f, eyeTiltR = tiltDeg - 3f,
        mouthX = mouthX, mouthY = mouthY, mouthTiltDeg = tiltDeg,
        cheekLX = chL.first, cheekLY = chL.second, cheekRX = chR.first, cheekRY = chR.second,
        browLX = brL.first, browLY = brL.second, browRX = brR.first, browRY = brR.second,
        gloomX = gl.first, gloomY = gl.second,
        tearLX = trL.first, tearLY = trL.second, tearRX = trR.first, tearRY = trR.second,
        sweatX = sw.first, sweatY = sw.second,
        angerX = an.first, angerY = an.second,
        earLPivotX = earLP.first, earLPivotY = earLP.second, earLCenterX = earLC.first, earLCenterY = earLC.second,
        earRPivotX = earRP.first, earRPivotY = earRP.second, earRCenterX = earRC.first, earRCenterY = earRC.second,
        ahogePivotX = ahP.first, ahogePivotY = ahP.second, ahogeCenterX = ahC.first, ahogeCenterY = ahC.second,
        bodyCenterX = midX, hipsY = hf * 0.86f, headTopY = midY * 0.8f, headBotY = hf * 0.36f,
        hairMinY = midY * 0.65f, hairMaxY = hf * 0.45f,
        faceScale = fs,
        skinTop = skinTop, skinBot = skinBot, skinMouth = skinMouth,
        isDefault = false
    )
}

private fun absFloat(v: Float): Float = if (v < 0f) -v else v

/** v2.34: how much of the patch around every mesh vertex is hair (0..1), smoothed, so hair can swing on its own. */
private fun hairWeights(bmp: android.graphics.Bitmap, profile: CharacterProfile, rig: FaceRig): FloatArray {
    val w = bmp.width
    val h = bmp.height
    val g = FloatArray((COLS + 1) * (ROWS + 1))
    val faceMidX = (rig.eyeLX + rig.eyeRX) * 0.5f
    val faceMidY = (rig.eyeLY + rig.eyeRY + rig.mouthY) / 3f
    val faceRx = 62f * rig.faceScale
    val faceRy = 74f * rig.faceScale
    val hr = profile.hairR
    val hg = profile.hairG
    val hb = profile.hairB
    for (r in 0..ROWS) {
        for (c in 0..COLS) {
            val cx = (w * c / COLS).coerceIn(0, w - 1)
            val cy = (h * r / ROWS).coerceIn(0, h - 1)
            var n = 0
            var tot = 0
            val step = if (profile.isDefault) 6 else 10
            val rad = if (profile.isDefault) 18 else 20
            var dy = -rad
            while (dy <= rad) {
                var dx = -rad
                while (dx <= rad) {
                    val xx = (cx + dx).coerceIn(0, w - 1)
                    val yy = (cy + dy).coerceIn(0, h - 1)
                    val p = bmp.getPixel(xx, yy)
                    val rr = (p shr 16) and 255
                    val gg = (p shr 8) and 255
                    val bb = p and 255
                    tot++
                    val isHair = if (profile.isDefault) {
                        rr > 190 && bb > gg + 6 && bb < rr - 10 && gg < 208
                    } else {
                        val dr = rr - hr
                        val dg = gg - hg
                        val db = bb - hb
                        (dr * dr + dg * dg + db * db) < 4200 && !isPaleSkin(p)
                    }
                    if (isHair) n++
                    dx += step
                }
                dy += step
            }
            val faceKeepOut = if (profile.isDefault) 1f else (1f - ell(cx.toFloat(), cy.toFloat(), faceMidX, faceMidY, faceRx, faceRy))
            g[r * (COLS + 1) + c] = (n.toFloat() / tot) * faceKeepOut
        }
    }
    // soften with a 3 x 3 average so the swing fades out smoothly at the edge of the hair
    val o = FloatArray(g.size)
    for (r in 0..ROWS) for (c in 0..COLS) {
        var a = 0f
        var k = 0
        for (rr in (r - 1)..(r + 1)) for (cc in (c - 1)..(c + 1)) {
            if (rr in 0..ROWS && cc in 0..COLS) { a += g[rr * (COLS + 1) + cc]; k++ }
        }
        o[r * (COLS + 1) + c] = sm(0.15f, 0.7f, a / k)
    }
    return o
}

private class Pose {
    var t = 0f
    var sway = 0f
    var breath = 0f
    var earL = 0f
    var earR = 0f
    var ahoge = 0f
    var talk = 0f
    var talkSmooth = 0f
    var mouth = 0f
    var dx = 0f
    var dy = 0f

    fun update(time: Float, talkLevel: Float) {
        t = time
        sway = sin(time * TAU / 5.2f)
        breath = sin(time * TAU / 3.6f)
        earL = twitch(time, 4.9f, 0f)
        earR = twitch(time, 6.1f, 2.0f)
        ahoge = sin(time * TAU / 2.4f)
        talkSmooth += (talkLevel.coerceIn(0f, 1f) - talkSmooth) * 0.18f
        talk = talkSmooth
        // lip-sync: quick attack, slightly slower release, so the mouth snaps open on a syllable and relaxes between them
        val target = (talkLevel * 2.2f).coerceIn(0f, 1f)
        mouth += (target - mouth) * (if (target > mouth) 0.65f else 0.30f)
        if (mouth < 0.01f && target == 0f) mouth = 0f
    }

    private fun twitch(time: Float, period: Float, offset: Float): Float {
        val p = (time + offset) % period
        return if (p < 0.45f) sin(p / 0.45f * TAU * 1.5f) * (1f - p / 0.45f) else 0f
    }

    private fun rot(x: Float, y: Float, px: Float, py: Float, ang: Float, w: Float) {
        if (w <= 0f || ang == 0f) return
        val rx = x - px
        val ry = y - py
        val c = cos(ang)
        val s = sin(ang)
        dx += ((rx * c - ry * s) - rx) * w
        dy += ((rx * s + ry * c) - ry) * w
    }

    /** Displacement (dx, dy) of the picture point (x, y), in picture pixels. */
    fun warp(x: Float, y: Float, rig: FaceRig, hairW: Float = 1f) {
        dx = 0f; dy = 0f
        val sc = rig.faceScale

        // 1. body sway: rotation around the hips, legs stay planted
        val wb = sm(rig.hipsY, rig.headBotY, y)
        dx += sway * 0.008f * (rig.hipsY - y) * wb
        dy += sway * 0.008f * (x - rig.bodyCenterX) * wb

        // 2. breathing: upper body lifts, chest widens
        dy -= breath * 3.5f * sc * sm(rig.imgH * 0.72f, rig.imgH * 0.29f, y)
        dx += breath * 0.010f * (x - rig.bodyCenterX) * bell(y, rig.imgH * 0.41f, rig.imgH * 0.12f)

        // 3. talking nod (head only)
        dy += talk * 5f * sc * sm(rig.headBotY, rig.headTopY, y)

        // 4. hair: the two long tails swing, more towards the tips
        // v2.34: only real hair moves (hairW = how much hair is under this point), so the jacket, arms and skirt no longer wobble with it
        val hw = sm(rig.hairMinY, rig.hairMaxY, y) * (1f - 0.5f * sm(rig.imgH * 0.46f, rig.imgH * 0.57f, y)) * hairW
        val left = if (rig.isDefault) sm(345f, 255f, x) else sm(rig.bodyCenterX - 35f * sc, rig.bodyCenterX - 115f * sc, x)
        val right = if (rig.isDefault) sm(440f, 530f, x) * (1f - sm(630f, 690f, x)) else sm(rig.bodyCenterX + 35f * sc, rig.bodyCenterX + 115f * sc, x)
        val ph = if (x < rig.bodyCenterX) 0f else 1.7f
        val swing = sin(t * TAU / 3.1f - y * 0.0045f + ph) + 0.35f * sin(t * TAU / 1.7f - y * 0.006f + ph * 2f)
        dx += swing * 5.5f * sc * hw * (left + right)
        dy += swing * 1.2f * sc * hw * (left + right)

        // 5. (v2.34) both arms hang down now, so there is no waving hand any more

        // 6. ears (gentle twitch)
        rot(x, y, rig.earLPivotX, rig.earLPivotY, earL * 0.17f, ell(x, y, rig.earLCenterX, rig.earLCenterY, 28f * sc, 30f * sc))
        rot(x, y, rig.earRPivotX, rig.earRPivotY, -earR * 0.17f, ell(x, y, rig.earRCenterX, rig.earRCenterY, 26f * sc, 32f * sc))

        // 7. ahoge (hair antenna)
        rot(x, y, rig.ahogePivotX, rig.ahogePivotY, ahoge * 0.12f, ell(x, y, rig.ahogeCenterX, rig.ahogeCenterY, 26f * sc, 28f * sc))

        // keep the picture's own border still so no gap ever shows
        val edge = sm(0f, 40f, x) * sm(rig.imgW, rig.imgW - 40f, x) * sm(0f, 40f, y) * sm(rig.imgH, rig.imgH - 40f, y)
        dx *= edge
        dy *= edge
    }
}

/** 0 = open, 1 = closed. Two timers with different periods give a natural, irregular blink. */
private fun blink(t: Float): Float {
    fun one(p: Float): Float = if (p < 0.17f) sin(p / 0.17f * PI_F) else 0f
    return max(one(t % 3.7f), one((t + 1.3f) % 5.9f))
}

private fun DrawScope.drawEyelid(sx: Float, sy: Float, w: Float, h: Float, tilt: Float, c: Float, skinTop: Color, skinBot: Color) {
    if (c <= 0.03f) return
    withTransform({ translate(sx, sy); rotate(tilt, Offset.Zero) }) {
        // the lid is painted as 3 soft layers (big + faint -> small + solid) so its edge melts into the cheek
        val layers = floatArrayOf(1.28f, 0.18f, 1.14f, 0.42f, 1.0f, 1.0f)
        var li = 0
        while (li < layers.size) {
            val sc = layers[li]
            val al = layers[li + 1]
            li += 2
            val ow = w * sc
            val oh = h * sc
            val oval = Path().apply { addOval(Rect(-ow, -oh, ow, oh)) }
            val top = -oh - 1f
            val bottom = top + (2f * oh + 2f) * c
            clipPath(oval) {
                drawRect(
                    Brush.verticalGradient(listOf(skinTop.copy(alpha = al), skinBot.copy(alpha = al)), startY = -oh, endY = oh),
                    topLeft = Offset(-ow - 2f, top), size = Size(2f * ow + 4f, bottom - top)
                )
            }
        }
        val bottom = -h - 1f + (2f * h + 2f) * c
        val a = sm(0.25f, 0.6f, c)
        if (a > 0f) {
            val ly = if (bottom < h * 0.35f) bottom else h * 0.35f
            val p = Path().apply {
                moveTo(-w * 0.90f, ly - h * 0.20f)
                quadraticBezierTo(0f, ly + h * 0.50f, w * 0.90f, ly - h * 0.20f)
            }
            drawPath(p, LASH.copy(alpha = a), style = Stroke(width = max(2.4f, h * 0.17f), cap = StrokeCap.Round))
        }
    }
}

private val SKIN_MOUTH = Color(0xFFFFE6D6)
private val MOUTH_IN = Color(0xFF7B2B38)
private val MOUTH_EDGE = Color(0xFF4E1D26)
private val TONGUE = Color(0xFFEE8C98)

/**
 * Mouth. Units are picture pixels, (sx, sy) = mouth centre on screen, s = picture-to-screen scale.
 * [open] = how far the voice opens it (lip-sync); [f] = the current face numbers (mood) which choose the closed-mouth shape
 * (smile, frown, grit, pout, cat smile ...) and a resting open amount (surprise).
 */
private fun DrawScope.drawMouth(sx: Float, sy: Float, s: Float, tiltDeg: Float, skinMouth: Color, open: Float, t: Float, f: FloatArray) {
    val eo = max(open, f[F_OPEN])
    val shape = f[F_SHAPE]
    val fadeAll = max(sm(0.03f, 0.14f, eo), shape)
    if (fadeAll <= 0.03f) return
    withTransform({ translate(sx, sy); rotate(tiltDeg, Offset.Zero); scale(s, s, Offset.Zero) }) {
        // 1. hide the drawn smile line (3 soft layers so the patch has no hard edge)
        val patch = floatArrayOf(1.3f, 0.30f, 1.15f, 0.65f, 1.0f, 1.0f)
        var i = 0
        while (i < patch.size) {
            val sc = patch[i]
            val al = patch[i + 1] * fadeAll
            i += 2
            drawOval(skinMouth.copy(alpha = al), Offset(-17f * sc, -6.5f * sc), Size(34f * sc, 13f * sc))
        }

        // 2. closed mouth shape of the current mood (fades out while the mouth is open)
        val closed = (1f - sm(0.03f, 0.2f, eo)) * shape
        if (closed > 0.03f) {
            val w = f[F_MW]
            val c = f[F_CURVE]
            val wavy = f[F_WAVY]
            val cat = f[F_CAT]
            val teeth = f[F_TEETH]
            val stroke = Stroke(width = 1.7f, cap = StrokeCap.Round)
            if (teeth > 0.05f) {
                val a = teeth * closed
                drawRoundRect(Color.White.copy(alpha = 0.95f * a), Offset(-w * 0.8f, -2.4f), Size(w * 1.6f, 4.8f), androidx.compose.ui.geometry.CornerRadius(1.6f, 1.6f))
                drawRoundRect(MOUTH_EDGE.copy(alpha = a), Offset(-w * 0.8f, -2.4f), Size(w * 1.6f, 4.8f), androidx.compose.ui.geometry.CornerRadius(1.6f, 1.6f), style = Stroke(width = 1.2f))
                drawLine(MOUTH_EDGE.copy(alpha = 0.8f * a), Offset(-w * 0.8f, 0f), Offset(w * 0.8f, 0f), strokeWidth = 0.9f)
                var tx = -w * 0.4f
                while (tx < w * 0.8f) { drawLine(MOUTH_EDGE.copy(alpha = 0.7f * a), Offset(tx, -2.4f), Offset(tx, 2.4f), strokeWidth = 0.8f); tx += w * 0.4f }
            } else {
                val line = Path().apply {
                    moveTo(-w, 0f)
                    cubicTo(-w * 0.5f, c * 2f - 3f * wavy, w * 0.5f, c * 2f + 3f * wavy, w, 0f)
                }
                drawPath(line, MOUTH_LINE.copy(alpha = closed * (1f - cat)), style = stroke)
            }
            if (cat > 0.05f) {
                val cp = Path().apply {
                    moveTo(-w * 0.9f, 0f)
                    quadraticBezierTo(-w * 0.45f, c * 1.6f, 0f, 0f)
                    quadraticBezierTo(w * 0.45f, c * 1.6f, w * 0.9f, 0f)
                }
                drawPath(cp, MOUTH_LINE.copy(alpha = closed * cat), style = stroke)
            }
        }

        // 3. the open mouth: width and height follow the voice, a little wobble makes "a / o / e" shapes
        val fadeIn = sm(0.03f, 0.14f, eo)
        if (fadeIn <= 0.02f) return@withTransform
        val wobAmt = if (open >= f[F_OPEN]) 0.25f else 0.04f
        val wob = 1f + wobAmt * (0.6f * sin(t * 9.3f) + 0.4f * sin(t * 14.7f + 1f))
        val w = (4.5f + 5.5f * eo) * wob
        val hh = 0.9f + 6.5f * eo
        val mouth = Path().apply {
            moveTo(-w, 0f)
            quadraticBezierTo(0f, -hh * 0.9f, w, 0f)
            quadraticBezierTo(0f, hh * 2.1f, -w, 0f)
            close()
        }
        drawPath(mouth, MOUTH_IN.copy(alpha = fadeIn))
        clipPath(mouth) {
            if (hh > 2.2f) drawOval(TONGUE.copy(alpha = fadeIn), Offset(-w * 0.55f, hh * 0.30f), Size(w * 1.1f, hh * 1.3f))
            if (hh > 3.0f) drawRect(Color.White.copy(alpha = 0.92f * fadeIn), Offset(-w * 0.7f, -hh * 0.42f), Size(w * 1.4f, 1.5f))
        }
        drawPath(mouth, MOUTH_EDGE.copy(alpha = fadeIn), style = Stroke(width = 1.1f, cap = StrokeCap.Round))
    }
}

// ---------------------------------------------------------------------------------------------------------------
// v2.34 emotions. The AI calls set_emotion(happy|excited|calm|sad|love|surprised|angry|jealous|sulky|playful|worried);
// every mood is a small set of numbers (eyebrows, eyelids, mouth shape, blush ...) and the face eases towards them.
// ---------------------------------------------------------------------------------------------------------------
private const val F_BROW = 0      // eyebrow opacity (the bangs hide natural brows, so they are only drawn when the mood needs them)
private const val F_BTILT = 1     // + = inner end up (sad / worried), - = inner end down (angry)
private const val F_BY = 2        // eyebrow height, - = raised
private const val F_LID = 3       // steady eyelid closure 0..1 (sleepy / narrowed eyes)
private const val F_LTILT = 4     // eyelid slant in degrees, + = inner corner lower (angry), - = outer corner lower (sad)
private const val F_CURVE = 5     // mouth curve, + = smile, - = frown
private const val F_MW = 6        // mouth half width
private const val F_OPEN = 7      // resting open amount of the mouth (surprise, laugh)
private const val F_TEETH = 8     // gritted teeth (anger)
private const val F_WAVY = 9      // wobbly mouth (worried, jealous)
private const val F_CAT = 10      // cat smile "w"
private const val F_BLUSH = 11
private const val F_HEART = 12    // heart eyes
private const val F_SPARK = 13    // sparkling eyes
private const val F_TEAR = 14
private const val F_ANGER = 15    // anger vein mark
private const val F_SWEAT = 16
private const val F_WINK = 17
private const val F_GLOOM = 18    // dark gloom lines on the forehead (jealous)
private const val F_SHAPE = 19    // 1 = draw our own mouth instead of the smile that is painted in the artwork
private const val F_N = 20

private fun faceTarget(emotion: String): FloatArray {
    val f = FloatArray(F_N)
    when (emotion.trim().lowercase()) {
        "happy" -> { f[F_LID] = 0.12f; f[F_CURVE] = 6f; f[F_MW] = 11f; f[F_BLUSH] = 0.45f; f[F_SPARK] = 0.5f; f[F_SHAPE] = 1f }
        "excited" -> { f[F_BROW] = 0.5f; f[F_BY] = -6f; f[F_BTILT] = 2f; f[F_LID] = 0.04f; f[F_CURVE] = 7f; f[F_MW] = 12f; f[F_OPEN] = 0.45f
            f[F_BLUSH] = 0.55f; f[F_SPARK] = 1f; f[F_SHAPE] = 1f }
        "sad" -> { f[F_BROW] = 0.85f; f[F_BTILT] = 7f; f[F_LID] = 0.30f; f[F_LTILT] = -10f; f[F_CURVE] = -5f; f[F_MW] = 7f
            f[F_TEAR] = 1f; f[F_SHAPE] = 1f }
        "love" -> { f[F_LID] = 0.08f; f[F_CURVE] = 6f; f[F_MW] = 9f; f[F_BLUSH] = 1f; f[F_HEART] = 1f; f[F_SHAPE] = 1f }
        "surprised" -> { f[F_BROW] = 0.8f; f[F_BY] = -9f; f[F_BTILT] = 1f; f[F_OPEN] = 0.55f; f[F_SPARK] = 0.3f; f[F_SHAPE] = 1f }
        "angry" -> { f[F_BROW] = 1f; f[F_BTILT] = -7f; f[F_LID] = 0.32f; f[F_LTILT] = 13f; f[F_CURVE] = -1.5f; f[F_MW] = 9f
            f[F_TEETH] = 1f; f[F_ANGER] = 1f; f[F_BLUSH] = 0.15f; f[F_SHAPE] = 1f }
        "jealous" -> { f[F_BROW] = 0.8f; f[F_BTILT] = -3f; f[F_LID] = 0.30f; f[F_LTILT] = 4f; f[F_CURVE] = -2f; f[F_MW] = 7f
            f[F_WAVY] = 0.3f; f[F_BLUSH] = 0.45f; f[F_GLOOM] = 1f; f[F_SHAPE] = 1f }
        "sulky" -> { f[F_BROW] = 0.7f; f[F_BTILT] = -2f; f[F_LID] = 0.20f; f[F_LTILT] = 5f; f[F_CURVE] = -3f; f[F_MW] = 5f
            f[F_BLUSH] = 0.8f; f[F_SHAPE] = 1f }
        "playful" -> { f[F_CURVE] = 3f; f[F_MW] = 9f; f[F_CAT] = 1f; f[F_WINK] = 1f; f[F_BLUSH] = 0.4f; f[F_SPARK] = 0.4f; f[F_SHAPE] = 1f }
        "worried" -> { f[F_BROW] = 0.9f; f[F_BTILT] = 8f; f[F_LID] = 0.10f; f[F_CURVE] = -2f; f[F_MW] = 7f; f[F_WAVY] = 1f
            f[F_SWEAT] = 1f; f[F_SHAPE] = 1f }
        else -> { }   // calm: the artwork's own gentle smile
    }
    return f
}

private val BROW_COL = Color(0xFF8C4A58)
private val MOUTH_LINE = Color(0xFF8E4651)

private fun DrawScope.drawBrow(sx: Float, sy: Float, s: Float, left: Boolean, tilt: Float, alpha: Float) {
    if (alpha <= 0.03f) return
    val dir = if (left) 1f else -1f                       // the inner end of the left brow is on its right
    val innerX = sx + dir * 13f * s
    val innerY = sy - tilt * s
    val outerX = sx - dir * 13f * s
    val outerY = sy + tilt * 0.45f * s
    val p = Path().apply {
        moveTo(outerX, outerY)
        quadraticBezierTo(sx, sy - tilt * 0.2f * s - 2.2f * s, innerX, innerY)
    }
    drawPath(p, BROW_COL.copy(alpha = alpha * 0.7f), style = Stroke(width = 2.8f * s, cap = StrokeCap.Round))
}

private fun DrawScope.drawBlush(cx: Float, cy: Float, s: Float, a: Float, col: Color) {
    if (a <= 0.03f) return
    val rx = 23f * s
    withTransform({ scale(1f, 0.55f, Offset(cx, cy)) }) {
        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = a * 0.55f), Color.Transparent), center = Offset(cx, cy), radius = rx), rx, Offset(cx, cy))
    }
}

private fun heartPath(cx: Float, cy: Float, r: Float): Path = Path().apply {
    moveTo(cx, cy + r * 0.9f)
    cubicTo(cx - r * 1.6f, cy - r * 0.2f, cx - r * 0.7f, cy - r * 1.4f, cx, cy - r * 0.45f)
    cubicTo(cx + r * 0.7f, cy - r * 1.4f, cx + r * 1.6f, cy - r * 0.2f, cx, cy + r * 0.9f)
    close()
}

private fun DrawScope.drawHeartEye(cx: Float, cy: Float, s: Float, a: Float, t: Float) {
    if (a <= 0.03f) return
    val pulse = 1f + 0.10f * sin(t * 6f)
    drawCircle(Color(0xFFFFD9E6).copy(alpha = 0.80f * a), 12.5f * s, Offset(cx, cy))
    drawPath(heartPath(cx, cy, 7.5f * s * pulse), Color(0xFFFF3D87).copy(alpha = a))
    drawCircle(Color.White.copy(alpha = 0.9f * a), 1.6f * s, Offset(cx - 3f * s, cy - 3f * s))
}

private fun DrawScope.drawStar(cx: Float, cy: Float, r: Float, a: Float) {
    if (a <= 0.03f) return
    val col = Color.White.copy(alpha = a)
    drawLine(col, Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = r * 0.45f, cap = StrokeCap.Round)
    drawLine(col, Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = r * 0.45f, cap = StrokeCap.Round)
    drawCircle(col, r * 0.42f, Offset(cx, cy))
}

private fun DrawScope.drawTear(sx: Float, sy: Float, s: Float, t: Float, a: Float, phase: Float) {
    if (a <= 0.03f) return
    val prog = ((t + phase) % 2.4f) / 2.4f
    val y = sy + prog * 46f * s
    val al = a * sm(0f, 0.1f, prog) * (1f - sm(0.7f, 1f, prog))
    if (al <= 0.02f) return
    drawLine(Color(0xFFBFE3FF).copy(alpha = 0.35f * al), Offset(sx, sy), Offset(sx, y), strokeWidth = 1.6f * s, cap = StrokeCap.Round)
    drawCircle(Color(0xFFBFE3FF).copy(alpha = 0.85f * al), 2.8f * s, Offset(sx, y))
    drawCircle(Color.White.copy(alpha = 0.9f * al), 1.0f * s, Offset(sx - 0.8f * s, y - 0.8f * s))
}

private fun DrawScope.drawSweat(cx: Float, cy0: Float, s: Float, t: Float, a: Float) {
    if (a <= 0.03f) return
    val cy = cy0 + sin(t * 3f) * 2f * s
    val p = Path().apply {
        moveTo(cx, cy - 9f * s)
        cubicTo(cx + 7f * s, cy - 1f * s, cx + 6f * s, cy + 6f * s, cx, cy + 6f * s)
        cubicTo(cx - 6f * s, cy + 6f * s, cx - 7f * s, cy - 1f * s, cx, cy - 9f * s)
        close()
    }
    drawPath(p, Color(0xFFB7E4FF).copy(alpha = 0.88f * a))
    drawPath(p, Color(0xFF6AAAD8).copy(alpha = a), style = Stroke(width = 1.1f * s))
    drawCircle(Color.White.copy(alpha = 0.9f * a), 1.4f * s, Offset(cx - 2f * s, cy + 1f * s))
}

private fun DrawScope.drawAnger(cx: Float, cy: Float, s: Float, t: Float, a: Float) {
    if (a <= 0.03f) return
    val r = 7f * s * (1f + 0.12f * sin(t * 9f))
    val col = Color(0xFFE53935).copy(alpha = a)
    for (qx in floatArrayOf(-1f, 1f)) {
        for (qy in floatArrayOf(-1f, 1f)) {
            val p = Path().apply {
                moveTo(cx + qx * r, cy + qy * r * 0.2f)
                quadraticBezierTo(cx + qx * r * 0.25f, cy + qy * r * 0.25f, cx + qx * r * 0.2f, cy + qy * r)
            }
            drawPath(p, col, style = Stroke(width = 2.3f * s, cap = StrokeCap.Round))
        }
    }
}

private fun DrawScope.drawGloom(sx: Float, sy: Float, s: Float, a: Float) {
    if (a <= 0.03f) return
    val col = Color(0xFF5B3A8C).copy(alpha = 0.38f * a)
    for (i in 0 until 7) {
        val x = sx + i * 15f * s
        val len = (14f + (i % 3) * 7f) * s
        drawLine(col, Offset(x, sy), Offset(x + 1.5f * s, sy + len), strokeWidth = 2.2f * s, cap = StrokeCap.Round)
    }
}

private val SPARKS = arrayOf(
    floatArrayOf(0.12f, 0.30f), floatArrayOf(0.22f, 0.17f), floatArrayOf(0.86f, 0.44f), floatArrayOf(0.78f, 0.28f),
    floatArrayOf(0.09f, 0.60f), floatArrayOf(0.91f, 0.68f), floatArrayOf(0.34f, 0.09f), floatArrayOf(0.66f, 0.10f)
)

/**
 * The animated character. Fills its parent: the artwork is fitted inside (never cropped, never stretched), the
 * edges melt into [fade] (the app background colour) and petals / sparkles float over everything.
 *
 * @param emotion the AI's current mood (set_emotion): happy, excited, calm, sad, love, surprised, angry, jealous, sulky, playful, worried.
 * @param speech 0..1 loudness of the assistant's own voice right now (0 = silent). Drives the lip-sync and the head nod.
 */
private fun decodeCharBitmapSafe(res: android.content.res.Resources, resId: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inScaled = false }
    return try {
        BitmapFactory.decodeResource(res, resId, opts)
    } catch (_: OutOfMemoryError) {
        try {
            BitmapFactory.decodeResource(res, resId, BitmapFactory.Options().apply { inScaled = false; inSampleSize = 2 })
        } catch (_: Throwable) { null }
    } catch (_: Throwable) { null }
}

private fun buildSoftBackdrop(src: Bitmap): Bitmap? = try {
    val bw = 96
    val bh = ((src.height.toFloat() / src.width.toFloat().coerceAtLeast(1f)) * bw).toInt().coerceIn(64, 180)
    // Two-pass downsample creates a silky-smooth blur with zero RenderScript/RenderEffect dependencies (~50 KB RAM)
    val mid = Bitmap.createScaledBitmap(src, bw * 2, bh * 2, true)
    val tiny = Bitmap.createScaledBitmap(mid, bw, bh, true)
    if (mid !== src && mid !== tiny) mid.recycle()
    tiny
} catch (_: Throwable) { null }

private class PreparedCharacter(
    val bmp: Bitmap,
    val bgBmp: Bitmap?,
    val rig: FaceRig,
    val hairW: FloatArray,
    val maskBmp: Bitmap?
)

@Composable
fun AnimeCharacter(
    resId: Int,
    modifier: Modifier = Modifier,
    speech: () -> Float = { 0f },
    emotion: String = "calm",
    fade: Color = YasminUi.Bg,
    profile: CharacterProfile = CharacterCatalog.DEFAULT,
    fillScreen: Boolean = true
) {
    val ctx = LocalContext.current
    // Decode and calibrate off the main thread so switching characters never freezes or drops frames.
    var loaded by remember(resId, profile.id) { mutableStateOf<PreparedCharacter?>(null) }
    LaunchedEffect(resId, profile.id) {
        loaded = withContext(Dispatchers.Default) {
            val bmp = decodeCharBitmapSafe(ctx.resources, resId) ?: return@withContext null
            val rig = try { calibrateFace(bmp, profile) } catch (_: Throwable) { defaultFaceRig() }
            val hairW = try { hairWeights(bmp, profile, rig) } catch (_: Throwable) { FloatArray((COLS + 1) * (ROWS + 1)) { 1f } }
            val bgBmp = buildSoftBackdrop(bmp)
            val maskBmp = if (!profile.hasBgMask) null else try {
                val id = ctx.resources.getIdentifier("yasmin_bg_mask", "drawable", ctx.packageName)
                if (id == 0) null else decodeCharBitmapSafe(ctx.resources, id)
            } catch (_: Throwable) { null }
            PreparedCharacter(bmp, bgBmp, rig, hairW, maskBmp)
        }
    }
    val prep = loaded ?: return
    if (prep.bmp.isRecycled) return
    val bmp = prep.bmp
    val rig = prep.rig
    val hairW = prep.hairW
    val maskBmp = prep.maskBmp
    val bgBmp = prep.bgBmp

    val pose = remember(resId, profile.id) { Pose() }
    val face = remember(resId, profile.id) { FloatArray(F_N) }
    val verts = remember { FloatArray((COLS + 1) * (ROWS + 1) * 2) }
    val paint = remember { Paint().apply { isFilterBitmap = true; isAntiAlias = true } }
    val bgPaint = remember { Paint().apply { isFilterBitmap = true; isAntiAlias = true } }
    val tintPaint = remember { Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) } }
    val dstRect = remember { RectF() }
    val bgRect = remember { RectF() }
    val seamPaint = remember { Paint().apply { isFilterBitmap = true; isAntiAlias = true; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) } }

    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var start = -1L
        while (true) {
            withFrameNanos { n ->
                if (start < 0L) start = n
                tick = n - start
            }
        }
    }

    val goal = remember(emotion) { faceTarget(emotion) }
    Canvas(modifier.clipToBounds()) {
        if (bmp.isRecycled || size.width <= 1f || size.height <= 1f) return@Canvas
        val time = tick / 1_000_000_000f
        pose.update(time, speech())
        // ease every face number towards the current mood (about 0.3 s), so a mood change melts instead of jumping
        for (q in 0 until F_N) face[q] += (goal[q] - face[q]) * 0.10f

        val nc = drawContext.canvas.nativeCanvas

        // ---- 1. Always-full-bleed soft blurred backdrop (same room theme edge-to-edge, zero black bars)
        val sFill = maxOf(size.width / rig.imgW, size.height / rig.imgH)
        val bgW = rig.imgW * sFill
        val bgH = rig.imgH * sFill
        val bgX = ((size.width * 0.5f - rig.bodyCenterX * sFill)).coerceIn(size.width - bgW, 0f)
        val bgY = ((size.height - bgH) * 0.12f).coerceIn(size.height - bgH, 0f)
        bgRect.set(bgX, bgY, bgX + bgW, bgY + bgH)
        if (fillScreen && bgBmp != null && !bgBmp.isRecycled) {
            try { nc.drawBitmap(bgBmp, null, bgRect, bgPaint) } catch (_: Throwable) {}
        }

        // ---- 2. Balanced character scale: natural full-body size (never zoomed/oversized)
        val sFit = minOf(size.width / rig.imgW, size.height / rig.imgH)
        val aspect = rig.imgW / rig.imgH.coerceAtLeast(1f)
        val s = if (!fillScreen) {
            sFit
        } else {
            val boost = when {
                aspect > 0.95f -> 1.24f   // wider square artwork (e.g. Sakura kimono)
                aspect > 0.65f -> 1.06f   // 3:4 portrait characters
                else -> 1.00f             // tall portrait (default Mahi)
            }
            (sFit * boost).coerceAtMost(sFill)
        }
        val fs = s * rig.faceScale
        val imgW = rig.imgW * s
        val imgH = rig.imgH * s
        val desiredOffX = size.width * 0.5f - rig.bodyCenterX * s
        val offX = if (imgW >= size.width) desiredOffX.coerceIn(size.width - imgW, 0f) else (size.width - imgW) * 0.5f
        val offY = if (imgH >= size.height) ((size.height - imgH) * 0.08f).coerceIn(size.height - imgH, 0f) else (size.height - imgH) * 0.44f

        // ---- 3. Deformed mesh (with safe static fallback on driver issues)
        var k = 0
        for (r in 0..ROWS) {
            val y = rig.imgH * r / ROWS
            for (c in 0..COLS) {
                val x = rig.imgW * c / COLS
                pose.warp(x, y, rig, hairW[r * (COLS + 1) + c])
                verts[k++] = offX + (x + pose.dx) * s
                verts[k++] = offY + (y + pose.dy) * s
            }
        }
        try {
            nc.drawBitmapMesh(bmp, COLS, ROWS, verts, 0, null, 0, paint)
        } catch (_: Throwable) {
            dstRect.set(offX, offY, offX + imgW, offY + imgH)
            try { nc.drawBitmap(bmp, null, dstRect, paint) } catch (_: Throwable) {}
        }

        // ---- slowly changing colour filter on the background only (only for artworks with matching mask)
        if (maskBmp != null && !maskBmp.isRecycled) {
            try {
                val layer = nc.saveLayerAlpha(offX, offY, offX + imgW, offY + imgH, 84)
                nc.drawBitmapMesh(maskBmp, COLS, ROWS, verts, 0, null, 0, paint)
                tintPaint.color = tintAt(time).toArgb()
                nc.drawRect(0f, 0f, size.width, size.height, tintPaint)
                nc.restoreToCount(layer)
            } catch (_: Throwable) {}
        }

        // ---- face: everything below follows the deformed picture, so it moves with the head
        fun scr(px: Float, py: Float): Offset {
            pose.warp(px, py, rig)
            return Offset(offX + (px + pose.dx) * s, offY + (py + pose.dy) * s)
        }
        val bl = blink(time)
        val lidBase = face[F_LID] + (1f - face[F_LID]) * bl
        val lidL = lidBase
        val wp = time % 3.4f
        val lidR = max(lidBase, face[F_WINK] * sm(0f, 0.15f, wp) * (1f - sm(0.9f, 1.1f, wp)))
        val eyeL = scr(rig.eyeLX, rig.eyeLY)
        val eyeR = scr(rig.eyeRX, rig.eyeRY)

        // gloom lines (jealous) sit on the forehead, under everything else
        val gl = scr(rig.gloomX, rig.gloomY)
        drawGloom(gl.x, gl.y, fs, face[F_GLOOM])

        // blush on the cheeks
        val warm = Color(0xFFFF6F8F)
        val bc = Color(0xFFFF5470).copy(alpha = 1f)
        val chL = scr(rig.cheekLX, rig.cheekLY)
        val chR = scr(rig.cheekRX, rig.cheekRY)
        drawBlush(chL.x, chL.y, fs, face[F_BLUSH], if (face[F_ANGER] > 0.5f) bc else warm)
        drawBlush(chR.x, chR.y, fs, face[F_BLUSH], if (face[F_ANGER] > 0.5f) bc else warm)

        // sparkling or heart eyes (under the eyelids, so blinks still close over them)
        val eyeOpen = 1f - lidBase * 1.2f
        if (face[F_HEART] > 0.03f) {
            drawHeartEye(eyeL.x, eyeL.y, fs, face[F_HEART] * eyeOpen.coerceIn(0f, 1f), time)
            drawHeartEye(eyeR.x, eyeR.y, fs, face[F_HEART] * eyeOpen.coerceIn(0f, 1f), time)
        }
        if (face[F_SPARK] > 0.03f) {
            val pk = face[F_SPARK] * eyeOpen.coerceIn(0f, 1f)
            val r1 = (3.6f + 1.6f * sin(time * 5f)) * fs
            val r2 = (3.6f + 1.6f * sin(time * 5f + 1.7f)) * fs
            drawStar(eyeL.x + 5f * fs, eyeL.y - 5f * fs, r1, pk)
            drawStar(eyeR.x + 5f * fs, eyeR.y - 5f * fs, r2, pk)
        }

        // eyelids: blinking + the mood's own droop / slant
        drawEyelid(eyeL.x, eyeL.y, rig.eyeRxL * s, rig.eyeRyL * s, rig.eyeTiltL + face[F_LTILT], lidL, rig.skinTop, rig.skinBot)
        drawEyelid(eyeR.x, eyeR.y, rig.eyeRxR * s, rig.eyeRyR * s, rig.eyeTiltR - face[F_LTILT], lidR, rig.skinTop, rig.skinBot)

        // eyebrows
        val bL = scr(rig.browLX, rig.browLY + face[F_BY] * rig.faceScale)
        val bR = scr(rig.browRX, rig.browRY + face[F_BY] * rig.faceScale)
        drawBrow(bL.x, bL.y, fs, true, face[F_BTILT], face[F_BROW])
        drawBrow(bR.x, bR.y, fs, false, face[F_BTILT], face[F_BROW])

        // mouth (mood shape + lip-sync)
        val mp = scr(rig.mouthX, rig.mouthY)
        drawMouth(mp.x, mp.y, fs, rig.mouthTiltDeg, rig.skinMouth, pose.mouth, time, face)

        // extras: tears, sweat drop, anger mark
        val tL = scr(rig.tearLX, rig.tearLY)
        val tR = scr(rig.tearRX, rig.tearRY)
        drawTear(tL.x, tL.y, fs, time, face[F_TEAR], 0f)
        drawTear(tR.x, tR.y, fs, time, face[F_TEAR], 1.1f)
        val sw = scr(rig.sweatX, rig.sweatY)
        drawSweat(sw.x, sw.y, fs, time, face[F_SWEAT])
        val an = scr(rig.angerX, rig.angerY)
        drawAnger(an.x, an.y, fs, time, face[F_ANGER])

        // ---- seamlessly blend character image borders into the blurred backdrop + subtle top/bottom scrim for controls
        if (fillScreen) {
            if (bgBmp != null && !bgBmp.isRecycled) {
                // Feather top edge where character image starts inside the screen
                if (offY > 1f) {
                    val seam = (imgH * 0.08f).coerceAtLeast(36f)
                    val topEnd = (offY + seam).coerceAtMost(size.height)
                    try {
                        val layer = nc.saveLayer(0f, offY - 1f, size.width, topEnd, null)
                        nc.drawBitmap(bgBmp, null, bgRect, bgPaint)
                        seamPaint.shader = LinearGradient(0f, offY, 0f, topEnd, android.graphics.Color.BLACK, android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP)
                        nc.drawRect(0f, offY - 1f, size.width, topEnd, seamPaint)
                        seamPaint.shader = null
                        nc.restoreToCount(layer)
                    } catch (_: Throwable) {}
                }
                // Feather bottom edge where character image ends inside the screen
                val imgBot = offY + imgH
                if (imgBot < size.height - 1f) {
                    val seam = (imgH * 0.08f).coerceAtLeast(36f)
                    val botStart = (imgBot - seam).coerceAtLeast(0f)
                    try {
                        val layer = nc.saveLayer(0f, botStart, size.width, imgBot + 1f, null)
                        nc.drawBitmap(bgBmp, null, bgRect, bgPaint)
                        seamPaint.shader = LinearGradient(0f, botStart, 0f, imgBot, android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK, Shader.TileMode.CLAMP)
                        nc.drawRect(0f, botStart, size.width, imgBot + 1f, seamPaint)
                        seamPaint.shader = null
                        nc.restoreToCount(layer)
                    } catch (_: Throwable) {}
                }
            }
            val topFade = size.height * 0.14f
            val botFade = size.height * 0.18f
            drawRect(Brush.verticalGradient(listOf(fade.copy(alpha = 0.58f), Color.Transparent), startY = 0f, endY = topFade), Offset.Zero, Size(size.width, topFade))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, fade.copy(alpha = 0.68f)), startY = size.height - botFade, endY = size.height), Offset(0f, size.height - botFade), Size(size.width, botFade))
        } else {
            val fv = imgH * 0.10f
            drawRect(Brush.verticalGradient(listOf(fade, Color.Transparent), startY = offY, endY = offY + fv), Offset(0f, offY), Size(size.width, fv))
            val fb = imgH * 0.10f
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, fade), startY = offY + imgH - fb, endY = offY + imgH), Offset(0f, offY + imgH - fb), Size(size.width, fb))
            if (offX > 1f) {
                val fh = imgW * 0.06f
                drawRect(Brush.horizontalGradient(listOf(fade, Color.Transparent), startX = offX, endX = offX + fh), Offset(offX, offY), Size(fh, imgH))
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, fade), startX = offX + imgW - fh, endX = offX + imgW), Offset(offX + imgW - fh, offY), Size(fh, imgH))
                drawRect(fade, Offset(0f, 0f), Size(offX, size.height))
                drawRect(fade, Offset(offX + imgW, 0f), Size(size.width - offX - imgW, size.height))
            }
        }

        // ---- cherry petals drifting down from the blossom tree (top right)
        for (i in 0 until 16) {
            val fx = (i * 0.6180339f) % 1f
            val speed = 0.030f + 0.028f * ((i * 7) % 5) / 5f
            val prog = (time * speed + fx * 1.7f) % 1.15f
            val py = (prog - 0.08f) * size.height * 0.9f
            val px = size.width * (0.42f + 0.62f * fx) - prog * size.width * 0.24f + sin(time * 0.9f + i) * 14.dp.toPx()
            val a = sm(0f, 0.08f, prog) * sm(1.15f, 1.0f, prog)
            val rr = (3.4f + (i % 3) * 1.4f).dp.toPx()
            withTransform({ translate(px, py); rotate(time * 38f * (1 + i % 3) + i * 40f, Offset.Zero) }) {
                drawOval(Color(0xFFFFB3CE).copy(alpha = a * 0.85f), Offset(-rr, -rr * 0.55f), Size(2f * rr, 1.1f * rr))
                drawOval(Color.White.copy(alpha = a * 0.45f), Offset(-rr * 0.5f, -rr * 0.3f), Size(rr, rr * 0.45f))
            }
        }

        // ---- twinkling sparkles
        for (i in SPARKS.indices) {
            val v = sin(time * 1.6f + i * 1.3f)
            val a = if (v > 0f) v * v else 0f
            if (a < 0.02f) continue
            val cx = size.width * SPARKS[i][0]
            val cy = size.height * SPARKS[i][1]
            val rr = (3f + 5f * a).dp.toPx()
            val col = Color.White.copy(alpha = a * 0.9f)
            drawLine(col, Offset(cx - rr, cy), Offset(cx + rr, cy), strokeWidth = 1.4f.dp.toPx(), cap = StrokeCap.Round)
            drawLine(col, Offset(cx, cy - rr), Offset(cx, cy + rr), strokeWidth = 1.4f.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color(0xFFBFE6FF).copy(alpha = a * 0.5f), rr * 0.45f, Offset(cx, cy))
        }
    }
}
