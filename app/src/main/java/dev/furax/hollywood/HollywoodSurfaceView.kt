package dev.furax.hollywood

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.random.Random

/**
 * Faux tableau de bord de "hacking" facon hollywood(1) : plusieurs panneaux de
 * terminal empiles a l'ecran, chacun generant son propre flux de texte factice
 * a son propre rythme. Tout est dessine a la main sur un [SurfaceHolder] par un
 * thread de dessin dedie, comme dans l'app cmatrix : aucune librairie tierce.
 */
class HollywoodSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SurfaceView(context, attrs, defStyleAttr), SurfaceHolder.Callback {

    private companion object {
        const val TEXT_DP = 8.5f
        const val OUTER_MARGIN_DP = 4f
        const val PANEL_GAP_DP = 3f
        const val PANEL_PADDING_DP = 4f

        const val FRAME_NS = 1_000_000_000L / 30L
        const val BLINK_PERIOD_NS = 500_000_000L
        const val REC_BLINK_PERIOD_NS = 900_000_000L

        val BG = Color.BLACK
        val BORDER = Color.rgb(0, 80, 34)
        val TITLE_COLOR = Color.rgb(140, 255, 180)
        val GREEN_DIM = Color.rgb(40, 160, 70)
        val GREEN_BRIGHT = Color.rgb(120, 255, 150)
        val CYAN = Color.rgb(80, 220, 220)
        val AMBER = Color.rgb(255, 191, 64)
        val WHITE = Color.rgb(225, 245, 230)
        val RED_WARN = Color.rgb(255, 80, 80)
        val YELLOW_OK = Color.rgb(255, 235, 90)

        val MNEMONICS = arrayOf(
            "mov", "lea", "call", "jmp", "je", "jne", "push", "pop", "xor",
            "test", "cmp", "add", "sub", "imul", "and", "or", "nop", "ret", "syscall"
        )
        val REGS = arrayOf(
            "rax", "rbx", "rcx", "rdx", "rsi", "rdi", "rbp", "rsp",
            "r8", "r9", "r10", "r11", "eax", "ebx"
        )
        val PORTS = intArrayOf(21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 3306, 3389, 8080, 8443, 9000)
        val SERVICES = mapOf(
            21 to "ftp", 22 to "ssh", 23 to "telnet", 25 to "smtp", 53 to "dns",
            80 to "http", 110 to "pop3", 143 to "imap", 443 to "https", 445 to "smb",
            3306 to "mysql", 3389 to "rdp", 8080 to "http-alt", 8443 to "https-alt", 9000 to "unknown"
        )
        val HOSTS = arrayOf("web01", "db-prod", "gateway", "corp-vpn", "dc01", "mail-srv", "backup-nas")
        val PROC_NAMES = arrayOf(
            "kernel_task", "sshd", "nginx", "postgres", "xorg", "systemd", "networkd",
            "cryptod", "matrixd", "auditd", "dockerd", "containerd", "init", "cupsd"
        )
        val TASKS = arrayOf(
            "Decrypting AES-256 volume", "Cracking RSA-2048 key", "Bypassing firewall",
            "Exfiltrating database", "Compiling rootkit.ko", "Injecting shellcode",
            "Spoofing MAC address", "Rewriting boot sector"
        )
        val STEPS = arrayOf(
            "Allocating buffer", "Reading sector", "Writing block", "Verifying checksum",
            "Requesting entropy from /dev/urandom", "Negotiating cipher suite", "Flushing cache"
        )
    }

    private enum class Kind { SCAN_LOG, HEX, CODE, PROC_TABLE, PROGRESS }

    private data class Line(val text: String, val color: Int)

    private inner class Panel(val kind: Kind, val title: String) {
        val rect = RectF()
        val lines = ArrayDeque<Line>()
        var maxLines = 0
        var nextEventAtNs = 0L

        // CODE
        var codeAddr = 0x7f0000000000L + random.nextLong(0xffffff)

        // HEX
        var hexOffset = 0L

        // PROGRESS
        var taskName = TASKS.random(random)
        var percent = 0

        fun reset() {
            lines.clear()
            nextEventAtNs = 0L
            codeAddr = 0x7f0000000000L + random.nextLong(0xffffff)
            hexOffset = 0L
            taskName = TASKS.random(random)
            percent = 0
        }

        fun push(text: String, color: Int) {
            lines.addLast(ellipsize(text, color))
            while (lines.size > maxLines) lines.removeFirst()
        }

        fun ellipsize(text: String, color: Int): Line {
            val avail = rect.width() - 2 * paddingPx
            val out = TextUtils.ellipsize(text, bodyPaint, avail, TextUtils.TruncateAt.END)
            return Line(out.toString(), color)
        }
    }

    private val random = Random(System.nanoTime())

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = BORDER
    }
    private val recPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var lineHeight = 1f
    private var titleBarHeight = 1f
    private var paddingPx = 0f
    private var panels: Array<Panel> = emptyArray()
    private var drawThread: DrawThread? = null

    init {
        holder.addCallback(this)
        keepScreenOn = true
    }

    private fun setupGrid(width: Int, height: Int) {
        val density = resources.displayMetrics.density
        titlePaint.textSize = TEXT_DP * density
        bodyPaint.textSize = TEXT_DP * density

        val fm = bodyPaint.fontMetrics
        lineHeight = (fm.descent - fm.ascent) * 1.15f
        titleBarHeight = lineHeight * 1.6f
        paddingPx = PANEL_PADDING_DP * density

        val outerMargin = OUTER_MARGIN_DP * density
        val gap = PANEL_GAP_DP * density

        val kinds = arrayOf(Kind.SCAN_LOG, Kind.HEX, Kind.CODE, Kind.PROC_TABLE, Kind.SCAN_LOG, Kind.PROGRESS)
        val titles = arrayOf(
            "root@ghost:~# nmap -sS -p- 10.13.37.0/24",
            "xxd /dev/mem",
            "gdb -q --pid 4471",
            "htop",
            "tail -f /var/log/auth.log",
            "openssl enc -aes-256-cbc -in target.img"
        )
        panels = Array(kinds.size) { i -> Panel(kinds[i], titles[i]) }

        val cols = if (width > height) 3 else 2
        val rows = (panels.size + cols - 1) / cols
        val cellW = (width - outerMargin * 2 - gap * (cols - 1)) / cols
        val cellH = (height - outerMargin * 2 - gap * (rows - 1)) / rows

        for (i in panels.indices) {
            val row = i / cols
            val col = i % cols
            val left = outerMargin + col * (cellW + gap)
            val top = outerMargin + row * (cellH + gap)
            val panel = panels[i]
            panel.rect.set(left, top, left + cellW, top + cellH)
            val innerH = cellH - titleBarHeight - 2 * paddingPx
            val baseMaxLines = max1((innerH / lineHeight).toInt())
            // CODE et SCAN_LOG affichent un curseur clignotant apres la derniere ligne :
            // on reserve sa place, sinon le ring buffer remplit tout l'espace et le curseur
            // ne s'affiche plus une fois le panneau plein.
            panel.maxLines = if (panel.kind == Kind.CODE || panel.kind == Kind.SCAN_LOG) {
                max1(baseMaxLines - 1)
            } else {
                baseMaxLines
            }
        }
    }

    private fun max1(v: Int) = if (v < 1) 1 else v

    private fun update(now: Long) {
        for (panel in panels) {
            if (now < panel.nextEventAtNs) continue
            when (panel.kind) {
                Kind.SCAN_LOG -> {
                    val (text, color) = nextLogLine()
                    panel.push(text, color)
                    panel.nextEventAtNs = now + msToNs(300 + random.nextInt(700))
                }
                Kind.HEX -> {
                    panel.push(nextHexLine(panel.hexOffset), CYAN)
                    panel.hexOffset += 16
                    panel.nextEventAtNs = now + msToNs(90 + random.nextInt(90))
                }
                Kind.CODE -> {
                    val (nextAddr, text) = nextCodeLine(panel.codeAddr)
                    panel.push(text, if (random.nextInt(12) == 0) GREEN_BRIGHT else GREEN_DIM)
                    panel.codeAddr = nextAddr
                    panel.nextEventAtNs = now + msToNs(70 + random.nextInt(90))
                }
                Kind.PROC_TABLE -> {
                    panel.lines.clear()
                    for (line in buildProcTable(max1(panel.maxLines - 1))) panel.push(line.text, line.color)
                    panel.nextEventAtNs = now + msToNs(700 + random.nextInt(800))
                }
                Kind.PROGRESS -> {
                    panel.percent += 1 + random.nextInt(6)
                    if (panel.percent >= 100) {
                        panel.push("${panel.taskName}... DONE.", YELLOW_OK)
                        panel.taskName = TASKS.random(random)
                        panel.percent = 0
                    } else if (random.nextInt(3) == 0) {
                        val step = STEPS.random(random)
                        panel.push("$step ${random.nextInt(0xffffff).toString(16)}...", GREEN_DIM)
                    }
                    panel.nextEventAtNs = now + msToNs(150 + random.nextInt(250))
                }
            }
        }
    }

    private fun msToNs(ms: Int) = ms * 1_000_000L

    private fun nextLogLine(): Pair<String, Int> {
        val ip = randomIp()
        val port = PORTS.random(random)
        val svc = SERVICES[port] ?: "unknown"
        val host = HOSTS.random(random)
        return when (random.nextInt(13)) {
            0 -> "Scanning $ip..." to GREEN_DIM
            1 -> "PORT $port/tcp OPEN  $svc" to GREEN_BRIGHT
            2 -> "Connecting to $ip:$port..." to GREEN_DIM
            3 -> "Handshake complete ($host)" to GREEN_DIM
            4 -> "Bruteforcing credentials [${random.nextInt(9999)}/9999]" to GREEN_DIM
            5 -> "Attempting exploit CVE-2024-${1000 + random.nextInt(9000)}" to GREEN_DIM
            6 -> "Decrypting payload... ${random.nextInt(100)}%" to GREEN_DIM
            7 -> "WARNING: intrusion detection triggered" to RED_WARN
            8 -> "Connection reset by peer" to RED_WARN
            9 -> "AUTH FAILED for root@$host" to RED_WARN
            10 -> "ACCESS GRANTED" to YELLOW_OK
            11 -> "root@$host:~$ whoami" to GREEN_BRIGHT
            else -> "Session established: $ip -> $host" to GREEN_DIM
        }
    }

    private fun randomIp() =
        "${random.nextInt(256)}.${random.nextInt(256)}.${random.nextInt(256)}.${random.nextInt(256)}"

    private fun nextHexLine(offset: Long): String {
        val bytes = IntArray(16) { random.nextInt(256) }
        val h1 = (0..7).joinToString(" ") { "%02x".format(bytes[it]) }
        val h2 = (8..15).joinToString(" ") { "%02x".format(bytes[it]) }
        val ascii = bytes.joinToString("") { b -> if (b in 32..126) b.toChar().toString() else "." }
        return "%08x  %s  %s  |%s|".format(offset, h1, h2, ascii)
    }

    private fun nextCodeLine(addr: Long): Pair<Long, String> {
        val mnem = MNEMONICS.random(random)
        val operand = when (random.nextInt(4)) {
            0 -> "%${REGS.random(random)}, %${REGS.random(random)}"
            1 -> "0x${random.nextInt(0xffff).toString(16)}(%${REGS.random(random)})"
            2 -> "$0x${random.nextInt(0xffffff).toString(16)}"
            else -> "%${REGS.random(random)}"
        }
        val line = "0x%010x:  %-8s %s".format(addr, mnem, operand)
        return (addr + 4) to line
    }

    private fun buildProcTable(rowCount: Int): List<Line> {
        val rows = (0 until rowCount).map {
            val pid = 1000 + random.nextInt(31000)
            val cpu = random.nextInt(1000) / 10f
            val mem = random.nextInt(400) / 10f
            val cmd = PROC_NAMES.random(random)
            Triple(pid, cpu, mem) to cmd
        }.sortedByDescending { it.first.second }

        val header = Line("%-6s %5s %5s  %s".format("PID", "CPU%", "MEM%", "COMMAND"), AMBER)
        val body = rows.map { (t, cmd) ->
            val (pid, cpu, mem) = t
            Line("%-6d %5.1f %5.1f  %s".format(pid, cpu, mem, cmd), if (cpu > 80f) RED_WARN else WHITE)
        }
        return listOf(header) + body
    }

    private fun progressBar(percent: Int): String {
        val width = 22
        val filled = (percent * width / 100).coerceIn(0, width)
        return "[" + "█".repeat(filled) + "░".repeat(width - filled) + "] $percent%"
    }

    private fun render(canvas: Canvas, now: Long) {
        canvas.drawColor(BG)

        val cursorOn = (now / BLINK_PERIOD_NS) % 2L == 0L

        for (panel in panels) {
            canvas.drawRect(panel.rect, borderPaint)

            val titleY = panel.rect.top + paddingPx + (titleBarHeight - lineHeight) / 2f - bodyPaint.fontMetrics.ascent
            val titleAvail = panel.rect.width() - 2 * paddingPx
            val titleText = TextUtils.ellipsize(panel.title, titlePaint, titleAvail, TextUtils.TruncateAt.END)
            titlePaint.color = TITLE_COLOR
            canvas.drawText(titleText, 0, titleText.length, panel.rect.left + paddingPx, titleY, titlePaint)
            canvas.drawLine(
                panel.rect.left + paddingPx, panel.rect.top + titleBarHeight,
                panel.rect.right - paddingPx, panel.rect.top + titleBarHeight,
                borderPaint
            )

            var y = panel.rect.top + titleBarHeight + paddingPx - bodyPaint.fontMetrics.ascent
            val x = panel.rect.left + paddingPx

            if (panel.kind == Kind.PROGRESS) {
                bodyPaint.color = AMBER
                canvas.drawText(panel.taskName, x, y, bodyPaint)
                y += lineHeight
                bodyPaint.color = GREEN_BRIGHT
                canvas.drawText(progressBar(panel.percent), x, y, bodyPaint)
                y += lineHeight * 1.4f
            }

            for (line in panel.lines) {
                if (y > panel.rect.bottom - paddingPx) break
                bodyPaint.color = line.color
                canvas.drawText(line.text, x, y, bodyPaint)
                y += lineHeight
            }

            if ((panel.kind == Kind.CODE || panel.kind == Kind.SCAN_LOG) &&
                cursorOn && y <= panel.rect.bottom - paddingPx
            ) {
                bodyPaint.color = GREEN_BRIGHT
                canvas.drawText("█", x, y, bodyPaint)
            }
        }

        val recOn = (now / REC_BLINK_PERIOD_NS) % 2L == 0L
        if (recOn) {
            val density = resources.displayMetrics.density
            val cx = width - 34f * density
            val cy = 20f * density
            recPaint.color = RED_WARN
            canvas.drawCircle(cx, cy, 5f * density, recPaint)
            titlePaint.color = RED_WARN
            canvas.drawText("REC", cx + 10f * density, cy + 5f * density, titlePaint)
        }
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
        if (holder.surface?.isValid == true && panels.isNotEmpty()) startThread()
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

    private inner class DrawThread : Thread("hollywood-draw") {

        @Volatile
        var running = false

        override fun run() {
            while (running) {
                val frameStart = System.nanoTime()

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
                        update(frameStart)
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
