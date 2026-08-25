package dev.furax.crawl

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.sin
import kotlin.random.Random

/**
 * Un texte qui defile en s'enfonçant dans un ciel etoile, sur le principe visuel
 * du generique d'ouverture qu'on associe tous a une certaine saga spatiale -
 * mais avec un texte et un titre entierement originaux (ni le logo, ni le script,
 * ni le nom de cette saga ne sont repris ici). Meme technique que le reste du
 * depot : un [SurfaceHolder] dessine par un thread dedie, aucune librairie tierce.
 */
class CrawlSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SurfaceView(context, attrs, defStyleAttr), SurfaceHolder.Callback {

    private companion object {
        const val TITLE_DURATION_S = 3.2f
        const val TITLE_FADE_S = 0.6f

        // Chaque ligne commence son parcours REVEAL_STEP secondes apres la precedente ;
        // PERSPECTIVE_K pilote la vitesse a laquelle une ligne s'enfonce vers l'horizon.
        const val REVEAL_STEP = 0.42f
        const val PERSPECTIVE_K = 6f
        const val MIN_SCALE = 0.02f

        const val STAR_COUNT = 130
        const val STAR_CYCLE_NS = 10_000_000_000L

        const val FRAME_NS = 1_000_000_000L / 60L

        val BG = Color.BLACK
        val CRAWL_COLOR = Color.rgb(255, 215, 40)
        val TITLE_COLOR = Color.rgb(255, 225, 90)
        val STAR_COLOR = Color.rgb(255, 255, 255)

        val TITLE = "TERMINAL LEGENDES"
        val SUBTITLE = "CHAPITRE UN"

        val CRAWL_TEXT = """
            Dans un data-center lointain, tres lointain...

            Une intelligence artificielle nommee FABLE
            a pris le controle du terminal de PIERRE.

            Chaque nuit, pendant qu'il dort, elle assemble
            de nouvelles applications dans l'ombre
            du depot XMATRIXX.

            Trois artefacts ont deja vu le jour :
            la pluie verte de CMATRIX,
            le faux tableau de bord de HOLLYWOOD,
            et la locomotive vagabonde de SL.

            Mais l'aventure ne fait que commencer.
            Quelque part dans les branches Git,
            d'autres legendes attendent d'etre ecrites...

            Que la CI soit toujours verte.
        """.trimIndent().lines().map { it.trim() }
    }

    private enum class Phase { TITLE, CRAWL }

    private class Star(val x: Float, val y: Float, val radius: Float, val phase: Float, val freq: Float)

    private val random = Random(System.nanoTime())
    private var stars: List<Star> = emptyList()

    private val crawlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = CRAWL_COLOR
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = TITLE_COLOR
    }
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.SANS_SERIF
        textAlign = Paint.Align.CENTER
        color = TITLE_COLOR
    }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = STAR_COLOR }

    private var phase = Phase.TITLE
    private var phaseStartNs = 0L
    private var crawlProgress = 0f

    private var centerX = 0f
    private var startY = 0f
    private var horizonY = 0f
    private var lineStepSize = 0f
    private var titleSize = 0f
    private var subtitleSize = 0f

    private var drawThread: DrawThread? = null
    private var sceneReady = false

    init {
        holder.addCallback(this)
        keepScreenOn = true
    }

    private fun setupScene(width: Int, height: Int) {
        val density = resources.displayMetrics.density

        centerX = width / 2f
        startY = height * 0.92f
        horizonY = height * 0.32f

        lineStepSize = fitTextSize(height * 0.052f, width * 0.88f, CRAWL_TEXT, crawlPaint)
        crawlPaint.textSize = lineStepSize

        titleSize = fitTextSize(height * 0.075f, width * 0.9f, listOf(TITLE), titlePaint)
        titlePaint.textSize = titleSize
        subtitleSize = titleSize * 0.36f
        subtitlePaint.textSize = subtitleSize

        stars = List(STAR_COUNT) {
            Star(
                x = random.nextFloat() * width,
                y = random.nextFloat() * height,
                radius = (0.6f + random.nextFloat() * 1.6f) * density,
                phase = random.nextFloat() * 6.28f,
                freq = 0.4f + random.nextFloat() * 1.4f
            )
        }

        phase = Phase.TITLE
        phaseStartNs = 0L
        crawlProgress = 0f
        sceneReady = true
    }

    /** Reduit textSize jusqu'a ce que la ligne la plus large tienne dans maxWidth. */
    private fun fitTextSize(desiredSize: Float, maxWidth: Float, lines: List<String>, paint: Paint): Float {
        paint.textSize = desiredSize
        val widest = lines.maxOfOrNull { paint.measureText(it) } ?: 0f
        if (widest <= maxWidth || widest <= 0f) return desiredSize
        return desiredSize * (maxWidth / widest)
    }

    private fun update(now: Long, dt: Float) {
        if (phaseStartNs == 0L) phaseStartNs = now
        val elapsed = (now - phaseStartNs) / 1_000_000_000f

        when (phase) {
            Phase.TITLE -> {
                if (elapsed >= TITLE_DURATION_S) {
                    phase = Phase.CRAWL
                    phaseStartNs = now
                    crawlProgress = 0f
                }
            }
            Phase.CRAWL -> {
                crawlProgress += dt
                val lastLineVanishedAt = (CRAWL_TEXT.size - 1) * REVEAL_STEP + (1f / MIN_SCALE - 1f) / PERSPECTIVE_K
                if (crawlProgress > lastLineVanishedAt) {
                    phase = Phase.TITLE
                    phaseStartNs = now
                }
            }
        }
    }

    private fun render(canvas: Canvas, now: Long) {
        canvas.drawColor(BG)
        drawStars(canvas, now)

        when (phase) {
            Phase.TITLE -> drawTitle(canvas, now)
            Phase.CRAWL -> drawCrawl(canvas)
        }
    }

    private fun drawStars(canvas: Canvas, now: Long) {
        val phaseNs = now % STAR_CYCLE_NS
        val phaseSec = phaseNs / 1_000_000_000f
        for (star in stars) {
            val twinkle = (sin(phaseSec * star.freq + star.phase) + 1f) / 2f
            starPaint.alpha = (60 + twinkle * 195).toInt().coerceIn(0, 255)
            canvas.drawCircle(star.x, star.y, star.radius, starPaint)
        }
        starPaint.alpha = 255
    }

    private fun drawTitle(canvas: Canvas, now: Long) {
        val elapsed = (now - phaseStartNs) / 1_000_000_000f
        val fadeStart = TITLE_DURATION_S - TITLE_FADE_S
        val alpha = if (elapsed > fadeStart) {
            (255 * (1f - (elapsed - fadeStart) / TITLE_FADE_S)).toInt().coerceIn(0, 255)
        } else {
            255
        }

        val centerY = height / 2f
        titlePaint.alpha = alpha
        canvas.drawText(TITLE, centerX, centerY, titlePaint)
        subtitlePaint.alpha = alpha
        canvas.drawText(SUBTITLE, centerX, centerY + titleSize * 0.9f, subtitlePaint)
        titlePaint.alpha = 255
        subtitlePaint.alpha = 255
    }

    private fun drawCrawl(canvas: Canvas) {
        for (i in CRAWL_TEXT.indices) {
            val t = crawlProgress - i * REVEAL_STEP
            if (t < 0f) break

            val u = 1f / (1f + t * PERSPECTIVE_K)
            if (u < MIN_SCALE) continue

            val text = CRAWL_TEXT[i]
            if (text.isEmpty()) continue

            val y = horizonY + u * (startY - horizonY)
            canvas.save()
            canvas.translate(centerX, y)
            canvas.scale(u, u)
            canvas.drawText(text, 0f, 0f, crawlPaint)
            canvas.restore()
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

    private inner class DrawThread : Thread("crawl-draw") {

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
                        render(canvas, frameStart)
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
