package com.fishgrowth.game

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.DisplayMetrics
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class MainActivity : Activity() {

    private lateinit var gameView: GameView
    private lateinit var vibrator: Vibrator
    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = true
    private lateinit var windowInsetsController: WindowInsetsControllerCompat

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )
        window.setFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE

        WindowCompat.setDecorFitsSystemWindows(window, false)
        windowInsetsController = WindowInsetsControllerCompat(window, window.decorView)
        windowInsetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hideSystemBars()

        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        setupAudioFocus()

        gameView = GameView(this, vibrator, audioManager, ::requestAudioFocus, ::abandonAudioFocus)
        setContentView(gameView)
    }

    private fun hideSystemBars() {
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun setupAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener { focusChange ->
                    when (focusChange) {
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                            hasAudioFocus = false
                            gameView.onAudioFocusChange(false)
                        }
                        AudioManager.AUDIOFOCUS_GAIN -> {
                            hasAudioFocus = true
                            gameView.onAudioFocusChange(true)
                        }
                        AudioManager.AUDIOFOCUS_LOSS -> {
                            hasAudioFocus = false
                            gameView.onAudioFocusChange(false)
                        }
                    }
                }
                .build()
        }
    }

    private fun requestAudioFocus(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return audioManager.requestAudioFocus(audioFocusRequest!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            return audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioManager.abandonAudioFocusRequest(audioFocusRequest!!)
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        gameView.resume()
        requestAudioFocus()
    }

    override fun onPause() {
        super.onPause()
        gameView.pause()
        abandonAudioFocus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gameView.onConfigurationChanged()
    }

    override fun onBackPressed() {
        gameView.onBackPressed()
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        return gameView.onGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event)
    }

    companion object {
        const val PREFS_NAME = "fish_growth_prefs"
        const val KEY_HIGH_SCORE = "high_score"
        const val KEY_HIGH_SCORE_TIER = "high_score_tier"
        const val KEY_MUSIC_VOL = "music_vol"
        const val KEY_SFX_VOL = "sfx_vol"
        const val KEY_HAPTICS = "haptics_enabled"
        const val KEY_JOYSTICK = "joystick_enabled"
        const val KEY_TAP_MOVE = "tap_to_move"
    }
}

class GameView(context: Context, private val vibrator: Vibrator, private val audioManager: AudioManager,
    private val requestAudioFocus: () -> Boolean, private val abandonAudioFocus: () -> Unit) : SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private var thread: Thread? = null
    private var isRunning = false
    private var surfaceReady = false

    private val paint = Paint().apply { isAntiAlias = true }
    private val textPaint = Paint().apply { isAntiAlias = true; textAlign = Paint.Align.LEFT }
    private val uiPaint = Paint().apply { isAntiAlias = true }

    private var screenWidth = 0
    private var screenHeight = 0
    private var safeInsetLeft = 0f
    private var safeInsetTop = 0f
    private var safeInsetRight = 0f
    private var safeInsetBottom = 0f
    private val dpScale: Float
    private val joystickRadius: Float
    private val joystickDeadZone: Float
    private var leftThirdWidth: Float

    // Game state
    private enum class ScreenState { BOOT, MAIN_MENU, GAMEPLAY, PAUSE, SETTINGS, GAME_OVER }
    private var currentScreen = ScreenState.BOOT
    private var previousScreen = ScreenState.MAIN_MENU

    // Gameplay variables
    private var player: Player? = null
    private val fishList = mutableListOf<Fish>()
    private val hazardList = mutableListOf<Hazard>()
    private val particleList = mutableListOf<Particle>()
    private var spawner: Spawner? = null
    private var cameraX = 0f
    private var cameraY = 0f
    var levelWidth: Float = 0f
    var levelHeight: Float = 0f
    private var score = 0
    private var highScore = 0
    private var highScoreTier = 1
    private var gameTime = 0L

    // Virtual joystick
    private var joystickActive = false
    private var joystickCenterX = 0f
    private var joystickCenterY = 0f
    private var joystickStickX = 0f
    private var joystickStickY = 0f
    private var joystickPointerId = -1
    private var joystickVisible = true
    private var gamepadConnected = false
    private var gamepadStickX = 0f
    private var gamepadStickY = 0f

    // Tap-to-move
    private var tapToMoveEnabled = false
    private var tapTargetX = 0f
    private var tapTargetY = 0f
    private var hasTapTarget = false

    // Settings
    private var musicVolume = 0.7f
    private var sfxVolume = 0.9f
    private var hapticsEnabled = true
    private var joystickEnabled = true

    // HUD
    private var hunger = 100f
    private var hp = 3
    private var pauseButtonRect = RectF()
    private var hungerBarRect = RectF()
    private var healthPipRects = arrayOf<RectF>(RectF(), RectF(), RectF())
    private var tierIconRect = RectF()

    // Pause overlay buttons
    private val pauseButtons = mutableListOf<RectF>()
    private val pauseButtonLabels = listOf("RESUME", "RESTART", "SETTINGS", "MAIN MENU", "SOUND: ON")
    private var soundMuted = false

    // Settings overlay
    private val settingsToggles = mutableListOf<RectF>()
    private val settingsSliders = mutableListOf<RectF>()
    private var settingsDragIndex = -1

    // Game Over
    private var finalScore = 0
    private var finalTier = 1

    // Boot loading
    private var bootProgress = 0f
    private var bootStartTime = 0L

    // Colors (from design)
    private val colorDeepWater = Color.parseColor("#0A1628")
    private val colorMidWater = Color.parseColor("#142D4A")
    private val colorShallowWater = Color.parseColor("#1E4D7A")
    private val colorCoralAccent = Color.parseColor("#FF6B4A")
    private val colorKelpGreen = Color.parseColor("#2ECC71")
    private val colorDangerRed = Color.parseColor("#E74C3C")
    private val colorSand = Color.parseColor("#F4E4BC")
    private val colorFoamWhite = Color.WHITE
    private val colorOverlayScrim = Color.argb(217, 10, 22, 40)
    private val colorPanelBg = Color.argb(230, 10, 22, 40)
    private val colorButtonIdle = Color.parseColor("#142D4A")
    private val colorButtonHover = Color.parseColor("#1E4D7A")
    private val colorButtonPressed = Color.parseColor("#0A1628")
    private val colorHealthEmpty = Color.parseColor("#3A3A3A")
    private val colorJoystickBase = Color.argb(51, 255, 255, 255)
    private val colorJoystickStick = Color.argb(204, 255, 255, 255)
    private val colorHungerTrack = Color.parseColor("#142D4A")
    private val colorHungerFill = Color.parseColor("#FF6B4A")
    private val colorHookWarning = Color.argb(180, 231, 76, 60)

    // Asset placeholders (procedural drawing)
    private val fishSprites = mutableMapOf<Int, Bitmap>()
    private val preySprites = mutableMapOf<String, Bitmap>()
    private val hazardSprites = mutableMapOf<String, Bitmap>()

    init {
        holder.addCallback(this)
        setFocusable(true)
        setFocusableInTouchMode(true)
        requestFocus()

        val metrics = DisplayMetrics()
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getMetrics(metrics)
        dpScale = metrics.density
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels

        joystickRadius = 120f * dpScale
        joystickDeadZone = joystickRadius * 0.15f
        leftThirdWidth = screenWidth / 3f

        levelWidth = screenWidth * 4f
        levelHeight = screenHeight * 4f

        joystickCenterX = safeInsetLeft + joystickRadius + 20f * dpScale
        joystickCenterY = screenHeight - safeInsetBottom - joystickRadius - 20f * dpScale
        joystickStickX = joystickCenterX
        joystickStickY = joystickCenterY

        generateProceduralAssets()
        loadSettings()
        loadHighScore()
        bootStartTime = System.currentTimeMillis()
    }

    private fun generateProceduralAssets() {
        // Player fish sprites for 12 tiers (8 frames each - simplified to 1 frame per tier for now)
        for (tier in 1..12) {
            val size = when (tier) {
                1 -> 32f
                2 -> 40f
                3 -> 48f
                4 -> 64f
                5 -> 80f
                6 -> 96f
                7 -> 112f
                8 -> 128f
                9 -> 160f
                10 -> 192f
                11 -> 224f
                12 -> 256f
                else -> 32f
            }
            val bmp = Bitmap.createBitmap(size.roundToInt(), size.roundToInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val fishPaint = Paint().apply { isAntiAlias = true; color = colorFoamWhite }
            // Draw simple fish shape
            val path = android.graphics.Path()
            path.moveTo(0f, size / 2f)
            path.lineTo(size * 0.7f, 0f)
            path.lineTo(size, size / 2f)
            path.lineTo(size * 0.7f, size)
            path.close()
            canvas.drawPath(path, fishPaint)
            // Eye
            fishPaint.color = Color.BLACK
            canvas.drawCircle(size * 0.6f, size * 0.4f, size * 0.08f, fishPaint)
            fishSprites[tier] = bmp
        }

        // Prey sprites (5 species, 3 size variants each)
        val speciesNames = listOf("minnow", "perch", "bass", "pike", "shark")
        val speciesColors = listOf(
            Color.parseColor("#88CCEE"), // minnow - light blue
            Color.parseColor("#44AA99"), // perch - teal
            Color.parseColor("#117733"), // bass - dark green
            Color.parseColor("#999933"), // pike - olive
            Color.parseColor("#661100")  // shark - dark red
        )
        val sizeVariants = listOf(
            listOf(32f, 40f, 48f),    // minnow tiers 1-3
            listOf(48f, 64f, 80f),    // perch tiers 2-5
            listOf(64f, 80f, 96f),    // bass tiers 4-7
            listOf(96f, 112f, 128f),  // pike tiers 6-9
            listOf(128f, 160f, 192f)  // shark tiers 8-11
        )

        for (i in speciesNames.indices) {
            for (j in sizeVariants[i].indices) {
                val size = sizeVariants[i][j]
                val bmp = Bitmap.createBitmap(size.roundToInt(), size.roundToInt(), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                val fishPaint = Paint().apply { isAntiAlias = true; color = speciesColors[i] }
                val path = android.graphics.Path()
                path.moveTo(0f, size / 2f)
                path.lineTo(size * 0.7f, size * 0.2f)
                path.lineTo(size, size / 2f)
                path.lineTo(size * 0.7f, size * 0.8f)
                path.close()
                canvas.drawPath(path, fishPaint)
                fishPaint.color = Color.BLACK
                canvas.drawCircle(size * 0.6f, size * 0.4f, size * 0.07f, fishPaint)
                preySprites["${speciesNames[i]}_$j"] = bmp
            }
        }

        // Hazard sprites
        // Hook
        var hookBmp = Bitmap.createBitmap((256f * dpScale).roundToInt(), (512f * dpScale).roundToInt(), Bitmap.Config.ARGB_8888)
        var hookCanvas = Canvas(hookBmp)
        val hookPaint = Paint().apply { isAntiAlias = true; color = Color.parseColor("#888888"); strokeWidth = 4f * dpScale; style = Paint.Style.STROKE }
        hookCanvas.drawLine(hookBmp.width / 2f, 0f, hookBmp.width / 2f, hookBmp.height.toFloat() * 0.8f, hookPaint)
        val hookTipPaint = Paint().apply { isAntiAlias = true; color = Color.parseColor("#AAAAAA") }
        val hookTipPath = android.graphics.Path()
        hookTipPath.moveTo(hookBmp.width / 2f, hookBmp.height.toFloat() * 0.8f)
        hookTipPath.lineTo(hookBmp.width / 2f - 20f * dpScale, hookBmp.height.toFloat())
        hookTipPath.lineTo(hookBmp.width / 2f + 20f * dpScale, hookBmp.height.toFloat())
        hookTipPath.close()
        hookCanvas.drawPath(hookTipPath, hookTipPaint)
        hazardSprites["hook"] = hookBmp

        // Hook shadow
        var shadowBmp = Bitmap.createBitmap((256f * dpScale).roundToInt(), (512f * dpScale).roundToInt(), Bitmap.Config.ARGB_8888)
        var shadowCanvas = Canvas(shadowBmp)
        val shadowPaint = Paint().apply { isAntiAlias = true; color = Color.argb(100, 0, 0, 0) }
        shadowCanvas.drawLine(shadowBmp.width / 2f, 0f, shadowBmp.width / 2f, shadowBmp.height.toFloat(), shadowPaint)
        hazardSprites["hook_shadow"] = shadowBmp

        // Jellyfish
        var jellyBmp = Bitmap.createBitmap((256f * dpScale).roundToInt(), (256f * dpScale).roundToInt(), Bitmap.Config.ARGB_8888)
        var jellyCanvas = Canvas(jellyBmp)
        val jellyPaint = Paint().apply { isAntiAlias = true; color = Color.argb(180, 200, 150, 255) }
        jellyCanvas.drawCircle(jellyBmp.width / 2f, jellyBmp.height / 3f, jellyBmp.width * 0.35f, jellyPaint)
        val tentaclePaint = Paint().apply { isAntiAlias = true; color = Color.argb(150, 180, 130, 255); strokeWidth = 3f * dpScale; style = Paint.Style.STROKE }
        for (t in 0..7) {
            val angle = (t * PI / 4).toFloat()
            val startX = (jellyBmp.width / 2f + cos(angle) * jellyBmp.width * 0.35f)
            val startY = (jellyBmp.height / 3f + sin(angle) * jellyBmp.width * 0.35f)
            val endX = startX + cos(angle) * jellyBmp.height * 0.4f
            val endY = startY + sin(angle) * jellyBmp.height * 0.4f
            jellyCanvas.drawLine(startX, startY, endX, endY, tentaclePaint)
        }
        hazardSprites["jellyfish"] = jellyBmp
    }

    private fun loadSettings() {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        musicVolume = prefs.getFloat(MainActivity.KEY_MUSIC_VOL, 0.7f)
        sfxVolume = prefs.getFloat(MainActivity.KEY_SFX_VOL, 0.9f)
        hapticsEnabled = prefs.getBoolean(MainActivity.KEY_HAPTICS, true)
        joystickEnabled = prefs.getBoolean(MainActivity.KEY_JOYSTICK, true)
        tapToMoveEnabled = prefs.getBoolean(MainActivity.KEY_TAP_MOVE, false)
    }

    private fun saveSettings() {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putFloat(MainActivity.KEY_MUSIC_VOL, musicVolume)
            putFloat(MainActivity.KEY_SFX_VOL, sfxVolume)
            putBoolean(MainActivity.KEY_HAPTICS, hapticsEnabled)
            putBoolean(MainActivity.KEY_JOYSTICK, joystickEnabled)
            putBoolean(MainActivity.KEY_TAP_MOVE, tapToMoveEnabled)
        }
    }

    private fun loadHighScore() {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        highScore = prefs.getInt(MainActivity.KEY_HIGH_SCORE, 0)
        highScoreTier = prefs.getInt(MainActivity.KEY_HIGH_SCORE_TIER, 1)
    }

    private fun saveHighScore(newScore: Int, newTier: Int) {
        if (newScore > highScore) {
            highScore = newScore
            highScoreTier = newTier
            val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putInt(MainActivity.KEY_HIGH_SCORE, highScore)
                putInt(MainActivity.KEY_HIGH_SCORE_TIER, highScoreTier)
            }
        }
    }

    private fun resetHighScore() {
        highScore = 0
        highScoreTier = 1
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putInt(MainActivity.KEY_HIGH_SCORE, 0)
            putInt(MainActivity.KEY_HIGH_SCORE_TIER, 1)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        startGameLoop()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        screenWidth = width
        screenHeight = height
        leftThirdWidth = screenWidth / 3f
        levelWidth = screenWidth * 4f
        levelHeight = screenHeight * 4f
        updateSafeArea()
        updateHUDLayout()
        if (currentScreen == ScreenState.GAMEPLAY) {
            joystickCenterX = safeInsetLeft + joystickRadius + 20f * dpScale
            joystickCenterY = screenHeight - safeInsetBottom - joystickRadius - 20f * dpScale
            joystickStickX = joystickCenterX
            joystickStickY = joystickCenterY
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        stopGameLoop()
    }

    private fun startGameLoop() {
        isRunning = true
        thread = Thread(this)
        thread?.start()
    }

    private fun stopGameLoop() {
        isRunning = false
        thread?.interrupt()
        thread = null
    }

    override fun run() {
        var lastTime = System.nanoTime()
        val targetFrameTime = 1_000_000_000L / 120 // 120 Hz

        while (isRunning) {
            val now = System.nanoTime()
            val deltaTime = (now - lastTime) / 1_000_000_000.0
            lastTime = now

            if (surfaceReady && holder.surface.isValid) {
                val canvas = holder.lockCanvas()
                if (canvas != null) {
                    update(deltaTime.toFloat())
                    draw(canvas)
                    holder.unlockCanvasAndPost(canvas)
                }
            }

            val frameTime = System.nanoTime() - now
            val sleepTime = targetFrameTime - frameTime
            if (sleepTime > 0) {
                try {
                    Thread.sleep(sleepTime / 1_000_000, (sleepTime % 1_000_000).toInt())
                } catch (e: InterruptedException) {
                    break
                }
            }
        }
    }

    private fun update(deltaTime: Float) {
        gameTime += (deltaTime * 1000).toLong()

        when (currentScreen) {
            ScreenState.BOOT -> updateBoot(deltaTime)
            ScreenState.GAMEPLAY -> updateGameplay(deltaTime)
            ScreenState.PAUSE -> {} // Paused
            ScreenState.SETTINGS -> {} // Paused
            ScreenState.MAIN_MENU -> {} // No update
            ScreenState.GAME_OVER -> {} // No update
        }
    }

    private fun updateBoot(deltaTime: Float) {
        bootProgress += deltaTime / 2.5f
        if (bootProgress >= 1f || System.currentTimeMillis() - bootStartTime > 3000) {
            currentScreen = ScreenState.MAIN_MENU
            bootProgress = 1f
        }
    }

    private fun updateGameplay(deltaTime: Float) {
        if (player == null) return

        // Get input vector
        val moveVector = getMoveVector()
        
        // Update player
        player!!.update(deltaTime, moveVector, levelWidth, levelHeight)
        hunger = player!!.hunger
        hp = player!!.hp

        // Camera follow with smoothing
        val targetCamX = player!!.x - screenWidth / 2f
        val targetCamY = player!!.y - screenHeight / 2f
        cameraX += (targetCamX - cameraX) * 0.08f
        cameraY += (targetCamY - cameraY) * 0.08f
        
        // Clamp camera to level bounds
        cameraX = max(0f, min(cameraX, levelWidth - screenWidth))
        cameraY = max(0f, min(cameraY, levelHeight - screenHeight))

        // Update fish
        val iterator = fishList.iterator()
        while (iterator.hasNext()) {
            val fish = iterator.next()
            fish.update(deltaTime, player!!, cameraX, cameraY, screenWidth, screenHeight)
            
            // Check collision with player
            val dx = player!!.x - fish.x
            val dy = player!!.y - fish.y
            val dist = sqrt(dx * dx + dy * dy)
            val combinedRadius = player!!.getCollisionRadius() + fish.getCollisionRadius()
            if (dist < combinedRadius) {
                if (player!!.tier >= fish.tier) {
                    // Eat prey
                    val gained = player!!.eatPrey(fish.tier, fish.baseScore)
                    score += gained
                    if (hapticsEnabled) {
                        vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))
                    }
                    // Eat particles
                    for (i in 0..7) {
                        val angle = (Random.nextFloat() * 2f * PI).toFloat()
                        val speed = 50f + Random.nextFloat() * 100f
                        particleList.add(Particle(
                            fish.x, fish.y,
                            (cos(angle) * speed).toFloat(), (sin(angle) * speed).toFloat(),
                            colorKelpGreen, 0.3f, 6f
                        ))
                    }
                    iterator.remove()
                } else {
                    // Take damage from predator
                    player!!.takeDamage()
                    if (hapticsEnabled) {
                        vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))
                    }
                    // Damage particles
                    for (i in 0..5) {
                        val angle = (Random.nextFloat() * 2f * PI).toFloat()
                        val speed = 80f + Random.nextFloat() * 120f
                        particleList.add(Particle(
                            player!!.x, player!!.y,
                            (cos(angle) * speed).toFloat(), (sin(angle) * speed).toFloat(),
                            colorDangerRed, 0.4f, 8f
                        ))
                    }
                }
            }
            
            if (fish.shouldDespawn) {
                iterator.remove()
            }
        }

        // Update hazards
        val hazardIterator = hazardList.iterator()
        while (hazardIterator.hasNext()) {
            val hazard = hazardIterator.next()
            hazard.update(deltaTime, player!!, cameraX, cameraY, screenWidth, screenHeight)
            
            // Check collision with player
            if (hazard.checkCollision(player!!)) {
                when (hazard.type) {
                    "hook" -> {
                        player!!.die()
                    }
                    "jellyfish" -> {
                        player!!.takeDamage()
                        if (hapticsEnabled) {
                            vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))
                        }
                        (hazard as JellyfishHazard).applyKnockback(player!!)
                        // Damage particles
                        for (i in 0..5) {
                            val angle = (Random.nextFloat() * 2f * PI).toFloat()
                            val speed = 80f + Random.nextFloat() * 120f
                            particleList.add(Particle(
                                player!!.x, player!!.y,
                                (cos(angle) * speed).toFloat(), (sin(angle) * speed).toFloat(),
                                colorDangerRed, 0.4f, 8f
                            ))
                        }
                    }
                }
            }
            
            if (hazard.shouldDespawn) {
                hazardIterator.remove()
            }
        }

        // Update particles
        val particleIterator = particleList.iterator()
        while (particleIterator.hasNext()) {
            val p = particleIterator.next()
            p.update(deltaTime)
            if (p.life <= 0) particleIterator.remove()
        }

        // Spawner
        spawner?.update(deltaTime, player!!, fishList, hazardList, this)

        // Check tier up
        if (player!!.checkTierUp(score)) {
            onTierUp(player!!.tier)
        }

        // Check death
        if (player!!.hp <= 0) {
            onGameOver()
        }

        // Update high score
        if (score > highScore) {
            saveHighScore(score, player!!.tier)
        }
    }

    private fun getMoveVector(): Pair<Float, Float> {
        if (gamepadConnected && (abs(gamepadStickX) > 0.15f || abs(gamepadStickY) > 0.15f)) {
            return Pair(gamepadStickX, gamepadStickY)
        }
        if (joystickActive && joystickEnabled && !tapToMoveEnabled) {
            val dx = joystickStickX - joystickCenterX
            val dy = joystickStickY - joystickCenterY
            val dist = sqrt(dx * dx + dy * dy)
            if (dist > joystickDeadZone) {
                val maxDist = joystickRadius - joystickDeadZone
                val strength = min(1f, (dist - joystickDeadZone) / maxDist)
                val normX = dx / dist
                val normY = dy / dist
                return Pair(normX * strength, normY * strength)
            }
        }
        if (tapToMoveEnabled && hasTapTarget && player != null) {
            val dx = tapTargetX - player!!.x
            val dy = tapTargetY - player!!.y
            val dist = sqrt(dx * dx + dy * dy)
            if (dist > 20f) {
                return Pair(dx / dist, dy / dist)
            } else {
                hasTapTarget = false
            }
        }
        return Pair(0f, 0f)
    }

    private fun onTierUp(newTier: Int) {
        if (hapticsEnabled) {
            vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        // Add tier up particles
        for (i in 0..15) {
            val angle = (Random.nextFloat() * 2f * PI).toFloat()
            val speed = 100f + Random.nextFloat() * 200f
            particleList.add(Particle(
                player!!.x, player!!.y,
                (cos(angle) * speed).toFloat(), (sin(angle) * speed).toFloat(),
                colorCoralAccent, 0.5f, 8f
            ))
        }
    }

    private fun onGameOver() {
        finalScore = score
        finalTier = player!!.tier
        saveHighScore(score, player!!.tier)
        if (hapticsEnabled) {
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 30, 10, 30), -1))
        }
        currentScreen = ScreenState.GAME_OVER
    }

    private fun startNewRun() {
        score = 0
        hunger = 100f
        hp = 3
        fishList.clear()
        hazardList.clear()
        particleList.clear()
        cameraX = 0f
        cameraY = 0f
        
        player = Player(screenWidth / 2f, screenHeight / 2f, levelWidth, levelHeight)
        spawner = Spawner()
        currentScreen = ScreenState.GAMEPLAY
        
        joystickCenterX = safeInsetLeft + joystickRadius + 20f * dpScale
        joystickCenterY = screenHeight - safeInsetBottom - joystickRadius - 20f * dpScale
        joystickStickX = joystickCenterX
        joystickStickY = joystickCenterY
        joystickActive = false
        hasTapTarget = false
    }

    override fun draw(canvas: Canvas) {
        canvas.drawColor(colorDeepWater)

        when (currentScreen) {
            ScreenState.BOOT -> drawBoot(canvas)
            ScreenState.MAIN_MENU -> drawMainMenu(canvas)
            ScreenState.GAMEPLAY -> drawGameplay(canvas)
            ScreenState.PAUSE -> {
                drawGameplay(canvas)
                drawPauseOverlay(canvas)
            }
            ScreenState.SETTINGS -> {
                drawGameplay(canvas)
                drawSettingsOverlay(canvas)
            }
            ScreenState.GAME_OVER -> {
                drawGameplay(canvas)
                drawGameOver(canvas)
            }
        }
    }

    private fun drawBoot(canvas: Canvas) {
        // Background
        drawParallaxBackground(canvas, 0f)

        // Logo (fish silhouette pulsing)
        val centerX = screenWidth / 2f
        val centerY = screenHeight / 2f - 100f * dpScale
        val pulseScale = 1f + 0.08f * sin(System.currentTimeMillis() / 600.0).toFloat()
        val logoSize = (512f * dpScale * pulseScale)
        
        paint.color = colorCoralAccent
        val path = android.graphics.Path()
        path.moveTo(centerX, centerY - logoSize / 2f)
        path.lineTo(centerX + logoSize * 0.35f, centerY - logoSize * 0.3f)
        path.lineTo(centerX + logoSize * 0.5f, centerY)
        path.lineTo(centerX + logoSize * 0.35f, centerY + logoSize * 0.3f)
        path.lineTo(centerX, centerY + logoSize / 2f)
        path.lineTo(centerX - logoSize * 0.35f, centerY + logoSize * 0.3f)
        path.lineTo(centerX - logoSize * 0.5f, centerY)
        path.lineTo(centerX - logoSize * 0.35f, centerY - logoSize * 0.3f)
        path.close()
        canvas.drawPath(path, paint)

        // Loading bar
        val barWidth = screenWidth * 0.6f
        val barHeight = 8f * dpScale
        val barX = (screenWidth - barWidth) / 2f
        val barY = screenHeight - 120f * dpScale
        
        paint.color = colorMidWater
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(barX, barY, barX + barWidth, barY + barHeight), 4f * dpScale, 4f * dpScale, paint)
        
        paint.color = colorCoralAccent
        canvas.drawRoundRect(RectF(barX, barY, barX + barWidth * bootProgress, barY + barHeight), 4f * dpScale, 4f * dpScale, paint)

        // Version label
        textPaint.color = Color.argb(153, 255, 255, 255)
        textPaint.textSize = 16f * dpScale
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("v1.0.0", screenWidth - 24f * dpScale, screenHeight - 24f * dpScale, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }

    private fun drawMainMenu(canvas: Canvas) {
        drawParallaxBackground(canvas, gameTime / 1000f * 0.5f)

        // Panel
        val panelWidth = min(1200f * dpScale, screenWidth * 0.9f)
        val panelHeight = min(1100f * dpScale, screenHeight * 0.9f)
        val panelX = (screenWidth - panelWidth) / 2f
        val panelY = (screenHeight - panelHeight) / 2f

        // Shadow
        paint.color = Color.argb(90, 0, 0, 0)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(panelX + 4f * dpScale, panelY + 4f * dpScale, panelX + panelWidth + 4f * dpScale, panelY + panelHeight + 4f * dpScale), 24f * dpScale, 24f * dpScale, paint)

        // Panel background
        paint.color = colorPanelBg
        canvas.drawRoundRect(RectF(panelX, panelY, panelX + panelWidth, panelY + panelHeight), 24f * dpScale, 24f * dpScale, paint)

        // Title
        textPaint.color = colorSand
        textPaint.textSize = 64f * dpScale
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("FISH GROWTH", panelX + panelWidth / 2f, panelY + 120f * dpScale, textPaint)
        textPaint.textAlign = Paint.Align.LEFT

        // High score row
        textPaint.color = colorKelpGreen
        textPaint.textSize = 28f * dpScale
        val highScoreText = if (highScore > 0) "BEST: $highScore" else "BEST: —"
        canvas.drawText(highScoreText, panelX + panelWidth / 2f, panelY + 220f * dpScale, textPaint)

        // Buttons
        val buttonWidth = 480f * dpScale
        val buttonHeight = 120f * dpScale
        val buttonX = panelX + (panelWidth - buttonWidth) / 2f
        var buttonY = panelY + 320f * dpScale
        val buttonSpacing = 16f * dpScale

        val buttonLabels = listOf("START", "SETTINGS", "QUIT")
        val buttonActions = listOf<() -> Unit>({ startNewRun() }, { openSettings() }, { (context as Activity).finish() })
        val buttonColors = listOf<Int>(colorButtonIdle, colorButtonIdle, colorDangerRed)

        for (i in buttonLabels.indices) {
            val rect = RectF(buttonX, buttonY, buttonX + buttonWidth, buttonY + buttonHeight)
            paint.color = buttonColors[i]
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(rect, 12f * dpScale, 12f * dpScale, paint)
            
            textPaint.color = if (i == 2) colorDangerRed else colorFoamWhite
            textPaint.textSize = if (i == 0) 36f * dpScale else 28f * dpScale
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(buttonLabels[i], buttonX + buttonWidth / 2f, buttonY + buttonHeight / 2f + textPaint.textSize / 3f, textPaint)
            textPaint.textAlign = Paint.Align.LEFT

            // Store for touch handling
            if (i == 0) mainMenuStartBtn = rect
            else if (i == 1) mainMenuSettingsBtn = rect
            else if (i == 2) mainMenuQuitBtn = rect

            buttonY += buttonHeight + buttonSpacing
        }

        // Version
        textPaint.color = Color.argb(102, 255, 255, 255)
        textPaint.textSize = 16f * dpScale
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("v1.0.0", screenWidth - 24f * dpScale, screenHeight - 24f * dpScale, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }

    private var mainMenuStartBtn = RectF()
    private var mainMenuSettingsBtn = RectF()
    private var mainMenuQuitBtn = RectF()

    private fun drawGameplay(canvas: Canvas) {
        // Parallax background
        drawParallaxBackground(canvas, gameTime / 1000f)

        // Save camera transform
        canvas.save()
        canvas.translate(-cameraX, -cameraY)

        // Draw fish
        for (fish in fishList) {
            fish.draw(canvas, paint, fishSprites, preySprites)
        }

        // Draw hazards
        for (hazard in hazardList) {
            hazard.draw(canvas, paint, hazardSprites)
        }

        // Draw particles
        for (p in particleList) {
            p.draw(canvas, paint)
        }

        // Draw player
        player?.draw(canvas, paint, fishSprites)

        canvas.restore()

        // Draw HUD
        drawHUD(canvas)

        // Draw virtual joystick
        if (joystickEnabled && !gamepadConnected && !tapToMoveEnabled && currentScreen == ScreenState.GAMEPLAY) {
            drawJoystick(canvas)
        }
    }

    private fun drawParallaxBackground(canvas: Canvas, time: Float) {
        // Layer 0 - deep background
        paint.color = colorDeepWater
        canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

        // Layer 1 - mid water (slow drift)
        paint.color = colorMidWater
        val offset1 = (time * 0.5f) % screenWidth.toFloat()
        val sw = screenWidth
        for (x in -sw..sw step (sw / 2)) {
            val rect = RectF(x.toFloat() - offset1, 0f, x.toFloat() - offset1 + screenWidth.toFloat(), screenHeight.toFloat())
            canvas.drawRect(rect, paint)
        }

        // Layer 2 - shallow water (faster drift)
        paint.color = colorShallowWater
        val offset2 = (time * 1.5f) % screenWidth.toFloat()
        for (x in -sw..sw step (sw / 2)) {
            val rect = RectF(x.toFloat() - offset2, screenHeight.toFloat() * 0.6f, x.toFloat() - offset2 + screenWidth.toFloat(), screenHeight.toFloat())
            canvas.drawRect(rect, paint)
        }

        // Grid lines for depth perception
        paint.color = Color.argb(30, 255, 255, 255)
        paint.strokeWidth = 1f
        val gridSize = 200f * dpScale
        val startX = (-cameraX % gridSize) - gridSize
        val startY = (-cameraY % gridSize) - gridSize
        var x = startX
        while (x < screenWidth + gridSize) {
            canvas.drawLine(x + cameraX, 0f, x + cameraX, levelHeight, paint)
            x += gridSize
        }
        var y = startY
        while (y < screenHeight + gridSize) {
            canvas.drawLine(0f, y + cameraY, levelWidth, y + cameraY, paint)
            y += gridSize
        }
    }

    private fun drawHUD(canvas: Canvas) {
        // Safe area insets (10%)
        val insetX = safeInsetLeft + screenWidth * 0.1f
        val insetY = safeInsetTop + screenHeight * 0.1f
        val insetRight = safeInsetRight + screenWidth * 0.1f

        // Score (top-left)
        textPaint.color = colorSand
        textPaint.textSize = 48f * dpScale
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("$score", insetX, insetY + 48f * dpScale, textPaint)

        // Tier icon (top-center)
        val tierIconSize = 100f * dpScale
        tierIconRect.set(
            screenWidth / 2f - tierIconSize / 2f,
            insetY,
            screenWidth / 2f + tierIconSize / 2f,
            insetY + tierIconSize
        )
        player?.let { p ->
            val sprite = fishSprites[p.tier]
            if (sprite != null) {
                val src = Rect(0, 0, sprite.width, sprite.height)
                canvas.drawBitmap(sprite, src, tierIconRect, paint)
            }
        }

        // Hunger bar (top-right)
        val hungerBarWidth = 400f * dpScale
        val hungerBarHeight = 24f * dpScale
        hungerBarRect.set(
            screenWidth - insetRight - hungerBarWidth,
            insetY,
            screenWidth - insetRight,
            insetY + hungerBarHeight
        )
        paint.color = colorHungerTrack
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(hungerBarRect, 12f * dpScale, 12f * dpScale, paint)
        paint.color = colorHungerFill
        val fillWidth = hungerBarWidth * (hunger / 100f)
        canvas.drawRoundRect(
            RectF(hungerBarRect.left, hungerBarRect.top, hungerBarRect.left + fillWidth, hungerBarRect.bottom),
            12f * dpScale, 12f * dpScale, paint
        )

        // Health pips (below hunger bar)
        val pipSize = 40f * dpScale
        val pipGap = 8f * dpScale
        val pipStartX = screenWidth - insetRight - 3 * pipSize - 2 * pipGap
        val pipY = hungerBarRect.bottom + 16f * dpScale
        for (i in 0..2) {
            val pipRect = RectF(
                pipStartX + i * (pipSize + pipGap),
                pipY,
                pipStartX + (i + 1) * pipSize + i * pipGap,
                pipY + pipSize
            )
            healthPipRects[i] = pipRect
            paint.color = if (i < hp) colorKelpGreen else colorHealthEmpty
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(pipRect, 8f * dpScale, 8f * dpScale, paint)
        }

        // Pause button (below health)
        val pauseBtnSize = 72f * dpScale
        pauseButtonRect.set(
            screenWidth - insetRight - pauseBtnSize,
            pipY + pipSize + 16f * dpScale,
            screenWidth - insetRight,
            pipY + pipSize + 16f * dpScale + pauseBtnSize
        )
        paint.color = colorButtonIdle
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(pauseButtonRect, 12f * dpScale, 12f * dpScale, paint)
        // Pause icon (two vertical bars)
        paint.color = colorFoamWhite
        paint.strokeWidth = 4f * dpScale
        paint.style = Paint.Style.STROKE
        val barW = pauseBtnSize * 0.15f
        val barH = pauseBtnSize * 0.5f
        val barGap = pauseBtnSize * 0.2f
        val cx = pauseButtonRect.centerX()
        val cy = pauseButtonRect.centerY()
        canvas.drawRect(RectF(cx - barGap - barW, cy - barH / 2f, cx - barGap, cy + barH / 2f), paint)
        canvas.drawRect(RectF(cx + barGap, cy - barH / 2f, cx + barGap + barW, cy + barH / 2f), paint)
    }

    private fun drawJoystick(canvas: Canvas) {
        val alpha = if (joystickActive) 1f else 0.3f
        
        // Base
        paint.color = Color.argb((51 * alpha).toInt(), 255, 255, 255)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(joystickCenterX, joystickCenterY, joystickRadius, paint)
        
        // Base ring
        paint.color = Color.argb((100 * alpha).toInt(), 255, 255, 255)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f * dpScale
        canvas.drawCircle(joystickCenterX, joystickCenterY, joystickRadius, paint)

        // Stick
        paint.color = Color.argb((204 * alpha).toInt(), 255, 255, 255)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(joystickStickX, joystickStickY, joystickRadius * 2f / 3f, paint)

        // Dead zone indicator
        paint.color = Color.argb((50 * alpha).toInt(), 255, 255, 255)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * dpScale
        canvas.drawCircle(joystickCenterX, joystickCenterY, joystickDeadZone, paint)
    }

    private fun drawPauseOverlay(canvas: Canvas) {
        // Scrim
        paint.color = colorOverlayScrim
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

        // Panel
        val panelWidth = 900f * dpScale
        val panelHeight = 700f * dpScale
        val panelX = (screenWidth - panelWidth) / 2f
        val panelY = (screenHeight - panelHeight) / 2f

        paint.color = Color.argb(90, 0, 0, 0)
        canvas.drawRoundRect(RectF(panelX + 4f * dpScale, panelY + 4f * dpScale, panelX + panelWidth + 4f * dpScale, panelY + panelHeight + 4f * dpScale), 24f * dpScale, 24f * dpScale, paint)

        paint.color = colorPanelBg
        canvas.drawRoundRect(RectF(panelX, panelY, panelX + panelWidth, panelY + panelHeight), 24f * dpScale, 24f * dpScale, paint)

        // Title
        textPaint.color = colorSand
        textPaint.textSize = 48f * dpScale
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("PAUSED", panelX + panelWidth / 2f, panelY + 100f * dpScale, textPaint)
        textPaint.textAlign = Paint.Align.LEFT

        // Buttons
        pauseButtons.clear()
        val buttonWidth = 400f * dpScale
        val buttonHeight = 100f * dpScale
        val buttonX = panelX + (panelWidth - buttonWidth) / 2f
        var buttonY = panelY + 180f * dpScale
        val buttonSpacing = 32f * dpScale

        val labels = listOf("RESUME", "RESTART", "SETTINGS", "MAIN MENU", "SOUND: ${if (soundMuted) "OFF" else "ON"}")
        for (i in labels.indices) {
            val rect = RectF(buttonX, buttonY, buttonX + buttonWidth, buttonY + buttonHeight)
            paint.color = if (i == 3) colorDangerRed else colorButtonIdle
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(rect, 12f * dpScale, 12f * dpScale, paint)
            
            textPaint.color = if (i == 3) colorDangerRed else colorFoamWhite
            textPaint.textSize = 32f * dpScale
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(labels[i], buttonX + buttonWidth / 2f, buttonY + buttonHeight / 2f + textPaint.textSize / 3f, textPaint)
            textPaint.textAlign = Paint.Align.LEFT

            pauseButtons.add(rect)
            buttonY += buttonHeight + buttonSpacing
        }

        // Tap outside to resume hint
        textPaint.color = Color.argb(153, 255, 255, 255)
        textPaint.textSize = 20f * dpScale
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("Tap outside panel to resume", panelX + panelWidth / 2f, panelY + panelHeight - 40f * dpScale, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }

    private fun drawSettingsOverlay(canvas: Canvas) {
        // Scrim
        paint.color = colorOverlayScrim
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

        // Panel
        val panelWidth = 900f * dpScale
        val panelHeight = 900f * dpScale
        val panelX = (screenWidth - panelWidth) / 2f
        val panelY = (screenHeight - panelHeight) / 2f

        paint.color = Color.argb(90, 0, 0, 0)
        canvas.drawRoundRect(RectF(panelX + 4f * dpScale, panelY + 4f * dpScale, panelX + panelWidth + 4f * dpScale, panelY + panelHeight + 4f * dpScale), 24f * dpScale, 24f * dpScale, paint)

        paint.color = colorPanelBg
        canvas.drawRoundRect(RectF(panelX, panelY, panelX + panelWidth, panelY + panelHeight), 24f * dpScale, 24f * dpScale, paint)

        // Title
        textPaint.color = colorSand
        textPaint.textSize = 48f * dpScale
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("SETTINGS", panelX + panelWidth / 2f, panelY + 100f * dpScale, textPaint)
        textPaint.textAlign = Paint.Align.LEFT

        // Settings rows
        settingsToggles.clear()
        settingsSliders.clear()
        
        val rowHeight = 80f * dpScale
        val rowSpacing = 24f * dpScale
        var rowY = panelY + 180f * dpScale
        val labelX = panelX + 48f * dpScale
        val controlX = panelX + panelWidth - 48f * dpScale - 200f * dpScale
        val controlWidth = 200f * dpScale

        // Joystick toggle
        drawToggleRow(canvas, "VIRTUAL JOYSTICK", joystickEnabled, labelX, rowY, controlX, controlWidth, rowHeight, 0)
        rowY += rowHeight + rowSpacing

        // Tap-to-move toggle
        drawToggleRow(canvas, "TAP TO MOVE", tapToMoveEnabled, labelX, rowY, controlX, controlWidth, rowHeight, 1)
        rowY += rowHeight + rowSpacing

        // Haptics toggle
        drawToggleRow(canvas, "HAPTICS", hapticsEnabled, labelX, rowY, controlX, controlWidth, rowHeight, 2)
        rowY += rowHeight + rowSpacing

        // Music volume slider
        drawSliderRow(canvas, "MUSIC", musicVolume, labelX, rowY, controlX, controlWidth, rowHeight, 0)
        rowY += rowHeight + rowSpacing

        // SFX volume slider
        drawSliderRow(canvas, "SFX", sfxVolume, labelX, rowY, controlX, controlWidth, rowHeight, 1)
        rowY += rowHeight + rowSpacing

        // Reset high score button
        val resetBtnWidth = 400f * dpScale
        val resetBtnHeight = 100f * dpScale
        val resetBtnX = panelX + (panelWidth - resetBtnWidth) / 2f
        val resetBtnY = rowY
        val resetRect = RectF(resetBtnX, resetBtnY, resetBtnX + resetBtnWidth, resetBtnY + resetBtnHeight)
        paint.color = colorDangerRed
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(resetRect, 12f * dpScale, 12f * dpScale, paint)
        textPaint.color = colorFoamWhite
        textPaint.textSize = 28f * dpScale
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("RESET HIGH SCORE", resetBtnX + resetBtnWidth / 2f, resetBtnY + resetBtnHeight / 2f + textPaint.textSize / 3f, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
        settingsToggles.add(resetRect) // reuse list for click detection

        rowY += resetBtnHeight + rowSpacing

        // Done button
        val doneBtnWidth = 400f * dpScale
        val doneBtnHeight = 100f * dpScale
        val doneBtnX = panelX + (panelWidth - doneBtnWidth) / 2f
        val doneBtnY = rowY
        val doneRect = RectF(doneBtnX, doneBtnY, doneBtnX + doneBtnWidth, doneBtnY + doneBtnHeight)
        paint.color = colorButtonIdle
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(doneRect, 12f * dpScale, 12f * dpScale, paint)
        textPaint.color = colorFoamWhite
        textPaint.textSize = 32f * dpScale
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("DONE", doneBtnX + doneBtnWidth / 2f, doneBtnY + doneBtnHeight / 2f + textPaint.textSize / 3f, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
        settingsToggles.add(doneRect)
    }

    private fun drawToggleRow(canvas: Canvas, label: String, value: Boolean, labelX: Float, rowY: Float, controlX: Float, controlWidth: Float, rowHeight: Float, index: Int) {
        textPaint.color = colorFoamWhite
        textPaint.textSize = 24f * dpScale
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(label, labelX, rowY + rowHeight / 2f + textPaint.textSize / 3f, textPaint)

        val toggleWidth = 80f * dpScale
        val toggleHeight = 40f * dpScale
        val toggleX = controlX + controlWidth - toggleWidth
        val toggleY = rowY + (rowHeight - toggleHeight) / 2f
        val toggleRect = RectF(toggleX, toggleY, toggleX + toggleWidth, toggleY + toggleHeight)
        
        paint.color = if (value) colorCoralAccent else colorMidWater
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(toggleRect, toggleHeight / 2f, toggleHeight / 2f, paint)
        
        val knobSize = toggleHeight - 4f * dpScale
        val knobX = if (value) toggleX + toggleWidth - knobSize - 2f * dpScale else toggleX + 2f * dpScale
        val knobY = toggleY + 2f * dpScale
        paint.color = colorFoamWhite
        canvas.drawRoundRect(RectF(knobX, knobY, knobX + knobSize, knobY + knobSize), knobSize / 2f, knobSize / 2f, paint)

        settingsToggles.add(toggleRect)
    }

    private fun drawSliderRow(canvas: Canvas, label: String, value: Float, labelX: Float, rowY: Float, controlX: Float, controlWidth: Float, rowHeight: Float, index: Int) {
        textPaint.color = colorFoamWhite
        textPaint.textSize = 24f * dpScale
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(label, labelX, rowY + rowHeight / 2f + textPaint.textSize / 3f, textPaint)

        val sliderWidth = controlWidth
        val sliderHeight = 8f * dpScale
        val sliderX = controlX
        val sliderY = rowY + (rowHeight - sliderHeight) / 2f
        val sliderRect = RectF(sliderX, sliderY, sliderX + sliderWidth, sliderY + sliderHeight)
        
        paint.color = colorMidWater
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(sliderRect, sliderHeight / 2f, sliderHeight / 2f, paint)
        
        paint.color = colorCoralAccent
        val fillWidth = sliderWidth * value
        canvas.drawRoundRect(RectF(sliderX, sliderY, sliderX + fillWidth, sliderY + sliderHeight), sliderHeight / 2f, sliderHeight / 2f, paint)
        
        // Knob
        val knobSize = 24f * dpScale
        val knobX = sliderX + fillWidth - knobSize / 2f
        val knobY = sliderY + sliderHeight / 2f - knobSize / 2f
        paint.color = colorFoamWhite
        canvas.drawCircle(knobX + knobSize / 2f, knobY + knobSize / 2f, knobSize / 2f, paint)

        settingsSliders.add(sliderRect)
    }

    private fun drawGameOver(canvas: Canvas) {
        // Scrim
        paint.color = Color.argb(204, 10, 22, 40)
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

        // Panel
        val panelWidth = min(1000f * dpScale, screenWidth * 0.9f)
        val panelHeight = min(800f * dpScale, screenHeight * 0.9f)
        val panelX = (screenWidth - panelWidth) / 2f
        val panelY = (screenHeight - panelHeight) / 2f

        paint.color = Color.argb(90, 0, 0, 0)
        canvas.drawRoundRect(RectF(panelX + 4f * dpScale, panelY + 4f * dpScale, panelX + panelWidth + 4f * dpScale, panelY + panelHeight + 4f * dpScale), 24f * dpScale, 24f * dpScale, paint)

        paint.color = colorPanelBg
        canvas.drawRoundRect(RectF(panelX, panelY, panelX + panelWidth, panelY + panelHeight), 24f * dpScale, 24f * dpScale, paint)

        // Title
        textPaint.color = colorDangerRed
        textPaint.textSize = 56f * dpScale
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("GAME OVER", panelX + panelWidth / 2f, panelY + 120f * dpScale, textPaint)
        textPaint.textAlign = Paint.Align.LEFT

        // Final score
        textPaint.color = colorSand
        textPaint.textSize = 48f * dpScale
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("SCORE: $finalScore", panelX + panelWidth / 2f, panelY + 220f * dpScale, textPaint)

        // Tier reached
        textPaint.color = colorKelpGreen
        textPaint.textSize = 32f * dpScale
        canvas.drawText("TIER: $finalTier / 12", panelX + panelWidth / 2f, panelY + 300f * dpScale, textPaint)

        // Best
        textPaint.color = colorCoralAccent
        textPaint.textSize = 28f * dpScale
        canvas.drawText("BEST: $highScore", panelX + panelWidth / 2f, panelY + 360f * dpScale, textPaint)

        // Buttons
        val buttonWidth = 400f * dpScale
        val buttonHeight = 100f * dpScale
        val buttonX = panelX + (panelWidth - buttonWidth) / 2f
        var buttonY = panelY + 480f * dpScale
        val buttonSpacing = 32f * dpScale

        val labels = listOf("PLAY AGAIN", "MAIN MENU")
        for (i in labels.indices) {
            val rect = RectF(buttonX, buttonY, buttonX + buttonWidth, buttonY + buttonHeight)
            paint.color = colorButtonIdle
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(rect, 12f * dpScale, 12f * dpScale, paint)
            
            textPaint.color = colorFoamWhite
            textPaint.textSize = 32f * dpScale
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(labels[i], buttonX + buttonWidth / 2f, buttonY + buttonHeight / 2f + textPaint.textSize / 3f, textPaint)
            textPaint.textAlign = Paint.Align.LEFT

            if (i == 0) gameOverPlayAgainBtn = rect
            else gameOverMainMenuBtn = rect

            buttonY += buttonHeight + buttonSpacing
        }
    }

    private var gameOverPlayAgainBtn = RectF()
    private var gameOverMainMenuBtn = RectF()

    // Touch handling
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val pointerIndex = event.actionIndex
        val pointerId = event.getPointerId(pointerIndex)
        val x = event.getX(pointerIndex)
        val y = event.getY(pointerIndex)

        when (currentScreen) {
            ScreenState.BOOT -> {} // Ignore touches during boot
            ScreenState.MAIN_MENU -> handleMainMenuTouch(action, x, y)
            ScreenState.GAMEPLAY -> handleGameplayTouch(action, pointerId, x, y, event)
            ScreenState.PAUSE -> handlePauseTouch(action, x, y)
            ScreenState.SETTINGS -> handleSettingsTouch(action, pointerId, x, y)
            ScreenState.GAME_OVER -> handleGameOverTouch(action, x, y)
        }

        return true
    }

    private fun handleMainMenuTouch(action: Int, x: Float, y: Float) {
        if (action == MotionEvent.ACTION_DOWN) {
            if (mainMenuStartBtn.contains(x, y)) {
                startNewRun()
            } else if (mainMenuSettingsBtn.contains(x, y)) {
                openSettings()
            } else if (mainMenuQuitBtn.contains(x, y)) {
                (context as Activity).finish()
            }
        }
    }

    private fun handleGameplayTouch(action: Int, pointerId: Int, x: Float, y: Float, event: MotionEvent) {
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // Check pause button
                if (pauseButtonRect.contains(x, y)) {
                    openPause()
                    return
                }

                // Check joystick area (left 1/3)
                if (x <= leftThirdWidth && joystickEnabled && !gamepadConnected && !tapToMoveEnabled) {
                    joystickActive = true
                    joystickPointerId = pointerId
                    joystickCenterX = x
                    joystickCenterY = y
                    joystickStickX = x
                    joystickStickY = y
                } else if (tapToMoveEnabled && !joystickEnabled) {
                    // Tap to move
                    hasTapTarget = true
                    tapTargetX = x + cameraX
                    tapTargetY = y + cameraY
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (joystickActive && pointerId == joystickPointerId) {
                    // Move stick within radius
                    val dx = x - joystickCenterX
                    val dy = y - joystickCenterY
                    val dist = sqrt(dx * dx + dy * dy)
                    if (dist <= joystickRadius) {
                        joystickStickX = x
                        joystickStickY = y
                    } else {
                        joystickStickX = joystickCenterX + dx / dist * joystickRadius
                        joystickStickY = joystickCenterY + dy / dist * joystickRadius
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (joystickActive && pointerId == joystickPointerId) {
                    joystickActive = false
                    joystickPointerId = -1
                    // Animate back to anchor
                    joystickCenterX = safeInsetLeft + joystickRadius + 20f * dpScale
                    joystickCenterY = screenHeight - safeInsetBottom - joystickRadius - 20f * dpScale
                    joystickStickX = joystickCenterX
                    joystickStickY = joystickCenterY
                }
            }
        }
    }

    private fun handlePauseTouch(action: Int, x: Float, y: Float) {
        if (action == MotionEvent.ACTION_DOWN) {
            // Check if tap outside panel
            val panelWidth = 900f * dpScale
            val panelHeight = 700f * dpScale
            val panelX = (screenWidth - panelWidth) / 2f
            val panelY = (screenHeight - panelHeight) / 2f
            val panelRect = RectF(panelX, panelY, panelX + panelWidth, panelY + panelHeight)
            
            if (!panelRect.contains(x, y)) {
                closePause()
                return
            }

            for (i in pauseButtons.indices) {
                if (pauseButtons[i].contains(x, y)) {
                    when (i) {
                        0 -> closePause() // RESUME
                        1 -> startNewRun() // RESTART - startNewRun sets screen to GAMEPLAY
                        2 -> openSettings() // SETTINGS - openSettings sets screen to SETTINGS
                        3 -> gotoMainMenu() // MAIN MENU - gotoMainMenu sets screen to MAIN_MENU
                        4 -> { soundMuted = !soundMuted } // SOUND TOGGLE
                    }
                    break
                }
            }
        }
    }

    private fun handleSettingsTouch(action: Int, pointerId: Int, x: Float, y: Float) {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                // Check toggles (0=joystick, 1=tapmove, 2=haptics, 3=reset, 4=done)
                for (i in settingsToggles.indices) {
                    if (settingsToggles[i].contains(x, y)) {
                        when (i) {
                            0 -> { joystickEnabled = !joystickEnabled; saveSettings() }
                            1 -> { tapToMoveEnabled = !tapToMoveEnabled; saveSettings() }
                            2 -> { hapticsEnabled = !hapticsEnabled; saveSettings() }
                            3 -> { resetHighScore() }
                            4 -> { closeSettings() }
                        }
                        return
                    }
                }
                // Check sliders (0=music, 1=sfx)
                for (i in settingsSliders.indices) {
                    if (settingsSliders[i].contains(x, y)) {
                        settingsDragIndex = i
                        updateSliderFromTouch(i, x)
                        return
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (settingsDragIndex >= 0) {
                    updateSliderFromTouch(settingsDragIndex, x)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                settingsDragIndex = -1
            }
        }
    }

    private fun updateSliderFromTouch(index: Int, x: Float) {
        val slider = settingsSliders[index]
        val relativeX = max(0f, min(1f, (x - slider.left) / slider.width()))
        if (index == 0) {
            musicVolume = relativeX
        } else if (index == 1) {
            sfxVolume = relativeX
        }
        saveSettings()
    }

    private fun handleGameOverTouch(action: Int, x: Float, y: Float) {
        if (action == MotionEvent.ACTION_DOWN) {
            if (gameOverPlayAgainBtn.contains(x, y)) {
                startNewRun()
            } else if (gameOverMainMenuBtn.contains(x, y)) {
                gotoMainMenu()
            }
        }
    }

    private fun openPause() {
        previousScreen = currentScreen
        currentScreen = ScreenState.PAUSE
        // Pause game logic here
    }

    private fun closePause() {
        currentScreen = previousScreen
    }

    private fun openSettings() {
        previousScreen = currentScreen
        currentScreen = ScreenState.SETTINGS
    }

    private fun closeSettings() {
        currentScreen = previousScreen
    }

    private fun gotoMainMenu() {
        currentScreen = ScreenState.MAIN_MENU
        player = null
        fishList.clear()
        hazardList.clear()
        particleList.clear()
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if ((event.source and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK &&
            event.action == MotionEvent.ACTION_MOVE) {
            val xAxis = event.getAxisValue(MotionEvent.AXIS_X)
            val yAxis = event.getAxisValue(MotionEvent.AXIS_Y)
            if (abs(xAxis) > 0.15f || abs(yAxis) > 0.15f) {
                gamepadConnected = true
                gamepadStickX = xAxis
                gamepadStickY = yAxis
                return true
            }
        }
        return false
    }

    fun onAudioFocusChange(hasFocus: Boolean) {
        // Handle audio ducking in game view
    }

    fun resume() {
        // Resume game loop if paused
    }

    fun pause() {
        if (currentScreen == ScreenState.GAMEPLAY) {
            openPause()
        }
    }

    fun onBackPressed() {
        when (currentScreen) {
            ScreenState.GAMEPLAY -> openPause()
            ScreenState.PAUSE -> closePause()
            ScreenState.SETTINGS -> closeSettings()
            ScreenState.GAME_OVER -> gotoMainMenu()
            ScreenState.MAIN_MENU -> (context as Activity).finish()
            else -> {}
        }
    }

    fun onConfigurationChanged() {
        updateSafeArea()
        updateHUDLayout()
    }

    private fun updateSafeArea() {
        val display = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        val cutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            display.getCutout()
        } else null
        
        val extraInsetX = screenWidth * 0.1f
        val extraInsetY = screenHeight * 0.1f
        
        if (cutout != null) {
            safeInsetLeft = cutout.safeInsetLeft.toFloat() + extraInsetX
            safeInsetTop = cutout.safeInsetTop.toFloat() + extraInsetY
            safeInsetRight = cutout.safeInsetRight.toFloat() + extraInsetX
            safeInsetBottom = cutout.safeInsetBottom.toFloat() + extraInsetY
        } else {
            safeInsetLeft = extraInsetX
            safeInsetTop = extraInsetY
            safeInsetRight = extraInsetX
            safeInsetBottom = extraInsetY
        }
    }

    private fun updateHUDLayout() {
        // HUD layout is calculated in drawHUD
    }
}

// ==================== Game Entities ====================

class Player(
    var x: Float, var y: Float,
    private val levelWidth: Float, private val levelHeight: Float
) {
    var tier = 1
    var speed = 300f
    var turnLerp = 0.15f
    var hungerDrainSec = 30f
    var hunger = 100f
    var hp = 3
    var rotation = 0f
    var targetRotation = 0f
    var invincibilityTimer = 0f
    var spriteSize = 32f

    private val tierData = arrayOf(
        // tier, size, speed, turnLerp, hungerDrain
        Pair(1, Triple(32f, 300f, 0.15f)),
        Pair(2, Triple(40f, 320f, 0.14f)),
        Pair(3, Triple(48f, 340f, 0.13f)),
        Pair(4, Triple(64f, 360f, 0.12f)),
        Pair(5, Triple(80f, 380f, 0.11f)),
        Pair(6, Triple(96f, 400f, 0.10f)),
        Pair(7, Triple(112f, 420f, 0.09f)),
        Pair(8, Triple(128f, 440f, 0.09f)),
        Pair(9, Triple(160f, 460f, 0.08f)),
        Pair(10, Triple(192f, 480f, 0.08f)),
        Pair(11, Triple(224f, 500f, 0.07f)),
        Pair(12, Triple(256f, 520f, 0.07f))
    )

    init {
        applyTier(1)
    }

    fun applyTier(newTier: Int) {
        tier = newTier.coerceIn(1, 12)
        val data = tierData[tier - 1].second
        spriteSize = data.first
        speed = data.second
        turnLerp = data.third
        hungerDrainSec = when (tier) {
            1, 2, 3 -> 30f
            4, 5 -> 28f
            6, 7 -> 26f
            8, 9 -> 24f
            10, 11 -> 22f
            12 -> 20f
            else -> 30f
        }
    }

    fun checkTierUp(gameScore: Int): Boolean {
        val newTier = when {
            gameScore >= 50000 -> 12
            gameScore >= 35000 -> 11
            gameScore >= 25000 -> 10
            gameScore >= 18000 -> 9
            gameScore >= 12000 -> 8
            gameScore >= 7500 -> 7
            gameScore >= 4500 -> 6
            gameScore >= 2500 -> 5
            gameScore >= 1200 -> 4
            gameScore >= 500 -> 3
            gameScore >= 150 -> 2
            else -> 1
        }
        if (newTier > tier) {
            applyTier(newTier)
            return true
        }
        return false
    }

    fun update(deltaTime: Float, moveVector: Pair<Float, Float>, levelW: Float, levelH: Float) {
        // Hunger drain
        hunger -= (100f / hungerDrainSec) * deltaTime
        if (hunger <= 0f) {
            hunger = 0f
            hp -= (deltaTime).roundToInt().coerceAtLeast(1)
        } else {
            hunger = min(100f, hunger)
        }

        // Invincibility
        if (invincibilityTimer > 0f) {
            invincibilityTimer -= deltaTime
        }

        // Movement
        val (inputX, inputY) = moveVector
        if (abs(inputX) > 0.01f || abs(inputY) > 0.01f) {
            targetRotation = atan2(inputY, inputX).toFloat()
            // Lerp rotation
            var diff = targetRotation - rotation
            val PI_F = PI.toFloat()
            while (diff > PI_F) diff -= 2f * PI_F
            while (diff < -PI_F) diff += 2f * PI_F
            rotation += diff * (1f - Math.pow(turnLerp.toDouble(), (deltaTime * 60f).toDouble())).toFloat()
            
            // Move forward
            x += (cos(rotation) * speed * deltaTime).toFloat()
            y += (sin(rotation) * speed * deltaTime).toFloat()
        }

        // Clamp to level bounds with margin
        val margin = spriteSize
        x = max(margin, min(x, levelW - margin))
        y = max(margin, min(y, levelH - margin))
    }

    fun eatPrey(preyTier: Int, baseScore: Int): Int {
        hunger = min(100f, hunger + 15f)
        return (baseScore * (tier.toFloat() / preyTier)).roundToInt()
    }

    fun takeDamage() {
        if (invincibilityTimer <= 0f) {
            hp--
            invincibilityTimer = 0.5f
        }
    }

    fun die() {
        hp = 0
    }

    fun getCollisionRadius(): Float = spriteSize * 0.4f

    fun draw(canvas: Canvas, paint: Paint, fishSprites: MutableMap<Int, Bitmap>) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotation * 180f / PI.toFloat() + 90f)
        
        val sprite = fishSprites[tier]
        if (sprite != null) {
            val scale = spriteSize / max(sprite.width, sprite.height).toFloat()
            val w = sprite.width * scale
            val h = sprite.height * scale
            val src = Rect(0, 0, sprite.width, sprite.height)
            val dst = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            
            // Invincibility flash
            if (invincibilityTimer > 0f && (invincibilityTimer * 10f).toInt() % 2 == 0) {
                paint.alpha = 128
            } else {
                paint.alpha = 255
            }
            canvas.drawBitmap(sprite, src, dst, paint)
            paint.alpha = 255
        }
        
        canvas.restore()
    }
}

abstract class Fish(
    var x: Float, var y: Float,
    val species: String, val variant: Int, val tier: Int,
    val behavior: String, val baseScore: Int,
    val speed: Float, val size: Float,
    protected val levelWidth: Float, protected val levelHeight: Float
) {
    var rotation = 0f
    var targetRotation = 0f
    var behaviorTimer = 0f
    var lifeTimer = 0f
    var shouldDespawn = false
    var state = 0 // For ambush/patrol behaviors
    var waypointX = 0f
    var waypointY = 0f

    abstract fun update(deltaTime: Float, player: Player, camX: Float, camY: Float, screenW: Int, screenH: Int)
    abstract fun draw(canvas: Canvas, paint: Paint, fishSprites: MutableMap<Int, Bitmap>, preySprites: MutableMap<String, Bitmap>)

    fun getCollisionRadius(): Float = size * 0.4f

    protected fun checkDespawn(camX: Float, camY: Float, screenW: Int, screenH: Int) {
        lifeTimer += 1f / 60f // approximate
        val distFromCam = max(abs(x - (camX + screenW / 2f)), abs(y - (camY + screenH / 2f)))
        if (lifeTimer > 20f || distFromCam > max(screenW, screenH) * 2f) {
            shouldDespawn = true
        }
    }

    protected fun wander(deltaTime: Float) {
        behaviorTimer -= deltaTime
        if (behaviorTimer <= 0f) {
            targetRotation = (Random.nextFloat() * 2f * PI).toFloat()
            behaviorTimer = 2f
        }
        moveForward(deltaTime)
    }

    protected fun flee(deltaTime: Float, player: Player) {
        val dx = x - player.x
        val dy = y - player.y
        val dist = sqrt(dx * dx + dy * dy)
        if (dist < 500f) {
            targetRotation = atan2(dy, dx).toFloat()
        } else {
            behaviorTimer -= deltaTime
            if (behaviorTimer <= 0f) {
                targetRotation = (Random.nextFloat() * 2f * PI).toFloat()
                behaviorTimer = 3f
            }
        }
        moveForward(deltaTime)
    }

    protected fun chase(deltaTime: Float, player: Player) {
        val dx = player.x - x
        val dy = player.y - y
        val dist = sqrt(dx * dx + dy * dy)
        if (dist < 800f) {
            targetRotation = atan2(dy, dx).toFloat()
        } else {
            behaviorTimer -= deltaTime
            if (behaviorTimer <= 0f) {
                targetRotation = (Random.nextFloat() * 2f * PI).toFloat()
                behaviorTimer = 2f
            }
        }
        moveForward(deltaTime)
    }

    protected fun ambush(deltaTime: Float, player: Player) {
        // Hide near kelp zones (simplified: stay near level edges)
        behaviorTimer -= deltaTime
        if (behaviorTimer <= 0f) {
            if (state == 0) {
                // Move to ambush position
                waypointX = if (Random.nextBoolean()) 200f else levelWidth - 200f
                waypointY = Random.nextFloat() * levelHeight
                state = 1
                behaviorTimer = 5f
            } else if (state == 1) {
                // Check if player is near
                val dx = player.x - x
                val dy = player.y - y
                val dist = sqrt(dx * dx + dy * dy)
                if (dist < 300f && player.tier < tier) {
                    // Lunge
                    targetRotation = atan2(dy, dx).toFloat()
                    state = 2
                    behaviorTimer = 1f
                } else {
                    // Return to patrol
                    state = 0
                    behaviorTimer = 3f
                }
            } else if (state == 2) {
                // Lunge attack
                state = 0
                behaviorTimer = 5f
            }
        }
        moveForward(deltaTime)
    }

    protected fun patrol(deltaTime: Float) {
        behaviorTimer -= deltaTime
        if (behaviorTimer <= 0f || (abs(x - waypointX) < 50f && abs(y - waypointY) < 50f)) {
            // New waypoint on level bounds
            val edge = Random.nextInt(4)
            when (edge) {
                0 -> { waypointX = Random.nextFloat() * levelWidth; waypointY = 200f }
                1 -> { waypointX = Random.nextFloat() * levelWidth; waypointY = levelHeight - 200f }
                2 -> { waypointX = 200f; waypointY = Random.nextFloat() * levelHeight }
                3 -> { waypointX = levelWidth - 200f; waypointY = Random.nextFloat() * levelHeight }
            }
            behaviorTimer = 8f
        }
        val dx = waypointX - x
        val dy = waypointY - y
        val dist = sqrt(dx * dx + dy * dy)
        if (dist > 10f) {
            targetRotation = atan2(dy, dx).toFloat()
        }
        moveForward(deltaTime)
    }

    private fun moveForward(deltaTime: Float) {
        // Lerp rotation
        var diff = targetRotation - rotation
        val PI_F = PI.toFloat()
        while (diff > PI_F) diff -= 2f * PI_F
        while (diff < -PI_F) diff += 2f * PI_F
        rotation += diff * 0.1f

        x += (cos(rotation) * speed * deltaTime).toFloat()
        y += (sin(rotation) * speed * deltaTime).toFloat()

        // Clamp to bounds
        val margin = size
        x = max(margin, min(x, levelWidth - margin))
        y = max(margin, min(y, levelHeight - margin))
    }
}

class Prey(
    x: Float, y: Float,
    species: String, variant: Int, tier: Int,
    behavior: String, baseScore: Int,
    speed: Float, size: Float,
    levelWidth: Float, levelHeight: Float
) : Fish(x, y, species, variant, tier, behavior, baseScore, speed, size, levelWidth, levelHeight) {

    override fun update(deltaTime: Float, player: Player, camX: Float, camY: Float, screenW: Int, screenH: Int) {
        when (behavior) {
            "wander" -> wander(deltaTime)
            "flee" -> flee(deltaTime, player)
            "chase" -> chase(deltaTime, player)
            "ambush" -> ambush(deltaTime, player)
            "patrol" -> patrol(deltaTime)
        }
        checkDespawn(camX, camY, screenW, screenH)
    }

    override fun draw(canvas: Canvas, paint: Paint, fishSprites: MutableMap<Int, Bitmap>, preySprites: MutableMap<String, Bitmap>) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotation * 180f / PI.toFloat() + 90f)
        
        val key = "${species}_$variant"
        val sprite = preySprites[key]
        if (sprite != null) {
            val scale = size / max(sprite.width, sprite.height).toFloat()
            val w = sprite.width * scale
            val h = sprite.height * scale
            val src = Rect(0, 0, sprite.width, sprite.height)
            val dst = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            canvas.drawBitmap(sprite, src, dst, paint)
        }
        
        canvas.restore()
    }
}

class Predator(
    x: Float, y: Float,
    species: String, variant: Int, tier: Int,
    behavior: String, baseScore: Int,
    speed: Float, size: Float,
    levelWidth: Float, levelHeight: Float
) : Fish(x, y, species, variant, tier, behavior, baseScore, speed, size, levelWidth, levelHeight) {

    override fun update(deltaTime: Float, player: Player, camX: Float, camY: Float, screenW: Int, screenH: Int) {
        when (behavior) {
            "wander" -> wander(deltaTime)
            "flee" -> flee(deltaTime, player)
            "chase" -> chase(deltaTime, player)
            "ambush" -> ambush(deltaTime, player)
            "patrol" -> patrol(deltaTime)
        }
        checkDespawn(camX, camY, screenW, screenH)
    }

    override fun draw(canvas: Canvas, paint: Paint, fishSprites: MutableMap<Int, Bitmap>, preySprites: MutableMap<String, Bitmap>) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotation * 180f / PI.toFloat() + 90f)
        
        val key = "${species}_$variant"
        val sprite = preySprites[key]
        if (sprite != null) {
            val scale = size / max(sprite.width, sprite.height).toFloat()
            val w = sprite.width * scale
            val h = sprite.height * scale
            val src = Rect(0, 0, sprite.width, sprite.height)
            val dst = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            canvas.drawBitmap(sprite, src, dst, paint)
        }
        
        canvas.restore()
    }
}

abstract class Hazard(
    var x: Float, var y: Float,
    val type: String,
    protected val levelWidth: Float, protected val levelHeight: Float
) {
    var timer = 0f
    var phase = 0 // 0=warning, 1=active, 2=retracting
    var shouldDespawn = false
    var rotation = 0f

    abstract fun update(deltaTime: Float, player: Player, camX: Float, camY: Float, screenW: Int, screenH: Int)
    abstract fun draw(canvas: Canvas, paint: Paint, hazardSprites: MutableMap<String, Bitmap>)
    abstract fun checkCollision(player: Player): Boolean
}

class HookHazard(
    x: Float, y: Float,
    levelWidth: Float, levelHeight: Float
) : Hazard(x, y, "hook", levelWidth, levelHeight) {
    private val hookWidth = 50f
    private val hookHeight: Float

    init {
        hookHeight = levelHeight
        phase = 0
        timer = 3f // Warning phase
    }

    override fun update(deltaTime: Float, player: Player, camX: Float, camY: Float, screenW: Int, screenH: Int) {
        timer -= deltaTime
        if (phase == 0 && timer <= 0f) {
            phase = 1 // Active - line drops
            timer = 1f
        } else if (phase == 1 && timer <= 0f) {
            phase = 2 // Retracting
            timer = 1f
        } else if (phase == 2 && timer <= 0f) {
            shouldDespawn = true
        }
    }

    override fun draw(canvas: Canvas, paint: Paint, hazardSprites: MutableMap<String, Bitmap>) {
        canvas.save()
        canvas.translate(x, y)
        
        if (phase == 0) {
            // Shadow warning
            val shadow = hazardSprites["hook_shadow"]
            if (shadow != null) {
                paint.alpha = 100
                canvas.drawBitmap(shadow, -shadow.width / 2f, 0f, paint)
                paint.alpha = 255
            }
        } else {
            // Hook line
            val hook = hazardSprites["hook"]
            if (hook != null) {
                val progress = if (phase == 1) 1f - timer else timer // 0 to 1
                val drawHeight = hookHeight * progress
                val src = Rect(0, 0, hook.width, (hook.height * progress).roundToInt())
                val dst = RectF(-hook.width / 2f, 0f, hook.width / 2f, drawHeight)
                canvas.drawBitmap(hook, src, dst, paint)
            }
        }
        
        canvas.restore()
    }

    override fun checkCollision(player: Player): Boolean {
        if (phase != 1) return false
        val playerRadius = player.getCollisionRadius()
        val distX = abs(player.x - x)
        val distY = abs(player.y - y)
        return distX < hookWidth / 2f + playerRadius && distY < hookHeight && player.y > y
    }
}

class JellyfishHazard(
    x: Float, y: Float,
    levelWidth: Float, levelHeight: Float
) : Hazard(x, y, "jellyfish", levelWidth, levelHeight) {
    private val driftOffset = (Random.nextFloat() * 2f * PI).toFloat()
    private val driftSpeed = 30f + Random.nextFloat() * 20f
    private val size = 128f
    private var velocityX = 0f
    private var velocityY = 50f + Random.nextFloat() * 30f
    private var knockbackTimer = 0f

    override fun update(deltaTime: Float, player: Player, camX: Float, camY: Float, screenW: Int, screenH: Int) {
        timer += deltaTime
        // Sinusoidal drift
        velocityX = (sin(timer + driftOffset) * driftSpeed).toFloat()
        x += velocityX * deltaTime
        y += velocityY * deltaTime

        // Knockback decay
        if (knockbackTimer > 0f) {
            knockbackTimer -= deltaTime
        }

        // Despawn if off screen
        if (y > levelHeight + 200f || y < -200f || x < -200f || x > levelWidth + 200f) {
            shouldDespawn = true
        }
    }

    override fun draw(canvas: Canvas, paint: Paint, hazardSprites: MutableMap<String, Bitmap>) {
        canvas.save()
        canvas.translate(x, y)
        
        val jelly = hazardSprites["jellyfish"]
        if (jelly != null) {
            val scale = size / max(jelly.width, jelly.height).toFloat()
            val w = jelly.width * scale
            val h = jelly.height * scale
            val src = Rect(0, 0, jelly.width, jelly.height)
            val dst = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            canvas.drawBitmap(jelly, src, dst, paint)
        }
        
        canvas.restore()
    }

    override fun checkCollision(player: Player): Boolean {
        val playerRadius = player.getCollisionRadius()
        val dx = player.x - x
        val dy = player.y - y
        val dist = sqrt(dx * dx + dy * dy)
        return dist < size * 0.5f + playerRadius
    }

    fun applyKnockback(player: Player) {
        val dx = player.x - x
        val dy = player.y - y
        val dist = sqrt(dx * dx + dy * dy)
        if (dist > 0f) {
            player.x += (dx / dist) * 400f
            player.y += (dy / dist) * 400f
        }
        knockbackTimer = 0.3f
    }
}

class Spawner {
    private var spawnTimer = 0f
    private var nextSpawnTime = 0f
    private val speciesData = listOf(
        // name, tierMin, tierMax, behavior, baseScore, speed, sizeVariants
        Triple("minnow", Triple(1, 3, "wander"), Triple(10, 80f, listOf(32f, 40f, 48f))),
        Triple("perch", Triple(2, 5, "flee"), Triple(25, 100f, listOf(48f, 64f, 80f))),
        Triple("bass", Triple(4, 7, "chase"), Triple(50, 120f, listOf(64f, 80f, 96f))),
        Triple("pike", Triple(6, 9, "ambush"), Triple(100, 90f, listOf(96f, 112f, 128f))),
        Triple("shark", Triple(8, 11, "patrol"), Triple(200, 150f, listOf(128f, 160f, 192f)))
    )

    init {
        nextSpawnTime = 0.8f + Random.nextFloat() * 0.7f
    }

    fun update(deltaTime: Float, player: Player, fishList: MutableList<Fish>, hazardList: MutableList<Hazard>, gameView: GameView) {
        spawnTimer += deltaTime
        if (spawnTimer >= nextSpawnTime && fishList.size < 30) {
            spawnFish(player, fishList, gameView)
            spawnTimer = 0f
            nextSpawnTime = 0.8f + Random.nextFloat() * 0.7f
        }

        // Hazard spawning (occasionally)
        if (Random.nextFloat() < 0.001f * deltaTime * 60f && hazardList.size < 5) {
            spawnHazard(player, hazardList, gameView)
        }
    }

    private fun spawnFish(player: Player, fishList: MutableList<Fish>, gameView: GameView) {
        // Weighted selection based on player tier
        val weights = mutableListOf<Float>()
        for (data in speciesData) {
            val (_, tierRange, _) = data
            val (tierMin, tierMax, _) = tierRange
            var weight = 0f
            if (player.tier >= tierMin && player.tier <= tierMax) {
                weight = 1f
            } else if (player.tier < tierMin) {
                weight = 0.1f * (1f / (tierMin - player.tier + 1))
            } else {
                weight = 0.05f
            }
            weights.add(weight)
        }

        // Normalize and pick
        val totalWeight = weights.sum()
        var r = Random.nextFloat() * totalWeight
        var selectedIndex = 0
        for (i in weights.indices) {
            r -= weights[i]
            if (r <= 0f) {
                selectedIndex = i
                break
            }
        }

        val data = speciesData[selectedIndex]
        val (name, tierRange, scoreSpeedSizes) = data
        val (tierMin, tierMax, behavior) = tierRange
        val (baseScore, speed, sizeVariants) = scoreSpeedSizes

        // Pick variant based on player tier
        var variant = 0
        for (i in sizeVariants.indices) {
            val sizeTier = tierMin + i
            if (player.tier >= sizeTier) variant = i
        }
        variant = variant.coerceAtMost(sizeVariants.size - 1)
        val size = sizeVariants[variant]
        val fishTier = tierMin + variant

        // Spawn at random edge ±45°
        val edge = Random.nextInt(4)
        var spawnX: Float
        var spawnY: Float
        val margin = 200f
        when (edge) {
            0 -> { spawnX = Random.nextFloat() * gameView.levelWidth; spawnY = -margin } // Top
            1 -> { spawnX = Random.nextFloat() * gameView.levelWidth; spawnY = gameView.levelHeight + margin } // Bottom
            2 -> { spawnX = -margin; spawnY = Random.nextFloat() * gameView.levelHeight } // Left
            3 -> { spawnX = gameView.levelWidth + margin; spawnY = Random.nextFloat() * gameView.levelHeight } // Right
            else -> { spawnX = gameView.levelWidth / 2f; spawnY = gameView.levelHeight / 2f }
        }

        val fish: Fish = if (name == "bass" || name == "pike" || name == "shark") {
            Predator(spawnX, spawnY, name, variant, fishTier, behavior, baseScore, speed, size, gameView.levelWidth, gameView.levelHeight)
        } else {
            Prey(spawnX, spawnY, name, variant, fishTier, behavior, baseScore, speed, size, gameView.levelWidth, gameView.levelHeight)
        }
        fishList.add(fish)
    }

    private fun spawnHazard(player: Player, hazardList: MutableList<Hazard>, gameView: GameView) {
        val hazardType = if (Random.nextBoolean()) "hook" else "jellyfish"
        if (hazardType == "hook") {
            val spawnX = Random.nextFloat() * gameView.levelWidth
            val hazard = HookHazard(spawnX, 0f, gameView.levelWidth, gameView.levelHeight)
            hazardList.add(hazard)
        } else {
            val spawnX = Random.nextFloat() * gameView.levelWidth
            val spawnY = if (Random.nextBoolean()) -200f else gameView.levelHeight + 200f
            val hazard = JellyfishHazard(spawnX, spawnY, gameView.levelWidth, gameView.levelHeight)
            hazardList.add(hazard)
        }
    }
}

class Particle(
    var x: Float, var y: Float,
    var vx: Float, var vy: Float,
    val color: Int, val life: Float, val size: Float
) {
    var currentLife = life

    fun update(deltaTime: Float) {
        x += vx * deltaTime
        y += vy * deltaTime
        vx *= 0.98f
        vy *= 0.98f
        currentLife -= deltaTime
    }

    fun draw(canvas: Canvas, paint: Paint) {
        val alpha = (255f * (currentLife / life)).toInt()
        paint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x, y, size * (currentLife / life), paint)
    }
}