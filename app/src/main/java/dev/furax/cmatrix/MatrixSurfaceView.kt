package dev.furax.cmatrix

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Rendu de la pluie de caracteres facon cmatrix / unimatrix.
 *
 * Tout est dessine a la main sur le [SurfaceHolder] depuis un thread dedie :
 * aucune librairie tierce, pas d'invalidate() sur le thread UI.
 */
class MatrixSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SurfaceView(context, attrs, defStyleAttr), SurfaceHolder.Callback {

    private companion object {
        /** Taille de glyphe en dp : pilote la densite de colonnes a l'ecran. */
        const val GLYPH_DP = 10f

        /** Vitesse de chute, en lignes par seconde. */
        const val SPEED_MIN = 6f
        const val SPEED_MAX = 26f

        /** Longueur de la trainee, en lignes. */
        const val TRAIL_MIN = 8
        const val TRAIL_MAX = 34

        /** Probabilite par colonne et par frame qu'un glyphe de la trainee scintille. */
        const val FLICKER_CHANCE = 0.06f

        /**
         * Hauteur de relance d'une colonne, en fraction de l'ecran au-dessus du bord haut.
         * Plus la valeur est grande, plus la colonne met de temps a revenir : au-dela de ~0.5
         * l'ecran se vide par plaques entre deux passages.
         */
        const val RESPAWN_LEAD = 0.4f

        /** Couleurs : tete quasi blanche, corps vert Matrix, queue qui s'eteint. */
        val HEAD_COLOR = Color.rgb(200, 255, 200)
        val GLOW_COLOR = Color.rgb(120, 255, 150)
        const val BODY_R = 0
        const val BODY_G = 255
        const val BODY_B = 65

        /** Cadence cible du thread de dessin. */
        const val FRAME_NS = 1_000_000_000L / 60L
    }

    /** Katakana (U+30A1..U+30FA) + chiffres, comme le charset de cmatrix/mtx.sh. */
    private val charset: CharArray = buildCharset()

    private val glyphWidths = FloatArray(charset.size)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
    }

    private val random = Random(System.nanoTime())

    private var columns: Array<Column> = emptyArray()
    private var cellWidth = 1f
    private var cellHeight = 1f
    private var baselineOffset = 0f
    private var rowCount = 0

    private var drawThread: DrawThread? = null

    init {
        holder.addCallback(this)
        setZOrderOnTop(false)
        keepScreenOn = true
    }

    private fun buildCharset(): CharArray {
        val out = StringBuilder()
        for (c in 'ァ'..'ヺ') out.append(c)   // katakana
        for (c in '0'..'9') out.append(c)             // chiffres
        for (c in '0'..'9') out.append(c)             // pondere les chiffres x3,
        for (c in '0'..'9') out.append(c)             // sinon ils sont noyes par les katakana
        return out.toString().toCharArray()
    }

    /** Une colonne de pluie : sa tete descend, sa trainee la suit. */
    private inner class Column(val x: Float) {

        /** Position de la tete, en lignes (fractionnaire pour un defilement fluide). */
        var head = 0f

        var speed = 0f
        var trail = 0

        /** Index dans [charset] pour chaque ligne de l'ecran. */
        var glyphs = IntArray(0)

        /** Ligne actuellement en train de scintiller, -1 si aucune. */
        var flickerRow = -1

        /** Derniere ligne entiere atteinte par la tete, pour ne muter qu'aux passages de ligne. */
        private var lastRow = Int.MIN_VALUE

        fun reset(rows: Int, startAbove: Boolean) {
            if (glyphs.size != rows) glyphs = IntArray(rows)
            for (i in glyphs.indices) glyphs[i] = random.nextInt(charset.size)
            trail = random.nextInt(TRAIL_MIN, TRAIL_MAX + 1)
            speed = SPEED_MIN + random.nextFloat() * (SPEED_MAX - SPEED_MIN)
            head = if (startAbove) {
                -random.nextFloat() * rows * RESPAWN_LEAD
            } else {
                random.nextFloat() * rows
            }
            lastRow = Int.MIN_VALUE
            flickerRow = -1
        }

        fun update(dt: Float, rows: Int) {
            head += speed * dt

            // Nouveau glyphe a chaque ligne franchie par la tete.
            val row = head.toInt()
            if (row != lastRow) {
                if (lastRow != Int.MIN_VALUE) {
                    var r = lastRow + 1
                    while (r <= row) {
                        if (r in 0 until rows) glyphs[r] = random.nextInt(charset.size)
                        r++
                    }
                } else if (row in 0 until rows) {
                    glyphs[row] = random.nextInt(charset.size)
                }
                lastRow = row
            }

            // Scintillement : un glyphe de la trainee change et s'illumine brievement.
            flickerRow = -1
            if (random.nextFloat() < FLICKER_CHANCE) {
                val depth = random.nextInt(1, trail + 1)
                val r = row - depth
                if (r in 0 until rows) {
                    glyphs[r] = random.nextInt(charset.size)
                    flickerRow = r
                }
            }

            // La colonne est entierement sortie par le bas : on la relance en haut.
            if (head - trail > rows) reset(rows, startAbove = true)
        }
    }

    private fun setupGrid(width: Int, height: Int) {
        val density = resources.displayMetrics.density
        paint.textSize = GLYPH_DP * density

        val fm = paint.fontMetrics
        cellHeight = max(1f, (fm.descent - fm.ascent) * 0.86f)
        baselineOffset = -fm.ascent * 0.86f

        for (i in charset.indices) {
            glyphWidths[i] = paint.measureText(charset, i, 1)
        }
        cellWidth = max(1f, paint.measureText("ア"))

        rowCount = (height / cellHeight).toInt() + 2
        val colCount = max(1, (width / cellWidth).toInt())

        // Reste horizontal reparti : la grille est centree, pas de bande vide a droite.
        val margin = (width - colCount * cellWidth) / 2f

        columns = Array(colCount) { i ->
            Column(margin + i * cellWidth).apply { reset(rowCount, startAbove = false) }
        }
    }

    private fun update(dt: Float) {
        for (column in columns) column.update(dt, rowCount)
    }

    private fun render(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)

        for (column in columns) {
            val headRow = column.head.toInt()
            val trail = column.trail

            for (i in 0..trail) {
                val row = headRow - i
                if (row < 0) continue
                if (row >= rowCount) continue

                val glyph = column.glyphs[row]
                val x = column.x + (cellWidth - glyphWidths[glyph]) / 2f
                val y = row * cellHeight + baselineOffset

                paint.color = colorFor(i, trail, row == column.flickerRow)
                canvas.drawText(charset, glyph, 1, x, y, paint)
            }
        }
    }

    /**
     * i = 0 pour la tete, i = trail pour l'extremite de la queue.
     * La tete est blanche, puis on passe au vert vif, puis on fond vers le noir.
     */
    private fun colorFor(i: Int, trail: Int, flicker: Boolean): Int {
        if (i == 0) return HEAD_COLOR
        if (i == 1) return GLOW_COLOR

        val t = (i.toFloat() / trail).coerceIn(0f, 1f)
        // Decroissance non lineaire : la trainee reste lisible puis s'eteint vite.
        val fade = (1f - t).toDouble().pow(1.6).toFloat()
        var alpha = (255f * fade).toInt().coerceIn(0, 255)
        var green = BODY_G

        if (flicker) {
            alpha = min(255, alpha + 90)
            green = 255
        }

        // Les glyphes les plus lointains virent au vert sombre avant de disparaitre.
        val g = (green * (0.55f + 0.45f * fade)).toInt().coerceIn(0, 255)
        return Color.argb(alpha, BODY_R, g, (BODY_B * fade).toInt().coerceIn(0, 255))
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        stopThread()
        synchronized(this.holder) { setupGrid(width, height) }
        startThread()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopThread()
    }

    fun resume() {
        if (holder.surface?.isValid == true && columns.isNotEmpty()) startThread()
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

    private inner class DrawThread : Thread("matrix-draw") {

        @Volatile
        var running = false

        override fun run() {
            var last = System.nanoTime()

            while (running) {
                val frameStart = System.nanoTime()
                var dt = (frameStart - last) / 1_000_000_000f
                last = frameStart
                // Apres une pause, on evite le saut de plusieurs secondes d'un coup.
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
                        update(dt)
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
