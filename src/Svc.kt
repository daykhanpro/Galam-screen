package com.cotka

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

class CapService : Service() {
    private lateinit var wm: WindowManager
    private var mp: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var bubble: Bubble? = null
    private var board: Board? = null
    private var lastUri: Uri? = null
    private val h = Handler(Looper.getMainLooper())
    private val dm = DisplayMetrics()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i == null || i.action == "stop") { stopSelf(); return START_NOT_STICKY }
        if (mp != null) return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("c", "Çotka", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CapService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "c")
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle("Çotka işleýär")
            .addAction(Notification.Action.Builder(0, "Dur", stop).build())
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        @Suppress("DEPRECATION")
        val data = i.getParcelableExtra<Intent>("d")!!
        val m = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = m.getMediaProjection(i.getIntExtra("c", 0), data) ?: run { stopSelf(); return START_NOT_STICKY }
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, h)
        mp = p
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prepare()
        showBubble()
        return START_NOT_STICKY
    }

    private fun lp(w: Int, hh: Int) = WindowManager.LayoutParams(
        w, hh, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun prepare() {
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        val w = dm.widthPixels
        val hh = dm.heightPixels
        if (reader?.width == w && reader?.height == hh) return
        reader?.close()
        val r = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2)
        reader = r
        val v = vd
        if (v == null) {
            vd = mp!!.createVirtualDisplay(
                "c", w, hh, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null
            )
        } else {
            v.resize(w, hh, dm.densityDpi)
            v.surface = r.surface
        }
    }

    private fun showBubble() {
        val p = lp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
        val b = Bubble(this, p, wm) { startDraw() }
        p.x = dm.widthPixels - b.s
        p.y = dm.heightPixels * 2 / 5
        wm.addView(b, p)
        bubble = b
    }

    private fun startDraw() {
        if (board != null) return
        prepare()
        bubble?.visibility = View.GONE
        val b = Board(this, { shot() }, { closeBoard() }, { share() })
        wm.addView(b, lp(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))
        board = b
    }

    private fun closeBoard() {
        board?.let { wm.removeView(it) }
        board = null
        bubble?.visibility = View.VISIBLE
    }

    private fun shot() {
        val b = board ?: return
        b.hide = true
        b.invalidate()
        h.postDelayed({ cap(b, 0) }, 400)
    }

    private fun cap(b: Board, n: Int) {
        val bm = grab()
        if (bm == null) {
            if (n < 3) h.postDelayed({ cap(b, n + 1) }, 250)
            else {
                b.hide = false
                b.invalidate()
                Toast.makeText(this, "Surat alyp bolmady", Toast.LENGTH_SHORT).show()
            }
            return
        }
        lastUri = save(bm)
        b.hide = false
        b.preview(bm)
        Toast.makeText(this, "Saklandy: Pictures/Cotka", Toast.LENGTH_SHORT).show()
    }

    private fun grab(): Bitmap? {
        val im = reader?.acquireLatestImage() ?: return null
        im.use {
            val pl = it.planes[0]
            val full = Bitmap.createBitmap(pl.rowStride / pl.pixelStride, it.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(pl.buffer)
            return Bitmap.createBitmap(full, 0, 0, it.width, it.height)
        }
    }

    private fun save(b: Bitmap): Uri? {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "cotka_" + System.currentTimeMillis() + ".png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Cotka")
        }
        val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return null
        contentResolver.openOutputStream(u)?.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return u
    }

    private fun share() {
        val u = lastUri
        closeBoard()
        if (u == null) return
        val s = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, u)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(s, "Paýlaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onDestroy() {
        runCatching { board?.let { wm.removeView(it) } }
        runCatching { bubble?.let { wm.removeView(it) } }
        vd?.release()
        reader?.close()
        mp?.stop()
        super.onDestroy()
    }
}

class Bubble(c: Context, val p: WindowManager.LayoutParams, val wm: WindowManager, val onTap: () -> Unit) : View(c) {
    private val d = c.resources.displayMetrics.density
    val s = (50 * d).toInt()
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6750A4.toInt() }
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4 * d; strokeCap = Paint.Cap.ROUND
    }
    private val fl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var dx = 0f
    private var dy = 0f
    private var px = 0
    private var py = 0
    private var moved = false

    init { alpha = 0.9f }

    override fun onMeasure(a: Int, b: Int) = setMeasuredDimension(s, s)

    override fun onDraw(c: Canvas) {
        c.drawCircle(s / 2f, s / 2f, s / 2f, bg)
        c.drawLine(s * .70f, s * .30f, s * .42f, s * .58f, fg)
        c.drawCircle(s * .34f, s * .66f, 6 * d, fl)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; px = p.x; py = p.y; moved = false }
            MotionEvent.ACTION_MOVE -> {
                val mx = e.rawX - dx
                val my = e.rawY - dy
                if (abs(mx) > 8 * d || abs(my) > 8 * d) moved = true
                if (moved) { p.x = (px + mx).toInt(); p.y = (py + my).toInt(); wm.updateViewLayout(this, p) }
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) onTap()
                else {
                    val sw = resources.displayMetrics.widthPixels
                    p.x = if (p.x + s / 2 < sw / 2) 0 else sw - s
                    wm.updateViewLayout(this, p)
                }
            }
        }
        return true
    }
}

class Board(c: Context, val onShot: () -> Unit, val onClose: () -> Unit, val onShare: () -> Unit) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val cols = intArrayOf(0xFFE53935.toInt(), 0xFFFFC107.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt())
    private var ci = 0
    private val strokes = ArrayList<Pair<Path, Int>>()
    private var cur: Path? = null
    private var lx = 0f
    private var ly = 0f
    private var tbDown = false
    private var mode = 0
    private var bmp: Bitmap? = null
    var hide = false
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 6 * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val ic = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2.5f * d; strokeCap = Paint.Cap.ROUND
    }
    private val fl = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tx = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 17 * d; textAlign = Paint.Align.CENTER
    }
    private val rS = RectF()
    private val rC = RectF()

    fun preview(b: Bitmap) { bmp = b; mode = 1; invalidate() }

    private fun bx(i: Int) = width / 2f + (i - 2) * 60 * d
    private fun by() = height - 110 * d
    private fun tb(x: Float, y: Float): Int {
        for (i in 0..4) if (hypot(x - bx(i), y - by()) < 30 * d) return i
        return -1
    }

    override fun onDraw(c: Canvas) {
        if (mode == 1) {
            c.drawColor(0xF0101010.toInt())
            bmp?.let {
                val s = min((width - 32 * d) / it.width, (height - 200 * d) / it.height)
                val bw = it.width * s
                val bh = it.height * s
                val l = (width - bw) / 2
                c.drawBitmap(it, null, RectF(l, 24 * d, l + bw, 24 * d + bh), null)
            }
            rS.set(width / 2f - 150 * d, height - 150 * d, width / 2f - 10 * d, height - 90 * d)
            rC.set(width / 2f + 10 * d, height - 150 * d, width / 2f + 150 * d, height - 90 * d)
            fl.color = 0xFF6750A4.toInt(); c.drawRoundRect(rS, 30 * d, 30 * d, fl)
            fl.color = 0xFF444444.toInt(); c.drawRoundRect(rC, 30 * d, 30 * d, fl)
            c.drawText("Paýlaş", rS.centerX(), rS.centerY() + 6 * d, tx)
            c.drawText("Ýap", rC.centerX(), rC.centerY() + 6 * d, tx)
            return
        }
        for ((p, col) in strokes) { pen.color = col; c.drawPath(p, pen) }
        cur?.let { pen.color = cols[ci]; c.drawPath(it, pen) }
        if (hide) return
        val y = by()
        fl.color = 0xE6222222.toInt()
        c.drawRoundRect(RectF(bx(0) - 36 * d, y - 34 * d, bx(4) + 36 * d, y + 34 * d), 34 * d, 34 * d, fl)
        // 0 - yzyna
        fl.color = Color.WHITE
        val t = Path().apply {
            moveTo(bx(0) - 10 * d, y); lineTo(bx(0) + 8 * d, y - 10 * d); lineTo(bx(0) + 8 * d, y + 10 * d); close()
        }
        c.drawPath(t, fl)
        // 1 - reňk
        fl.color = cols[ci]; c.drawCircle(bx(1), y, 12 * d, fl)
        c.drawCircle(bx(1), y, 12 * d, ic)
        // 2 - arassala
        c.drawLine(bx(2) - 12 * d, y - 10 * d, bx(2) + 12 * d, y - 10 * d, ic)
        c.drawRect(bx(2) - 9 * d, y - 7 * d, bx(2) + 9 * d, y + 12 * d, ic)
        // 3 - skrinşut
        c.drawRoundRect(RectF(bx(3) - 14 * d, y - 8 * d, bx(3) + 14 * d, y + 10 * d), 4 * d, 4 * d, ic)
        c.drawCircle(bx(3), y + 1 * d, 5 * d, ic)
        // 4 - ýap
        c.drawLine(bx(4) - 9 * d, y - 9 * d, bx(4) + 9 * d, y + 9 * d, ic)
        c.drawLine(bx(4) - 9 * d, y + 9 * d, bx(4) + 9 * d, y - 9 * d, ic)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x
        val y = e.y
        if (mode == 1) {
            if (e.action == MotionEvent.ACTION_UP) {
                if (rS.contains(x, y)) onShare() else if (rC.contains(x, y)) onClose()
            }
            return true
        }
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                val i = if (hide) -1 else tb(x, y)
                if (i >= 0) {
                    tbDown = true
                    when (i) {
                        0 -> if (strokes.isNotEmpty()) strokes.removeAt(strokes.size - 1)
                        1 -> ci = (ci + 1) % cols.size
                        2 -> strokes.clear()
                        3 -> onShot()
                        4 -> onClose()
                    }
                    invalidate()
                } else {
                    tbDown = false
                    cur = Path().apply { moveTo(x, y) }
                    lx = x; ly = y
                }
            }
            MotionEvent.ACTION_MOVE -> if (!tbDown) cur?.let {
                it.quadTo(lx, ly, (x + lx) / 2, (y + ly) / 2)
                lx = x; ly = y
                invalidate()
            }
            MotionEvent.ACTION_UP -> if (!tbDown) cur?.let {
                it.lineTo(x, y)
                strokes.add(it to cols[ci])
                cur = null
                invalidate()
            }
        }
        return true
    }
}
