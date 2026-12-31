package com.fishgrowth.game

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.input.InputManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowMetrics
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.onDrawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawCircle
import androidx.compose.ui.graphics.drawscope.drawLine
import androidx.compose.ui.graphics.drawscope.drawRect
import androidx.compose.ui.graphics.drawscope.fill
import androidx.compose.ui.graphics.drawscope.stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.awaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.px
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.getDisplay
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.android.gms.common.util.VisibleForTesting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var windowInsetsController: WindowInsetsControllerCompat
    private lateinit var gameView: GameView
    private val scope = CoroutineScope(Dispatchers.Main + Job())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        WindowCompat.setDecorFitsSystemWindows(window, false)
        windowInsetsController = WindowInsetsControllerCompat(window, window.decorView)
        windowInsetsController.isAppearanceLightStatusBars = false
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
        
        gameView = GameView(this)
        setContentView(gameView)
        
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                gameView.onPause()
            }
            override fun onResume(owner: LifecycleOwner) {
                gameView.onResume()
            }
            override fun onStop(owner: LifecycleOwner) {
                gameView.onStop()
            }
        })
    }

    override fun onDestroy() {
        scope.cancel()
        gameView.destroy()
        super.onDestroy()
    }
}

class GameView(context: Context) : View(context), Runnable {
    private val paint = Paint().apply { isAntiAlias = true }
    private val textPaint = Paint().apply { isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
    private val handler = Handler(Looper.getMainLooper())
    private val gameThread = Thread(this)
    private val running = AtomicBoolean(false)
    private val lastFrameTime = AtomicReference(System.nanoTime())
    private val targetFrameNanos = 1_000_000_000L / 120
    
    private val gameState = GameState(context)
    private val settings = Settings(context)
    private val inputManager = InputManager(context, settings, gameState)
    private val audioManager = AudioManagerImpl(context, settings)
    private val vibrationManager = VibrationManager(context, settings)
    private val spawner = Spawner(gameState, settings)
    private val fishPool = FishPool()
    private val hazardPool = HazardPool()
    private val particleSystem = ParticleSystem()
    
    private var screenWidth = 0f
    private var screenHeight = 0f
    private var safeLeft = 0f
    private var safeTop = 0f
    private var safeRight = 0f
    private var safeBottom = 0f
    private var worldWidth = 0f
    private var worldHeight = 0f
    private var cameraX = 0f
    private var cameraY = 0f
    
    private val parallaxLayers = mutableListOf<ParallaxLayer>()
    private var showPauseOverlay = false
    private var showSettingsOverlay = false
    private var showGameOver = false
    private var showMainMenu = true
    private var showBoot = true
    private var bootTimer = 0f
    private var gameOverTimer = 0f
    
    init {
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
        gameThread.start()
        running.set(true)
    }
    
    override fun run() {
        while (running.get()) {
            val now = System.nanoTime()
            val deltaNanos = now - lastFrameTime.getAndSet(now)
            val delta = deltaNanos / 1_000_000_000f
            val clampedDelta = min(delta, 1f / 30f)
            
            post { update(clampedDelta) }
            
            val frameTime = System.nanoTime() - now
            val sleepTime = targetFrameNanos - frameTime
            if (sleepTime > 0) {
                try { Thread.sleep(sleepTime / 1_000_000, (sleepTime % 1_000_000).toInt()) } catch (e: InterruptedException) { break }
            }
        }
    }
    
    private fun update(delta: Float) {
        if (showBoot) {
            bootTimer += delta
            if (bootTimer >= 1.2f) {
                showBoot = false
                showMainMenu = true
                audioManager.playMusic("calm")
            }
            invalidate()
            return
        }
        
        if (showMainMenu) {
            invalidate()
            return
        }
        
        if (showGameOver) {
            gameOverTimer += delta
            invalidate()
            return
        }
        
        if (!showPauseOverlay && !showSettingsOverlay) {
            gameState.timeSurvived += delta
            inputManager.update(delta)
            val moveVec = inputManager.getMoveVector()
            gameState.player.update(delta, moveVec, worldWidth, worldHeight)
            spawner.update(delta, fishPool, hazardPool, gameState)
            fishPool.updateAll(delta, gameState)
            hazardPool.updateAll(delta, gameState)
            particleSystem.update(delta)
            updateCamera()
        }
        
        invalidate()
    }
    
    private fun updateCamera() {
        val player = gameState.player
        val targetX = player.x - screenWidth / 2
        val targetY = player.y - screenHeight / 2
        val maxX = worldWidth - screenWidth
        val maxY = worldHeight - screenHeight
        cameraX += (targetX - cameraX) * 0.08f
        cameraY += (targetY - cameraY) * 0.08f
        cameraX = cameraX.coerceIn(0f, maxX)
        cameraY = cameraY.coerceIn(0f, maxY)
    }
    
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        screenWidth = w.toFloat()
        screenHeight = h.toFloat()
        worldWidth = screenWidth * 4
        worldHeight = screenHeight * 4
        updateSafeArea()
        recalcUIPositions()
        parallaxLayers.clear()
        parallaxLayers.add(ParallaxLayer(screenWidth, screenHeight, 0.02f, 0xFF0A1628))
        parallaxLayers.add(ParallaxLayer(screenWidth, screenHeight, 0.05f, 0xFF142D4A))
        parallaxLayers.add(ParallaxLayer(screenWidth, screenHeight, 0.1f, 0xFF1E88A8))
        gameState.player.x = worldWidth / 2
        gameState.player.y = worldHeight / 2
        cameraX = gameState.player.x - screenWidth / 2
        cameraY = gameState.player.y - screenHeight / 2
    }
    
    private fun updateSafeArea() {
        val windowMetrics = (context as Activity).windowManager.currentWindowMetrics
        val bounds = windowMetrics.bounds
        val insets = windowMetrics.getWindowInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout())
        safeLeft = max(bounds.left + insets.left * 0.1f, screenWidth * 0.1f)
        safeTop = max(bounds.top + insets.top * 0.1f, screenHeight * 0.1f)
        safeRight = min(screenWidth - bounds.right - insets.right * 0.1f, screenWidth * 0.9f)
        safeBottom = min(screenHeight - bounds.bottom - insets.bottom * 0.1f, screenHeight * 0.9f)
    }
    
    private fun recalcUIPositions() {
        inputManager.recalcPositions(screenWidth, screenHeight, safeLeft, safeTop, safeRight, safeBottom)
    }
    
    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF0A1628)
        
        if (showBoot) {
            drawBoot(canvas)
            return
        }
        
        drawParallax(canvas)
        drawWorld(canvas)
        drawHUD(canvas)
        inputManager.drawJoystick(canvas)
        
        if (showPauseOverlay) drawPauseOverlay(canvas)
        if (showSettingsOverlay) drawSettingsOverlay(canvas)
        if (showGameOver) drawGameOver(canvas)
        if (showMainMenu) drawMainMenu(canvas)
    }
    
    private fun drawBoot(canvas: Canvas) {
        val centerX = screenWidth / 2
        val centerY = screenHeight / 2
        val progress = min(bootTimer / 1.2f, 1f)
        val alpha = if (progress < 0.25f) progress * 4 else if (progress < 0.75f) 1f else (1f - progress) * 4
        textPaint.color = (0xFF06D6A0.toFloat() * alpha).toInt() shl 24 or 0x00FFD166
        textPaint.textSize = 72f
        canvas.drawText("FISH GROWTH", centerX, centerY - 50, textPaint)
        textPaint.textSize = 24f
        canvas.drawText("Eat. Grow. Survive.", centerX, centerY + 20, textPaint)
        if (bootTimer > 1.2f) {
            val spinnerAngle = (bootTimer * 360) % 360
            paint.color = 0xFF06D6A0
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            canvas.drawArc(RectF(centerX - 24, centerY + 60, centerX + 24, centerY + 108), -90f, spinnerAngle, false, paint)
        }
    }
    
    private fun drawMainMenu(canvas: Canvas) {
        val centerX = screenWidth / 2
        var y = safeTop + 100
        
        drawParallax(canvas)
        
        textPaint.color = 0xFFFFD166
        textPaint.textSize = 72f
        canvas.drawText("FISH GROWTH", centerX, y, textPaint)
        y += 100
        textPaint.color = 0xFFB0B0A8
        textPaint.textSize = 24f
        canvas.drawText("Eat. Grow. Survive.", centerX, y, textPaint)
        y += 80
        
        val hs = gameState.highScore
        val ht = gameState.highScoreTier
        drawPill(canvas, centerX - 240, y, 480, 80, 0xFF142D4A, 999)
        textPaint.color = 0xFFB0B0A8
        textPaint.textSize = 16f
        canvas.drawText("BEST", centerX, y + 20, textPaint)
        textPaint.color = 0xFFFFD166
        textPaint.textSize = 32f
        canvas.drawText("$hs (Tier $ht)", centerX, y + 55, textPaint)
        y += 120
        
        val btnW = min(600f, screenWidth * 0.8f)
        val btnH = 88f
        val btnX = centerX - btnW / 2
        
        drawButton(canvas, btnX, y, btnW, btnH, "PLAY", true, object : ButtonAction { override fun invoke() { startGame() } })
        y += btnH + 16
        drawButton(canvas, btnX, y, btnW, btnH, "SETTINGS", false, object : ButtonAction { override fun invoke() { showSettingsOverlay = true } })
        y += btnH + 16
        drawButton(canvas, btnX, y, btnW, btnH, "QUIT", false, object : ButtonAction { override fun invoke() { (context as Activity).finish() } })
        
        textPaint.color = 0xFFB0B0A8
        textPaint.textSize = 16f
        canvas.drawText("v1.0.0", centerX, safeBottom - 30, textPaint)
    }
    
    private fun startGame() {
        showMainMenu = false
        gameState.resetRun()
        fishPool.clear()
        hazardPool.clear()
        particleSystem.clear()
        spawner.reset()
        inputManager.setJoystickMode(settings.joystickMode)
        audioManager.playMusic(getMusicForTier(1))
    }
    
    private fun getMusicForTier(tier: Int): String {
        return when {
            tier <= 4 -> "calm"
            tier <= 8 -> "tension"
            else -> "intense"
        }
    }
    
    private fun drawParallax(canvas: Canvas) {
        canvas.save()
        for (layer in parallaxLayers) {
            layer.draw(canvas, cameraX, cameraY, paint)
        }
        canvas.restore()
    }
    
    private fun drawWorld(canvas: Canvas) {
        canvas.save()
        canvas.translate(-cameraX, -cameraY)
        
        fishPool.drawAll(canvas, paint)
        hazardPool.drawAll(canvas, paint)
        gameState.player.draw(canvas, paint)
        particleSystem.draw(canvas, paint)
        
        canvas.restore()
    }
    
    private fun drawHUD(canvas: Canvas) {
        val pillH = 72f
        val pillY = safeTop
        
        drawPill(canvas, safeLeft, pillY, 320, pillH, 0xFF142D4A, 999)
        textPaint.color = 0xFFFFD166
        textPaint.textSize = 32f
        canvas.drawText("${gameState.score}", safeLeft + 160, pillY + 48, textPaint)
        
        val tierIconSize = 64f
        val tierW = 180f
        val tierX = (screenWidth - tierW) / 2
        drawPill(canvas, tierX, pillY, tierW, pillH, 0xFF142D4A, 999)
        textPaint.color = 0xFFFFFFFF
        textPaint.textSize = 20f
        canvas.drawText("TIER ${gameState.tier}", tierX + tierW / 2, pillY + 48, textPaint)
        
        val hungerW = 360f
        val hungerX = safeRight - hungerW
        drawPill(canvas, hungerX, pillY, hungerW, pillH, 0xCC0A1628, 999)
        val hungerFill = hungerW * (gameState.hunger / 100f)
        val hungerColor = if (gameState.hunger <= 20) 0xFFFF6B6B else 0xFF06D6A0
        paint.color = hungerColor
        canvas.drawRoundRect(RectF(hungerX, pillY, hungerX + hungerFill, pillY + pillH), pillH / 2, pillH / 2, paint)
        textPaint.color = if (gameState.hunger <= 20) 0xFFFF6B6B else 0xFFB0B0A8
        textPaint.textSize = 16f
        canvas.drawText("HUNGER", hungerX - 80, pillY + 44, textPaint)
        
        val pauseBtnSize = 72f
        val pauseX = safeRight - pauseBtnSize
        drawCircleButton(canvas, pauseX, pillY, pauseBtnSize, 0xFF142D4A, "||")
    }
    
    private fun drawPauseOverlay(canvas: Canvas) {
        paint.color = 0xE60A1628
        canvas.drawRect(RectF(0f, 0f, screenWidth, screenHeight), paint)
        
        val panelW = min(960f, screenWidth * 0.9f)
        val panelH = min(1100f, screenHeight * 0.9f)
        val panelX = (screenWidth - panelW) / 2
        val panelY = (screenHeight - panelH) / 2
        
        drawPanel(canvas, panelX, panelY, panelW, panelH)
        
        textPaint.color = 0xFFFFD166
        textPaint.textSize = 48f
        canvas.drawText("PAUSED", screenWidth / 2, panelY + 80, textPaint)
        
        val btnW = 720f
        val btnH = 88f
        val btnX = screenWidth / 2 - btnW / 2
        var btnY = (screenHeight - btnH * 5 - 16 * 4) / 2
        
        drawButton(canvas, btnX, btnY, btnW, btnH, "RESUME", true, object : ButtonAction { override fun invoke() { closePause() } })
        btnY += btnH + 16
        drawButton(canvas, btnX, btnY, btnW, btnH, "RESTART", true, object : ButtonAction { override fun invoke() { restartGame() } })
        btnY += btnH + 16
        drawButton(canvas, btnX, btnY, btnW, btnH, "SETTINGS", false, object : ButtonAction { override fun invoke() { showSettingsFromPause() } })
        btnY += btnH + 16
        drawButton(canvas, btnX, btnY, btnW, btnH, "MAIN MENU", false, object : ButtonAction { override fun invoke() { exitToMainMenu() } })
        btnY += btnH + 16
        
        drawSoundToggles(canvas, btnX, btnY, btnW, btnH)
        
        textPaint.color = 0xFFB0B0A8
        textPaint.textSize = 16f
        canvas.drawText("Press START or tap backdrop to resume", screenWidth / 2, panelY + panelH - 48, textPaint)
    }
    
    private fun drawSoundToggles(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val toggleSize = 48f
        val spacing = 20f
        textPaint.color = 0xFFFFFFFF
        textPaint.textSize = 20f
        canvas.drawText("SFX / MUSIC", x, y + 55, textPaint)
        
        val sfxX = x + w - toggleSize * 2 - spacing
        val musicX = x + w - toggleSize
        
        drawIconToggle(canvas, sfxX, y + (h - toggleSize) / 2, toggleSize, settings.sfxVol > 0, "🔊", "🔇") { settings.sfxVol = if (settings.sfxVol > 0) 0f else 1f; settings.save(); audioManager.applySettings() }
        drawIconToggle(canvas, musicX, y + (h - toggleSize) / 2, toggleSize, settings.musicVol > 0, "🎵", "🎵") { settings.musicVol = if (settings.musicVol > 0) 0f else 0.7f; settings.save(); audioManager.applySettings() }
    }
    
    private fun drawSettingsOverlay(canvas: Canvas) {
        paint.color = 0xE60A1628
        canvas.drawRect(RectF(0f, 0f, screenWidth, screenHeight), paint)
        
        val panelW = min(960f, screenWidth * 0.9f)
        val panelH = min(1100f, screenHeight * 0.9f)
        val panelX = (screenWidth - panelW) / 2
        val panelY = (screenHeight - panelH) / 2
        
        drawPanel(canvas, panelX, panelY, panelW, panelH)
        
        textPaint.color = 0xFFFFD166
        textPaint.textSize = 48f
        canvas.drawText("SETTINGS", screenWidth / 2, panelY + 80, textPaint)
        
        var y = panelY + 140
        val leftX = panelX + 48
        val rightX = panelX + panelW - 48
        val controlW = rightX - leftX
        
        drawSectionHeader(canvas, "CONTROLS", leftX, y)
        y += 40
        drawToggleRow(canvas, "Virtual Joystick", "Tap-to-Move", leftX, y, controlW, settings.joystickMode == 0) { 
            settings.joystickMode = if (settings.joystickMode == 0) 1 else 0
            settings.save()
            inputManager.setJoystickMode(settings.joystickMode)
        }
        y += 80
        drawSliderRow(canvas, "Sensitivity", leftX, y, controlW, 0.5f, 2.0f, settings.sensitivity) { 
            settings.sensitivity = it
            settings.save()
        }
        y += 80
        val hasGamepad = inputManager.hasGamepad()
        drawSliderRow(canvas, "Gamepad Deadzone", leftX, y, controlW, 0f, 0.3f, settings.gamepadDeadzone, hasGamepad) { 
            settings.gamepadDeadzone = it
            settings.save()
        }
        if (!hasGamepad) {
            textPaint.color = 0xFFB0B0A8
            textPaint.textSize = 16f
            canvas.drawText("Connect a controller", leftX, y + 40, textPaint)
        }
        y += 100
        
        drawSectionHeader(canvas, "FEEDBACK", leftX, y)
        y += 40
        drawCheckboxRow(canvas, "Haptics", leftX, y, controlW, settings.hapticsEnabled) { settings.hapticsEnabled = it; settings.save() }
        y += 60
        drawCheckboxRow(canvas, "Screen Shake", leftX, y, controlW, settings.screenShakeEnabled) { settings.screenShakeEnabled = it; settings.save() }
        y += 80
        
        drawSectionHeader(canvas, "AUDIO", leftX, y)
        y += 40
        drawSliderRow(canvas, "Master Volume", leftX, y, controlW, 0f, 1f, settings.masterVol) { settings.masterVol = it; settings.save(); audioManager.applySettings() }
        y += 60
        drawSliderRow(canvas, "Music Volume", leftX, y, controlW, 0f, 1f, settings.musicVol) { settings.musicVol = it; settings.save(); audioManager.applySettings() }
        y += 60
        drawSliderRow(canvas, "SFX Volume", leftX, y, controlW, 0f, 1f, settings.sfxVol) { settings.sfxVol = it; settings.save(); audioManager.applySettings() }
        y += 80
        
        drawSectionHeader(canvas, "DATA", leftX, y)
        y += 40
        drawButton(canvas, leftX, y, controlW, 60, "RESET HIGH SCORE", false, 0xFFFF6B6B, object : ButtonAction { override fun invoke() { 
            gameState.highScore = 0
            gameState.highScoreTier = 1
            gameState.saveHighScore()
            showToast("High score reset")
        } })
        y += 80
        drawButton(canvas, leftX, y, controlW, 60, "RESET ALL SETTINGS", false, 0xFFFFFFFF, object : ButtonAction { override fun invoke() { 
            settings.reset()
            inputManager.setJoystickMode(settings.joystickMode)
            audioManager.applySettings()
            showToast("Settings reset")
        } })
        y += 100
        
        drawSectionHeader(canvas, "ABOUT", leftX, y)
        y += 40
        textPaint.color = 0xFFB0B0A8
        textPaint.textSize = 16f
        canvas.drawText("Fish Growth v1.0.0", leftX, y, textPaint)
        y += 24
        canvas.drawText("Licenses: CC0 / Original / Purchased", leftX, y, textPaint)
        
        val backBtnY = panelY + panelH - 120
        drawButton(canvas, screenWidth / 2 - 150, backBtnY, 300, 80, "BACK", true, object : ButtonAction { override fun invoke() { showSettingsOverlay = false } })
    }
    
    private fun drawGameOver(canvas: Canvas) {
        paint.color = 0xF00A1628
        canvas.drawRect(RectF(0f, 0f, screenWidth, screenHeight), paint)
        
        val panelW = min(1000f, screenWidth * 0.9f)
        val panelH = min(1200f, screenHeight * 0.9f)
        val panelX = (screenWidth - panelW) / 2
        val panelY = (screenHeight - panelH) / 2
        
        drawPanel(canvas, panelX, panelY, panelW, panelH)
        
        textPaint.color = 0xFFFF6B6B
        textPaint.textSize = 72f
        canvas.drawText("GAME OVER", screenWidth / 2, panelY + 100, textPaint)
        
        val cardW = 380f
        val cardH = 140f
        val cardGap = 20f
        val startX = screenWidth / 2 - cardW - cardGap / 2
        var cardY = panelY + panelH / 2 - cardH - 40
        
        drawStatCard(canvas, startX, cardY, cardW, cardH, "FINAL SCORE", gameState.score.toString(), 0xFFFFD166)
        drawStatCard(canvas, startX + cardW + cardGap, cardY, cardW, cardH, "TIER REACHED", gameState.tier.toString(), 0xFFFFD166)
        cardY += cardH + cardGap
        drawStatCard(canvas, startX, cardY, cardW, cardH, "FISH EATEN", gameState.fishEaten.toString(), 0xFFFFFFFF)
        drawStatCard(canvas, startX + cardW + cardGap, cardY, cardW, cardH, "TIME SURVIVED", formatTime(gameState.timeSurvived), 0xFFFFFFFF)
        
        val bannerY = cardY + cardH + 40
        if (gameState.score > gameState.highScore) {
            val pulse = (sin(gameOverTimer * 4) + 1) / 2
            textPaint.color = (0xFFFFD166.toFloat() * (0.5 + pulse * 0.5)).toInt() shl 24 or 0x00FFD166
            textPaint.textSize = 32f
            canvas.drawText("NEW HIGH SCORE!", screenWidth / 2, bannerY, textPaint)
        } else {
            textPaint.color = 0xFFB0B0A8
            textPaint.textSize = 20f
            canvas.drawText("Best: ${gameState.highScore} (Tier ${gameState.highScoreTier})", screenWidth / 2, bannerY, textPaint)
        }
        
        val btnW = 380f
        val btnH = 88f
        val btnY = panelY + panelH - btnH - 80
        drawButton(canvas, screenWidth / 2 - btnW - 24, btnY, btnW, btnH, "PLAY AGAIN", true, object : ButtonAction { override fun invoke() { restartGame() } })
        drawButton(canvas, screenWidth / 2 + 24, btnY, btnW, btnH, "MAIN MENU", false, object : ButtonAction { override fun invoke() { exitToMainMenu() } })
    }
    
    private fun formatTime(seconds: Float): String {
        val mins = (seconds / 60).toInt()
        val secs = (seconds % 60).toInt()
        return String.format("%d:%02d", mins, secs)
    }
    
    private fun drawStatCard(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, label: String, value: String, valueColor: Int) {
        drawPanel(canvas, x, y, w, h, 0xFF0A1628, 16)
        textPaint.color = 0xFFB0B0A8
        textPaint.textSize = 16f
        canvas.drawText(label, x + w / 2, y + 40, textPaint)
        textPaint.color = valueColor
        textPaint.textSize = 48f
        canvas.drawText(value, x + w / 2, y + 100, textPaint)
    }
    
    private fun drawPanel(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, bgColor: Int = 0xFF142D4A, radius: Float = 24) {
        paint.color = bgColor
        canvas.drawRoundRect(RectF(x, y, x + w, y + h), radius, radius, paint)
        paint.color = 0x60000000
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawRoundRect(RectF(x, y, x + w, y + h), radius, radius, paint)
        paint.style = Paint.Style.FILL
    }
    
    private fun drawPill(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, radius: Float) {
        paint.color = color
        canvas.drawRoundRect(RectF(x, y, x + w, y + h), radius, radius, paint)
    }
    
    private fun drawButton(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, text: String, primary: Boolean, action: ButtonAction) {
        drawButton(canvas, x, y, w, h, text, primary, if (primary) 0xFF06D6A0 else 0x00000000, action)
    }
    
    private fun drawButton(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, text: String, primary: Boolean, borderColor: Int, action: ButtonAction) {
        val pressed = inputManager.isButtonPressed(x, y, w, h)
        val focused = inputManager.isButtonFocused(x, y, w, h)
        val radius = 16f
        
        if (primary) {
            paint.color = if (pressed) 0xFF05B88A else 0xFF06D6A0
            canvas.drawRoundRect(RectF(x, y, x + w, y + h), radius, radius, paint)
            if (focused) {
                paint.color = 0xFFFFD166
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                canvas.drawRoundRect(RectF(x, y, x + w, y + h), radius, radius, paint)
                paint.style = Paint.Style.FILL
            }
            textPaint.color = 0xFFFFFFFF
        } else {
            if (borderColor != 0) {
                paint.color = if (pressed) (borderColor & 0xFFFFFF) | 0x30000000 else borderColor
            } else {
                paint.color = if (pressed) 0x10FFFFFF else 0x00000000
            }
            canvas.drawRoundRect(RectF(x, y, x + w, y + h), radius, radius, paint)
            paint.color = 0xFFFFFFFF
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            canvas.drawRoundRect(RectF(x, y, x + w, y + h), radius, radius, paint)
            paint.style = Paint.Style.FILL
            textPaint.color = 0xFFFFFFFF
        }
        textPaint.textSize = 22f
        canvas.drawText(text, x + w / 2, y + h / 2 + 8, textPaint)
    }
    
    private fun drawCircleButton(canvas: Canvas, x: Float, y: Float, size: Float, color: Int, text: String) {
        val pressed = inputManager.isButtonPressed(x, y, size, size)
        paint.color = if (pressed) (color & 0xFFFFFF) | 0xCC000000 else color
        canvas.drawCircle(x + size / 2, y + size / 2, size / 2, paint)
        textPaint.color = 0xFFFFFFFF
        textPaint.textSize = 32f
        canvas.drawText(text, x + size / 2, y + size / 2 + 10, textPaint)
    }
    
    private fun drawIconToggle(canvas: Canvas, x: Float, y: Float, size: Float, enabled: Boolean, onIcon: String, offIcon: String, onToggle: () -> Unit) {
        val pressed = inputManager.isButtonPressed(x, y, size, size)
        paint.color = if (pressed) 0x30FFFFFF else if (enabled) 0xFF06D6A0 else 0xFFB0B0A8
        canvas.drawRoundRect(RectF(x, y, x + size, y + size), 12f, 12f, paint)
        textPaint.color = 0xFFFFFFFF
        textPaint.textSize = 24f
        canvas.drawText(if (enabled) onIcon else offIcon, x + size / 2, y + size / 2 + 8, textPaint)
    }
    
    private fun drawToggleRow(canvas: Canvas, leftLabel: String, rightLabel: String, x: Float, y: Float, w: Float, leftActive: Boolean, onToggle: () -> Unit) {
        val btnH = 56f
        val btnW = w / 2 - 8
        textPaint.color = 0xFFFFFFFF
        textPaint.textSize = 20f
        canvas.drawText(leftLabel, x, y + 36, textPaint)
        drawButton(canvas, x, y, btnW, btnH, leftLabel, leftActive, object : ButtonAction { override fun invoke() { onToggle() } })
        drawButton(canvas, x + btnW + 16, y, btnW, btnH, rightLabel, !leftActive, object : ButtonAction { override fun invoke() { onToggle() } })
    }
    
    private fun drawCheckboxRow(canvas: Canvas, label: String, x: Float, y: Float, w: Float, checked: Boolean, onChange: (Boolean) -> Unit) {
        val boxSize = 32f
        paint.color = if (checked) 0xFF06D6A0 else 0xFFB0B0A8
        canvas.drawRoundRect(RectF(x, y, x + boxSize, y + boxSize), 6f, 6f, paint)
        if (checked) {
            paint.color = 0xFFFFFFFF
            paint.strokeWidth = 3f
            paint.style = Paint.Style.STROKE
            canvas.drawLine(x + 6, y + boxSize / 2, x + boxSize / 2, y + boxSize - 6, paint)
            canvas.drawLine(x + boxSize / 2, y + boxSize - 6, x + boxSize - 6, y + 6, paint)
            paint.style = Paint.Style.FILL
        }
        textPaint.color = 0xFFFFFFFF
        textPaint.textSize = 20f
        canvas.drawText(label, x + boxSize + 16, y + boxSize / 2 + 7, textPaint)
    }
    
    private fun drawSliderRow(canvas: Canvas, label: String, x: Float, y: Float, w: Float, min: Float, max: Float, value: Float, enabled: Boolean = true, onChange: (Float) -> Unit) {
        textPaint.color = if (enabled) 0xFFFFFFFF else 0xFFB0B0A8
        textPaint.textSize = 20f
        canvas.drawText("$label: ${String.format("%.1f", value)}", x, y + 28, textPaint)
        val trackY = y + 40
        val trackH = 4f
        paint.color = if (enabled) 0xFF1E88A8 else 0xFFB0B0A8
        canvas.drawRoundRect(RectF(x, trackY, x + w, trackY + trackH), 2f, 2f, paint)
        val fillW = w * ((value - min) / (max - min))
        paint.color = if (enabled) 0xFF06D6A0 else 0xFFB0B0A8
        canvas.drawRoundRect(RectF(x, trackY, x + fillW, trackY + trackH), 2f, 2f, paint)
        val handleX = x + fillW
        paint.color = 0xFFFFFFFF
        canvas.drawCircle(handleX, trackY + trackH / 2, 12f, paint)
    }
    
    private fun drawSectionHeader(canvas: Canvas, text: String, x: Float, y: Float) {
        textPaint.color = 0xFFFFD166
        textPaint.textSize = 24f
        canvas.drawText(text, x, y, textPaint)
    }
    
    private fun closePause() {
        showPauseOverlay = false
    }
    
    private fun restartGame() {
        showPauseOverlay = false
        showGameOver = false
        startGame()
    }
    
    private fun showSettingsFromPause() {
        showPauseOverlay = false
        showSettingsOverlay = true
    }
    
    private fun exitToMainMenu() {
        showPauseOverlay = false
        showSettingsOverlay = false
        showGameOver = false
        showMainMenu = true
        audioManager.playMusic("calm")
    }
    
    private fun showToast(message: String) {
        // Simple toast implementation
    }
    
    override fun onTouchEvent(event: MotionEvent): Boolean {
        inputManager.onTouchEvent(event)
        return true
    }
    
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return inputManager.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event)
    }
    
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        return inputManager.onKeyUp(keyCode, event) || super.onKeyUp(keyCode, event)
    }
    
    fun onPause() {
        if (!showMainMenu && !showGameOver) {
            showPauseOverlay = true
        }
        audioManager.onPause()
    }
    
    fun onResume() {
        audioManager.onResume()
    }
    
    fun onStop() {
        gameState.saveHighScore()
        settings.save()
    }
    
    fun destroy() {
        running.set(false)
        try { gameThread.join() } catch (e: InterruptedException) {}
        audioManager.release()
    }
}

interface ButtonAction {
    operator fun invoke()
}

// ============ GAME STATE ============

class GameState(private val context: Context) {
    var score: Int = 0
    var tier: Int = 1
    var hunger: Float = 100f
    var health: Int = 3
    var highScore: Int = 0
    var highScoreTier: Int = 1
    var fishEaten: Int = 0
    var timeSurvived: Float = 0f
    var invincibleTimer: Float = 0f
    
    val player = Player()
    private val prefs: SharedPreferences = context.getSharedPreferences("fish_growth", Context.MODE_PRIVATE)
    
    init { loadHighScore() }
    
    fun addScore(base: Int, preyTier: Int) {
        val gained = (base * tier / preyTier.toFloat()).toInt()
        score += gained
        checkTierUp()
        if (score > highScore) {
            highScore = score
            highScoreTier = tier
            saveHighScore()
        }
    }
    
    private fun checkTierUp() {
        val thresholds = intArrayOf(0, 50, 150, 300, 500, 800, 1200, 1800, 2500, 3500, 5000, 7000, 10000)
        while (tier < 12 && score >= thresholds[tier]) {
            tier++
            player.onTierUp(tier)
        }
    }
    
    fun damage(): Boolean {
        if (invincibleTimer > 0) return false
        health--
        invincibleTimer = 0.5f
        if (health <= 0) return true
        return false
    }
    
    fun resetRun() {
        score = 0
        tier = 1
        hunger = 100f
        health = 3
        fishEaten = 0
        timeSurvived = 0f
        invincibleTimer = 0f
        player.reset()
    }
    
    fun loadHighScore() {
        highScore = prefs.getInt("high_score", 0)
        highScoreTier = prefs.getInt("high_score_tier", 1)
    }
    
    fun saveHighScore() {
        prefs.edit().putInt("high_score", highScore).putInt("high_score_tier", highScoreTier).apply()
    }
}

class Player {
    var x: Float = 0f
    var y: Float = 0f
    var rotation: Float = 0f
    var targetRotation: Float = 0f
    var speed: Float = 300f
    var turnRate: Float = 5f
    var size: Float = 32f
    var swimPhase: Float = 0f
    var invincibleTimer: Float = 0f
    
    fun update(delta: Float, input: PointF, worldW: Float, worldH: Float) {
        if (input.x != 0f || input.y != 0f) {
            targetRotation = atan2(input.y, input.x)
        }
        
        val diff = normalizeAngle(targetRotation - rotation)
        rotation += diff * min(1f, delta * 6.67f)
        
        val moveX = cos(rotation) * speed * delta
        val moveY = sin(rotation) * speed * delta
        x += moveX
        y += moveY
        
        x = x.coerceIn(size, worldW - size)
        y = y.coerceIn(size, worldH - size)
        
        swimPhase += delta * 12f
        invincibleTimer = max(0f, invincibleTimer - delta)
    }
    
    fun onTierUp(newTier: Int) {
        size = 32f + (newTier - 1) * 18.5f
        speed = 300f + (newTier - 1) * 25f
        turnRate = 5f + (newTier - 1) * 0.3f
    }
    
    fun reset() {
        rotation = 0f
        targetRotation = 0f
        swimPhase = 0f
        invincibleTimer = 0f
        onTierUp(1)
    }
    
    fun draw(canvas: Canvas, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotation * 180 / 3.14159f + 90)
        
        val blink = invincibleTimer > 0 && (invincibleTimer * 10) % 2 < 1
        if (!blink) {
            paint.color = 0xFF06D6A0
            val tailX = -size * 0.8f
            val tailY1 = -size * 0.4f
            val tailY2 = size * 0.4f
            val path = Path().apply {
                moveTo(size * 0.6f, 0f)
                lineTo(tailX, tailY1)
                lineTo(-size * 0.3f, 0f)
                lineTo(tailX, tailY2)
                close()
            }
            canvas.drawPath(path, paint)
            
            paint.color = 0xFF000000
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            
            paint.color = 0xFFFFFFFF
            canvas.drawCircle(size * 0.3f, -size * 0.15f, size * 0.08f, paint)
            paint.color = 0xFF000000
            canvas.drawCircle(size * 0.32f, -size * 0.15f, size * 0.04f, paint)
        }
        canvas.restore()
    }
    
    private fun normalizeAngle(angle: Float): Float {
        var a = angle
        while (a > 3.14159f) a -= 2 * 3.14159f
        while (a < -3.14159f) a += 2 * 3.14159f
        return a
    }
}

// ============ SETTINGS ============

class Settings(private val context: Context) {
    var joystickMode: Int = 0
    var sensitivity: Float = 1.0f
    var gamepadDeadzone: Float = 0.15f
    var hapticsEnabled: Boolean = true
    var screenShakeEnabled: Boolean = true
    var masterVol: Float = 1.0f
    var musicVol: Float = 0.7f
    var sfxVol: Float = 1.0f
    
    private val prefs: SharedPreferences = context.getSharedPreferences("fish_growth_settings", Context.MODE_PRIVATE)
    
    init { load() }
    
    fun load() {
        joystickMode = prefs.getInt("joystick_mode", 0)
        sensitivity = prefs.getFloat("sensitivity", 1.0f)
        gamepadDeadzone = prefs.getFloat("gamepad_deadzone", 0.15f)
        hapticsEnabled = prefs.getBoolean("haptics_enabled", true)
        screenShakeEnabled = prefs.getBoolean("screen_shake_enabled", true)
        masterVol = prefs.getFloat("master_vol", 1.0f)
        musicVol = prefs.getFloat("music_vol", 0.7f)
        sfxVol = prefs.getFloat("sfx_vol", 1.0f)
    }
    
    fun save() {
        prefs.edit()
            .putInt("joystick_mode", joystickMode)
            .putFloat("sensitivity", sensitivity)
            .putFloat("gamepad_deadzone", gamepadDeadzone)
            .putBoolean("haptics_enabled", hapticsEnabled)
            .putBoolean("screen_shake_enabled", screenShakeEnabled)
            .putFloat("master_vol", masterVol)
            .putFloat("music_vol", musicVol)
            .putFloat("sfx_vol", sfxVol)
            .apply()
    }
    
    fun reset() {
        joystickMode = 0
        sensitivity = 1.0f
        gamepadDeadzone = 0.15f
        hapticsEnabled = true
        screenShakeEnabled = true
        masterVol = 1.0f
        musicVol = 0.7f
        sfxVol = 1.0f
        save()
    }
}

// ============ INPUT MANAGER ============

class InputManager(
    private val context: Context,
    private val settings: Settings,
    private val gameState: GameState
) {
    private var virtualVec = PointF(0f, 0f)
    private var tapTarget: PointF? = null
    private var gamepadConnected = false
    private var joystickActive = false
    private var joystickCenterX = 0f
    private var joystickCenterY = 0f
    private var joystickRadius = 120f
    private var handleX = 0f
    private var handleY = 0f
    private var joystickVisible = false
    private var joystickFade = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var touchId = -1
    private var leftThirdX = 0f
    private var screenW = 0f
    private var screenH = 0f
    private var safeL = 0f
    private var safeT = 0f
    private var safeR = 0f
    private var safeB = 0f
    private var pauseBtnRect = RectF()
    private var focusedButton: RectF? = null
    private var pressedButton: RectF? = null
    private var gamepadLeftStickX = 0f
    private var gamepadLeftStickY = 0f
    
    fun recalcPositions(w: Float, h: Float, sL: Float, sT: Float, sR: Float, sB: Float) {
        screenW = w
        screenH = h
        safeL = sL
        safeT = sT
        safeR = sR
        safeB = sB
        leftThirdX = w / 3
        joystickCenterX = safeL + joystickRadius
        joystickCenterY = screenH - safeB - joystickRadius
        handleX = joystickCenterX
        handleY = joystickCenterY
        pauseBtnRect.set(safeR - 72, safeT, safeR, safeT + 72)
    }
    
    fun setJoystickMode(mode: Int) {
        if (mode == 0) {
            joystickVisible = true
            joystickFade = 1f
        } else {
            joystickVisible = false
            joystickFade = 0f
        }
    }
    
    fun hasGamepad(): Boolean = gamepadConnected
    
    fun getMoveVector(): PointF {
        if (gamepadConnected) {
            return PointF(gamepadLeftStickX * settings.sensitivity, gamepadLeftStickY * settings.sensitivity)
        }
        if (settings.joystickMode == 0) {
            return PointF(virtualVec.x * settings.sensitivity, virtualVec.y * settings.sensitivity)
        }
        return computeTapVector() ?: PointF(0f, 0f)
    }
    
    private fun computeTapVector(): PointF? {
        tapTarget?.let { target ->
            val dx = target.x - gameState.player.x
            val dy = target.y - gameState.player.y
            val dist = hypot(dx, dy)
            if (dist > 10f) {
                return PointF(dx / dist, dy / dist)
            }
        }
        return null
    }
    
    fun update(delta: Float) {
        if (joystickFade > 0) joystickFade = max(0f, joystickFade - delta * 5)
        if (joystickFade < 1 && joystickActive) joystickFade = min(1f, joystickFade + delta * 5)
        
        if (joystickActive && !gamepadConnected) {
            val dx = lastTouchX - joystickCenterX
            val dy = lastTouchY - joystickCenterY
            val dist = hypot(dx, dy)
            val deadZone = joystickRadius * 0.15f
            if (dist > deadZone) {
                val clampedDist = min(dist, joystickRadius)
                handleX = joystickCenterX + dx / dist * clampedDist
                handleY = joystickCenterY + dy / dist * clampedDist
                virtualVec.set((handleX - joystickCenterX) / joystickRadius, (handleY - joystickCenterY) / joystickRadius)
            } else {
                virtualVec.set(0f, 0f)
                handleX = joystickCenterX
                handleY = joystickCenterY
            }
        } else if (!joystickActive && settings.joystickMode == 0) {
            handleX += (joystickCenterX - handleX) * min(1f, delta * 8)
            handleY += (joystickCenterY - handleY) * min(1f, delta * 8)
            virtualVec.set(0f, 0f)
        }
    }
    
    fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val idx = event.actionIndex
        val id = event.getPointerId(idx)
        val x = event.getX(idx)
        val y = event.getY(idx)
        
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (showSettingsOverlay()) return true
                if (showPauseOverlay()) return true
                if (showGameOver()) return true
                if (showMainMenu()) return true
                
                if (x < leftThirdX && settings.joystickMode == 0 && !gamepadConnected) {
                    touchId = id
                    joystickActive = true
                    joystickCenterX = x.coerceIn(safeL + joystickRadius, safeR - joystickRadius)
                    joystickCenterY = y.coerceIn(safeT + joystickRadius, safeB - joystickRadius)
                    handleX = joystickCenterX
                    handleY = joystickCenterY
                    lastTouchX = x
                    lastTouchY = y
                    joystickVisible = true
                    joystickFade = 1f
                    return true
                }
                
                if (settings.joystickMode == 1) {
                    tapTarget = PointF(x + cameraX, y + cameraY)
                    return true
                }
                
                checkButtonPress(x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                if (id == touchId && joystickActive) {
                    lastTouchX = x
                    lastTouchY = y
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (id == touchId) {
                    joystickActive = false
                    touchId = -1
                    return true
                }
                checkButtonRelease(x, y)
            }
        }
        return true
    }
    
    private fun checkButtonPress(x: Float, y: Float) {
        if (pauseBtnRect.contains(x, y)) {
            pressedButton = RectF(pauseBtnRect)
            return
        }
        if (showPauseOverlay()) {
            checkPauseButtons(x, y)
        } else if (showSettingsOverlay()) {
            checkSettingsButtons(x, y)
        } else if (showGameOver()) {
            checkGameOverButtons(x, y)
        } else if (showMainMenu()) {
            checkMainMenuButtons(x, y)
        }
    }
    
    private fun checkButtonRelease(x: Float, y: Float) {
        if (pressedButton != null && pressedButton!!.contains(x, y)) {
            if (pressedButton == pauseBtnRect) {
                (context as? GameView)?.let { it.showPauseOverlay = true }
            }
            pressedButton = null
        }
        if (focusedButton != null && focusedButton!!.contains(x, y)) {
            // Handle focused button release
        }
        focusedButton = null
    }
    
    private fun checkPauseButtons(x: Float, y: Float) {
        val btnW = 720f
        val btnH = 88f
        val btnX = screenW / 2 - btnW / 2
        var btnY = (screenH - btnH * 5 - 16 * 4) / 2
        val actions = arrayOf(
            { (context as? GameView)?.closePause() },
            { (context as? GameView)?.restartGame() },
            { (context as? GameView)?.showSettingsFromPause() },
            { (context as? GameView)?.exitToMainMenu() },
            { }
        )
        for (i in 0..4) {
            val rect = RectF(btnX, btnY, btnX + btnW, btnY + btnH)
            if (rect.contains(x, y)) {
                actions[i]()
                break
            }
            btnY += btnH + 16
        }
    }
    
    private fun checkSettingsButtons(x: Float, y: Float) {
        // Simplified - would need full implementation
    }
    
    private fun checkGameOverButtons(x: Float, y: Float) {
        val btnW = 380f
        val btnH = 88f
        val panelY = (screenH - min(1200f, screenH * 0.9f)) / 2
        val btnY = panelY + min(1200f, screenH * 0.9f) - btnH - 80
        if (RectF(screenW / 2 - btnW - 24, btnY, screenW / 2 - 24, btnY + btnH).contains(x, y)) {
            (context as? GameView)?.restartGame()
        } else if (RectF(screenW / 2 + 24, btnY, screenW / 2 + btnW + 24, btnY + btnH).contains(x, y)) {
            (context as? GameView)?.exitToMainMenu()
        }
    }
    
    private fun checkMainMenuButtons(x: Float, y: Float) {
        val btnW = min(600f, screenW * 0.8f)
        val btnH = 88f
        val btnX = screenW / 2 - btnW / 2
        var btnY = safeT + 200 + 80 + 80 + 120 + 16
        if (RectF(btnX, btnY, btnX + btnW, btnY + btnH).contains(x, y)) {
            (context as? GameView)?.startGame()
        }
        btnY += btnH + 16
        if (RectF(btnX, btnY, btnX + btnW, btnY + btnH).contains(x, y)) {
            (context as? GameView)?.showSettingsOverlay = true
        }
        btnY += btnH + 16
        if (RectF(btnX, btnY, btnX + btnW, btnY + btnH).contains(x, y)) {
            (context as Activity).finish()
        }
    }
    
    fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                gamepadConnected = true
                true
            }
            KeyEvent.KEYCODE_BUTTON_A -> {
                gamepadConnected = true
                if (showPauseOverlay()) checkPauseButtons(screenW/2, screenH/2)
                else if (showSettingsOverlay()) checkSettingsButtons(screenW/2, screenH/2)
                else if (showGameOver()) checkGameOverButtons(screenW/2, screenH/2)
                else if (showMainMenu()) checkMainMenuButtons(screenW/2, screenH/2)
                true
            }
            KeyEvent.KEYCODE_BUTTON_B -> {
                if (showPauseOverlay()) { (context as? GameView)?.closePause(); true }
                else if (showSettingsOverlay()) { (context as? GameView)?.showSettingsOverlay = false; true }
                else if (showGameOver()) { (context as? GameView)?.exitToMainMenu(); true }
                else false
            }
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> {
                if (!showMainMenu && !showGameOver) {
                    (context as? GameView)?.let { v -> v.showPauseOverlay = !v.showPauseOverlay }
                }
                true
            }
            else -> false
        }
    }
    
    fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_THUMBL || keyCode == KeyEvent.KEYCODE_BUTTON_THUMBR) {
            // Gamepad stick release
        }
        return false
    }
    
    fun drawJoystick(canvas: Canvas) {
        if (settings.joystickMode == 1 || gamepadConnected || !joystickVisible || joystickFade <= 0) return
        if (!joystickActive && joystickFade < 0.01f) return
        
        val alpha = joystickFade
        canvas.save()
        
        canvas.translate(joystickCenterX, joystickCenterY)
        val p = Paint().apply { isAntiAlias = true }
        p.color = (0x80142D4A.toFloat() * alpha).toInt() shl 24 or 0x00142D4A
        canvas.drawCircle(0f, 0f, joystickRadius, p)
        p.color = (0xFF1E88A8.toFloat() * alpha).toInt() shl 24 or 0x001E88A8
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        canvas.drawCircle(0f, 0f, joystickRadius, p)
        p.style = Paint.Style.FILL
        
        val hx = handleX - joystickCenterX
        val hy = handleY - joystickCenterY
        canvas.translate(hx, hy)
        p.color = (0xFF06D6A0.toFloat() * alpha).toInt() shl 24 or 0x0006D6A0
        canvas.drawCircle(0f, 0f, 48f, p)
        p.color = (0xFFFFFFFF.toFloat() * alpha).toInt() shl 24 or 0x00FFFFFF
        canvas.drawCircle(0f, 0f, 16f, p)
        
        canvas.restore()
    }
    
    fun isButtonPressed(x: Float, y: Float, w: Float, h: Float): Boolean {
        return pressedButton != null && pressedButton!!.contains(x + w/2, y + h/2)
    }
    
    fun isButtonFocused(x: Float, y: Float, w: Float, h: Float): Boolean {
        return focusedButton != null && focusedButton!!.contains(x + w/2, y + h/2)
    }
    
    private fun showSettingsOverlay(): Boolean = (context as? GameView)?.showSettingsOverlay == true
    private fun showPauseOverlay(): Boolean = (context as? GameView)?.showPauseOverlay == true
    private fun showGameOver(): Boolean = (context as? GameView)?.showGameOver == true
    private fun showMainMenu(): Boolean = (context as? GameView)?.showMainMenu == true
    private var cameraX = 0f
    private var cameraY = 0f
}

// ============ AUDIO MANAGER ============

class AudioManagerImpl(private val context: Context, private val settings: Settings) {
    private var musicPlayer: MediaPlayer? = null
    private var currentTrack = ""
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasFocus = true
    private val sfxPool = mutableListOf<MediaPlayer>()
    
    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { focusChange ->
                    when (focusChange) {
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> duckMaster(-20f, 0.2f)
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> duckMaster(-20f, 0.2f)
                        AudioManager.AUDIOFOCUS_LOSS -> {
                            pauseMusic()
                            duckMaster(-20f, 0.2f)
                        }
                        AudioManager.AUDIOFOCUS_GAIN -> restoreMaster(0.2f)
                    }
                }
                .build()
        }
    }
    
    fun playMusic(track: String) {
        if (currentTrack == track) return
        currentTrack = track
        crossfadeTo(track)
    }
    
    private fun crossfadeTo(track: String) {
        val newPlayer = MediaPlayer.create(context, getMusicRes(track))
        if (newPlayer == null) return
        newPlayer.isLooping = true
        newPlayer.volume = 0f
        newPlayer.start()
        
        val oldPlayer = musicPlayer
        musicPlayer = newPlayer
        
        // Crossfade
        val steps = 20
        val stepTime = 100L
        for (i in 1..steps) {
            Thread.sleep(stepTime)
            val progress = i / steps.toFloat()
            newPlayer.volume = settings.musicVol * settings.masterVol * progress
            oldPlayer?.let { it.volume = settings.musicVol * settings.masterVol * (1 - progress) }
        }
        oldPlayer?.stop()
        oldPlayer?.release()
    }
    
    private fun getMusicRes(track: String): Int {
        return when (track) {
            "calm" -> R.raw.music_calm
            "tension" -> R.raw.music_tension
            "intense" -> R.raw.music_intense
            else -> R.raw.music_calm
        }
    }
    
    fun playSfx(name: String) {
        val resId = when (name) {
            "eat" -> R.raw.sfx_eat
            "tierup" -> R.raw.sfx_tierup
            "hurt" -> R.raw.sfx_hurt
            "death" -> R.raw.sfx_death
            "hook_warn" -> R.raw.sfx_hook_warn
            "button" -> R.raw.sfx_button
            else -> R.raw.sfx_button
        }
        val player = MediaPlayer.create(context, resId)
        player?.let {
            it.volume = settings.sfxVol * settings.masterVol
            it.setOnCompletionListener { mp -> mp.release(); sfxPool.remove(mp) }
            it.start()
            sfxPool.add(it)
        }
    }
    
    fun applySettings() {
        musicPlayer?.volume = settings.musicVol * settings.masterVol
        sfxPool.forEach { it.volume = settings.sfxVol * settings.masterVol }
    }
    
    fun duckMaster(amountDb: Float, time: Float) {
        val targetVol = settings.masterVol * (1f + amountDb / 20f)
        // Simplified - would need proper dB conversion
    }
    
    fun restoreMaster(time: Float) {
        musicPlayer?.volume = settings.musicVol * settings.masterVol
    }
    
    fun pauseMusic() {
        musicPlayer?.pause()
    }
    
    fun onPause() {
        requestAudioFocus()
    }
    
    fun onResume() {
        abandonAudioFocus()
    }
    
    private fun requestAudioFocus() {
        audioFocusRequest?.let { audioManager.requestAudioFocus(it) }
    }
    
    private fun abandonAudioFocus() {
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }
    
    fun release() {
        musicPlayer?.stop()
        musicPlayer?.release()
        sfxPool.forEach { it.stop(); it.release() }
        sfxPool.clear()
        abandonAudioFocus()
    }
}

// ============ VIBRATION MANAGER ============

class VibrationManager(private val context: Context, private val settings: Settings) {
    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    
    fun vibrateEat() {
        if (settings.hapticsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        }
    }
    
    fun vibrateTierUp() {
        if (settings.hapticsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        }
    }
    
    fun vibrateHurt() {
        if (settings.hapticsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        }
    }
    
    fun vibrateDeath() {
        if (settings.hapticsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 30, 10, 30), -1), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        }
    }
}

// ============ FISH POOL ============

class FishPool {
    private val active = mutableListOf<Fish>()
    private val inactive = ConcurrentLinkedQueue<Fish>()
    private val maxActive = 30
    
    fun acquire(species: FishSpecies, sizeVariant: Int, x: Float, y: Float, velocity: PointF): Fish {
        val fish = inactive.poll() ?: Fish()
        fish.init(species, sizeVariant, x, y, velocity)
        active.add(fish)
        return fish
    }
    
    fun release(fish: Fish) {
        active.remove(fish)
        fish.active = false
        inactive.offer(fish)
    }
    
    fun updateAll(delta: Float, gameState: GameState) {
        val toRemove = mutableListOf<Fish>()
        for (fish in active) {
            fish.update(delta, gameState)
            if (!fish.active || fish.x < -200 || fish.x > gameState.player.x + 4000 || fish.y < -200 || fish.y > gameState.player.y + 4000) {
                toRemove.add(fish)
            }
        }
        for (fish in toRemove) release(fish)
    }
    
    fun drawAll(canvas: Canvas, paint: Paint) {
        for (fish in active) fish.draw(canvas, paint)
    }
    
    fun clear() {
        for (fish in active) {
            fish.active = false
            inactive.offer(fish)
        }
        active.clear()
    }
    
    val activeCount: Int get() = active.size
}

class Fish {
    var species: FishSpecies = FishSpecies.MINNOW
    var sizeVariant: Int = 0
    var tier: Int = 1
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var rotation: Float = 0f
    var size: Float = 32f
    var baseScore: Int = 10
    var behaviorTimer: Float = 0f
    var wanderTargetX: Float = 0f
    var wanderTargetY: Float = 0f
    var active = true
    var swimPhase: Float = 0f
    var lifetime: Float = 0f
    
    fun init(s: FishSpecies, sv: Int, startX: Float, startY: Float, vel: PointF) {
        species = s
        sizeVariant = sv
        x = startX
        y = startY
        vx = vel.x
        vy = vel.y
        rotation = atan2(vy, vx)
        active = true
        swimPhase = 0f
        lifetime = 0f
        
        when (species) {
            FishSpecies.MINNOW -> {
                tier = 1 + sizeVariant
                size = 32f + sizeVariant * 16f
                baseScore = 10
            }
            FishSpecies.PERCH -> {
                tier = 2 + sizeVariant
                size = 48f + sizeVariant * 16f
                baseScore = 25
            }
            FishSpecies.BASS -> {
                tier = 4 + sizeVariant
                size = 64f + sizeVariant * 24f
                baseScore = 50
            }
            FishSpecies.PIKE -> {
                tier = 6 + sizeVariant
                size = 96f + sizeVariant * 32f
                baseScore = 100
            }
            FishSpecies.SHARK -> {
                tier = 8 + sizeVariant
                size = 128f + sizeVariant * 48f
                baseScore = 200
            }
        }
        
        pickWanderTarget()
    }
    
    fun update(delta: Float, gameState: GameState) {
        lifetime += delta
        swimPhase += delta * 12f
        
        val player = gameState.player
        val dx = player.x - x
        val dy = player.y - y
        val dist = hypot(dx, dy)
        
        when (species) {
            FishSpecies.MINNOW -> updateWander(delta)
            FishSpecies.PERCH -> {
                if (dist < 300 && player.tier > tier) updateFlee(delta, dx, dy, dist)
                else updateWander(delta)
            }
            FishSpecies.BASS -> {
                if (dist < 400 && player.tier < tier) updateChase(delta, dx, dy, dist)
                else updateWander(delta)
            }
            FishSpecies.PIKE -> {
                if (dist < 200 && player.tier < tier) updateAmbush(delta, dx, dy, dist)
                else updateWander(delta)
            }
            FishSpecies.SHARK -> updatePatrol(delta)
        }
        
        x += vx * delta
        y += vy * delta
        rotation = atan2(vy, vx)
        
        if (dist < player.size + size) {
            onCollision(gameState)
        }
    }
    
    private fun updateWander(delta: Float) {
        behaviorTimer -= delta
        if (behaviorTimer <= 0) {
            pickWanderTarget()
            behaviorTimer = Random.nextFloat(2f, 5f)
        }
        val dx = wanderTargetX - x
        val dy = wanderTargetY - y
        val dist = hypot(dx, dy)
        if (dist > 10f) {
            vx += (dx / dist - vx / 100f) * delta * 50f
            vy += (dy / dist - vy / 100f) * delta * 50f
        }
        val speed = hypot(vx, vy)
        if (speed > 80f) { vx = vx / speed * 80f; vy = vy / speed * 80f }
    }
    
    private fun pickWanderTarget() {
        wanderTargetX = x + Random.nextFloat(-500f, 500f)
        wanderTargetY = y + Random.nextFloat(-500f, 500f)
    }
    
    private fun updateFlee(delta: Float, dx: Float, dy: Float, dist: Float) {
        val fleeSpeed = 120f
        vx += (-dx / dist - vx / 100f) * delta * 100f
        vy += (-dy / dist - vy / 100f) * delta * 100f
        val speed = hypot(vx, vy)
        if (speed > fleeSpeed) { vx = vx / speed * fleeSpeed; vy = vy / speed * fleeSpeed }
    }
    
    private fun updateChase(delta: Float, dx: Float, dy: Float, dist: Float) {
        val chaseSpeed = 150f
        vx += (dx / dist - vx / 100f) * delta * 100f
        vy += (dy / dist - vy / 100f) * delta * 100f
        val speed = hypot(vx, vy)
        if (speed > chaseSpeed) { vx = vx / speed * chaseSpeed; vy = vy / speed * chaseSpeed }
    }
    
    private fun updateAmbush(delta: Float, dx: Float, dy: Float, dist: Float) {
        val ambushSpeed = 200f
        vx += (dx / dist - vx / 100f) * delta * 150f
        vy += (dy / dist - vy / 100f) * delta * 150f
        val speed = hypot(vx, vy)
        if (speed > ambushSpeed) { vx = vx / speed * ambushSpeed; vy = vy / speed * ambushSpeed }
    }
    
    private fun updatePatrol(delta: Float) {
        behaviorTimer -= delta
        if (behaviorTimer <= 0) {
            pickWanderTarget()
            behaviorTimer = Random.nextFloat(3f, 8f)
        }
        updateWander(delta)
    }
    
    private fun onCollision(gameState: GameState) {
        if (gameState.player.invincibleTimer > 0) return
        if (tier <= gameState.tier) {
            gameState.addScore(baseScore, tier)
            gameState.fishEaten++
            gameState.hunger = min(100f, gameState.hunger + 15f)
            active = false
        } else {
            val dead = gameState.damage()
            if (dead) {
                // Game over handled elsewhere
            }
            val knockback = 200f
            val angle = atan2(gameState.player.y - y, gameState.player.x - x)
            gameState.player.x += cos(angle) * knockback
            gameState.player.y += sin(angle) * knockback
        }
    }
    
    fun draw(canvas: Canvas, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotation * 180 / 3.14159f + 90)
        
        paint.color = when (species) {
            FishSpecies.MINNOW -> 0xFF00FF00
            FishSpecies.PERCH -> 0xFFFFFF00
            FishSpecies.BASS -> 0xFFFFA500
            FishSpecies.PIKE -> 0xFFFF00FF
            FishSpecies.SHARK -> 0xFFFF0000
        }
        val tailX = -size * 0.7f
        val path = Path().apply {
            moveTo(size * 0.5f, 0f)
            lineTo(tailX, -size * 0.3f)
            lineTo(-size * 0.2f, 0f)
            lineTo(tailX, size * 0.3f)
            close()
        }
        canvas.drawPath(path, paint)
        paint.color = 0xFF000000
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        
        canvas.restore()
    }
}

enum class FishSpecies { MINNOW, PERCH, BASS, PIKE, SHARK }

// ============ HAZARD POOL ============

class HazardPool {
    private val active = mutableListOf<Hazard>()
    private val inactive = ConcurrentLinkedQueue<Hazard>()
    
    fun acquireHook(x: Float, y: Float): Hazard {
        val h = inactive.poll() ?: Hazard()
        h.initHook(x, y)
        active.add(h)
        return h
    }
    
    fun acquireJellyfish(x: Float, y: Float): Hazard {
        val h = inactive.poll() ?: Hazard()
        h.initJellyfish(x, y)
        active.add(h)
        return h
    }
    
    fun release(h: Hazard) {
        active.remove(h)
        h.active = false
        inactive.offer(h)
    }
    
    fun updateAll(delta: Float, gameState: GameState) {
        val toRemove = mutableListOf<Hazard>()
        for (h in active) {
            h.update(delta, gameState)
            if (!h.active) toRemove.add(h)
        }
        for (h in toRemove) release(h)
    }
    
    fun drawAll(canvas: Canvas, paint: Paint) {
        for (h in active) h.draw(canvas, paint)
    }
    
    fun clear() {
        for (h in active) { h.active = false; inactive.offer(h) }
        active.clear()
    }
}

class Hazard {
    var type: HazardType = HazardType.HOOK
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var timer: Float = 0f
    var phase: Int = 0
    var active = true
    var warningTimer: Float = 0f
    var strike = false
    
    fun initHook(startX: Float, startY: Float) {
        type = HazardType.HOOK
        x = startX
        y = startY
        timer = 0f
        phase = 0
        active = true
        warningTimer = 3f
        strike = false
    }
    
    fun initJellyfish(startX: Float, startY: Float) {
        type = HazardType.JELLYFISH
        x = startX
        y = startY
        vx = Random.nextFloat(-20f, 20f)
        vy = Random.nextFloat(10f, 30f)
        timer = 0f
        active = true
    }
    
    fun update(delta: Float, gameState: GameState) {
        timer += delta
        when (type) {
            HazardType.HOOK -> {
                warningTimer -= delta
                if (warningTimer <= 0 && !strike) {
                    strike = true
                    vy = 800f
                }
                if (strike) {
                    y += vy * delta
                    if (y > gameState.player.y + 2000) active = false
                }
                val player = gameState.player
                if (strike && abs(player.x - x) < 20 && player.y > y && player.y < y + 1000) {
                    if (player.invincibleTimer <= 0) {
                        // Instant death
                        gameState.health = 0
                    }
                }
            }
            HazardType.JELLYFISH -> {
                x += vx * delta
                y += vy * delta
                if (timer > 20f || x < -200 || x > gameState.player.x + 4000) active = false
                
                val player = gameState.player
                val dx = player.x - x
                val dy = player.y - y
                if (hypot(dx, dy) < player.size + 40) {
                    if (player.invincibleTimer <= 0) {
                        val dead = gameState.damage()
                        val angle = atan2(dy, dx)
                        player.x += cos(angle) * 200
                        player.y += sin(angle) * 200
                    }
                }
            }
        }
    }
    
    fun draw(canvas: Canvas, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        when (type) {
            HazardType.HOOK -> {
                if (!strike) {
                    paint.color = 0xFFFF6B6B
                    paint.strokeWidth = 4f
                    paint.style = Paint.Style.STROKE
                    canvas.drawLine(0f, 0f, 0f, 1000f, paint)
                    paint.style = Paint.Style.FILL
                } else {
                    paint.color = 0xFF8B4513
                    paint.strokeWidth = 8f
                    paint.style = Paint.Style.STROKE
                    canvas.drawLine(0f, 0f, 0f, 1000f, paint)
                    paint.style = Paint.Style.FILL
                    paint.color = 0xFF8B4513
                    canvas.drawRect(RectF(-16f, 1000f - 40f, 16f, 1000f), paint)
                }
            }
            HazardType.JELLYFISH -> {
                paint.color = 0xFF00FFFF
                canvas.drawCircle(0f, 0f, 40f, paint)
                paint.color = 0xFFFFFFFF
                canvas.drawCircle(-10f, -10f, 8f, paint)
                canvas.drawCircle(10f, -10f, 8f, paint)
                for (i in 0..3) {
                    val tx = (i - 1.5f) * 15f
                    canvas.drawLine(tx, 40f, tx + sin(timer * 5 + i) * 10, 80f, paint)
                }
            }
        }
        canvas.restore()
    }
}

enum class HazardType { HOOK, JELLYFISH }

// ============ SPAWNER ============

class Spawner(private val gameState: GameState, private val settings: Settings) {
    private var timer: Float = 0f
    private val intervalRange = PointF(0.8f, 1.5f)
    
    fun reset() { timer = 0f }
    
    fun update(delta: Float, fishPool: FishPool, hazardPool: HazardPool, gameState: GameState) {
        timer -= delta
        if (timer <= 0 && fishPool.activeCount < 30) {
            spawnRandom(fishPool, hazardPool, gameState)
            timer = Random.nextFloat(intervalRange.x, intervalRange.y)
        }
        
        // Hazard spawning
        if (Random.nextFloat() < delta * 0.1) {
            spawnHazard(hazardPool, gameState)
        }
    }
    
    private fun spawnRandom(fishPool: FishPool, hazardPool: HazardPool, gameState: GameState) {
        val tier = gameState.tier
        val species = pickSpecies(tier)
        val sizeVariant = pickSizeVariant(species, tier)
        val (x, y, vx, vy) = pickSpawnPos(gameState)
        fishPool.acquire(species, sizeVariant, x, y, PointF(vx, vy))
    }
    
    private fun pickSpecies(tier: Int): FishSpecies {
        val weights = mutableMapOf<FishSpecies, Float>()
        when {
            tier <= 2 -> { weights[FishSpecies.MINNOW] = 0.8f; weights[FishSpecies.PERCH] = 0.2f }
            tier <= 4 -> { weights[FishSpecies.MINNOW] = 0.5f; weights[FishSpecies.PERCH] = 0.3f; weights[FishSpecies.BASS] = 0.2f }
            tier <= 6 -> { weights[FishSpecies.PERCH] = 0.4f; weights[FishSpecies.BASS] = 0.4f; weights[FishSpecies.PIKE] = 0.2f }
            tier <= 8 -> { weights[FishSpecies.BASS] = 0.3f; weights[FishSpecies.PIKE] = 0.4f; weights[FishSpecies.SHARK] = 0.3f }
            else -> { weights[FishSpecies.PIKE] = 0.4f; weights[FishSpecies.SHARK] = 0.6f }
        }
        val total = weights.values.sum()
        var r = Random.nextFloat() * total
        for ((s, w) in weights) {
            r -= w
            if (r <= 0) return s
        }
        return FishSpecies.MINNOW
    }
    
    private fun pickSizeVariant(species: FishSpecies, tier: Int): Int {
        val minT = when (species) {
            FishSpecies.MINNOW -> 1
            FishSpecies.PERCH -> 2
            FishSpecies.BASS -> 4
            FishSpecies.PIKE -> 6
            FishSpecies.SHARK -> 8
        }
        val maxT = minT + 2
        val clampedTier = tier.coerceIn(minT, maxT)
        return clampedTier - minT
    }
    
    private fun pickSpawnPos(gameState: GameState): PointF {
        val edge = Random.nextInt(4)
        val margin = 100f
        val worldW = gameState.player.x * 2 + 2000
        val worldH = gameState.player.y * 2 + 2000
        return when (edge) {
            0 -> PointF(Random.nextFloat(0f, worldW), -margin) // top
            1 -> PointF(worldW + margin, Random.nextFloat(0f, worldH)) // right
            2 -> PointF(Random.nextFloat(0f, worldW), worldH + margin) // bottom
            else -> PointF(-margin, Random.nextFloat(0f, worldH)) // left
        }
    }
    
    private fun spawnHazard(hazardPool: HazardPool, gameState: GameState) {
        val hazardType = if (Random.nextBoolean()) HazardType.HOOK else HazardType.JELLYFISH
        val (x, y) = when (hazardType) {
            HazardType.HOOK -> {
                val spawnX = Random.nextFloat(gameState.player.x - 1000, gameState.player.x + 1000).coerceIn(0f, gameState.player.x * 2)
                Pair(spawnX, -100f)
            }
            HazardType.JELLYFISH -> {
                val edge = Random.nextInt(4)
                val worldW = gameState.player.x * 2
                val worldH = gameState.player.y * 2
                when (edge) {
                    0 -> Pair(Random.nextFloat(0f, worldW), -100f)
                    1 -> Pair(worldW + 100f, Random.nextFloat(0f, worldH))
                    2 -> Pair(Random.nextFloat(0f, worldW), worldH + 100f)
                    else -> Pair(-100f, Random.nextFloat(0f, worldH))
                }
            }
        }
        when (hazardType) {
            HazardType.HOOK -> hazardPool.acquireHook(x, y)
            HazardType.JELLYFISH -> hazardPool.acquireJellyfish(x, y)
        }
    }
}

// ============ PARTICLE SYSTEM ============

class ParticleSystem {
    private val particles = mutableListOf<Particle>()
    
    fun addScorePopup(x: Float, y: Float, text: String, color: Int) {
        particles.add(Particle(x, y, text, color, 0.6f))
    }
    
    fun addTierUpPopup(tier: Int) {
        particles.add(Particle(0f, 0f, "TIER $tier!", 0xFFFFD166, 1f))
    }
    
    fun update(delta: Float) {
        for (p in particles) p.update(delta)
        particles.removeAll { !p.active }
    }
    
    fun draw(canvas: Canvas, paint: Paint) {
        for (p in particles) p.draw(canvas, paint)
    }
    
    fun clear() { particles.clear() }
}

class Particle(var x: Float, var y: Float, val text: String, val color: Int, val duration: Float) {
    var timer: Float = 0f
    var active = true
    private val textPaint = Paint().apply { isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER; textSize = 32f }
    
    fun update(delta: Float) {
        timer += delta
        y -= delta * 100f
        textPaint.alpha = (255 * (1 - timer / duration)).toInt()
        if (timer >= duration) active = false
    }
    
    fun draw(canvas: Canvas, paint: Paint) {
        textPaint.color = color
        canvas.drawText(text, x, y, textPaint)
    }
}

// ============ PARALLAX LAYER ============

class ParallaxLayer(
    private val screenW: Float,
    private val screenH: Float,
    private val speed: Float,
    private val baseColor: Int
) {
    private val tiles = mutableListOf<PointF>()
    init {
        for (i in 0..4) for (j in 0..2) tiles.add(PointF(i * screenW, j * screenH))
    }
    
    fun draw(canvas: Canvas, camX: Float, camY: Float, paint: Paint) {
        paint.color = baseColor
        for (t in tiles) {
            val drawX = t.x - camX * speed
            val drawY = t.y - camY * speed
            val wrappedX = (drawX % (screenW * 5) + screenW * 5) % (screenW * 5)
            val wrappedY = (drawY % (screenH * 3) + screenH * 3) % (screenH * 3)
            canvas.drawRect(RectF(wrappedX, wrappedY, wrappedX + screenW, wrappedY + screenH), paint)
        }
    }
}

// ============ RESOURCE IDs (Placeholders) ============

object R {
    object raw {
        const val music_calm = 1
        const val music_tension = 2
        const val music_intense = 3
        const val sfx_eat = 10
        const val sfx_tierup = 11
        const val sfx_hurt = 12
        const val sfx_death = 13
        const val sfx_hook_warn = 14
        const val sfx_button = 15
    }
}