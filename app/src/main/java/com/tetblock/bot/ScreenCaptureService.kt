package com.tetblock.bot

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import kotlin.concurrent.thread
import kotlin.math.abs

class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var windowManager: WindowManager? = null
    private var floatingView: View? = null

    @Volatile private var isRunning = false
    @Volatile private var isAlive = true

    private var screenWidth = 1080
    private var screenHeight = 2400
    private var baseTapDelay = 60L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        val notification = Notification.Builder(this, "tet_bot_channel")
            .setContentTitle("테트 블럭 봇 실행 중")
            .setContentText("플로팅 버튼으로 자동 플레이를 제어하세요.")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        startForeground(1, notification)

        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = intent?.getParcelableExtra<Intent>("DATA")
        baseTapDelay = intent?.getLongExtra("TAP_DELAY", 60L) ?: 60L
        if (resultCode == Activity.RESULT_OK && data != null) {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mgr.getMediaProjection(resultCode, data)
            setupVirtualDisplay()
            setupFloatingWindow()
            startBotLoop()
        }
        return START_NOT_STICKY
    }

    private fun setupVirtualDisplay() {
        val metrics = resources.displayMetrics
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "TetBotCapture", screenWidth, screenHeight, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )
    }

    private fun setupFloatingWindow() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingView = LayoutInflater.from(this).inflate(R.layout.floating_controls, null)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            WindowManager.LayoutParams.TYPE_PHONE

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = (screenHeight * 0.15f).toInt()
        }

        val btnToggle = floatingView!!.findViewById<Button>(R.id.btnToggle)
        val btnExit = floatingView!!.findViewById<Button>(R.id.btnExit)

        btnToggle.setOnClickListener {
            isRunning = !isRunning
            btnToggle.text = if (isRunning) "⏸ 정지" else "▶ 시작"
        }
        btnExit.setOnClickListener {
            isRunning = false
            isAlive = false
            stopSelf()
        }

        windowManager?.addView(floatingView, params)
    }

    private fun startBotLoop() {
        thread(start = true) {
            while (isAlive) {
                if (!isRunning) {
                    Thread.sleep(200)
                    continue
                }
                val bmp = captureBitmap()
                if (bmp != null) {
                    val board = TetrisAI.readBoard(bmp, 0.175f, 0.205f, 0.825f, 0.802f)
                    bmp.recycle()
                    val active = TetrisAI.extractActivePiece(board)
                    if (active != null) {
                        val move = TetrisAI.findBestMove(board, active)
                        executeMove(move)
                        Thread.sleep(220)
                        continue
                    }
                }
                Thread.sleep(80)
            }
        }
    }

    private fun captureBitmap(): Bitmap? {
        val image = imageReader?.acquireLatestImage() ?: return null
        val planes = image.planes
        val buffer = planes[0].buffer
        val pixelStride = planes[0].pixelStride
        val rowStride = planes[0].rowStride
        val rowPadding = rowStride - pixelStride * screenWidth
        val bmp = Bitmap.createBitmap(
            screenWidth + rowPadding / pixelStride,
            screenHeight,
            Bitmap.Config.ARGB_8888
        )
        bmp.copyPixelsFromBuffer(buffer)
        image.close()
        return Bitmap.createBitmap(bmp, 0, 0, screenWidth, screenHeight)
    }

    private fun tapRatio(rx: Float, ry: Float) {
        val jitterX = (-6..6).random().toFloat()
        val jitterY = (-6..6).random().toFloat()
        BotAccessibilityService.instance?.tap(screenWidth * rx + jitterX, screenHeight * ry + jitterY)
        val minDelay = (baseTapDelay - 15L).coerceAtLeast(25L)
        val maxDelay = baseTapDelay + 15L
        Thread.sleep((minDelay..maxDelay).random())
    }

    private fun executeMove(move: Move) {
        repeat(move.rotations) { tapRatio(0.913f, 0.560f) }
        if (move.dx < 0) repeat(abs(move.dx)) { tapRatio(0.087f, 0.642f) }
        else if (move.dx > 0) repeat(move.dx) { tapRatio(0.913f, 0.642f) }
        tapRatio(0.500f, 0.880f)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("tet_bot_channel", "테트 블럭 봇", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isAlive = false
        floatingView?.let { windowManager?.removeView(it) }
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
    }
}
