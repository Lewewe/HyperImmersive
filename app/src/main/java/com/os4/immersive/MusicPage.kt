// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperImmersive, https://github.com/Lewewe/HyperImmersive)
package com.os4.immersive

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.animation.PathInterpolator
import kotlin.math.max
import kotlin.math.min

/**
 * StandBy's first page: the music. For now the artwork and how it moves.
 *
 * - Playing, the cover stands at full size; paused, it sinks back to [PAUSED_SCALE] with its
 *   shadow, the way Apple Music's Now Playing does - with a little overshoot each way.
 * - A new track: the old cover shrinks and fades as the new one grows in from [SWAP_FROM].
 *   A refreshed picture of the same track (a sharper copy arriving late) is swapped in place,
 *   with no animation - the key, not the bitmap, says whether the song changed.
 * - No music: a placeholder square in the cover's place.
 */
class MusicPage(private val context: android.content.Context, private val dens: Float,
                private val invalidate: () -> Unit) {

    /**
     * HyperOS's own transport icons, read out of SystemUI: the animated vectors its media card
     * uses (MediaActionsKt.getStandardAction / MiuiMediaActionButtonUtils) - pause shown while
     * playing and play while paused, each morphing in when it is put up, and next/previous
     * playing their nudge when tapped. Plain AnimatedVectorDrawables, so another app can
     * inflate them from SystemUI's resources. Missing ones fall back to drawn shapes.
     */
    private val sysui = runCatching {
        context.createPackageContext("com.android.systemui", 0)
    }.getOrNull()
    private val iconCallback = object : android.graphics.drawable.Drawable.Callback {
        override fun invalidateDrawable(who: android.graphics.drawable.Drawable) = invalidate()
        override fun scheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable, `when`: Long) {
            main.postAtTime(what, who, `when`)
        }
        override fun unscheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable) {
            main.removeCallbacks(what, who)
        }
    }

    private fun hyperIcon(name: String): android.graphics.drawable.Drawable? = runCatching {
        val ctx = sysui ?: return null
        val id = ctx.resources.getIdentifier(name, "drawable", "com.android.systemui")
        if (id == 0) null else ctx.getDrawable(id)?.mutate()?.apply {
            setTint(Color.WHITE)
            callback = iconCallback
        }
    }.getOrNull()

    private val prevIcon = hyperIcon("ic_media_prev")
    private val nextIcon = hyperIcon("ic_media_next")
    private var playIcon: android.graphics.drawable.Drawable? = null
    /** Which state [playIcon] was put up for; a change puts up the other and starts it. */
    private var playIconFor: Boolean? = null

    private fun start(d: android.graphics.drawable.Drawable?) {
        // Idle, it is put up as it ends: its morph runs on the render thread at the full rate.
        (d as? android.graphics.drawable.Animatable)?.let { it.stop(); it.start(); if (idle) it.stop() }
    }

    private fun playIconFor(running: Boolean): android.graphics.drawable.Drawable? {
        if (playIconFor != running) {
            playIconFor = running
            playIcon = hyperIcon(if (running) "ic_media_pause_animation" else "ic_media_play_animation")
            start(playIcon)
        }
        return playIcon
    }

    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
    }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 255, 255, 255)
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
    }
    private val rect = RectF()
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val iconPath = android.graphics.Path()
    /** Buttons in page coordinates as last drawn: prev, play/pause, next, lyrics. */
    private val buttons = Array(4) { RectF() }
    private var pressed = -1
    private val m = Matrix()

    private class Cover(var bitmap: Bitmap, val key: String, val title: String, val artist: String) {
        /** Worked out once per picture, not per frame: its shader and its shadow's colour. */
        var shader: BitmapShader? = null
        var tint = Color.BLACK
        var madeFor: Bitmap? = null
    }

    private var current: Cover? = null
    private var outgoing: Cover? = null
    /** 0..1 through a track change; 1 when nothing is changing. */
    private var swap = 1f
    private var swapAnim: ValueAnimator? = null

    /** 1 playing, [PAUSED_SCALE] paused. */
    private var playScale = 1f
    private var playTarget = 1f
    private var playAnim: ValueAnimator? = null

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val clear = Runnable { if (!MediaArt.shown && current != null) changeTo(null) }

    /** When the track last changed; see [looksRunning]. */
    private var trackChangedAt = 0L
    private val resync = Runnable { sync() }

    /**
     * Playing, as the page shows it: a player can report a pause for a moment as it starts the
     * next track (YouTube Music does), and the cover shrank and grew back on every change.
     */
    private fun looksRunning() = MediaArt.running ||
        android.os.SystemClock.uptimeMillis() - trackChangedAt < TRACK_SETTLE_MS

    fun sync() {
        val art = MediaArt.art
        val key = MediaArt.key
        val cur = current
        if (!MediaArt.shown || art == null) {
            // Players pass through a state-less moment on play/pause; only a lasting one clears.
            if (cur != null) {
                main.removeCallbacks(clear)
                main.postDelayed(clear, 1500L)
            }
        } else {
            main.removeCallbacks(clear)
        }
        if (!MediaArt.shown || art == null) {
            Unit
        } else if (cur == null || cur.key != key) {
            if (cur != null) trackChangedAt = android.os.SystemClock.uptimeMillis()
            changeTo(Cover(art, key, MediaArt.title, MediaArt.artist))
        } else {
            cur.bitmap = art
        }
        // A pause still within the settle time is looked at again once it is over.
        main.removeCallbacks(resync)
        if (!MediaArt.running && looksRunning()) main.postDelayed(resync, TRACK_SETTLE_MS)
        val target = if (looksRunning()) 1f else PAUSED_SCALE
        if (target != playTarget) {
            playTarget = target
            playAnim?.cancel()
            if (idle) { playScale = target; invalidate(); return }
            playAnim = ValueAnimator.ofFloat(playScale, target).apply {
                duration = 560
                interpolator = PathInterpolator(0.34f, 1.3f, 0.64f, 1f)
                addUpdateListener { playScale = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }

    /** First look: no animation, the page simply has what is playing. */
    fun snap() {
        sync()
        swapAnim?.cancel(); swap = 1f; outgoing = null
        playAnim?.cancel(); playScale = playTarget
    }

    // ------------------------------------------------------------------ flip

    /**
     * HyperOS's track-change flip (MiuiMediaAlbumAnimationUtils + miuix FlipAnimation): the cover
     * turns half a turn about its vertical axis on a Folme spring (damping 0.72, response 0.5s),
     * forwards for next and backwards for previous; the new artwork takes over the face as it
     * passes edge-on (90°), and the back half is drawn mirrored back so it reads the right way.
     */
    private var flipAngle = 0f
    private var flipTarget = 0f
    private var flipVelocity = 0f
    private var flipLastNs = 0L
    /** Shown until the flip passes edge-on, then [current] takes the face. */
    private var flipFrom: Cover? = null
    private var flipFromAngle = 0f
    private val camera = android.graphics.Camera()
    private val flipMatrix = Matrix()

    private fun startFlip(from: Cover, dir: Int) {
        // Land on the next multiple of 180 in the direction of travel, like FlipAnimation.
        flipTarget = (kotlin.math.round(flipTarget / 180f) + dir) * 180f
        flipFrom = from
        flipFromAngle = flipAngle
        flipLastNs = 0L
        invalidate()
    }

    /** One step of the spring, on the frame clock. */
    private fun stepFlip() {
        if (flipAngle == flipTarget && flipVelocity == 0f) return
        val now = System.nanoTime()
        val dt = if (flipLastNs == 0L) 1f / 120f else ((now - flipLastNs) / 1e9f).coerceIn(0f, 1f / 30f)
        flipLastNs = now
        val k = (2f * Math.PI.toFloat() / FLIP_RESPONSE).let { it * it }
        val damp = 4f * Math.PI.toFloat() * FLIP_DAMPING / FLIP_RESPONSE
        var t = 0f
        while (t < dt) {
            val h = minOf(1f / 480f, dt - t)
            val a = -k * (flipAngle - flipTarget) - damp * flipVelocity
            flipVelocity += a * h
            flipAngle += flipVelocity * h
            t += h
        }
        if (kotlin.math.abs(flipAngle - flipTarget) < 0.05f && kotlin.math.abs(flipVelocity) < 1f) {
            flipAngle = flipTarget
            flipVelocity = 0f
        }
        if (flipFrom != null && kotlin.math.abs(flipAngle - flipFromAngle) >= 90f) flipFrom = null
        invalidate()
    }

    /** The cover's turn about its own vertical axis through [cx], [cy]. */
    private fun flipMatrix(cx: Float, cy: Float): Matrix? {
        val a = flipAngle % 360f
        if (a == 0f) return null
        camera.save()
        // View's default camera distance: 1280dp, in Camera's 72-per-inch units.
        camera.setLocation(0f, 0f, -1280f * dens / 72f)
        camera.rotateY(-a)
        camera.getMatrix(flipMatrix)
        camera.restore()
        val norm = ((a % 360f) + 360f) % 360f
        // Past edge-on the back is facing: mirror it back (FlipAnimation's scaleX = -1).
        if (norm > 90f && norm < 270f) flipMatrix.preScale(-1f, 1f)
        flipMatrix.preTranslate(-cx, -cy)
        flipMatrix.postTranslate(cx, cy)
        return flipMatrix
    }

    /**
     * StandBy is idle at its slowest refresh: a change is shown as it ends, not animated - a
     * flip or glide drawn once a second only shows its first frame for a while.
     */
    var idle = false
        set(v) { field = v; flow.idle = v }

    private fun changeTo(next: Cover?) {
        if (idle) {
            swapAnim?.cancel()
            swap = 1f
            outgoing = null
            current = next
            invalidate()
            return
        }
        val prev = current
        if (prev != null && next != null) {
            val recent = android.os.SystemClock.uptimeMillis() - MediaArt.lastSkipAt < 3000
            startFlip(prev, if (recent) MediaArt.lastSkip else 1)
        }
        outgoing = current
        current = next
        swapAnim?.cancel()
        swap = 0f
        swapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 620
            interpolator = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
            addUpdateListener { swap = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (swapAnim === a) outgoing = null
                }
            })
            start()
        }
    }

    private var hdrOn = false

    /**
     * The window can go above white while the lyric is open with the HDR highlight on.
     * shortcut: armed for as long as the lyric is open, not only around a glowing word as
     * LyricWindow does; arm it per word if HDR's dimming of the rest ever shows.
     */
    private fun hdrWindow(on: Boolean) {
        if (on == hdrOn) return
        val win = (context as? android.app.Activity)?.window ?: return
        hdrOn = on
        win.colorMode = if (on) android.content.pm.ActivityInfo.COLOR_MODE_HDR
            else android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
        win.setDesiredHdrHeadroom(if (on) LyricsFlow.HDR_HEADROOM else 0f)
    }

    /**
     * @param enter the page's share of StandBy's entrance (0..1)
     */
    fun draw(c: Canvas, w: Float, h: Float, enter: Float) {
        if (enter <= 0f) return
        // The layout is sized from h for a phone's ~2.2:1 page; on a squarer one (a tablet's
        // ~1.41:1) it is laid out in a 2:1 band across the middle, or the title has no room.
        val band = min(h, w / 2f)
        bandTop = (h - band) / 2f
        // The backdrop fills the whole page, in the band's coordinates: XIL's glass samples it there.
        flow.page.set(0f, -bandTop, w, h - bandTop)
        flow.backdropArt = Prefs.blurBackdrop(context)
        flow.xil = Prefs.xil(context)
        flow.hdr = Prefs.hdr(context)
        hdrWindow(flow.hdr && lyricsWanted)
        c.save()
        c.translate(0f, bandTop)
        drawBand(c, w, band, enter)
        c.restore()
    }

    /** Where [draw]'s band starts: touches are taken into it. */
    private var bandTop = 0f

    private fun drawBand(c: Canvas, w: Float, h: Float, enter: Float) {
        stepLyrics()
        val side = h * 0.70f
        // The same gap to the left edge as above and below the cover.
        val cx = (h - side) / 2f + side / 2f
        val cy = h / 2f
        val radius = side * 0.08f
        val base = (1.14f - 0.14f * enter) * playScale

        stepFlip()
        val out = outgoing
        val cur = current
        val inT = if (out == null) swap else ((swap - 0.15f) / 0.85f).coerceIn(0f, 1f)
        val beside = beside()
        val column = column()
        // The cover gives way to the lyric, and back. Beside it, it is drawn over the lyric
        // further down, shrinking into the lyrics button's place instead - or, in the column
        // style, it stays where it is.
        if (!beside || column) layer(c, coverNode, w, h, cx, cy, if (column) 1f else 1f - lyricsT) { cc ->
            drawCover(cc, w, h, enter, side, radius, base, out, cur, inT, cx, cy, 1f)
        }

        // Title and artist beside the cover; they follow the cover's swap, sliding up a little.
        val textLeft = cx + side / 2f + h * 0.08f
        val textW = w - textLeft - h * 0.08f
        // Clear of the front camera, which sits on this short edge of the turned page.
        if (column) {
            // Between the artist and the bar, which have moved apart for it (see [colOpen]).
            val top = titleBase(h) + h * 0.055f * textK() * 1.4f + h * 0.05f
            val bottom = barY(h) - h * 0.05f
            layer(c, lyricsNode, w, h, textLeft + textW / 2f, (top + bottom) / 2f, lyricsT) { lc ->
                lc.save()
                lc.clipRect(textLeft, top, textLeft + textW, bottom)
                drawLyric(lc, textLeft, top, textLeft + textW, bottom, enter, h * 0.055f)
                lc.restore()
            }
        } else {
            val lyricsLeft = max(h * 0.08f, cameraDepth + 12f * dens)
            val lyricsRight = textLeft - h * 0.06f
            layer(c, lyricsNode, w, h, (lyricsLeft + lyricsRight) / 2f, h / 2f, lyricsT) { lc ->
                drawLyric(lc, lyricsLeft, 0f, lyricsRight, h, enter, h * 0.055f)
            }
        }
        drawLyricsButton(c, textLeft, textW, h, enter)
        // Beside it: the cover over the lyric on its way into the button's place, and resting there.
        if (beside && !column) drawCover(c, w, h, enter, side, radius, base, out, cur, inT,
            lerp(cx, textLeft + lyricsSide(h) * THUMB / 2f, lyricsT), lerp(cy, titleMidY(h), lyricsT),
            lerp(1f, lyricsSide(h) * THUMB / (side * base), lyricsT))
        // The old title slides up as it fades, from where it stood - not from one step above it.
        val outT = (swap / 0.5f).coerceIn(0f, 1f)
        drawText(c, out, textLeft, textW, h, enter * (1f - outT), -outT)
        drawText(c, cur, textLeft, textW, h, enter * inT, 1f - inT)
        drawProgress(c, textLeft, textW, h, enter * (if (cur != null || out != null) 1f else 0f))
        drawControls(c, textLeft, textW, h, enter)
        // In the column style the title row goes up under the status cluster: the bars move down
        // to the controls' right end, as the lyrics button does to their left.
        // It changes places faded, shrunk and blurred as the button does; in the row it is the
        // button's size.
        val vo = colOpen()
        val box = h * VIS_W
        val tx = textLeft + textW - box / 2f
        val ty = titleBase(h) - h * 0.075f * textK() * 0.36f
        // The button's mask blur is drawn in its path's units, scaled up with it.
        val visBlur = BUTTON_BLUR_DP * lyricsIcon.scale(lyricsSide(h))
        layer(c, visTitleNode, w, h, tx, ty, (1f - 2f * vo).coerceIn(0f, 1f), visBlur) { vc ->
            drawVisualizer(vc, tx, ty, box, enter)
        }
        val rx = textLeft + textW * (1f - ROW_ROOM / 2f)
        val ry = controlsY(h)
        layer(c, visRowNode, w, h, rx, ry, (2f * vo - 1f).coerceIn(0f, 1f), visBlur) { vc ->
            drawVisualizer(vc, rx, ry, lyricsSide(h), enter)
        }
    }

    /** The cover at [cx], [cy], [k] times its size: through a flip, a track change, or none. */
    private fun drawCover(cc: Canvas, w: Float, h: Float, enter: Float, side: Float, radius: Float,
                          base0: Float, out: Cover?, cur: Cover?, inT: Float, cx: Float, cy: Float, k: Float) {
        val base = base0 * k
        val flipping = flipFrom != null || flipAngle % 360f != 0f
        val fm = flipMatrix(cx, cy)
        if (fm != null) { cc.save(); cc.concat(fm) }
        if (flipping && current != null) {
            // The flip carries the change: one cover, whichever face is up, no crossfade.
            val face = flipFrom ?: current!!
            cover(cc, face, cx, cy, side, radius, base, enter)
        } else if (out != null) {
            // The old cover gives way: down to SWAP_TO and out over the first two thirds.
            val t = (swap / 0.66f).coerceIn(0f, 1f)
            cover(cc, out, cx, cy, side, radius, base * (1f - (1f - SWAP_TO) * t),
                enter * (1f - t))
        }
        if (flipping && cur != null) {
            Unit
        } else if (cur != null) {
            cover(cc, cur, cx, cy, side, radius, base * (SWAP_FROM + (1f - SWAP_FROM) * inT),
                enter * inT)
        } else {
            val s = base * (SWAP_FROM + (1f - SWAP_FROM) * inT)
            rect.set(cx - side * s / 2, cy - side * s / 2, cx + side * s / 2, cy + side * s / 2)
            placeholder.color = Color.argb((60 * enter * inT).toInt(), 255, 255, 255)
            cc.drawRoundRect(rect, radius * s, radius * s, placeholder)
        }
        if (fm != null) cc.restore()
    }

    // ------------------------------------------------------------------ progress

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        isFakeBoldText = false
    }
    private val bar = RectF()
    /** 0..1 how thick the bar is drawn: 1 while a finger is on it, like HyperOS's seek bar. */
    private var grip = 0f
    private var gripAnim: ValueAnimator? = null
    /** The fraction a finger is holding, or NaN. */
    private var scrub = Float.NaN
    /** After a seek, the fraction to show until the player reports the new position. */
    private var seekHold = Float.NaN
    private var seekHoldUntil = 0L

    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * HyperOS 4's own seek bar look: HyperProgressSeekBar draws its track through a RuntimeShader
     * (raw/music_player_tracker) with a glowing head texture (miuix_hyper_progressbar_light_head).
     * Both are read from SystemUI at run time, as the icons are, and set up the way the widget
     * sets them up; the fill and glow are then exactly the system's.
     */
    private val trackShader: android.graphics.RuntimeShader? by lazy {
        runCatching {
            val res = sysui!!.resources
            val raw = res.getIdentifier("music_player_tracker", "raw", "com.android.systemui")
            val img = res.getIdentifier("miuix_hyper_progressbar_light_head", "drawable",
                "com.android.systemui")
            val src = res.openRawResource(raw).bufferedReader().use { it.readText() }
            val head = android.graphics.BitmapFactory.decodeResource(res, img)
            android.graphics.RuntimeShader(src).apply {
                setInputShader("uTex", BitmapShader(head, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                setFloatUniform("uHeadSize", head.width.toFloat(), head.height.toFloat())
                // The gain below brightens the bar; the head's glow is held back so the brighter
                // bar does not make it glare - [GLOW] of the system's own strength.
                setFloatUniform("uHeadGlowAlpha", GLOW / BAR_GAIN)
                setFloatUniform("uTime", 0f)
                setIntUniform("uIsRtl", 0)
            }
        }.getOrNull()
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barGain = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(
        floatArrayOf(BAR_GAIN, 0f, 0f, 0f, 0f, 0f, BAR_GAIN, 0f, 0f, 0f, 0f, 0f, BAR_GAIN, 0f, 0f,
            0f, 0f, 0f, BAR_GAIN, 0f)))

    /**
     * HyperOS's media card seek row (miui_media_session: HyperProgressSeekBar between
     * media_elapsed_time and media_total_time): elapsed time, the bar, total time on one line.
     * The bar is a 6dp capsule on a #1affffff track, its fill fading up towards a bright,
     * softly glowing head. Kept from before: the bar grows while a finger scrubs it.
     */
    /** The fraction last drawn, and a glide from [glideFrom] begun at [glideAt]. */
    private var barF = Float.NaN
    private var glideFrom = 0f
    private var glideAt = 0L
    private val glideEase = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)

    /** The last known length, held across the moment a new track reports none yet. */
    private var lastDuration = 0L
    private var lastDurationAt = 0L

    private fun drawProgress(c: Canvas, left: Float, width: Float, h: Float, alpha: Float) {
        // The bar stays up through a track change: it does not fade with the title, and a new
        // track that has not reported its length yet keeps the old one for a moment.
        val now0 = android.os.SystemClock.uptimeMillis()
        var d = MediaArt.duration
        if (d > 0L) { lastDuration = d; lastDurationAt = now0 }
        else if (now0 - lastDurationAt < 2000L) d = lastDuration
        if (alpha <= 0f || d <= 0L || width <= 0f) { bar.setEmpty(); return }
        val y = barY(h)
        val barLeft = left
        val barRight = left + width
        bar.set(barLeft, y - h * 0.04f, barRight, y + h * 0.04f)
        val now = android.os.SystemClock.uptimeMillis()
        val live = MediaArt.positionNow().toFloat() / d
        if (!seekHold.isNaN() && (now > seekHoldUntil || kotlin.math.abs(live - seekHold) < 0.01f)) {
            seekHold = Float.NaN
        }
        val target = (if (!scrub.isNaN()) scrub else if (!seekHold.isNaN()) seekHold else live)
            .coerceIn(0f, 1f)
        // A jump the bar did not move itself (the previous track, a new song starting over)
        // glides there instead of snapping, as HyperOS's bar runs back to 0; a finger's never.
        if (!idle && scrub.isNaN() && !barF.isNaN() && kotlin.math.abs(target - barF) > GLIDE_JUMP &&
            now - glideAt >= GLIDE_MS) {
            glideFrom = barF
            glideAt = now
        }
        val g = ((now - glideAt) / GLIDE_MS.toFloat()).coerceIn(0f, 1f)
        val f = if (scrub.isNaN() && g < 1f) {
            glideFrom + (target - glideFrom) * glideEase.getInterpolation(g)
        } else target
        barF = f

        // The column style thins the bar for the lyric's room.
        val thick = dens * (6f + 6f * grip) * lerp(1f, COL_THIN, colOpen())
        val r = thick / 2f
        val rs = trackShader
        if (rs != null) {
            // The widget is 38dp tall around a 6dp track; the head's glow fills that height.
            val cw = barRight - barLeft
            val ch = thick * 38f / 6f
            rs.setFloatUniform("uResolution", cw, ch)
            rs.setFloatUniform("uTrackCanvasSize", cw, ch)
            rs.setFloatUniform("uTrackPosition", 0f, ch / 2f)
            rs.setFloatUniform("uTrackSize", cw, thick)
            rs.setFloatUniform("uTrackProgress", f)
            trackPaint.shader = rs
            // The shader fills at 0.6 and the widget then draws it at 128/255 (dark style):
            // on the blurred backdrop that read dim. Full paint alpha, and the shader's output
            // lifted by [BAR_GAIN] (rgb and alpha alike - it is premultiplied white).
            trackPaint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
            trackPaint.colorFilter = barGain
            c.save()
            c.translate(barLeft, y - ch / 2f)
            c.drawRect(0f, 0f, cw, ch, trackPaint)
            c.restore()
        } else drawOwnTrack(c, barLeft, barRight, y, thick, r, f, alpha)

        // Under the bar, small, at its two ends - the earlier layout, which the user preferred.
        // The column style drops them for the lyric's room.
        val timeA = alpha * (1f - colOpen())
        if (timeA <= 0f) return
        timePaint.textSize = h * 0.034f
        timePaint.color = Color.argb(((170 + 70 * grip) * timeA).toInt(), 255, 255, 255)
        val ty = y + thick / 2f + h * 0.05f
        timePaint.textAlign = Paint.Align.LEFT
        c.drawText(clock((f * d).toLong()), barLeft, ty, timePaint)
        timePaint.textAlign = Paint.Align.RIGHT
        c.drawText(clock(d), barRight, ty, timePaint)
        timePaint.textAlign = Paint.Align.LEFT
    }

    /** The fallback when SystemUI's shader cannot be had. */
    private fun drawOwnTrack(c: Canvas, barLeft: Float, barRight: Float, y: Float, thick: Float,
                             r: Float, f: Float, alpha: Float) {
        track.strokeWidth = thick
        track.shader = null
        track.color = Color.argb((38 * alpha).toInt(), 255, 255, 255)
        c.drawLine(barLeft + r, y, barRight - r, y, track)
        val head = barLeft + r + (barRight - barLeft - thick) * f
        if (f > 0f) {
            // Normal 128, pressed 230 - HyperProgressSeekBar's progressAlpha / progressPressedAlpha.
            val a = (128 + (230 - 128) * grip) / 255f * alpha
            track.shader = android.graphics.LinearGradient(barLeft, y, head + r, y,
                Color.argb((255 * a * 0.45f).toInt(), 255, 255, 255),
                Color.argb((255 * a).toInt(), 255, 255, 255), Shader.TileMode.CLAMP)
            c.drawLine(barLeft + r, y, head, y, track)
            track.shader = null
            glow.color = Color.argb((255 * alpha).toInt(), 255, 255, 255)
            glow.setShadowLayer(dens * 6f, 0f, 0f, Color.argb((200 * alpha).toInt(), 255, 255, 255))
            c.drawCircle(head, y, r, glow)
        }
    }

    private fun clock(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60)
        else "%02d:%02d".format(t / 60, t % 60)
    }

    private fun setGrip(on: Boolean) {
        gripAnim?.cancel()
        gripAnim = ValueAnimator.ofFloat(grip, if (on) 1f else 0f).apply {
            duration = 220
            interpolator = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
            addUpdateListener { grip = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** A finger down on the bar (with some slack around it) starts a scrub. */
    fun scrubStart(x: Float, y0: Float): Boolean {
        if (bar.isEmpty) return false
        val y = y0 - bandTop
        // The open column style brings the controls up close under the bar: no slack over them.
        val slackY = bar.height() * (1f - colOpen())
        if (y < bar.top - slackY || y > bar.bottom + slackY ||
            x < bar.left - slackY || x > bar.right + slackY) return false
        setGrip(true)
        scrubMove(x)
        return true
    }

    fun scrubMove(x: Float) {
        scrub = ((x - bar.left) / bar.width()).coerceIn(0f, 1f)
        invalidate()
    }

    fun scrubEnd(commit: Boolean) {
        val f = scrub
        scrub = Float.NaN
        setGrip(false)
        if (!commit || f.isNaN()) return
        val d = MediaArt.duration
        if (d <= 0L) return
        seekHold = f
        seekHoldUntil = android.os.SystemClock.uptimeMillis() + 1500
        MediaArt.seekTo((f * d).toLong())
    }

    /**
     * Centred under the progress bar, play/pause in the middle and previous/next an equal
     * [SKIP_SPREAD] of the bar's width to either side - the row mirrors the bar above it.
     */
    private fun drawControls(c: Canvas, left0: Float, width0: Float, h: Float, enter: Float) {
        val size = h * 0.11f
        val y = controlsY(h)
        // Beside the cover, the lyrics button comes down to the row's left end: the row slides
        // right to make room for it.
        // In the column style the visualizer comes down to its right end too.
        val room = width0 * ROW_ROOM * open()
        val left = left0 + room
        val width = width0 - room - (if (Spectrum.connected) width0 * ROW_ROOM * colOpen() else 0f)
        icon.alpha = (255 * enter).toInt()
        for (i in 0..2) {
            val cx = when (i) {
                0 -> left + width * (0.5f - SKIP_SPREAD)
                1 -> left + width / 2f
                else -> left + width * (0.5f + SKIP_SPREAD)
            }
            buttons[i].set(cx - size, y - size, cx + size, y + size)
            val k = if (pressed == i) 0.85f else 1f
            c.save()
            c.scale(k, k, cx, y)
            val d = when (i) {
                0 -> prevIcon
                1 -> playIconFor(looksRunning())
                else -> nextIcon
            }
            if (d != null) {
                val half = size * 0.6f
                d.setBounds((cx - half).toInt(), (y - half).toInt(), (cx + half).toInt(), (y + half).toInt())
                d.alpha = (255 * enter).toInt()
                d.draw(c)
            } else when (i) {
                0 -> { triangle(c, cx + size * 0.05f, y, size * 0.45f, -1); triangle(c, cx - size * 0.4f, y, size * 0.45f, -1) }
                1 -> if (MediaArt.running) {
                    val bw = size * 0.22f
                    c.drawRoundRect(cx - size * 0.38f, y - size * 0.45f, cx - size * 0.38f + bw,
                        y + size * 0.45f, bw / 3, bw / 3, icon)
                    c.drawRoundRect(cx + size * 0.38f - bw, y - size * 0.45f, cx + size * 0.38f,
                        y + size * 0.45f, bw / 3, bw / 3, icon)
                } else triangle(c, cx - size * 0.25f, y, size * 0.6f, 1)
                else -> { triangle(c, cx - size * 0.05f, y, size * 0.45f, 1); triangle(c, cx + size * 0.4f, y, size * 0.45f, 1) }
            }
            c.restore()
        }
    }

    /** A triangle pointing [dir] (1 right, -1 left) with its flat side at [x]. */
    private fun triangle(c: Canvas, x: Float, y: Float, len: Float, dir: Int) {
        iconPath.reset()
        iconPath.moveTo(x, y - len * 0.6f)
        iconPath.lineTo(x + dir * len, y)
        iconPath.lineTo(x, y + len * 0.6f)
        iconPath.close()
        c.drawPath(iconPath, icon)
    }

    /** Which button is under a page point, or -1. */
    fun buttonAt(x: Float, y: Float) = buttons.indexOfFirst { it.contains(x, y - bandTop) }

    fun press(i: Int) { pressed = i; invalidate() }

    fun release(i: Int, fire: Boolean) {
        pressed = -1
        invalidate()
        if (!fire) return
        if (i == 0) start(prevIcon) else if (i == 2) start(nextIcon)
        when (i) {
            3 -> toggleLyrics()
            0 -> MediaArt.previous()
            1 -> MediaArt.playPause()
            2 -> MediaArt.next()
        }
    }

    private fun drawText(c: Canvas, cover: Cover?, left: Float, width: Float, h: Float,
                         alpha: Float, rise: Float) {
        val title = cover?.title ?: if (cover == null && current == null && outgoing == null)
            context.getString(R.string.music_not_playing) else return
        if (alpha <= 0f || width <= 0f) return
        val dy = rise * h * 0.04f
        // The lyrics button stands where the title starts (or the cover shrunk into its place);
        // the title makes room for it, more for the cover, which is the larger. In the column
        // style nothing takes the button's place: the title takes the room back.
        val room = if (column()) lyricsRoom(h) * (1f - lyricsT)
            else lyricsRoom(h) + lyricsSide(h) * (THUMB - 1f) * open()
        @Suppress("NAME_SHADOWING") val left = left + room
        @Suppress("NAME_SHADOWING") val width = width - room
        titlePaint.textSize = h * 0.075f * textK()
        artistPaint.textSize = h * 0.055f * textK()
        titlePaint.alpha = (255 * alpha).toInt()
        artistPaint.alpha = (170 * alpha).toInt()
        // The title gives up the visualizer's corner on its right, while the bars are there.
        // Open in the column style it goes up level with the status ring (48dp in from the
        // edge, see StandbyView.drawStatus): it stops short of it.
        val ring = max(0f, 56f * dens - h * 0.08f) * colOpen()
        val titleW = (if (Spectrum.connected) width - h * (VIS_W + 0.03f) * (1f - colOpen()) else width) - ring
        val t = TextUtils.ellipsize(title, titlePaint, titleW, TextUtils.TruncateAt.END).toString()
        val base = titleBase(h)
        c.drawText(t, left, base + dy, titlePaint)
        val artist = cover?.artist.orEmpty()
        if (artist.isNotEmpty()) {
            val a = TextUtils.ellipsize(artist, artistPaint, width, TextUtils.TruncateAt.END).toString()
            c.drawText(a, left, base + dy + artistPaint.textSize * 1.4f, artistPaint)
        }
    }

    private val visPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    private var visShader: android.graphics.LinearGradient? = null
    /** Opaque, [BAR_LIFT] of the way to white. */
    private fun brighter(c: Int): Int {
        fun ch(v: Int) = (v + (255 - v) * BAR_LIFT).toInt().coerceIn(0, 255)
        return Color.rgb(ch(Color.red(c)), ch(Color.green(c)), ch(Color.blue(c)))
    }
    private var visShaderKey = 0L

    /**
     * Five audio-reactive bars at the right end of the title line, where HyperOS's card keeps
     * its output-device slot. Drawn the way HMC-E's AudioWaveDrawable draws them in a square
     * slot: bars a twelfth of the slot wide, spread over 7/8 of it, each 9% + 85% * level of
     * its height and never shorter than wide, in the Bar color setting's gradient top to bottom.
     */
    private fun drawVisualizer(c: Canvas, cx: Float, cy: Float, box: Float, alpha: Float) {
        if (!Spectrum.connected || alpha <= 0f) return
        Spectrum.step()
        val left = cx - box / 2f
        val width = box / 12f
        val pitch = (box * 0.875f - width) / 4f
        val x0 = left + box / 2f - 2f * pitch - width / 2f
        val key = (Spectrum.top.toLong() shl 32) xor (Spectrum.bottom.toLong() and 0xffffffffL) xor
            java.lang.Float.floatToIntBits(cy).toLong()
        if (visShader == null || key != visShaderKey) {
            visShaderKey = key
            // StandBy only: solid, and lifted towards white. HMC-E's colours keep HyperOS's 0x99
            // and the artwork's own shades, which disappear into a backdrop made of that artwork.
            visShader = android.graphics.LinearGradient(0f, cy - box / 2f, 0f, cy + box / 2f,
                brighter(Spectrum.top), brighter(Spectrum.bottom), Shader.TileMode.CLAMP)
        }
        visPaint.shader = visShader
        visPaint.alpha = (255 * alpha).toInt()
        // A light drop shadow under each bar, so bars in the artwork's own colours still read on
        // its backdrop - a blurred dark copy drawn first (a shadow layer on a shaded paint is not
        // drawn by the GPU renderer).
        for (i in 0 until 5) {
            val bh = (box * (0.09f + 0.85f * Spectrum.levels[i])).coerceAtLeast(width)
            val x = x0 + i * pitch
            c.drawRoundRect(x, cy - bh / 2f, x + width, cy + bh / 2f, width / 2f, width / 2f, visPaint)
        }
        visPaint.shader = null
    }

    /** The artwork's mean colour at a third of its brightness. */
    private fun shadowTint(b: Bitmap): Int =
        runCatching {
            val one = Bitmap.createScaledBitmap(b, 1, 1, true)
            val px = one.getPixel(0, 0)
            if (one !== b) one.recycle()
            val hsv = FloatArray(3)
            Color.colorToHSV(px, hsv)
            hsv[1] = (hsv[1] * 1.2f).coerceAtMost(1f)
            hsv[2] = hsv[2] * 0.35f
            Color.HSVToColor(hsv)
        }.getOrDefault(Color.BLACK)

    private fun cover(c: Canvas, cv: Cover, cx: Float, cy: Float, side: Float, radius: Float,
                      scale: Float, alpha: Float) {
        if (alpha <= 0f) return
        val b = cv.bitmap
        if (cv.madeFor !== b) {
            cv.madeFor = b
            cv.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            cv.tint = shadowTint(b)
        }
        val s = side * scale
        rect.set(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
        // The shadow sinks with the cover: deeper when it stands forward, playing.
        val depth = ((scale - PAUSED_SCALE) / (1f - PAUSED_SCALE)).coerceIn(0f, 1.2f)
        // The shape that casts the shadow sits a little inside the cover: drawn at the cover's
        // own edge, its black showed through the artwork's anti-aliased rim as a dark outline.
        // The shadow takes the artwork's own colour, deepened, so it sits in the backdrop
        // (which is made of the same colours) instead of as a grey halo on it.
        val tint = cv.tint
        shadow.color = Color.argb((255 * alpha).toInt(), 0, 0, 0)
        // Centred, not dropped: an even glow of shade on every side, only a hint lower.
        shadow.setShadowLayer(dens * (24f + 12f * depth), 0f, dens * (1.5f + 1.5f * depth),
            Color.argb((120 * alpha).toInt(), Color.red(tint), Color.green(tint), Color.blue(tint)))
        val inset = 2f * dens
        c.drawRoundRect(rect.left + inset, rect.top + inset, rect.right - inset,
            rect.bottom - inset, radius * scale, radius * scale, shadow)

        val shader = cv.shader!!
        val k = max(s / b.width, s / b.height)
        m.reset()
        m.postScale(k, k)
        m.postTranslate(rect.left + (s - b.width * k) / 2f, rect.top + (s - b.height * k) / 2f)
        shader.setLocalMatrix(m)
        artPaint.shader = shader
        artPaint.alpha = (255 * alpha).toInt()
        c.drawRoundRect(rect, radius * scale, radius * scale, artPaint)
        artPaint.shader = null
    }

    /**
     * Moves the text-and-controls column so its visible ink is centred on the cover: from the
     * top of the title's tallest glyphs (0.84 of its size above the baseline at 0.38h - CJK
     * reaches that, Latin caps a little less) to the bottom of the play/pause glyph (0.4 of the
     * 0.11h button size below its centre at 0.78h - the HyperOS icon's drawn part, not its
     * padded bounds), measured on the device. Its middle goes on the cover's, h / 2.
     */
    // ------------------------------------------------------------------ lyrics

    /**
     * HMC-E's lyrics button, by the title: it grows out of its own centre, blurred and faded in
     * (0.6 to full size, 260ms) when the track has a lyric, and goes the same way (200ms) when
     * it has none - LyricsButton's look. Tapped, the lyric takes the cover's place.
     */
    private val lyricsIcon = LyricsIcon()
    private val lyricsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var lyricsBtn = 0f
    private var lyricsWanted = false
    private var lyricsBtnAnim: ValueAnimator? = null
    /** 0 the cover, 1 the lyric. */
    private var lyricsT = 0f
    private var lyricsOn = false
    private var lyricsAnim: ValueAnimator? = null
    private var lyricsBlur = 0f
    private var lyricsBlurFilter: android.graphics.BlurMaskFilter? = null

    private fun stepLyrics() {
        val has = HmcLyrics.matches(MediaArt.key.substringBefore('|'), MediaArt.title)
        if (has != lyricsWanted) {
            lyricsWanted = has
            if (!has) noneSince = android.os.SystemClock.uptimeMillis()
        }
        // Open, the lyric stays through a song without one (it says so) and so does its button,
        // to close it with; closed there, the button goes.
        val shown = has || lyricsOn
        if (shown != lyricsBtnShown) {
            lyricsBtnShown = shown
            lyricsBtnAnim?.cancel()
            lyricsBtnAnim = ValueAnimator.ofFloat(lyricsBtn, if (shown) 1f else 0f).apply {
                duration = if (shown) 260L else 200L
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { lyricsBtn = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }

    private var lyricsBtnShown = false
    private var noneSince = 0L
    private val nonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    /** The lyric in its place, or - once a new song has had a moment to bring one - that it has none. */
    private fun drawLyric(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, alpha: Float, size: Float) {
        if (lyricsWanted) {
            if (flow.draw(c, left, top, right, bottom, alpha)) invalidate()
            return
        }
        val a = ((android.os.SystemClock.uptimeMillis() - noneSince - NONE_AFTER_MS) / 200f).coerceIn(0f, 1f)
        if (a < 1f) invalidate()
        if (a <= 0f) return
        nonePaint.textSize = size
        nonePaint.alpha = (170 * a * alpha).toInt()
        c.drawText(context.getString(R.string.no_lyrics), left, (top + bottom) / 2f + size * 0.35f, nonePaint)
    }

    private fun toggleLyrics() {
        if (!lyricsOn && !lyricsWanted) return
        lyricsOn = !lyricsOn
        lyricsAnim?.cancel()
        lyricsAnim = ValueAnimator.ofFloat(lyricsT, if (lyricsOn) 1f else 0f).apply {
            duration = 380L
            interpolator = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
            addUpdateListener { lyricsT = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun lyricsSide(h: Float) = h * 0.085f

    /** How far the display cutout reaches in from its edge, in px. */
    private val cameraDepth by lazy {
        val cut = runCatching { context.display?.cutout }.getOrNull()
        val d = if (cut == null) 0 else maxOf(cut.safeInsetTop, cut.safeInsetBottom, cut.safeInsetLeft, cut.safeInsetRight)
        d.toFloat()
    }

    /** How far the title moves right for the button. */
    private fun lyricsRoom(h: Float) = lyricsSide(h) * 1.6f * lyricsBtn

    private fun drawLyricsButton(c: Canvas, left: Float, width: Float, h: Float, alpha: Float) {
        val side = lyricsSide(h)
        if (lyricsBtn <= 0f || alpha <= 0f) { buttons[3].setEmpty(); return }
        val midY = titleMidY(h)
        val o = open()
        // Beside the cover it changes spot as HMC-E's big cover's does: out by the title in the
        // first half of the switch (the cover flying into its place), in at the controls' left
        // end in the second.
        val atTitle = ((1f - 2f * o)).coerceIn(0f, 1f)
        val atRow = (2f * o - 1f).coerceIn(0f, 1f)
        val rowCx = left + width * ROW_ROOM / 2f
        if (atTitle > 0f) lyricsButtonAt(c, left + side / 2f, midY, side, lyricsBtn * atTitle, alpha)
        if (atRow > 0f) lyricsButtonAt(c, rowCx, controlsY(h), side, lyricsBtn * atRow, alpha)
        // Taps go to where it is headed.
        val (hx, hy) = if (o >= 0.5f) rowCx to controlsY(h) else (left + side / 2f) to midY
        buttons[3].set(hx - side * 0.8f, hy - side * 0.8f, hx + side * 0.8f, hy + side * 0.8f)
    }

    private fun lyricsButtonAt(c: Canvas, cx: Float, cy: Float, side: Float, look: Float, alpha: Float) {
        if (look <= 0f) return
        val k = (APPEAR_SCALE + (1f - APPEAR_SCALE) * look) * (if (pressed == 3) 0.85f else 1f)
        val blur = (1f - look) * 8f * dens
        if (blur != lyricsBlur) {
            lyricsBlur = blur
            lyricsBlurFilter = if (blur < 0.5f) null
                else android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        lyricsPaint.maskFilter = lyricsBlurFilter
        lyricsPaint.alpha = (255 * look * alpha).toInt()
        lyricsIcon.draw(c, cx, cy, side * k, lyricsOn, lyricsPaint)
    }

    private val flow = LyricsFlow(dens)
    private val coverNode = android.graphics.RenderNode("cover")
    private val lyricsNode = android.graphics.RenderNode("lyrics")
    private val visTitleNode = android.graphics.RenderNode("visTitle")
    private val visRowNode = android.graphics.RenderNode("visRow")

    /**
     * One side of the cover/lyric switch, recorded so it can scale, fade and blur as one: the
     * side leaving shrinks toward [GONE_SCALE], fading and blurring; the one coming grows back
     * from there the same way - LyricsButton's look, larger.
     */
    private fun layer(c: Canvas, node: android.graphics.RenderNode, w: Float, h: Float,
                      px: Float, py: Float, shown: Float, blurDp: Float = SWITCH_BLUR_DP,
                      body: (Canvas) -> Unit) {
        if (shown <= 0f) return
        if (shown >= 1f || !c.isHardwareAccelerated) { body(c); return }
        node.setPosition(0, 0, w.toInt(), h.toInt())
        val rc = node.beginRecording()
        try { body(rc) } finally { node.endRecording() }
        val k = GONE_SCALE + (1f - GONE_SCALE) * shown
        node.pivotX = px
        node.pivotY = py
        node.scaleX = k
        node.scaleY = k
        node.alpha = shown
        val blur = (1f - shown) * blurDp * dens
        node.setRenderEffect(if (blur < 0.5f) null
            else android.graphics.RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL))
        c.drawRenderNode(node)
    }

    private fun beside() = Prefs.lyricsBeside(context)

    /** How far the column has opened for the lyric beside the cover: [lyricsT] there, else 0. */
    private fun open() = if (beside()) lyricsT else 0f

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** The column style (Prefs.lyricsStyle 1): the column opens for the lyric between its rows. */
    private fun column() = beside() && Prefs.lyricsStyle(context) == 1

    /** How far the column has opened for the lyric in the column style, else 0. */
    private fun colOpen() = if (column()) lyricsT else 0f

    /** The title and artist's size: smaller in the open column style. */
    private fun textK() = lerp(1f, COL_TEXT, colOpen())

    // The column's three rows: centred on the cover, or pushed apart for the lyric between them.
    private fun titleBase(h: Float) = lerp(h * 0.38f + columnShift(h), h * COL_TITLE, colOpen())
    private fun barY(h: Float) = lerp(h * 0.56f + columnShift(h), h * COL_BAR, colOpen())
    private fun controlsY(h: Float) = lerp(h * 0.78f + columnShift(h), h * COL_CONTROLS, colOpen())

    /** Where the lyrics button stands by the title: centred on the title and artist together. */
    private fun titleMidY(h: Float) = (titleBase(h) - h * 0.075f * 0.84f +
        titleBase(h) + h * 0.055f * 1.4f + h * 0.055f * 0.2f) / 2f

    private fun columnShift(h: Float): Float {
        val top = h * 0.38f - h * 0.075f * 0.84f
        val bottom = h * 0.78f + h * 0.11f * 0.4f
        return h / 2f - (top + bottom) / 2f
    }

    companion object {
        const val PAUSED_SCALE = 0.84f
        /** The lyrics button's size as it starts to grow in. */
        const val APPEAR_SCALE = 0.6f
        /** The cover and the lyric switch places through this size, faded and blurred. */
        const val GONE_SCALE = 0.6f
        const val SWITCH_BLUR_DP = 24f
        /** How long a new song may take to bring its lyric before the page says it has none. */
        const val NONE_AFTER_MS = 1_500L
        /** The lyrics button's mask blur as it changes places, in its icon's path units. */
        const val BUTTON_BLUR_DP = 8f
        const val SWAP_FROM = 0.9f
        const val SWAP_TO = 0.86f
        const val FLIP_DAMPING = 0.72f
        /** The visualizer's width, as a share of the page height. */
        const val VIS_W = 0.1f
        private const val BAR_LIFT = 0.45f
        const val FLIP_RESPONSE = 0.5f
        /** How much brighter than SystemUI's shader output the bar is drawn. */
        const val BAR_GAIN = 1.45f
        /** The head's glow against SystemUI's, after [BAR_GAIN]. */
        const val GLOW = 0.5f
        /** A jump in the bar's fraction bigger than this glides, over [GLIDE_MS]. */
        const val GLIDE_JUMP = 0.02f
        const val GLIDE_MS = 450L
        const val TRACK_SETTLE_MS = 2_000L
        /** Previous/next from the middle, as a share of the bar's width. */
        const val SKIP_SPREAD = 0.36f
        /** The cover's side, shrunk into the lyrics button's place, against the button's. */
        const val THUMB = 1.8f
        /** The column style, open: the title's baseline, the bar and the controls, as shares of the height. */
        // The title's top as far from the top edge as the controls are from the bottom one.
        const val COL_TITLE = 0.145f
        const val COL_BAR = 0.75f
        const val COL_CONTROLS = 0.86f
        /** The column style, open: the title and artist's size and the bar's thickness, against closed. */
        const val COL_TEXT = 0.75f
        const val COL_THIN = 0.5f
        /** The share of the controls' row the lyrics button takes at its left end. */
        const val ROW_ROOM = 0.2f
    }
}
