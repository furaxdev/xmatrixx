package dev.furax.sl

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Reponse originale (formes vectorielles, pas l'ascii-art d'origine) au classique
 * unix `sl` : une locomotive a vapeur qui traverse l'ecran de gauche a droite,
 * fumee et roues comprises, en boucle. Meme technique que les autres apps de ce
 * depot : un [SurfaceHolder] dessine par un thread dedie, aucune librairie tierce.
 */
class TrainSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SurfaceView(context, attrs, defStyleAttr), SurfaceHolder.Callback {

    private companion object {
        const val DESIGN_W = 800f
        const val DESIGN_H = 280f
        const val BASELINE_Y = 240f

        const val TRAIN_SPEED_SCREENS_PER_SEC = 0.14f
        const val PAUSE_MIN_MS = 1500
        const val PAUSE_RANGE_MS = 1500

        const val FRAME_NS = 1_000_000_000L / 60L

        val BG = Color.BLACK
        val BODY_DARK = Color.rgb(43, 43, 43)
        val BODY_DARKER = Color.rgb(26, 26, 26)
        val BODY_TRIM = Color.rgb(179, 58, 58)
        val BRASS = Color.rgb(201, 162, 39)
        val CAB_WINDOW = Color.rgb(255, 216, 107)
        val CAR_WOOD = Color.rgb(122, 75, 42)
        val WHEEL_RIM = Color.rgb(179, 58, 58)
        val WHEEL_HUB = Color.rgb(20, 20, 20)
        val ROD_STEEL = Color.rgb(200, 200, 205)
        val COUPLER = Color.rgb(68, 68, 68)
        val RAIL = Color.rgb(90, 90, 96)
        val SLEEPER = Color.rgb(58, 58, 58)
        val SMOKE = Color.rgb(210, 210, 210)
        val HEADLAMP = Color.rgb(255, 231, 154)
    }

    private data class Wheel(val cx: Float, val r: Float, val spokes: Int, val isDriver: Boolean = false) {
        val cy: Float = BASELINE_Y - r
    }

    private class Smoke(var x: Float, var y: Float, var r: Float, var alpha: Float)

    private val wheels = listOf(
        Wheel(650f, 22f, 4),
        Wheel(560f, 50f, 6, isDriver = true),
        Wheel(450f, 50f, 6, isDriver = true),
        Wheel(350f, 26f, 5),
        Wheel(300f, 26f, 5),
        Wheel(190f, 22f, 4),
        Wheel(130f, 22f, 4),
        Wheel(60f, 20f, 4),
        Wheel(10f, 20f, 4)
    )

    private val random = Random(System.nanoTime())
    private val smoke = ArrayDeque<Smoke>()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    private var scale = 1f
    private var trackY = 0f
    private var pxPerSec = 0f
    private var trainX = 0f
    private var distanceTraveledPx = 0f
    private var railScrollPx = 0f
    private var waiting = false
    private var resumeAtNs = 0L
    private var nextSmokeAtNs = 0L
    private var density = 1f
    private var sceneReady = false

    private var drawThread: DrawThread? = null

    init {
        holder.addCallback(this)
        keepScreenOn = true
    }

    private fun setupScene(width: Int, height: Int) {
        density = resources.displayMetrics.density
        val desiredTrainHeight = (height * 0.42f).coerceIn(140f * density, 480f * density)
        scale = desiredTrainHeight / DESIGN_H
        trackY = height * 0.64f
        pxPerSec = width * TRAIN_SPEED_SCREENS_PER_SEC

        railPaint.strokeWidth = 2.5f * density
        strokePaint.strokeWidth = 4f

        trainX = -DESIGN_W * scale
        distanceTraveledPx = 0f
        railScrollPx = 0f
        waiting = false
        resumeAtNs = 0L
        nextSmokeAtNs = 0L
        smoke.clear()
        sceneReady = true
    }

    private fun update(now: Long, dt: Float) {
        if (waiting) {
            if (now >= resumeAtNs) {
                waiting = false
                trainX = -DESIGN_W * scale
                distanceTraveledPx = 0f
            }
        } else {
            trainX += pxPerSec * dt
            distanceTraveledPx += pxPerSec * dt
            railScrollPx += pxPerSec * dt

            if (trainX > width) {
                waiting = true
                resumeAtNs = now + msToNs(PAUSE_MIN_MS + random.nextInt(PAUSE_RANGE_MS))
            } else if (now >= nextSmokeAtNs) {
                val (sx, sy) = chimneyScreenPos()
                smoke.addLast(Smoke(sx, sy, 5f * density, 200f))
                nextSmokeAtNs = now + msToNs(150 + random.nextInt(120))
            }
        }

        val it = smoke.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.y -= 26f * density * dt
            p.x -= 10f * density * dt
            p.r += 9f * density * dt
            p.alpha -= 130f * dt
            if (p.alpha <= 0f) it.remove()
        }
    }

    private fun msToNs(ms: Int) = ms * 1_000_000L

    private fun chimneyScreenPos(): Pair<Float, Float> {
        val sx = trainX + 572f * scale
        val sy = (trackY - BASELINE_Y * scale) + 32f * scale
        return sx to sy
    }

    private fun render(canvas: Canvas) {
        canvas.drawColor(BG)
        drawTrack(canvas)
        if (!waiting) drawTrain(canvas)
        drawSmoke(canvas)
    }

    private fun drawTrack(canvas: Canvas) {
        railPaint.color = RAIL
        canvas.drawLine(0f, trackY, width.toFloat(), trackY, railPaint)

        val spacing = 34f * density
        strokePaint.color = SLEEPER
        strokePaint.strokeWidth = 5f * density
        var x = -(railScrollPx % spacing)
        while (x < width) {
            canvas.drawLine(x, trackY - 3f * density, x, trackY + 12f * density, strokePaint)
            x += spacing
        }
        strokePaint.strokeWidth = 4f
    }

    private fun drawSmoke(canvas: Canvas) {
        for (p in smoke) {
            fillPaint.color = SMOKE
            fillPaint.alpha = p.alpha.toInt().coerceIn(0, 255)
            canvas.drawCircle(p.x, p.y, p.r, fillPaint)
        }
        fillPaint.alpha = 255
    }

    private fun drawTrain(canvas: Canvas) {
        canvas.save()
        canvas.translate(trainX, trackY - BASELINE_Y * scale)
        canvas.scale(scale, scale)

        // Attelages
        strokePaint.color = COUPLER
        strokePaint.strokeWidth = 6f
        canvas.drawLine(210f, 178f, 260f, 178f, strokePaint)
        canvas.drawLine(90f, 178f, 130f, 178f, strokePaint)
        strokePaint.strokeWidth = 4f

        // Wagon 2 (le plus arriere)
        fillPaint.color = CAR_WOOD
        rect.set(-15f, 120f, 95f, 190f)
        canvas.drawRoundRect(rect, 6f, 6f, fillPaint)

        // Wagon 1
        rect.set(110f, 120f, 210f, 190f)
        canvas.drawRoundRect(rect, 6f, 6f, fillPaint)

        // Tender (charbon)
        fillPaint.color = Color.rgb(58, 58, 58)
        rect.set(260f, 110f, 330f, 190f)
        canvas.drawRoundRect(rect, 6f, 6f, fillPaint)
        fillPaint.color = BODY_DARKER
        canvas.drawRect(268f, 96f, 288f, 112f, fillPaint)
        canvas.drawRect(292f, 100f, 308f, 112f, fillPaint)
        canvas.drawRect(300f, 92f, 318f, 112f, fillPaint)

        // Cabine
        fillPaint.color = BODY_DARKER
        rect.set(322f, 48f, 428f, 66f)
        canvas.drawRoundRect(rect, 3f, 3f, fillPaint)
        fillPaint.color = BODY_DARK
        rect.set(330f, 60f, 420f, 190f)
        canvas.drawRoundRect(rect, 6f, 6f, fillPaint)
        fillPaint.color = CAB_WINDOW
        rect.set(345f, 85f, 400f, 125f)
        canvas.drawRoundRect(rect, 4f, 4f, fillPaint)

        // Cloche
        fillPaint.color = BRASS
        canvas.drawCircle(470f, 70f, 8f, fillPaint)

        // Chaudiere
        fillPaint.color = BODY_DARK
        rect.set(420f, 105f, 630f, 185f)
        canvas.drawRoundRect(rect, 10f, 10f, fillPaint)

        // Dome vapeur
        fillPaint.color = BODY_TRIM
        canvas.drawCircle(500f, 95f, 20f, fillPaint)
        fillPaint.color = BRASS
        canvas.drawRect(480f, 110f, 520f, 116f, fillPaint)

        // Cheminee
        fillPaint.color = BODY_DARKER
        rect.set(560f, 40f, 585f, 105f)
        canvas.drawRect(rect, fillPaint)
        val stackTop = android.graphics.Path().apply {
            moveTo(552f, 44f)
            lineTo(593f, 44f)
            lineTo(585f, 30f)
            lineTo(560f, 30f)
            close()
        }
        canvas.drawPath(stackTop, fillPaint)

        // Nez / boite a fumee
        fillPaint.color = BODY_DARKER
        canvas.drawCircle(630f, 145f, 40f, fillPaint)

        // Fanal
        fillPaint.color = HEADLAMP
        fillPaint.alpha = 70
        canvas.drawCircle(655f, 140f, 16f, fillPaint)
        fillPaint.alpha = 255
        canvas.drawCircle(655f, 140f, 9f, fillPaint)

        // Chasse-vache
        fillPaint.color = BODY_DARKER
        val cowcatcher = android.graphics.Path().apply {
            moveTo(655f, 190f)
            lineTo(705f, 190f)
            lineTo(688f, 225f)
            lineTo(670f, 225f)
            close()
        }
        canvas.drawPath(cowcatcher, fillPaint)

        // Bielle motrice principale (piston -> roue avant)
        val driver = wheels.first { it.isDriver }
        val angle = distanceTraveledPx / (driver.r * scale)
        val pinR = driver.r * 0.6f
        val pinX = driver.cx + pinR * cos(angle)
        val pinY = driver.cy + pinR * sin(angle)
        strokePaint.color = ROD_STEEL
        strokePaint.strokeWidth = 6f
        canvas.drawLine(440f, 205f, pinX, pinY, strokePaint)
        fillPaint.color = BODY_DARKER
        canvas.drawRect(425f, 195f, 460f, 215f, fillPaint)
        strokePaint.strokeWidth = 4f

        // Bielle d'accouplement entre les deux roues motrices
        val drivers = wheels.filter { it.isDriver }
        if (drivers.size == 2) {
            val a = drivers[0]
            val b = drivers[1]
            val aPinX = a.cx + pinR * cos(angle)
            val aPinY = a.cy + pinR * sin(angle)
            val bPinX = b.cx + pinR * cos(angle)
            val bPinY = b.cy + pinR * sin(angle)
            strokePaint.color = ROD_STEEL
            strokePaint.strokeWidth = 7f
            canvas.drawLine(aPinX, aPinY, bPinX, bPinY, strokePaint)
            strokePaint.strokeWidth = 4f
        }

        for (wheel in wheels) drawWheel(canvas, wheel)

        canvas.restore()
    }

    private fun drawWheel(canvas: Canvas, wheel: Wheel) {
        val wheelAngle = distanceTraveledPx / (wheel.r * scale)

        fillPaint.color = WHEEL_RIM
        canvas.drawCircle(wheel.cx, wheel.cy, wheel.r, fillPaint)
        fillPaint.color = WHEEL_HUB
        canvas.drawCircle(wheel.cx, wheel.cy, wheel.r * 0.32f, fillPaint)

        canvas.save()
        canvas.translate(wheel.cx, wheel.cy)
        canvas.rotate(Math.toDegrees(wheelAngle.toDouble()).toFloat())
        strokePaint.color = WHEEL_HUB
        strokePaint.strokeWidth = wheel.r * 0.14f
        val step = 360f / wheel.spokes
        for (k in 0 until wheel.spokes) {
            canvas.save()
            canvas.rotate(k * step)
            canvas.drawLine(0f, 0f, wheel.r * 0.92f, 0f, strokePaint)
            canvas.restore()
        }
        strokePaint.strokeWidth = 4f
        canvas.restore()

        if (wheel.isDriver) {
            val pinR = wheel.r * 0.6f
            fillPaint.color = BODY_DARKER
            canvas.drawCircle(
                wheel.cx + pinR * cos(wheelAngle),
                wheel.cy + pinR * sin(wheelAngle),
                wheel.r * 0.09f,
                fillPaint
            )
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        stopThread()
        synchronized(this.holder) { setupScene(width, height) }
        startThread()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopThread()
    }

    fun resume() {
        if (holder.surface?.isValid == true && sceneReady) startThread()
    }

    fun pause() {
        stopThread()
    }

    private fun startThread() {
        if (drawThread?.isAlive == true) return
        drawThread = DrawThread().also {
            it.running = true
            it.start()
        }
    }

    private fun stopThread() {
        val thread = drawThread ?: return
        thread.running = false
        while (true) {
            try {
                thread.join()
                break
            } catch (e: InterruptedException) {
                // On retente : le thread doit etre arrete avant que la surface parte.
            }
        }
        drawThread = null
    }

    private inner class DrawThread : Thread("sl-draw") {

        @Volatile
        var running = false

        override fun run() {
            var last = System.nanoTime()

            while (running) {
                val frameStart = System.nanoTime()
                var dt = (frameStart - last) / 1_000_000_000f
                last = frameStart
                if (dt > 0.05f) dt = 0.05f

                val canvas = holder.lockCanvas()
                if (canvas == null) {
                    try {
                        sleep(4)
                    } catch (e: InterruptedException) {
                        return
                    }
                    continue
                }

                try {
                    synchronized(holder) {
                        update(frameStart, dt)
                        render(canvas)
                    }
                } finally {
                    holder.unlockCanvasAndPost(canvas)
                }

                val elapsed = System.nanoTime() - frameStart
                val remaining = FRAME_NS - elapsed
                if (remaining > 0) {
                    try {
                        sleep(remaining / 1_000_000, (remaining % 1_000_000).toInt())
                    } catch (e: InterruptedException) {
                        return
                    }
                }
            }
        }
    }
}
