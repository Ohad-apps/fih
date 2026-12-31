package com.beehive.fishgrowth

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.*
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PointF
import android.graphics.Rect
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.DisplayMetrics
import android.util.Log
import android.view.*
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Random
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.PI
import kotlin.math.abs

class MainActivity : Activity() {

    private var gameView: GameView? = null
    private var vibrator: Vibrator? = null
    private val gamepadListener = GamepadListener()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )
        window.setFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())

        vibrator = getSystemService(Vibrator::class.java)

        val displayMetrics = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(displayMetrics)
        val screenWidth = displayMetrics.widthPixels
        val screenHeight = displayMetrics.heightPixels

        gameView = GameView(this, screenWidth, screenHeight, vibrator!!, this)
        setContentView(gameView!!)

        val inputManager = getSystemService(InputManager::class.java)
        inputManager.registerInputDeviceListener(gamepadListener, Handler(Looper.getMainLooper()))
    }

    override fun onResume() {
        super.onResume()
        gameView?.resume()
        hideSystemUi()
    }

    override fun onPause() {
        super.onPause()
        gameView?.pause()
    }

    override fun onDestroy() {
        val inputManager = getSystemService(InputManager::class.java)
        inputManager.unregisterInputDeviceListener(gamepadListener)
        gameView?.destroy()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_FULLSCREEN)
    }

    private class GamepadListener : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            GameView.onGamepadConnected()
        }
        override fun onInputDeviceRemoved(deviceId: Int) {
            GameView.onGamepadDisconnected()
        }
        override fun onInputDeviceChanged(deviceId: Int) {}
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        return gameView?.onGenericMotionEvent(event) ?: super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return gameView?.onKeyDown(keyCode, event) ?: super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        return gameView?.onKeyUp(keyCode, event) ?: super.onKeyUp(keyCode, event)
    }
}

class GameView(context: Context, private val screenWidth: Int, private val screenHeight: Int, private val vibrator: Vibrator, private val activity: Activity) : View(context) {

    companion object {
        private var gamepadConnected = false
        private var tapToMoveEnabled = false
        private var joystickEnabled = true
        private var hapticsEnabled = true
        private var musicVolume = 0.8f
        private var sfxVolume = 0.9f
        private var highScore = 0

        fun onGamepadConnected() { gamepadConnected = true }
        fun onGamepadDisconnected() { gamepadConnected = false }
        fun isGamepadConnected(): Boolean = gamepadConnected
        fun isTapToMoveEnabled(): Boolean = tapToMoveEnabled
        fun isJoystickEnabled(): Boolean = joystickEnabled
        fun isHapticsEnabled(): Boolean = hapticsEnabled
        fun getMusicVolume(): Float = musicVolume
        fun getSfxVolume(): Float = sfxVolume
        fun getHighScore(): Int = highScore
        fun setHighScore(score: Int) { highScore = score; saveSettings() }
        fun setTapToMoveEnabled(enabled: Boolean) { tapToMoveEnabled = enabled; if (enabled) joystickEnabled = false; saveSettings() }
        fun setJoystickEnabled(enabled: Boolean) { joystickEnabled = enabled; if (enabled) tapToMoveEnabled = false; saveSettings() }
        fun setHapticsEnabled(enabled: Boolean) { hapticsEnabled = enabled; saveSettings() }
        fun setMusicVolume(vol: Float) { musicVolume = vol; saveSettings() }
        fun setSfxVolume(vol: Float) { sfxVolume = vol; saveSettings() }

        private fun saveSettings() {
            val prefs = (GameView::class.java.getDeclaredField("context").get(null) as Context).getSharedPreferences("game_settings", Context.MODE_PRIVATE)
            prefs.edit()
                .putBoolean("tap_to_move", tapToMoveEnabled)
                .putBoolean("joystick_enabled", joystickEnabled)
                .putBoolean("haptics_enabled", hapticsEnabled)
                .putFloat("music_volume", musicVolume)
                .putFloat("sfx_volume", sfxVolume)
                .putInt("high_score", highScore)
                .apply()
        }
    }

    init {
        loadSettings()
        initializeGame()
    }

    private fun loadSettings() {
        val prefs = context.getSharedPreferences("game_settings", Context.MODE_PRIVATE)
        tapToMoveEnabled = prefs.getBoolean("tap_to_move", false)
        joystickEnabled = prefs.getBoolean("joystick_enabled", true)
        hapticsEnabled = prefs.getBoolean("haptics_enabled", true)
        musicVolume = prefs.getFloat("music_volume", 0.8f)
        sfxVolume = prefs.getFloat("sfx_volume", 0.9f)
        highScore = prefs.getInt("high_score", 0)
    }

    private val paint = Paint().apply { isAntiAlias = true; isFilterBitmap = true }
    private val textPaint = Paint().apply { isAntiAlias = true; textSize = 32f; color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val hudPaint = Paint().apply { isAntiAlias = true; textSize = 28f; color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val buttonPaint = Paint().apply { isAntiAlias = true }
    private val joystickPaint = Paint().apply { isAntiAlias = true }
    private val fontMetrics = Paint.FontMetrics()

    private var running = false
    private val handler = Handler(Looper.getMainLooper())
    private val random = Random()

    private var gameState = GameState.MENU
    private var menuSelection = 0
    private var pauseSelection = 0
    private var settingsSelection = 0
    private var gameOverSelection = 0

    private lateinit var player: Player
    private lateinit var spawner: Spawner
    private lateinit var camera: CameraController
    private lateinit var hud: HUD
    private lateinit var virtualJoystick: VirtualJoystick
    private val entities = mutableListOf<Entity>()
    private val particles = mutableListOf<Particle>()

    private val safeLeft: Float
    private val safeTop: Float
    private val safeRight: Float
    private val safeBottom: Float
    private val safeWidth: Float
    private val safeHeight: Float
    private val levelBounds: RectF
    private val joystickZoneRight: Float

    private var lastFrameTime = 0L
    private var deltaTime = 0f
    private var frameCount = 0
    private var fps = 0
    private var fpsTimer = 0f

    private var tapToMoveTarget: PointF? = null

    enum class GameState { BOOT, MENU, PLAYING, PAUSED, SETTINGS, GAME_OVER }

    init {
        safeLeft = screenWidth * 0.1f
        safeTop = screenHeight * 0.1f
        safeRight = screenWidth * 0.9f
        safeBottom = screenHeight * 0.9f
        safeWidth = safeRight - safeLeft
        safeHeight = safeBottom - safeTop
        levelBounds = RectF(-screenWidth * 1.5f, -screenHeight * 1.5f, screenWidth * 2.5f, screenHeight * 2.5f)
        joystickZoneRight = screenWidth / 3f

        virtualJoystick = VirtualJoystick(safeLeft + 120f, safeBottom - 120f, 120f, screenWidth)
    }

    private fun initializeGame() {
        player = Player(screenWidth / 2f, screenHeight / 2f)
        spawner = Spawner(screenWidth, screenHeight, levelBounds, player)
        camera = CameraController(screenWidth, screenHeight, levelBounds)
        hud = HUD(safeLeft, safeTop, safeRight, safeBottom, safeWidth, safeHeight)
    }

    fun resume() {
        if (!running) {
            running = true
            lastFrameTime = System.nanoTime()
            gameLoop()
        }
    }

    fun pause() {
        running = false
    }

    fun destroy() {
        pause()
    }

    private fun gameLoop() {
        if (!running) return
        val now = System.nanoTime()
        deltaTime = (now - lastFrameTime) / 1_000_000_000f
        lastFrameTime = now

        if (deltaTime > 0.1f) deltaTime = 0.1f

        update(deltaTime)
        postInvalidate()

        frameCount++
        fpsTimer += deltaTime
        if (fpsTimer >= 1f) { fps = frameCount; frameCount = 0; fpsTimer = 0f }

        handler.postDelayed(::gameLoop, 16)
    }

    private fun update(dt: Float) {
        when (gameState) {
            GameState.BOOT -> {
                bootTimer += dt
                if (bootTimer >= 1.2f) { gameState = GameState.MENU; bootTimer = 0f }
            }
            GameState.PLAYING -> {
                if (!gamepadConnected && joystickEnabled && !tapToMoveEnabled) {
                    virtualJoystick.update(dt)
                }
                val moveVec = getMoveVector()
                player.update(dt, moveVec, camera)

                spawner.update(dt, player.tier, entities)
                entities.removeIf { it.update(dt, player, camera, entities, particles) }
                particles.removeIf { it.update(dt) }

                camera.update(dt, player.x, player.y)

                hud.update(dt, player, highScore)

                if (player.health <= 0) {
                    gameState = GameState.GAME_OVER
                    gameOverSelection = 0
                    if (player.score > highScore) { highScore = player.score; saveHighScore() }
                    vibrateDeath()
                }
            }
            GameState.PAUSED, GameState.SETTINGS, GameState.GAME_OVER, GameState.MENU -> {}
        }
    }

    private var bootTimer = 0f

    private fun getMoveVector(): PointF {
        if (gamepadConnected) {
            val x = gamepadLeftStickX
            val y = gamepadLeftStickY
            if (abs(x) > 0.15f || abs(y) > 0.15f) return PointF(x, y)
        }
        if (tapToMoveEnabled && tapToMoveTarget != null) {
            val dx = tapToMoveTarget!!.x - player.x
            val dy = tapToMoveTarget!!.y - player.y
            val dist = hypot(dx, dy)
            if (dist > 10f) return PointF(dx / dist, dy / dist)
            return PointF(0f, 0f)
        }
        if (joystickEnabled && !gamepadConnected) {
            return virtualJoystick.getDirection()
        }
        return PointF(0f, 0f)
    }

    private fun vibrateEat() { if (hapticsEnabled) vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE)) }
    private fun vibrateTierUp() { if (hapticsEnabled) vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE)) }
    private fun vibrateHurt() { if (hapticsEnabled) vibrator.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE)) }
    private fun vibrateDeath() { if (hapticsEnabled) vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 30, 10, 30), -1)) }

    private fun saveHighScore() {
        context.getSharedPreferences("game_settings", Context.MODE_PRIVATE).edit().putInt("high_score", highScore).apply()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(-camera.x, -camera.y)

        drawBackground(canvas)
        drawEntities(canvas)
        drawParticles(canvas)
        drawPlayer(canvas)

        canvas.restore()

        drawHUD(canvas)
        drawJoystick(canvas)
        drawOverlay(canvas)
    }

    private fun drawBackground(canvas: Canvas) {
        val parallax1 = 0.25f
        val parallax2 = 0.5f
        val camX = camera.x
        val camY = camera.y

        paint.color = Color.parseColor("#0E2A47")
        canvas.drawRect(levelBounds, paint)

        paint.color = Color.parseColor("#144D6E")
        val offsetX1 = (camX * parallax1) % screenWidth
        val offsetY1 = (camY * parallax1) % screenHeight
        for (i in -1..1) for (j in -1..1) {
            canvas.drawRect(
                i * screenWidth + offsetX1, j * screenHeight + offsetY1,
                (i + 1) * screenWidth + offsetX1, (j + 1) * screenHeight + offsetY1,
                paint
            )
        }

        paint.color = Color.parseColor("#1AA3A3")
        val offsetX2 = (camX * parallax2) % screenWidth
        val offsetY2 = (camY * parallax2) % screenHeight
        for (i in -1..1) for (j in -1..1) {
            canvas.drawRect(
                i * screenWidth + offsetX2, j * screenHeight + offsetY2,
                (i + 1) * screenWidth + offsetX2, (j + 1) * screenHeight + offsetY2,
                paint
            )
        }
    }

    private fun drawEntities(canvas: Canvas) {
        for (entity in entities) { entity.draw(canvas, paint) }
    }

    private fun drawParticles(canvas: Canvas) {
        for (particle in particles) { particle.draw(canvas, paint) }
    }

    private fun drawPlayer(canvas: Canvas) {
        player.draw(canvas, paint)
    }

    private fun drawHUD(canvas: Canvas) {
        hud.draw(canvas, hudPaint, player, highScore, gamepadConnected, joystickEnabled, tapToMoveEnabled)
    }

    private fun drawJoystick(canvas: Canvas) {
        if (joystickEnabled && !gamepadConnected && !tapToMoveEnabled && virtualJoystick.isVisible) {
            virtualJoystick.draw(canvas, joystickPaint)
        }
    }

    private fun drawOverlay(canvas: Canvas) {
        when (gameState) {
            GameState.BOOT -> drawBootScreen(canvas)
            GameState.MENU -> drawMainMenu(canvas)
            GameState.PLAYING -> {}
            GameState.PAUSED -> drawPauseOverlay(canvas)
            GameState.SETTINGS -> drawSettingsOverlay(canvas)
            GameState.GAME_OVER -> drawGameOver(canvas)
        }
    }

    private fun drawBootScreen(canvas: Canvas) {
        paint.color = Color.parseColor("#0A1628")
        canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

        val centerX = screenWidth / 2f
        val centerY = screenHeight / 2f

        paint.color = Color.parseColor("#1AA3A3")
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 8f
        val logoScale = 0.8f + 0.2f * min(1f, bootTimer / 0.6f)
        canvas.drawCircle(centerX, centerY, 128f * logoScale, paint)

        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f

        val dotPhase = (bootTimer * 3) % 1f
        for (i in 0..2) {
            val dotPhase2 = (dotPhase + i * 0.33f) % 1f
            val alpha = (1f - abs(dotPhase2 - 0.5f) * 2f) * 255
            paint.color = Color.argb(alpha.toInt(), 255, 107, 107)
            canvas.drawCircle(centerX - 24f + i * 24f, centerY + 160f, 8f, paint)
        }

        textPaint.textSize = 18f
        textPaint.color = Color.parseColor("#B0BEC5")
        val versionText = "v1.0.0  •  CC0 Assets"
        val versionWidth = textPaint.measureText(versionText)
        canvas.drawText(versionText, centerX - versionWidth / 2, safeBottom - 40f, textPaint)
    }

    private fun drawMainMenu(canvas: Canvas) {
        paint.color = Color.parseColor("#0A1628")
        canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

        val centerX = screenWidth / 2f
        val centerY = safeTop + 180f + safeHeight / 2f

        textPaint.textSize = 72f
        textPaint.color = Color.WHITE
        val title = "FISH GROWTH GAME"
        val titleWidth = textPaint.measureText(title)
        canvas.drawText(title, centerX - titleWidth / 2, centerY - 200f, textPaint)

        val btnWidth = 280f
        val btnHeight = 80f
        val btnSpacing = 16f
        val startY = centerY - 40f

        val buttons = arrayOf("PLAY", "SETTINGS", "HIGH SCORE: ${if (highScore > 0) highScore else "—"}")
        for (i in buttons.indices) {
            val btnX = centerX - btnWidth / 2
            val btnY = startY + i * (btnHeight + btnSpacing)
            val selected = (i == menuSelection)

            buttonPaint.color = if (selected) Color.parseColor("#FFD166") else if (i == 0) Color.parseColor("#FF6B6B") else if (i == 1) Color.parseColor("#4ECDC4") else Color.parseColor("#1AA3A3")
            buttonPaint.style = Paint.Style.FILL
            val radius = 16f
            canvas.drawRoundRect(RectF(btnX, btnY, btnX + btnWidth, btnY + btnHeight), radius, radius, buttonPaint)

            buttonPaint.color = Color.WHITE
            buttonPaint.style = Paint.Style.STROKE
            buttonPaint.strokeWidth = if (selected) 4f else 2f
            canvas.drawRoundRect(RectF(btnX, btnY, btnX + btnWidth, btnY + btnHeight), radius, radius, buttonPaint)
            buttonPaint.style = Paint.Style.FILL
            buttonPaint.strokeWidth = 1f

            textPaint.textSize = 28f
            textPaint.color = Color.WHITE
            val btnText = buttons[i]
            val textWidth = textPaint.measureText(btnText)
            canvas.drawText(btnText, btnX + (btnWidth - textWidth) / 2, btnY + btnHeight / 2 + 10f, textPaint)
        }

        textPaint.textSize = 18f
        textPaint.color = Color.parseColor("#B0BEC5")
        val versionText = "v1.0.0  •  CC0 Assets"
        val versionWidth = textPaint.measureText(versionText)
        canvas.drawText(versionText, centerX - versionWidth / 2, safeBottom - 40f, textPaint)
    }

    private fun drawPauseOverlay(canvas: Canvas) {
        drawScrim(canvas)

        val modalWidth = min(1200f, safeWidth * 0.9f)
        val modalHeight = min(900f, safeHeight * 0.7f)
        val modalX = (screenWidth - modalWidth) / 2f
        val modalY = (screenHeight - modalHeight) / 2f

        paint.color = Color.parseColor("#0A1628")
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(modalX, modalY, modalX + modalWidth, modalY + modalHeight), 24f, 24f, paint)

        paint.color = Color.parseColor("#FF6B6B")
        paint.strokeWidth = 2f
        canvas.drawLine(modalX, modalY, modalX + modalWidth, modalY, paint)
        paint.strokeWidth = 1f

        textPaint.textSize = 32f
        textPaint.color = Color.WHITE
        val title = "GAME PAUSED"
        val titleWidth = textPaint.measureText(title)
        canvas.drawText(title, modalX + (modalWidth - titleWidth) / 2, modalY + 80f, textPaint)

        val buttons = arrayOf("RESUME", "RESTART", "SETTINGS", "MAIN MENU", "SOUND TOGGLE")
        val btnWidth = 480f
        val btnHeight = 80f
        val btnSpacing = 16f
        val startY = modalY + 160f

        for (i in buttons.indices) {
            val btnX = modalX + (modalWidth - btnWidth) / 2
            val btnY = startY + i * (btnHeight + btnSpacing)
            val selected = (i == pauseSelection)

            buttonPaint.color = if (selected) Color.parseColor("#FFD166") else Color.parseColor("#1AA3A3")
            buttonPaint.style = Paint.Style.FILL
            canvas.drawRoundRect(RectF(btnX, btnY, btnX + btnWidth, btnY + btnHeight), 16f, 16f, buttonPaint)

            buttonPaint.color = Color.WHITE
            buttonPaint.style = Paint.Style.STROKE
            buttonPaint.strokeWidth = if (selected) 4f else 2f
            canvas.drawRoundRect(RectF(btnX, btnY, btnX + btnWidth, btnY + btnHeight), 16f, 16f, buttonPaint)
            buttonPaint.style = Paint.Style.FILL
            buttonPaint.strokeWidth = 1f

            textPaint.textSize = 28f
            textPaint.color = Color.WHITE
            val btnText = buttons[i]
            val textWidth = textPaint.measureText(btnText)
            canvas.drawText(btnText, btnX + (btnWidth - textWidth) / 2, btnY + btnHeight / 2 + 10f, textPaint)
        }

        textPaint.textSize = 18f
        textPaint.color = Color.parseColor("#B0BEC5")
        val versionText = "v1.0.0"
        val versionWidth = textPaint.measureText(versionText)
        canvas.drawText(versionText, modalX + (modalWidth - versionWidth) / 2, modalY + modalHeight - 30f, textPaint)
    }

    private fun drawSettingsOverlay(canvas: Canvas) {
        drawScrim(canvas)

        val modalWidth = min(1200f, safeWidth * 0.9f)
        val modalHeight = min(900f, safeHeight * 0.7f)
        val modalX = (screenWidth - modalWidth) / 2f
        val modalY = (screenHeight - modalHeight) / 2f

        paint.color = Color.parseColor("#0A1628")
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(modalX, modalY, modalX + modalWidth, modalY + modalHeight), 24f, 24f, paint)

        paint.color = Color.parseColor("#FF6B6B")
        paint.strokeWidth = 2f
        canvas.drawLine(modalX, modalY, modalX + modalWidth, modalY, paint)
        paint.strokeWidth = 1f

        textPaint.textSize = 32f
        textPaint.color = Color.WHITE
        val title = "SETTINGS"
        val titleWidth = textPaint.measureText(title)
        canvas.drawText(title, modalX + (modalWidth - titleWidth) / 2, modalY + 80f, textPaint)

        var y = modalY + 140f
        val leftX = modalX + 60f
        val rightX = modalX + modalWidth - 60f

        textPaint.textSize = 24f
        textPaint.color = Color.parseColor("#1AA3A3")
        canvas.drawText("CONTROLS", leftX, y, textPaint)
        y += 50f

        drawToggle(canvas, leftX, y, rightX, "Virtual Joystick", joystickEnabled, settingsSelection == 0)
        y += 70f
        drawToggle(canvas, leftX, y, rightX, "Tap-to-Move", tapToMoveEnabled, settingsSelection == 1)
        y += 70f
        drawToggle(canvas, leftX, y, rightX, "Haptics", hapticsEnabled, settingsSelection == 2)
        y += 90f

        textPaint.color = Color.parseColor("#1AA3A3")
        canvas.drawText("AUDIO", leftX, y, textPaint)
        y += 50f

        drawSlider(canvas, leftX, y, rightX, "Music Volume", musicVolume, settingsSelection == 3)
        y += 70f
        drawSlider(canvas, leftX, y, rightX, "SFX Volume", sfxVolume, settingsSelection == 4)
        y += 90f

        textPaint.color = Color.parseColor("#1AA3A3")
        canvas.drawText("DATA", leftX, y, textPaint)
        y += 50f

        drawButton(canvas, leftX, y, rightX - leftX, 60f, "RESET HIGH SCORE", Color.parseColor("#FF6B6B"), settingsSelection == 5)
        y += 100f

        drawButton(canvas, modalX + (modalWidth - 200f) / 2, y, 200f, 60f, "CLOSE", Color.parseColor("#1AA3A3"), settingsSelection == 6)

        textPaint.textSize = 18f
        textPaint.color = Color.parseColor("#B0BEC5")
        val versionText = "v1.0.0"
        val versionWidth = textPaint.measureText(versionText)
        canvas.drawText(versionText, modalX + (modalWidth - versionWidth) / 2, modalY + modalHeight - 30f, textPaint)
    }

    private fun drawToggle(canvas: Canvas, leftX: Float, topY: Float, rightX: Float, label: String, enabled: Boolean, selected: Boolean) {
        textPaint.textSize = 22f
        textPaint.color = if (selected) Color.parseColor("#FFD166") else Color.WHITE
        canvas.drawText(label, leftX, topY + 24f, textPaint)

        val switchWidth = 64f
        val switchHeight = 36f
        val switchX = rightX - switchWidth
        val switchY = topY

        buttonPaint.color = if (enabled) Color.parseColor("#4ECDC4") else Color.parseColor("#333333")
        buttonPaint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(switchX, switchY, switchX + switchWidth, switchY + switchHeight), 18f, 18f, buttonPaint)

        val thumbSize = 32f
        val thumbX = if (enabled) switchX + switchWidth - thumbSize - 2f else switchX + 2f
        val thumbY = switchY + 2f
        buttonPaint.color = Color.WHITE
        canvas.drawCircle(thumbX + thumbSize / 2, thumbY + thumbSize / 2, thumbSize / 2, buttonPaint)
    }

    private fun drawSlider(canvas: Canvas, leftX: Float, topY: Float, rightX: Float, label: String, value: Float, selected: Boolean) {
        textPaint.textSize = 22f
        textPaint.color = if (selected) Color.parseColor("#FFD166") else Color.WHITE
        canvas.drawText("$label: ${(value * 100).toInt()}%", leftX, topY + 24f, textPaint)

        val trackY = topY + 40f
        val trackHeight = 8f
        val trackWidth = rightX - leftX
        val fillWidth = trackWidth * value

        buttonPaint.color = Color.parseColor("#333333")
        buttonPaint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(leftX, trackY, rightX, trackY + trackHeight), 4f, 4f, buttonPaint)

        buttonPaint.color = Color.parseColor("#1AA3A3")
        canvas.drawRoundRect(RectF(leftX, trackY, leftX + fillWidth, trackY + trackHeight), 4f, 4f, buttonPaint)

        val thumbSize = 20f
        val thumbX = leftX + fillWidth - thumbSize / 2
        val thumbY = trackY + trackHeight / 2
        buttonPaint.color = Color.WHITE
        canvas.drawCircle(thumbX, thumbY, thumbSize / 2, buttonPaint)
    }

    private fun drawButton(canvas: Canvas, x: Float, y: Float, width: Float, height: Float, label: String, color: Int, selected: Boolean) {
        buttonPaint.color = if (selected) Color.parseColor("#FFD166") else color
        buttonPaint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(x, y, x + width, y + height), 16f, 16f, buttonPaint)

        buttonPaint.color = Color.WHITE
        buttonPaint.style = Paint.Style.STROKE
        buttonPaint.strokeWidth = if (selected) 4f else 2f
        canvas.drawRoundRect(RectF(x, y, x + width, y + height), 16f, 16f, buttonPaint)
        buttonPaint.style = Paint.Style.FILL
        buttonPaint.strokeWidth = 1f

        textPaint.textSize = 22f
        textPaint.color = Color.WHITE
        val textWidth = textPaint.measureText(label)
        canvas.drawText(label, x + (width - textWidth) / 2, y + height / 2 + 8f, textPaint)
    }

    private fun drawScrim(canvas: Canvas) {
        paint.color = Color.argb(217, 10, 22, 40)
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)
    }

    private fun drawGameOver(canvas: Canvas) {
        paint.color = Color.parseColor("#0A1628")
        canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

        val centerX = screenWidth / 2f
        val centerY = screenHeight / 2f

        textPaint.textSize = 72f
        textPaint.color = Color.parseColor("#FF6B6B")
        val title = "GAME OVER"
        val titleWidth = textPaint.measureText(title)
        canvas.drawText(title, centerX - titleWidth / 2, safeTop + 200f, textPaint)

        textPaint.textSize = 40f
        textPaint.color = Color.parseColor("#FFD166")
        val scoreText = player.score.toString()
        val scoreWidth = textPaint.measureText(scoreText)
        canvas.drawText(scoreText, centerX - scoreWidth / 2, centerY - 60f, textPaint)

        textPaint.textSize = 32f
        textPaint.color = Color.parseColor("#1AA3A3")
        val tierText = "Tier Reached: ${player.tier}"
        val tierWidth = textPaint.measureText(tierText)
        canvas.drawText(tierText, centerX - tierWidth / 2, centerY - 10f, textPaint)

        textPaint.textSize = 22f
        textPaint.color = Color.parseColor("#FFD166")
        val hsText = "High Score: $highScore"
        val hsWidth = textPaint.measureText(hsText)
        canvas.drawText(hsText, centerX - hsWidth / 2, centerY + 40f, textPaint)

        val btnWidth = 280f
        val btnHeight = 80f
        val btnGap = 40f
        val startX = centerX - btnWidth - btnGap / 2
        val btnY = centerY + 120f

        drawButton(canvas, startX, btnY, btnWidth, btnHeight, "RETRY", Color.parseColor("#FF6B6B"), gameOverSelection == 0)
        drawButton(canvas, startX + btnWidth + btnGap, btnY, btnWidth, btnHeight, "MENU", Color.parseColor("#1AA3A3"), gameOverSelection == 1)

        val pulse = ((sin(System.currentTimeMillis() / 500.0) + 1) / 2).toFloat()
        textPaint.textSize = 18f
        textPaint.color = Color.argb((128 + 127 * pulse).toInt(), 176, 190, 197)
        val hintText = "Tap anywhere to continue"
        val hintWidth = textPaint.measureText(hintText)
        canvas.drawText(hintText, centerX - hintWidth / 2, centerY + 280f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (gameState) {
            GameState.BOOT -> {}
            GameState.MENU -> handleMenuTouch(event)
            GameState.PLAYING -> handleGameplayTouch(event)
            GameState.PAUSED -> handlePauseTouch(event)
            GameState.SETTINGS -> handleSettingsTouch(event)
            GameState.GAME_OVER -> handleGameOverTouch(event)
        }
        return true
    }

    private fun handleMenuTouch(event: MotionEvent) {
        if (event.action == MotionEvent.ACTION_DOWN) {
            val centerX = screenWidth / 2f
            val centerY = safeTop + 180f + safeHeight / 2f
            val btnWidth = 280f
            val btnHeight = 80f
            val btnSpacing = 16f
            val startY = centerY - 40f

            for (i in 0..2) {
                val btnX = centerX - btnWidth / 2
                val btnY = startY + i * (btnHeight + btnSpacing)
                if (x in btnX..btnX+btnWidth && y in btnY..btnY+btnHeight) {
                    menuSelection = i
                    onMenuSelect(i)
                    return
                }
            }
        }
    }

    private fun onMenuSelect(index: Int) {
        when (index) {
            0 -> { gameState = GameState.PLAYING; initializeGame(); lastFrameTime = System.nanoTime() }
            1 -> { gameState = GameState.SETTINGS; settingsSelection = 0 }
            2 -> {} // High score view only
        }
    }

    private fun handleGameplayTouch(event: MotionEvent) {
        val hudPauseBtn = hud.pauseButtonBounds
        if (event.action == MotionEvent.ACTION_DOWN && x in hudPauseBtn.left..hudPauseBtn.right && y in hudPauseBtn.top..hudPauseBtn.bottom) {
            gameState = GameState.PAUSED
            pauseSelection = 0
            return
        }

        if (tapToMoveEnabled && event.action == MotionEvent.ACTION_DOWN && x < joystickZoneRight) {
            tapToMoveTarget = PointF(x + camera.x, y + camera.y)
            return
        }

        if (joystickEnabled && !gamepadConnected && !tapToMoveEnabled) {
            virtualJoystick.onTouchEvent(event, camera.x, camera.y)
        }
    }

    private fun handlePauseTouch(event: MotionEvent) {
        if (event.action == MotionEvent.ACTION_DOWN) {
            val modalWidth = min(1200f, safeWidth * 0.9f)
            val modalHeight = min(900f, safeHeight * 0.7f)
            val modalX = (screenWidth - modalWidth) / 2f
            val modalY = (screenHeight - modalHeight) / 2f

            val btnWidth = 480f
            val btnHeight = 80f
            val btnSpacing = 16f
            val startY = modalY + 160f

            for (i in 0..4) {
                val btnX = modalX + (modalWidth - btnWidth) / 2
                val btnY = startY + i * (btnHeight + btnSpacing)
                if (x in btnX..btnX+btnWidth && y in btnY..btnY+btnHeight) {
                    pauseSelection = i
                    onPauseSelect(i)
                    return
                }
            }
        }
    }

    private fun onPauseSelect(index: Int) {
        when (index) {
            0 -> gameState = GameState.PLAYING
            1 -> { gameState = GameState.PLAYING; initializeGame(); lastFrameTime = System.nanoTime() }
            2 -> { gameState = GameState.SETTINGS; settingsSelection = 0 }
            3 -> gameState = GameState.MENU
            4 -> { /* Sound toggle - placeholder */ }
        }
    }

    private fun handleSettingsTouch(event: MotionEvent) {
        if (event.action == MotionEvent.ACTION_DOWN) {
            val modalWidth = min(1200f, safeWidth * 0.9f)
            val modalHeight = min(900f, safeHeight * 0.7f)
            val modalX = (screenWidth - modalWidth) / 2f
            val modalY = (screenHeight - modalHeight) / 2f

            var y = modalY + 190f
            val leftX = modalX + 60f
            val rightX = modalX + modalWidth - 60f

            for (i in 0..2) {
                val switchX = rightX - 64f
                val switchY = y
                if (x in switchX..switchX+64f && y in switchY..switchY+36f) {
                    settingsSelection = i
                    onSettingsToggle(i)
                    return
                }
                y += 70f
            }
            y += 90f

            for (i in 3..4) {
                if (x in leftX..rightX && y in y..y+60f) {
                    settingsSelection = i
                    onSettingsSlider(i, x, leftX, rightX)
                    return
                }
                y += 70f
            }
            y += 90f

            if (x in leftX..rightX && y in y..y+60f) {
                settingsSelection = 5
                onSettingsResetHighScore()
                return
            }
            y += 100f

            val closeBtnX = modalX + (modalWidth - 200f) / 2
            val closeBtnY = y
            if (x in closeBtnX..closeBtnX+200f && y in closeBtnY..closeBtnY+60f) {
                settingsSelection = 6
                gameState = GameState.PAUSED
                pauseSelection = 2
            }
        }
    }

    private fun onSettingsToggle(index: Int) {
        when (index) {
            0 -> setJoystickEnabled(!joystickEnabled)
            1 -> setTapToMoveEnabled(!tapToMoveEnabled)
            2 -> setHapticsEnabled(!hapticsEnabled)
        }
    }

    private fun onSettingsSlider(index: Int, touchX: Float, leftX: Float, rightX: Float) {
        val value = (touchX - leftX) / (rightX - leftX).coerceIn(0f, 1f)
        when (index) {
            3 -> setMusicVolume(value)
            4 -> setSfxVolume(value)
        }
    }

    private fun onSettingsResetHighScore() {
        highScore = 0
        saveHighScore()
    }

    private fun handleGameOverTouch(event: MotionEvent) {
        if (event.action == MotionEvent.ACTION_DOWN) {
            val centerX = screenWidth / 2f
            val centerY = screenHeight / 2f
            val btnWidth = 280f
            val btnHeight = 80f
            val btnGap = 40f
            val startX = centerX - btnWidth - btnGap / 2
            val btnY = centerY + 120f

            if (x in startX..startX+btnWidth && y in btnY..btnY+btnHeight) {
                gameOverSelection = 0
                gameState = GameState.PLAYING
                initializeGame()
                lastFrameTime = System.nanoTime()
            } else if (x in startX+btnWidth+btnGap..startX+btnWidth*2+btnGap && y in btnY..btnY+btnHeight) {
                gameOverSelection = 1
                gameState = GameState.MENU
            } else {
                gameState = GameState.PLAYING
                initializeGame()
                lastFrameTime = System.nanoTime()
            }
        }
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if ((event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && event.action == MotionEvent.ACTION_MOVE) {
            gamepadLeftStickX = event.getAxisValue(MotionEvent.AXIS_X)
            gamepadLeftStickY = event.getAxisValue(MotionEvent.AXIS_Y)
            return true
        }
        return false
    }

    private var gamepadLeftStickX = 0f
    private var gamepadLeftStickY = 0f

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                navigateMenu(keyCode == KeyEvent.KEYCODE_DPAD_UP)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                adjustSlider(keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> {
                activateSelection()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                onBackPressed()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> {
                if (gameState == GameState.PLAYING) { gameState = GameState.PAUSED; pauseSelection = 0 }
                else if (gameState == GameState.PAUSED) { gameState = GameState.PLAYING }
                return true
            }
        }
        return false
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean { return false }

    private fun navigateMenu(up: Boolean) {
        when (gameState) {
            GameState.BOOT -> {}
            GameState.MENU -> menuSelection = (menuSelection + (if (up) -1 else 1) + 3) % 3
            GameState.PLAYING -> {}
            GameState.PAUSED -> pauseSelection = (pauseSelection + (if (up) -1 else 1) + 5) % 5
            GameState.SETTINGS -> settingsSelection = (settingsSelection + (if (up) -1 else 1) + 7) % 7
            GameState.GAME_OVER -> gameOverSelection = (gameOverSelection + (if (up) -1 else 1) + 2) % 2
        }
    }

    private fun adjustSlider(increase: Boolean) {
        if (gameState == GameState.SETTINGS) {
            when (settingsSelection) {
                3 -> setMusicVolume((musicVolume + (if (increase) 0.05f else -0.05f)).coerceIn(0f, 1f))
                4 -> setSfxVolume((sfxVolume + (if (increase) 0.05f else -0.05f)).coerceIn(0f, 1f))
            }
        }
    }

    private fun activateSelection() {
        when (gameState) {
            GameState.BOOT -> {}
            GameState.MENU -> onMenuSelect(menuSelection)
            GameState.PLAYING -> {}
            GameState.PAUSED -> onPauseSelect(pauseSelection)
            GameState.SETTINGS -> {
                when (settingsSelection) {
                    0, 1, 2 -> onSettingsToggle(settingsSelection)
                    5 -> onSettingsResetHighScore()
                    6 -> { gameState = GameState.PAUSED; pauseSelection = 2 }
                }
            }
            GameState.GAME_OVER -> {
                if (gameOverSelection == 0) { gameState = GameState.PLAYING; initializeGame(); lastFrameTime = System.nanoTime() }
                else { gameState = GameState.MENU }
            }
        }
    }

    private fun onBackPressed() {
        when (gameState) {
            GameState.BOOT -> {}
            GameState.PLAYING -> { gameState = GameState.PAUSED; pauseSelection = 0 }
            GameState.PAUSED -> gameState = GameState.PLAYING
            GameState.SETTINGS -> { gameState = GameState.PAUSED; pauseSelection = 2 }
            GameState.MENU -> activity.finish()
            GameState.GAME_OVER -> gameState = GameState.MENU
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Recalculate safe areas on resize
    }
}

class VirtualJoystick(private var baseX: Float, private var baseY: Float, private val radius: Float, private val screenWidth: Int) {
    var knobX = baseX
    var knobY = baseY
    var isVisible = false
    var isTracking = false
    private var currentDirection = PointF(0f, 0f)
    private val fadeAlpha = 0f
    private val deadZone = 0.15f
    private var touchId = -1

    fun onTouchEvent(event: MotionEvent, camX: Float, camY: Float) {
        val action = event.actionMasked
        val idx = event.actionIndex
        val id = event.getPointerId(idx)

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val tx = event.getX(idx)
                val ty = event.getY(idx)
                if (tx < screenWidth / 3f && !isTracking) { // Left 1/3 check
                    touchId = id
                    baseX = tx
                    baseY = ty
                    knobX = tx
                    knobY = ty
                    isTracking = true
                    isVisible = true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (isTracking) {
                    for (i in 0 until event.pointerCount) {
                        if (event.getPointerId(i) == touchId) {
                            val tx = event.getX(i)
                            val ty = event.getY(i)
                            val dx = tx - baseX
                            val dy = ty - baseY
                            val dist = hypot(dx, dy)
                            if (dist <= radius) {
                                knobX = tx
                                knobY = ty
                            } else {
                                knobX = baseX + dx / dist * radius
                                knobY = baseY + dy / dist * radius
                            }
                            val ndx = (knobX - baseX) / radius
                            val ndy = (knobY - baseY) / radius
                            val mag = hypot(ndx, ndy)
                            if (mag > deadZone) {
                                val scale = (mag - deadZone) / (1 - deadZone)
                                currentDirection.set(ndx / mag * scale, ndy / mag * scale)
                            } else {
                                currentDirection.set(0f, 0f)
                            }
                            break
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.getPointerId(idx) == touchId) {
                    isTracking = false
                    isVisible = false
                    currentDirection.set(0f, 0f)
                    touchId = -1
                }
            }
        }
    }

    fun update(dt: Float) {}

    fun getDirection(): PointF = currentDirection

    fun draw(canvas: Canvas, paint: Paint) {
        if (!isVisible) return
        val alpha = 255
        paint.color = Color.argb(alpha, 255, 255, 255)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 8f
        canvas.drawCircle(baseX, baseY, radius, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(knobX, knobY, radius * 0.4f, paint)
    }
}

class CameraController(private val screenWidth: Int, private val screenHeight: Int, private val levelBounds: RectF) {
    var x = 0f
    var y = 0f
    private var targetX = 0f
    private var targetY = 0f
    private val smoothing = 0.08f

    fun update(dt: Float, playerX: Float, playerY: Float) {
        targetX = playerX - screenWidth / 2f
        targetY = playerY - screenHeight / 2f

        targetX = targetX.coerceIn(levelBounds.left, levelBounds.right - screenWidth)
        targetY = targetY.coerceIn(levelBounds.top, levelBounds.bottom - screenHeight)

        x += (targetX - x) * smoothing
        y += (targetY - y) * smoothing
    }
}

class HUD(
    private val safeLeft: Float, private val safeTop: Float,
    private val safeRight: Float, private val safeBottom: Float,
    private val safeWidth: Float, private val safeHeight: Float
) {
    var pauseButtonBounds = RectF()

    fun update(dt: Float, player: Player, highScore: Int) {}

    fun draw(canvas: Canvas, paint: Paint, player: Player, highScore: Int, gamepadConnected: Boolean, joystickEnabled: Boolean, tapToMoveEnabled: Boolean) {
        paint.textSize = 28f
        paint.color = Color.WHITE
        paint.typeface = Typeface.DEFAULT_BOLD

        val scoreText = "Score: ${player.score}"
        canvas.drawText(scoreText, safeLeft + 24f, safeTop + 48f, paint)

        val hsText = "Best: ${if (highScore > 0) highScore else "—"}"
        val hsWidth = paint.measureText(hsText)
        canvas.drawText(hsText, safeLeft + safeWidth / 2 - hsWidth / 2, safeTop + 48f, paint)

        val tierText = "Tier ${player.tier}"
        val tierWidth = paint.measureText(tierText)
        canvas.drawText(tierText, safeRight - 24f - tierWidth, safeTop + 48f, paint)

        val hungerBarWidth = 24f
        val hungerBarHeight = 400f
        val hungerX = safeLeft + 24f
        val hungerY = safeTop + safeHeight / 2 - hungerBarHeight / 2

        paint.color = Color.parseColor("#333333")
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(hungerX, hungerY, hungerX + hungerBarWidth, hungerY + hungerBarHeight), 12f, 12f, paint)

        val fillHeight = hungerBarHeight * player.hunger / 100f
        paint.color = Color.parseColor("#FF6B6B")
        canvas.drawRoundRect(RectF(hungerX, hungerY + hungerBarHeight - fillHeight, hungerX + hungerBarWidth, hungerY + hungerBarHeight), 12f, 12f, paint)

        val pipSize = 48f
        val pipGap = 12f
        val pipStartX = safeRight - 24f - pipSize
        val pipY = safeTop + safeHeight / 2 - pipSize / 2

        for (i in 0..2) {
            val px = pipStartX - i * (pipSize + pipGap)
            if (i < player.health) {
                paint.color = Color.parseColor("#4ECDC4")
            } else {
                paint.color = Color.parseColor("#FF3E3E")
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
            }
            paint.style = Paint.Style.FILL
            canvas.drawCircle(px + pipSize / 2, pipY + pipSize / 2, pipSize / 2, paint)
            paint.style = Paint.Style.FILL
            paint.strokeWidth = 1f
        }

        val pauseBtnSize = 64f
        val pauseBtnX = safeRight - 24f - pauseBtnSize
        val pauseBtnY = safeTop + 48f + 96f + 16f
        pauseButtonBounds.set(pauseBtnX, pauseBtnY, pauseBtnX + pauseBtnSize, pauseBtnY + pauseBtnSize)

        paint.color = Color.parseColor("#333333")
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(pauseButtonBounds, 16f, 16f, paint)

        paint.color = Color.WHITE
        paint.strokeWidth = 4f
        paint.style = Paint.Style.STROKE
        val cx = pauseBtnX + pauseBtnSize / 2
        val cy = pauseBtnY + pauseBtnSize / 2
        val barW = pauseBtnSize * 0.2f
        val barH = pauseBtnSize * 0.6f
        canvas.drawRect(cx - barW * 1.5f, cy - barH / 2, cx - barW / 2, cy + barH / 2, paint)
        canvas.drawRect(cx + barW / 2, cy - barH / 2, cx + barW * 1.5f, cy + barH / 2, paint)
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }
}

open class Entity(
    var x: Float, var y: Float,
    var radius: Float,
    var speed: Float,
    var tier: Int
) {
    var active = true
    var age = 0f
    var despawnDistance = 0f

    open fun update(dt: Float, player: Player, camera: CameraController, entities: MutableList<Entity>, particles: MutableList<Particle>): Boolean {
        age += dt
        return false
    }

    open fun draw(canvas: Canvas, paint: Paint) {}

    fun distanceTo(other: Entity): Float = hypot(x - other.x, y - other.y)
}

class Player(
    startX: Float, startY: Float
) : Entity(startX, startY, 16f, 120f, 1) {

    var health = 3
    var hunger = 100f
    var score = 0
    var invincibleTimer = 0f
    var rotation = 0f
    var targetRotation = 0f
    var currentSize = 32f
    var turnRate = 5f
    private var velocityX = 0f
    private var velocityY = 0f

    companion object {
        val TIER_SIZES = intArrayOf(32, 40, 52, 68, 88, 112, 144, 180, 216, 240, 256, 256)
        val TIER_SPEEDS = floatArrayOf(120f, 130f, 140f, 155f, 170f, 190f, 210f, 230f, 250f, 270f, 290f, 300f)
        val TIER_TURN_RATES = floatArrayOf(5f, 5.5f, 6f, 6.5f, 7f, 7.5f, 8f, 8.5f, 9f, 9.5f, 10f, 10f)
        val TIER_THRESHOLDS = intArrayOf(0, 100, 300, 600, 1000, 1500, 2200, 3100, 4300, 5800, 7700, 10000)
    }

    fun update(dt: Float, moveVec: PointF, camera: CameraController): Boolean {
        hunger -= dt * (100f / 30f)
        if (hunger < 0) { hunger = 0f; health = max(0, health - dt.toInt()) }

        if (moveVec.x != 0f || moveVec.y != 0f) {
            targetRotation = atan2(moveVec.y, moveVec.x).toFloat()
            val diff = ((targetRotation - rotation + PI) % (2 * PI) - PI).toFloat()
            rotation += (diff * min(1f, dt * turnRate)).toFloat()
        }

        velocityX = (cos(rotation) * speed).toFloat()
        velocityY = (sin(rotation) * speed).toFloat()
        x += velocityX * dt
        y += velocityY * dt

        if (invincibleTimer > 0) invincibleTimer -= dt

        checkTierUp()
        return false
    }

    private fun checkTierUp() {
        if (tier < 12 && score >= TIER_THRESHOLDS[tier]) {
            tier++
            currentSize = TIER_SIZES[tier - 1].toFloat()
            radius = currentSize / 2f
            speed = TIER_SPEEDS[tier - 1]
            turnRate = TIER_TURN_RATES[tier - 1]
        }
    }

    fun addScore(baseScore: Int, preyTier: Int) {
        score += (baseScore * tier / max(1, preyTier)).toInt()
    }

    fun healHunger(amount: Float) {
        hunger = min(100f, hunger + amount)
    }

    fun takeDamage() {
        if (invincibleTimer <= 0) {
            health--
            invincibleTimer = 0.5f
        }
    }

    override fun draw(canvas: Canvas, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate((rotation * 180f / PI).toFloat())

        val flash = invincibleTimer > 0 && (invincibleTimer * 10) % 2 < 1
        if (flash) { paint.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_ATOP) } else { paint.colorFilter = null }

        paint.color = Color.parseColor("#1AA3A3")
        paint.style = Paint.Style.FILL
        val halfSize = currentSize / 2
        val tailX = -halfSize * 1.2f
        val bodyWidth = halfSize * 0.8f
        canvas.drawCircle(0f, 0f, halfSize * 0.9f, paint)
        canvas.drawOval(RectF(-halfSize, -bodyWidth, halfSize * 0.5f, bodyWidth), paint)
        canvas.drawCircle(tailX, 0f, halfSize * 0.4f, paint)

        paint.color = Color.WHITE
        canvas.drawCircle(halfSize * 0.3f, -halfSize * 0.2f, halfSize * 0.12f, paint)
        paint.color = Color.BLACK
        canvas.drawCircle(halfSize * 0.35f, -halfSize * 0.2f, halfSize * 0.06f, paint)

        canvas.restore()
    }
}

class Prey(
    x: Float, y: Float,
    val species: SpeciesData,
    val sizeVariant: Int,
    private val levelBounds: RectF
) : Entity(x, y, species.sizes[sizeVariant] / 2f, species.speed, species.tierMin + sizeVariant) {

    private val random = Random()
    var wanderAngle = 0f
    var wanderTimer = 0f

    init {
        wanderAngle = (random.nextFloat() * 2 * PI).toFloat()
    }
    var state = 0 // 0=wander, 1=flee
    var fleeTargetX = 0f
    var fleeTargetY = 0f

    override fun update(dt: Float, player: Player, camera: CameraController, entities: MutableList<Entity>, particles: MutableList<Particle>): Boolean {
        age += dt
        val maxDim = max(levelBounds.width(), levelBounds.height())
        if (age > 20f || distanceTo(player) > maxDim * 2) return true

        when (species.behavior) {
            SpeciesData.BEHAVIOR_WANDER -> updateWander(dt)
            SpeciesData.BEHAVIOR_FLEE -> updateFlee(dt, player)
            SpeciesData.BEHAVIOR_CHASE -> updateChase(dt, player)
            SpeciesData.BEHAVIOR_AMBUSH -> updateAmbush(dt, player)
            SpeciesData.BEHAVIOR_PATROL -> updatePatrol(dt)
        }

        x += (cos(wanderAngle) * speed * dt).toFloat()
        y += (sin(wanderAngle) * speed * dt).toFloat()

        return false
    }

    private fun updateWander(dt: Float) {
        wanderTimer -= dt
        if (wanderTimer <= 0) {
            wanderAngle += ((random.nextFloat() - 0.5f) * PI / 2).toFloat()
            wanderTimer = 1f + random.nextFloat() * 2f
        }
    }

    private fun updateFlee(dt: Float, player: Player) {
        val dx = x - player.x
        val dy = y - player.y
        val dist = hypot(dx, dy)
        if (dist < 300f && dist > 0) {
            wanderAngle = atan2(dy, dx).toFloat()
        } else {
            updateWander(dt)
        }
    }

    private fun updateChase(dt: Float, player: Player) {
        val dx = player.x - x
        val dy = player.y - y
        val dist = hypot(dx, dy)
        if (dist < 400f && player.tier > tier) {
            wanderAngle = atan2(dy, dx).toFloat()
        } else {
            updateWander(dt)
        }
    }

    private fun updateAmbush(dt: Float, player: Player) {
        val dx = player.x - x
        val dy = player.y - y
        val dist = hypot(dx, dy)
        if (dist < 200f && player.tier > tier) {
            wanderAngle = atan2(dy, dx).toFloat()
            speed = species.speed * 1.5f
        } else {
            speed = species.speed
            updateWander(dt)
        }
    }

    private fun updatePatrol(dt: Float) {
        updateWander(dt)
    }

    override fun draw(canvas: Canvas, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate((wanderAngle * 180f / PI).toFloat())

        val size = species.sizes[sizeVariant]
        val halfSize = size / 2f

        paint.color = species.color
        paint.style = Paint.Style.FILL
        canvas.drawOval(RectF(-halfSize, -halfSize * 0.5f, halfSize, halfSize * 0.5f), paint)
        canvas.drawCircle(-halfSize * 0.8f, 0f, halfSize * 0.3f, paint)

        paint.color = Color.WHITE
        canvas.drawCircle(-halfSize * 0.3f, -halfSize * 0.2f, halfSize * 0.1f, paint)
        paint.color = Color.BLACK
        canvas.drawCircle(-halfSize * 0.25f, -halfSize * 0.2f, halfSize * 0.05f, paint)

        canvas.restore()
    }

    fun onEaten() { active = false }
}

class Predator(
    x: Float, y: Float,
    val species: SpeciesData,
    val sizeVariant: Int,
    private val levelBounds: RectF
) : Entity(x, y, species.sizes[sizeVariant] / 2f, species.speed, species.tierMin + sizeVariant) {

    private val random = Random()
    var patrolPoints = mutableListOf<PointF>()
    var patrolIndex = 0
    private var wanderAngle = 0f
    private var wanderTimer = 0f

    init {
        wanderAngle = (random.nextFloat() * 2 * PI).toFloat()
    }

    override fun update(dt: Float, player: Player, camera: CameraController, entities: MutableList<Entity>, particles: MutableList<Particle>): Boolean {
        age += dt
        val maxDim = max(levelBounds.width(), levelBounds.height())
        if (age > 20f || distanceTo(player) > maxDim * 2) return true

        when (species.behavior) {
            SpeciesData.BEHAVIOR_CHASE -> updateChase(dt, player)
            SpeciesData.BEHAVIOR_AMBUSH -> updateAmbush(dt, player)
            SpeciesData.BEHAVIOR_PATROL -> updatePatrol(dt, player)
            else -> updateWander(dt)
        }

        x += (cos(wanderAngle) * speed * dt).toFloat()
        y += (sin(wanderAngle) * speed * dt).toFloat()

        return false
    }

    private fun updateWander(dt: Float) {
        wanderTimer -= dt
        if (wanderTimer <= 0) {
            wanderAngle += ((random.nextFloat() - 0.5f) * PI / 2).toFloat()
            wanderTimer = 2f + random.nextFloat() * 3f
        }
    }

    private fun updateChase(dt: Float, player: Player) {
        val dx = player.x - x
        val dy = player.y - y
        val dist = hypot(dx, dy)
        if (dist < 500f && player.tier <= tier) {
            wanderAngle = atan2(dy, dx).toFloat()
        } else {
            updateWander(dt)
        }
    }

    private fun updateAmbush(dt: Float, player: Player) {
        val dx = player.x - x
        val dy = player.y - y
        val dist = hypot(dx, dy)
        if (dist < 250f && player.tier <= tier) {
            wanderAngle = atan2(dy, dx).toFloat()
            speed = (species.speed * 1.8f).toFloat()
        } else {
            speed = species.speed
            updateWander(dt)
        }
    }

    private fun updatePatrol(dt: Float, player: Player) {
        if (patrolPoints.isEmpty()) {
            for (i in 0..3) {
                patrolPoints.add(PointF(
                    x + (random.nextFloat() - 0.5f) * 800f,
                    y + (random.nextFloat() - 0.5f) * 800f
                ))
            }
        }
        val target = patrolPoints[patrolIndex]
        val dx = target.x - x
        val dy = target.y - y
        val dist = hypot(dx, dy)
        if (dist < 50f) {
            patrolIndex = (patrolIndex + 1) % patrolPoints.size
        } else {
            wanderAngle = atan2(dy, dx).toFloat()
        }
        val pdx = player.x - x
        val pdy = player.y - y
        val pdist = hypot(pdx, pdy)
        if (pdist < 300f && player.tier <= tier) {
            wanderAngle = atan2(pdy, pdx).toFloat()
            speed = (species.speed * 1.3f).toFloat()
        }
    }

    override fun draw(canvas: Canvas, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate((wanderAngle * 180f / PI).toFloat())

        val size = species.sizes[sizeVariant]
        val halfSize = size / 2f

        paint.color = species.color
        paint.style = Paint.Style.FILL
        canvas.drawOval(RectF(-halfSize, -halfSize * 0.6f, halfSize, halfSize * 0.6f), paint)
        canvas.drawCircle(-halfSize, 0f, halfSize * 0.35f, paint)

        paint.color = Color.parseColor("#FF3E3E")
        canvas.drawCircle(halfSize * 0.3f, -halfSize * 0.25f, halfSize * 0.1f, paint)
        canvas.drawCircle(halfSize * 0.3f, halfSize * 0.25f, halfSize * 0.1f, paint)

        canvas.restore()
    }
}

class HazardHook(
    x: Float, y: Float
) : Entity(x, y, 24f, 0f, 0) {

    var warningTimer = 3f
    var activeHook = false
    var hookLength = 0f
    val maxHookLength = 2000f

    override fun update(dt: Float, player: Player, camera: CameraController, entities: MutableList<Entity>, particles: MutableList<Particle>): Boolean {
        age += dt
        if (!activeHook) {
            warningTimer -= dt
            if (warningTimer <= 0) {
                activeHook = true
                hookLength = 0f
            }
        } else {
            hookLength += dt * 3000f
            if (hookLength >= maxHookLength) return true

            val hookRect = RectF(x - 12f, y, x + 12f, y + hookLength)
            val playerRect = RectF(player.x - player.radius, player.y - player.radius, player.x + player.radius, player.y + player.radius)
            if (Rect.intersects(Rect(hookRect.left.toInt(), hookRect.top.toInt(), hookRect.right.toInt(), hookRect.bottom.toInt()), Rect(playerRect.left.toInt(), playerRect.top.toInt(), playerRect.right.toInt(), playerRect.bottom.toInt()))) {
                player.takeDamage()
                if (player.health <= 0) return false
            }
        }
        return false
    }

    override fun draw(canvas: Canvas, paint: Paint) {
        if (!activeHook) {
            val alpha = (1f - warningTimer / 3f) * 255
            paint.color = Color.argb(alpha.toInt(), 255, 62, 62)
            paint.style = Paint.Style.FILL
            canvas.drawRect(x - 24f, y, x + 24f, y + maxHookLength, paint)
        } else {
            paint.color = Color.parseColor("#FF3E3E")
            paint.style = Paint.Style.FILL
            paint.strokeWidth = 4f
            canvas.drawLine(x, y, x, y + hookLength, paint)
            canvas.drawCircle(x, y + hookLength, 16f, paint)
        }
    }
}

class HazardJellyfish(
    x: Float, y: Float,
    private val levelBounds: RectF
) : Entity(x, y, 48f, 15f, 0) {

    private val random = Random()
    var driftAngle = 0f
    var pulsePhase = 0f

    init {
        driftAngle = (random.nextFloat() * 2 * PI).toFloat()
        pulsePhase = (random.nextFloat() * 2 * PI).toFloat()
    }

    override fun update(dt: Float, player: Player, camera: CameraController, entities: MutableList<Entity>, particles: MutableList<Particle>): Boolean {
        age += dt
        val maxDim = max(levelBounds.width(), levelBounds.height())
        if (age > 30f || distanceTo(player) > maxDim * 2) return true

        pulsePhase += dt * 3
        val pulse = ((sin(pulsePhase) + 1) / 2).toFloat()
        radius = 48f + pulse * 12f

        driftAngle += ((random.nextFloat() - 0.5f) * 0.5f).toFloat()
        x += (cos(driftAngle) * speed * dt).toFloat()
        y += (sin(driftAngle) * speed * dt).toFloat()

        val dx = player.x - x
        val dy = player.y - y
        val dist = hypot(dx, dy)
        if (dist < radius + player.radius) {
            player.takeDamage()
            val knockback = 200f
            player.x += (dx / dist * knockback).toFloat()
            player.y += (dy / dist * knockback).toFloat()
        }

        return false
    }

    override fun draw(canvas: Canvas, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)

        val pulse = ((sin(pulsePhase) + 1) / 2).toFloat()
        val currentRadius = 48f + pulse * 12f

        paint.color = Color.argb(180, 200, 100, 255)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(0f, 0f, currentRadius, paint)

        paint.color = Color.argb(255, 255, 200, 255)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        canvas.drawCircle(0f, 0f, currentRadius, paint)

        for (i in 0..3) {
            val angle = (i * PI / 2 + pulsePhase).toFloat()
            val len = (currentRadius * 1.5f).toFloat()
            canvas.drawLine(0f, 0f, (cos(angle) * len).toFloat(), (sin(angle) * len).toFloat(), paint)
        }

        canvas.restore()
    }
}

class Particle(
    var x: Float, var y: Float,
    var vx: Float, var vy: Float,
    var life: Float, var maxLife: Float,
    var color: Int, var size: Float
) {
    fun update(dt: Float): Boolean {
        x += vx * dt
        y += vy * dt
        life -= dt
        return life <= 0
    }

    fun draw(canvas: Canvas, paint: Paint) {
        val alpha = (life / maxLife * 255).toInt()
        paint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x, y, size * (life / maxLife), paint)
    }
}

class Spawner(
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val levelBounds: RectF,
    private val player: Player
) {
    private var spawnTimer = 0f
    private var spawnInterval = 1.2f
    private val speciesList = mutableListOf<SpeciesData>()
    private val random = Random()

    init { initializeSpecies() }

    private fun initializeSpecies() {
        speciesList.add(SpeciesData("Minnow", 1, 3, SpeciesData.BEHAVIOR_WANDER, 10, intArrayOf(16, 20, 24), Color.parseColor("#4ECDC4"), 80f))
        speciesList.add(SpeciesData("Perch", 2, 5, SpeciesData.BEHAVIOR_FLEE, 25, intArrayOf(24, 32, 40), Color.parseColor("#1AA3A3"), 100f))
        speciesList.add(SpeciesData("Bass", 4, 7, SpeciesData.BEHAVIOR_CHASE, 50, intArrayOf(40, 56, 72), Color.parseColor("#FF6B6B"), 120f))
        speciesList.add(SpeciesData("Pike", 6, 9, SpeciesData.BEHAVIOR_AMBUSH, 100, intArrayOf(64, 88, 112), Color.parseColor("#FF3E3E"), 90f))
        speciesList.add(SpeciesData("Shark", 8, 11, SpeciesData.BEHAVIOR_PATROL, 200, intArrayOf(96, 136, 176), Color.parseColor("#888888"), 110f))
    }

    fun update(dt: Float, playerTier: Int, entities: MutableList<Entity>) {
        spawnTimer += dt
        if (spawnTimer >= spawnInterval) {
            spawnTimer = 0f
            spawnInterval = (0.8f + random.nextFloat() * 0.7f) / max(1f, playerTier * 0.1f)

            val activePrey = entities.count { it is Prey }
            val activePredators = entities.count { it is Predator }
            if (activePrey + activePredators >= 30) return

            val validSpecies = speciesList.filter { it.tierMin <= playerTier && it.tierMax >= playerTier }
            if (validSpecies.isEmpty()) return

            val weights = validSpecies.map { it.getWeight(playerTier) }
            val totalWeight = weights.sum()
            var r = random.nextFloat() * totalWeight
            var selected: SpeciesData? = null
            for (i in validSpecies.indices) {
                r -= weights[i]
                if (r <= 0) { selected = validSpecies[i]; break }
            }
            selected ?: return

            val edge = random.nextInt(4)
            var sx: Float
            var sy: Float
            when (edge) {
                0 -> { sx = levelBounds.left - 100f; sy = levelBounds.top + random.nextFloat() * levelBounds.height() }
                1 -> { sx = levelBounds.right + 100f; sy = levelBounds.top + random.nextFloat() * levelBounds.height() }
                2 -> { sx = levelBounds.left + random.nextFloat() * levelBounds.width(); sy = levelBounds.top - 100f }
                else -> { sx = levelBounds.left + random.nextFloat() * levelBounds.width(); sy = levelBounds.bottom + 100f }
            }

            val sizeVariant = random.nextInt(3)
            val entity: Entity = if (selected.behavior == SpeciesData.BEHAVIOR_WANDER || selected.behavior == SpeciesData.BEHAVIOR_FLEE) {
                Prey(sx, sy, selected!!, sizeVariant, levelBounds)
            } else {
                Predator(sx, sy, selected!!, sizeVariant, levelBounds)
            }
            entities.add(entity)
        }

        if (random.nextFloat() < dt * 0.02f) {
            val edge = random.nextInt(4)
            var hx: Float
            var hy: Float
            when (edge) {
                0 -> { hx = levelBounds.left + random.nextFloat() * levelBounds.width(); hy = levelBounds.top - 100f }
                1 -> { hx = levelBounds.left + random.nextFloat() * levelBounds.width(); hy = levelBounds.bottom + 100f }
                2 -> { hx = levelBounds.left - 100f; hy = levelBounds.top + random.nextFloat() * levelBounds.height() }
                else -> { hx = levelBounds.right + 100f; hy = levelBounds.top + random.nextFloat() * levelBounds.height() }
            }
            if (random.nextBoolean()) {
                entities.add(HazardHook(hx, hy))
            } else {
                entities.add(HazardJellyfish(hx, hy, levelBounds))
            }
        }
    }
}

class SpeciesData(
    val name: String,
    val tierMin: Int,
    val tierMax: Int,
    val behavior: Int,
    val baseScore: Int,
    val sizes: IntArray,
    val color: Int,
    val speed: Float
) {
    companion object {
        const val BEHAVIOR_WANDER = 0
        const val BEHAVIOR_FLEE = 1
        const val BEHAVIOR_CHASE = 2
        const val BEHAVIOR_AMBUSH = 3
        const val BEHAVIOR_PATROL = 4
    }

    fun getWeight(playerTier: Int): Float {
        val center = (tierMin + tierMax) / 2f
        val diff = abs(playerTier - center)
        return 1f / (1f + diff * 0.5f)
    }
}

class GameState {
    companion object {
        fun resetGame() {}
        fun addScore(base: Int, preyTier: Int) {}
        fun consumeHunger(delta: Float) {}
        fun healHunger(amount: Float) {}
        fun checkTierUp() {}
        fun registerDeath() {}
    }
}

class InputManager {
    companion object {
        fun getMoveVector(): PointF { return PointF(0f, 0f) }
        var gamepadConnected = false
    }
}

class Settings {
    companion object {
        fun load() {}
        fun save() {}
        fun resetHighScore() {}
    }
}

class AudioServer {
    companion object {
        fun setMasterMute(mute: Boolean) {}
        fun setMusicVolume(db: Float) {}
        fun setSfxVolume(db: Float) {}
        fun playSfx(name: String) {}
        fun switchMusic(calm: Boolean) {}
    }
}