package com.beehive.fishgrowth

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.canvas.Canvas
import androidx.compose.foundation.canvas.drawCircle
import androidx.compose.foundation.canvas.drawImage
import androidx.compose.foundation.canvas.drawRect
import androidx.compose.foundation.canvas.drawRoundRect
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.spacedBy
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DerivedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Rect
import androidx.compose.ui.graphics.vertex.VertexMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawContext
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.setContent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.px
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Random
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GameScreen() }
    }
    
    override fun onPause() {
        super.onPause()
        GameEngine.instance?.pause()
    }
    
    override fun onResume() {
        super.onResume()
        GameEngine.instance?.resume()
    }
    
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK) {
            GameEngine.instance?.onGamepadMotion(event)
            return true
        }
        return super.onGenericMotionEvent(event)
    }
}

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2) = Vec2(x - other.x, y - other.y)
    operator fun times(scalar: Float) = Vec2(x * scalar, y * scalar)
    operator fun div(scalar: Float) = Vec2(x / scalar, y / scalar)
    fun length(): Float = sqrt(x * x + y * y)
    fun normalized(): Vec2 { val l = length(); return if (l > 0) this / l else Vec2(0f, 0f) }
    fun angle(): Float = atan2(y, x)
    fun lerp(target: Vec2, t: Float): Vec2 = this + (target - this) * t
    fun distanceTo(other: Vec2): Float = (this - other).length()
    fun clamp(maxLen: Float): Vec2 { val l = length(); return if (l > maxLen) normalized() * maxLen else this }
}

enum class GameMode { MENU, PLAYING, PAUSED, SETTINGS, GAME_OVER }
enum class JoystickMode { VIRTUAL, TAP_TO_MOVE }
enum class FishSpecies { MINNOW, PERCH, BASS, PIKE, SHARK }
enum class FishBehavior { WANDER, FLEE, CHASE, AMBUSH, PATROL }
enum class HazardType { HOOK, JELLYFISH }

data class TierData(
    val tier: Int,
    val size: Float,
    val speed: Float,
    val turnRate: Float,
    val color: Color
)

data class SpeciesData(
    val species: FishSpecies,
    val minTier: Int,
    val maxTier: Int,
    val behavior: FishBehavior,
    val baseScore: Int,
    val baseSize: Float,
    val color: Color
)

data class Entity(
    val id: Int,
    var position: Vec2,
    var velocity: Vec2,
    var rotation: Float,
    val tier: Int,
    val species: FishSpecies?,
    val isPlayer: Boolean,
    val isHazard: Boolean,
    val hazardType: HazardType?,
    var health: Int,
    var maxHealth: Int,
    var alive: Boolean = true,
    var despawnTimer: Float = 0f,
    var state: String = "idle",
    var targetPosition: Vec2? = null,
    var warningTimer: Float = 0f,
    var invincibilityTimer: Float = 0f,
    var knockbackVelocity: Vec2 = Vec2(0f, 0f),
    var patrolPoints: List<Vec2> = emptyList(),
    var patrolIndex: Int = 0
)

class GameEngine private constructor(private val context: Context) {
    companion object {
        @Volatile private var INSTANCE: GameEngine? = null
        fun getInstance(context: Context): GameEngine {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: GameEngine(context).also { INSTANCE = it }
            }
        }
        val instance: GameEngine? get() = INSTANCE
    }
    
    val random = Random()
    val prefs: SharedPreferences = context.getSharedPreferences("fish_growth_game", Context.MODE_PRIVATE)
    val vibrator: Vibrator? = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?
    
    // Screen dimensions
    var screenWidth: Float = 0f
    var screenHeight: Float = 0f
    var safeLeft: Float = 0f
    var safeTop: Float = 0f
    var safeRight: Float = 0f
    var safeBottom: Float = 0f
    
    // World bounds (4x screen)
    val worldWidth: Float = 11200f
    val worldHeight: Float = 7008f
    
    // Camera
    var cameraPosition: Vec2 = Vec2(0f, 0f)
    val cameraSmoothing: Float = 0.08f
    
    // Game state
    var mode: GameMode = GameMode.MENU
    var score: Int = 0
    var tier: Int = 1
    var highScore: Int = 0
    var highScoreTier: Int = 1
    var hunger: Float = 100f
    var health: Int = 3
    var maxHealth: Int = 3
    var fishEaten: Int = 0
    var survivalTime: Float = 0f
    var gamepadConnected: Boolean = false
    var joystickMode: JoystickMode = JoystickMode.VIRTUAL
    var hapticsEnabled: Boolean = true
    var musicVolume: Float = 0.8f
    var sfxVolume: Float = 1.0f
    var tapToMoveTarget: Vec2? = null
    var tapIndicatorTimer: Float = 0f
    
    // Entities
    var entities: MutableList<Entity> = mutableStateListOf()
    var playerEntity: Entity? = null
    var nextEntityId: Int = 1
    
    // Spawning
    var spawnTimer: Float = 0f
    var nextSpawnTime: Float = 1f
    val maxActiveEntities: Int = 30
    
    // Virtual Joystick
    var joystickActive: Boolean = false
    var joystickBasePos: Vec2 = Vec2(0f, 0f)
    var joystickStickPos: Vec2 = Vec2(0f, 0f)
    var joystickVector: Vec2 = Vec2(0f, 0f)
    val joystickRadius: Float = 120f // dp, will be converted
    val joystickDeadZone: Float = 0.15f
    var joystickFadeAlpha: Float = 0f
    var joystickVisible: Boolean = false
    
    // Pause/Menu
    var pauseButtonRect: Rect = Rect(0f, 0f, 96f, 96f)
    var settingsButtonRect: Rect = Rect(0f, 0f, 96f, 96f)
    
    // Parallax layers
    val parallaxOffsets = FloatArray(3) { 0f }
    val parallaxSpeeds = floatArrayOf(0.1f, 0.3f, 0.6f)
    
    // Tier data (12 tiers)
    val tierData = listOf(
        TierData(1, 32f, 180f, 6.0f, Color(0xFF4ECDC4)),
        TierData(2, 40f, 200f, 5.8f, Color(0xFF4ECDC4)),
        TierData(3, 48f, 220f, 5.6f, Color(0xFF4ECDC4)),
        TierData(4, 64f, 240f, 5.4f, Color(0xFF4ECDC4)),
        TierData(5, 80f, 260f, 5.0f, Color(0xFF4ECDC4)),
        TierData(6, 96f, 280f, 4.6f, Color(0xFFFFD166)),
        TierData(7, 112f, 300f, 4.2f, Color(0xFFFFD166)),
        TierData(8, 128f, 320f, 3.8f, Color(0xFFFFD166)),
        TierData(9, 160f, 350f, 3.5f, Color(0xFFFFD166)),
        TierData(10, 192f, 380f, 3.3f, Color(0xFFFFD166)),
        TierData(11, 224f, 400f, 3.2f, Color(0xFFFF6B6B)),
        TierData(12, 256f, 420f, 3.2f, Color(0xFFFF6B6B))
    )
    
    // Species data
    val speciesData = listOf(
        SpeciesData(FishSpecies.MINNOW, 1, 3, FishBehavior.WANDER, 10, 24f, Color(0xFF74B9FF)),
        SpeciesData(FishSpecies.PERCH, 2, 5, FishBehavior.FLEE, 25, 32f, Color(0xFF55EFC4)),
        SpeciesData(FishSpecies.BASS, 4, 7, FishBehavior.CHASE, 50, 48f, Color(0xFF00B894)),
        SpeciesData(FishSpecies.PIKE, 6, 9, FishBehavior.AMBUSH, 100, 64f, Color(0xFFE17055)),
        SpeciesData(FishSpecies.SHARK, 8, 11, FishBehavior.PATROL, 200, 96f, Color(0xFF636E72))
    )
    
    init {
        loadSettings()
        loadHighScore()
    }
    
    fun loadSettings() {
        joystickMode = if (prefs.getString("joystick_mode", "virtual") == "tap") JoystickMode.TAP_TO_MOVE else JoystickMode.VIRTUAL
        hapticsEnabled = prefs.getBoolean("haptics", true)
        musicVolume = prefs.getFloat("music_vol", 0.8f)
        sfxVolume = prefs.getFloat("sfx_vol", 1.0f)
    }
    
    fun saveSettings() {
        prefs.edit()
            .putString("joystick_mode", if (joystickMode == JoystickMode.TAP_TO_MOVE) "tap" else "virtual")
            .putBoolean("haptics", hapticsEnabled)
            .putFloat("music_vol", musicVolume)
            .putFloat("sfx_vol", sfxVolume)
            .apply()
    }
    
    fun loadHighScore() {
        highScore = prefs.getInt("high_score", 0)
        highScoreTier = prefs.getInt("high_score_tier", 1)
    }
    
    fun saveHighScore() {
        if (score > highScore) {
            highScore = score
            highScoreTier = tier
            prefs.edit()
                .putInt("high_score", highScore)
                .putInt("high_score_tier", highScoreTier)
                .apply()
        }
    }
    
    fun resetHighScore() {
        highScore = 0
        highScoreTier = 1
        prefs.edit()
            .putInt("high_score", 0)
            .putInt("high_score_tier", 1)
            .apply()
    }
    
    fun startNewGame() {
        mode = GameMode.PLAYING
        score = 0
        tier = 1
        hunger = 100f
        health = 3
        maxHealth = 3
        fishEaten = 0
        survivalTime = 0f
        entities.clear()
        nextEntityId = 1
        spawnTimer = 0f
        nextSpawnTime = 0.8f + random.nextFloat() * 0.7f
        parallaxOffsets.fill(0f)
        
        // Create player at center of world
        val startPos = Vec2(worldWidth / 2f, worldHeight / 2f)
        playerEntity = createPlayer(startPos)
        entities.add(playerEntity!!)
        cameraPosition = startPos
    }
    
    fun createPlayer(position: Vec2): Entity {
        val td = tierData[tier - 1]
        return Entity(
            id = nextEntityId++,
            position = position,
            velocity = Vec2(0f, 0f),
            rotation = 0f,
            tier = tier,
            species = null,
            isPlayer = true,
            isHazard = false,
            hazardType = null,
            health = health,
            maxHealth = maxHealth
        )
    }
    
    fun pause() {
        if (mode == GameMode.PLAYING) {
            mode = GameMode.PAUSED
        }
    }
    
    fun resume() {
        if (mode == GameMode.PAUSED) {
            mode = GameMode.PLAYING
        }
    }
    
    fun restart() {
        startNewGame()
    }
    
    fun goToMenu() {
        mode = GameMode.MENU
        saveHighScore()
        entities.clear()
    }
    
    fun openSettings() {
        if (mode == GameMode.PLAYING || mode == GameMode.PAUSED) {
            mode = GameMode.SETTINGS
        } else if (mode == GameMode.MENU) {
            mode = GameMode.SETTINGS
        }
    }
    
    fun closeSettings() {
        saveSettings()
        if (entities.isNotEmpty() && playerEntity != null) {
            mode = if (health <= 0) GameMode.GAME_OVER else GameMode.PLAYING
        } else {
            mode = GameMode.MENU
        }
    }
    
    fun onGamepadMotion(event: MotionEvent) {
        val leftX = event.getAxisValue(MotionEvent.AXIS_X)
        val leftY = event.getAxisValue(MotionEvent.AXIS_Y)
        val deadZone = 0.15f
        if (abs(leftX) > deadZone || abs(leftY) > deadZone) {
            joystickVector = Vec2(leftX, -leftY).clamp(1f)
            gamepadConnected = true
            joystickVisible = false
        } else {
            joystickVector = Vec2(0f, 0f)
        }
    }
    
    fun getMoveVector(): Vec2 {
        if (gamepadConnected) {
            return joystickVector
        }
        if (joystickMode == JoystickMode.TAP_TO_MOVE) {
            tapToMoveTarget?.let { target ->
                val player = playerEntity ?: return Vec2(0f, 0f)
                val dir = (target - player.position).normalized()
                if (player.position.distanceTo(target) < 50f) {
                    tapToMoveTarget = null
                }
                return dir
            }
            return Vec2(0f, 0f)
        }
        return if (joystickActive) joystickVector else Vec2(0f, 0f)
    }
    
    fun vibrate(pattern: VibrationPattern) {
        if (!hapticsEnabled || vibrator == null) return
        try {
            when (pattern) {
                VibrationPattern.EAT_TIERUP -> vibrator?.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))
                VibrationPattern.DEATH -> vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 30, 10, 30), -1))
            }
        } catch (e: Exception) {
            // Ignore vibration errors
        }
    }
    
    enum class VibrationPattern { EAT_TIERUP, DEATH }
    
    fun updateScreenDimensions(width: Float, height: Float, safeArea: Rect) {
        screenWidth = width
        screenHeight = height
        safeLeft = safeArea.left
        safeTop = safeArea.top
        safeRight = width - safeArea.right
        safeBottom = height - safeArea.bottom
        joystickRadius = 120f * (width / 2800f) // Scale from design dp
        
        // Pause button top-right
        val btnSize = 96f * (width / 2800f)
        pauseButtonRect = Rect(safeRight - btnSize - 16f, safeTop + 16f, safeRight - 16f, safeTop + 16f + btnSize)
    }
    
    fun update(deltaTime: Float) {
        if (mode != GameMode.PLAYING) return
        
        survivalTime += deltaTime
        
        // Update hunger
        hunger -= deltaTime * (100f / 30f)
        if (hunger < 0f) hunger = 0f
        if (hunger <= 0f) {
            health = max(0, health - (deltaTime * 1).toInt())
            if (health <= 0) {
                gameOver()
                return
            }
        }
        
        // Update player
        updatePlayer(deltaTime)
        
        // Update camera
        updateCamera(deltaTime)
        
        // Update entities
        updateEntities(deltaTime)
        
        // Spawn new entities
        spawnTimer += deltaTime
        if (spawnTimer >= nextSpawnTime && entities.count { !it.isPlayer && !it.isHazard } < maxActiveEntities) {
            spawnEntity()
            spawnTimer = 0f
            nextSpawnTime = 0.8f + random.nextFloat() * 0.7f
        }
        
        // Check tier up
        checkTierUp()
        
        // Update parallax
        updateParallax(deltaTime)
        
        // Update invincibility
        playerEntity?.let { it.invincibilityTimer = max(0f, it.invincibilityTimer - deltaTime) }
        
        // Update tap indicator
        if (tapIndicatorTimer > 0f) tapIndicatorTimer -= deltaTime
    }
    
    fun updatePlayer(deltaTime: Float) {
        val player = playerEntity ?: return
        val moveVec = getMoveVector()
        
        if (moveVec.length() > 0.01f) {
            val targetAngle = moveVec.angle()
            val turnRate = tierData[tier - 1].turnRate
            val angleDiff = normalizeAngle(targetAngle - player.rotation)
            val maxTurn = turnRate * deltaTime
            player.rotation += max(-maxTurn, min(maxTurn, angleDiff))
            
            val speed = tierData[tier - 1].speed
            player.velocity = Vec2(cos(player.rotation), sin(player.rotation)) * speed
        } else {
            player.velocity = Vec2(0f, 0f)
        }
        
        // Apply knockback
        if (player.knockbackVelocity.length() > 0f) {
            player.velocity += player.knockbackVelocity
            player.knockbackVelocity *= 0.9f
            if (player.knockbackVelocity.length() < 10f) player.knockbackVelocity = Vec2(0f, 0f)
        }
        
        // Move player
        player.position += player.velocity * deltaTime
        
        // Clamp to world bounds with margin
        val margin = tierData[tier - 1].size
        player.position = Vec2(
            max(margin, min(worldWidth - margin, player.position.x)),
            max(margin, min(worldHeight - margin, player.position.y))
        )
    }
    
    fun normalizeAngle(angle: Float): Float {
        var a = angle
        while (a > 3.14159f) a -= 6.28318f
        while (a < -3.14159f) a += 6.28318f
        return a
    }
    
    fun updateCamera(deltaTime: Float) {
        val player = playerEntity ?: return
        val targetPos = player.position
        cameraPosition = cameraPosition.lerp(targetPos, cameraSmoothing)
        
        // Clamp camera to world bounds (half screen)
        val halfW = screenWidth / 2f
        val halfH = screenHeight / 2f
        cameraPosition = Vec2(
            max(halfW, min(worldWidth - halfW, cameraPosition.x)),
            max(halfH, min(worldHeight - halfH, cameraPosition.y))
        )
    }
    
    fun updateParallax(deltaTime: Float) {
        val player = playerEntity ?: return
        for (i in 0..2) {
            parallaxOffsets[i] += player.velocity.x * parallaxSpeeds[i] * deltaTime * 0.01f
        }
    }
    
    fun updateEntities(deltaTime: Float) {
        val player = playerEntity
        val toRemove = mutableListOf<Entity>()
        
        for (entity in entities) {
            if (!entity.alive) {
                toRemove.add(entity)
                continue
            }
            
            if (entity.isPlayer) continue
            
            // Update despawn timer
            entity.despawnTimer += deltaTime
            if (entity.despawnTimer > 20f) {
                entity.alive = false
                continue
            }
            
            // Check distance from player (despawn if 2 screen widths away)
            val maxDist = screenWidth * 2f
            if (player != null && entity.position.distanceTo(player.position) > maxDist) {
                entity.alive = false
                continue
            }
            
            // Update AI
            updateEntityAI(entity, deltaTime, player)
            
            // Apply velocity
            entity.position += entity.velocity * deltaTime
            
            // Update invincibility
            if (entity.invincibilityTimer > 0f) entity.invincibilityTimer -= deltaTime
            
            // Apply knockback
            if (entity.knockbackVelocity.length() > 0f) {
                entity.velocity += entity.knockbackVelocity
                entity.knockbackVelocity *= 0.9f
                if (entity.knockbackVelocity.length() < 10f) entity.knockbackVelocity = Vec2(0f, 0f)
            }
            
            // Update hazard specific
            if (entity.isHazard) {
                updateHazard(entity, deltaTime)
            }
        }
        
        entities.removeAll(toRemove)
    }
    
    fun updateEntityAI(entity: Entity, deltaTime: Float, player: Entity?) {
        val speciesInfo = entity.species?.let { s -> speciesData.find { it.species == s } }
        if (speciesInfo == null) return
        
        when (speciesInfo.behavior) {
            FishBehavior.WANDER -> updateWanderAI(entity, deltaTime)
            FishBehavior.FLEE -> updateFleeAI(entity, deltaTime, player)
            FishBehavior.CHASE -> updateChaseAI(entity, deltaTime, player)
            FishBehavior.AMBUSH -> updateAmbushAI(entity, deltaTime, player)
            FishBehavior.PATROL -> updatePatrolAI(entity, deltaTime)
        }
    }
    
    fun updateWanderAI(entity: Entity, deltaTime: Float) {
        if (entity.targetPosition == null || entity.position.distanceTo(entity.targetPosition!!) < 50f || random.nextFloat() < 0.01f) {
            val angle = random.nextFloat() * 6.28318f
            val dist = 200f + random.nextFloat() * 300f
            entity.targetPosition = entity.position + Vec2(cos(angle), sin(angle)) * dist
        }
        moveTowardsTarget(entity, deltaTime, 1f)
    }
    
    fun updateFleeAI(entity: Entity, deltaTime: Float, player: Entity?) {
        player?.let { p ->
            val dist = entity.position.distanceTo(p.position)
            if (dist < 300f) {
                val fleeDir = (entity.position - p.position).normalized()
                entity.targetPosition = entity.position + fleeDir * 400f
            } else if (entity.targetPosition == null || entity.position.distanceTo(entity.targetPosition!!) < 50f) {
                val angle = random.nextFloat() * 6.28318f
                val dist2 = 200f + random.nextFloat() * 300f
                entity.targetPosition = entity.position + Vec2(cos(angle), sin(angle)) * dist2
            }
        }
        moveTowardsTarget(entity, deltaTime, 1.2f)
    }
    
    fun updateChaseAI(entity: Entity, deltaTime: Float, player: Entity?) {
        player?.let { p ->
            val playerTd = tierData[p.tier - 1]
            val entityTd = tierData[entity.tier - 1]
            if (entity.tier < p.tier) {
                entity.targetPosition = p.position
                moveTowardsTarget(entity, deltaTime, 1.5f)
            } else {
                // Wander if not smaller
                if (entity.targetPosition == null || entity.position.distanceTo(entity.targetPosition!!) < 50f) {
                    val angle = random.nextFloat() * 6.28318f
                    val dist = 200f + random.nextFloat() * 300f
                    entity.targetPosition = entity.position + Vec2(cos(angle), sin(angle)) * dist
                }
                moveTowardsTarget(entity, deltaTime, 1f)
            }
        }
    }
    
    fun updateAmbushAI(entity: Entity, deltaTime: Float, player: Entity?) {
        when (entity.state) {
            "idle" -> {
                player?.let { p ->
                    val dist = entity.position.distanceTo(p.position)
                    if (dist < 400f && entity.tier < p.tier) {
                        entity.state = "charging"
                        entity.targetPosition = p.position
                    } else if (entity.targetPosition == null || entity.position.distanceTo(entity.targetPosition!!) < 50f) {
                        val angle = random.nextFloat() * 6.28318f
                        val dist2 = 200f + random.nextFloat() * 300f
                        entity.targetPosition = entity.position + Vec2(cos(angle), sin(angle)) * dist2
                    }
                }
                moveTowardsTarget(entity, deltaTime, 1f)
            }
            "charging" -> {
                player?.let { p ->
                    entity.targetPosition = p.position
                    moveTowardsTarget(entity, deltaTime, 2.5f)
                    if (entity.position.distanceTo(p.position) < 50f) {
                        entity.state = "idle"
                    }
                }
            }
        }
    }
    
    fun updatePatrolAI(entity: Entity, deltaTime: Float) {
        if (entity.patrolPoints.isEmpty()) {
            // Generate patrol points
            val points = mutableListOf<Vec2>()
            for (i in 0..3) {
                points.add(Vec2(
                    random.nextFloat() * worldWidth,
                    random.nextFloat() * worldHeight
                ))
            }
            entity.patrolPoints = points
            entity.patrolIndex = 0
        }
        
        val target = entity.patrolPoints[entity.patrolIndex]
        if (entity.position.distanceTo(target) < 50f) {
            entity.patrolIndex = (entity.patrolIndex + 1) % entity.patrolPoints.size
        }
        entity.targetPosition = entity.patrolPoints[entity.patrolIndex]
        moveTowardsTarget(entity, deltaTime, 1f)
    }
    
    fun moveTowardsTarget(entity: Entity, deltaTime: Float, speedMult: Float) {
        entity.targetPosition?.let { target ->
            val dir = (target - entity.position).normalized()
            val targetAngle = dir.angle()
            val turnRate = tierData[entity.tier - 1].turnRate
            val angleDiff = normalizeAngle(targetAngle - entity.rotation)
            val maxTurn = turnRate * deltaTime
            entity.rotation += max(-maxTurn, min(maxTurn, angleDiff))
            
            val speed = tierData[entity.tier - 1].speed * speedMult
            entity.velocity = Vec2(cos(entity.rotation), sin(entity.rotation)) * speed
        }
    }
    
    fun updateHazard(entity: Entity, deltaTime: Float) {
        when (entity.hazardType) {
            HazardType.HOOK -> {
                if (entity.warningTimer > 0f) {
                    entity.warningTimer -= deltaTime
                    if (entity.warningTimer <= 0f) {
                        // Hook drops
                        entity.state = "dropping"
                    }
                } else if (entity.state == "dropping") {
                    entity.despawnTimer += deltaTime
                    if (entity.despawnTimer > 2f) entity.alive = false
                }
            }
            HazardType.JELLYFISH -> {
                // Slow drift
                entity.velocity *= 0.98f
                if (entity.velocity.length() < 5f) {
                    val angle = random.nextFloat() * 6.28318f
                    entity.velocity = Vec2(cos(angle), sin(angle)) * 20f
                }
            }
        }
    }
    
    fun spawnEntity() {
        // Weighted by player tier
        val validSpecies = speciesData.filter { tier >= it.minTier && tier <= it.maxTier }
        if (validSpecies.isEmpty()) return
        
        val weights = validSpecies.map { (tier - it.minTier + 1).toFloat() }
        val totalWeight = weights.sum()
        var r = random.nextFloat() * totalWeight
        var selectedSpecies = validSpecies[0]
        for (i in validSpecies.indices) {
            r -= weights[i]
            if (r <= 0f) {
                selectedSpecies = validSpecies[i]
                break
            }
        }
        
        // Spawn at random edge ±45°
        val edge = random.nextInt(4)
        val margin = 100f
        var spawnPos: Vec2
        var spawnAngle: Float
        
        when (edge) {
            0 -> { // Left
                spawnPos = Vec2(-margin, random.nextFloat() * worldHeight)
                spawnAngle = (random.nextFloat() - 0.5f) * 1.57f // ±45°
            }
            1 -> { // Right
                spawnPos = Vec2(worldWidth + margin, random.nextFloat() * worldHeight)
                spawnAngle = 3.14159f + (random.nextFloat() - 0.5f) * 1.57f
            }
            2 -> { // Top
                spawnPos = Vec2(random.nextFloat() * worldWidth, -margin)
                spawnAngle = 1.57f + (random.nextFloat() - 0.5f) * 1.57f
            }
            else -> { // Bottom
                spawnPos = Vec2(random.nextFloat() * worldWidth, worldHeight + margin)
                spawnAngle = -1.57f + (random.nextFloat() - 0.5f) * 1.57f
            }
        }
        
        val sizeVariant = random.nextInt(3)
        val size = selectedSpecies.baseSize * (1f + sizeVariant * 0.3f)
        val entityTier = max(1, min(12, selectedSpecies.minTier + random.nextInt(selectedSpecies.maxTier - selectedSpecies.minTier + 1)))
        
        val entity = Entity(
            id = nextEntityId++,
            position = spawnPos,
            velocity = Vec2(cos(spawnAngle), sin(spawnAngle)) * tierData[entityTier - 1].speed,
            rotation = spawnAngle,
            tier = entityTier,
            species = selectedSpecies.species,
            isPlayer = false,
            isHazard = false,
            hazardType = null,
            health = 1,
            maxHealth = 1
        )
        entities.add(entity)
        
        // Occasionally spawn hazard
        if (random.nextFloat() < 0.05f) {
            spawnHazard()
        }
    }
    
    fun spawnHazard() {
        val hazardType = if (random.nextBoolean()) HazardType.HOOK else HazardType.JELLYFISH
        val edge = random.nextInt(4)
        val margin = 100f
        var spawnPos: Vec2
        
        when (edge) {
            0 -> spawnPos = Vec2(-margin, random.nextFloat() * worldHeight)
            1 -> spawnPos = Vec2(worldWidth + margin, random.nextFloat() * worldHeight)
            2 -> spawnPos = Vec2(random.nextFloat() * worldWidth, -margin)
            else -> spawnPos = Vec2(random.nextFloat() * worldWidth, worldHeight + margin)
        }
        
        if (hazardType == HazardType.HOOK) {
            // Hook spawns above player
            playerEntity?.let { p ->
                spawnPos = Vec2(p.position.x + (random.nextFloat() - 0.5f) * 500f, -200f)
            }
            val entity = Entity(
                id = nextEntityId++,
                position = spawnPos,
                velocity = Vec2(0f, 0f),
                rotation = -1.57f,
                tier = 1,
                species = null,
                isPlayer = false,
                isHazard = true,
                hazardType = HazardType.HOOK,
                health = 1,
                maxHealth = 1,
                warningTimer = 3f,
                state = "warning"
            )
            entities.add(entity)
        } else {
            val entity = Entity(
                id = nextEntityId++,
                position = spawnPos,
                velocity = Vec2(0f, 0f),
                rotation = random.nextFloat() * 6.28318f,
                tier = 1,
                species = null,
                isPlayer = false,
                isHazard = true,
                hazardType = HazardType.JELLYFISH,
                health = 1,
                maxHealth = 1
            )
            entities.add(entity)
        }
    }
    
    fun checkCollisions() {
        val player = playerEntity ?: return
        if (player.invincibilityTimer > 0f) return
        
        for (entity in entities) {
            if (!entity.alive || entity.isPlayer || entity.id == player.id) continue
            
            val playerRadius = tierData[player.tier - 1].size / 2f
            var entityRadius: Float
            if (entity.isHazard) {
                entityRadius = if (entity.hazardType == HazardType.HOOK) 48f else 32f
            } else {
                val speciesInfo = entity.species?.let { s -> speciesData.find { it.species == s } }
                entityRadius = speciesInfo?.baseSize?.times(1f + (entity.tier % 3) * 0.3f) ?: 24f
                entityRadius /= 2f
            }
            
            if (player.position.distanceTo(entity.position) < playerRadius + entityRadius) {
                handleCollision(player, entity)
            }
        }
    }
    
    fun handleCollision(player: Entity, entity: Entity) {
        if (entity.isHazard) {
            when (entity.hazardType) {
                HazardType.HOOK -> {
                    if (entity.state == "dropping") {
                        // Instant death
                        player.health = 0
                        gameOver()
                    }
                }
                HazardType.JELLYFISH -> {
                    player.health = max(0, player.health - 1)
                    player.invincibilityTimer = 0.5f
                    health = player.health
                    val knockbackDir = (player.position - entity.position).normalized()
                    player.knockbackVelocity = knockbackDir * 200f
                    vibrate(VibrationPattern.EAT_TIERUP)
                    if (player.health <= 0) gameOver()
                }
            }
        } else {
            // Fish collision
            val entityTier = entity.tier
            if (entityTier < player.tier) {
                // Eat
                eatFish(entity)
            } else if (entityTier > player.tier) {
                // Hurt
                player.health = max(0, player.health - 1)
                player.invincibilityTimer = 0.5f
                health = player.health
                val knockbackDir = (player.position - entity.position).normalized()
                player.knockbackVelocity = knockbackDir * 200f
                vibrate(VibrationPattern.EAT_TIERUP)
                if (player.health <= 0) gameOver()
            }
            // Same tier: bounce off (handled by physics)
        }
    }
    
    fun eatFish(entity: Entity) {
        entity.alive = false
        fishEaten++
        
        val speciesInfo = entity.species?.let { s -> speciesData.find { it.species == s } }
        val baseScore = speciesInfo?.baseScore ?: 10
        val preyTier = entity.tier
        val scoreGain = (baseScore * (playerEntity?.tier ?: 1) / max(1, preyTier)).toInt()
        score += scoreGain
        
        hunger = min(100f, hunger + 15f)
        
        vibrate(VibrationPattern.EAT_TIERUP)
    }
    
    fun checkTierUp() {
        val player = playerEntity ?: return
        val scoreThresholds = intArrayOf(0, 100, 300, 600, 1000, 1500, 2200, 3000, 4000, 5500, 7500, 10000)
        while (tier < 12 && score >= scoreThresholds[tier]) {
            tier++
            player.tier = tier
            vibrate(VibrationPattern.EAT_TIERUP)
        }
    }
    
    fun gameOver() {
        mode = GameMode.GAME_OVER
        saveHighScore()
        vibrate(VibrationPattern.DEATH)
    }
    
    fun worldToScreen(worldPos: Vec2): Vec2 {
        return Vec2(
            worldPos.x - cameraPosition.x + screenWidth / 2f,
            worldPos.y - cameraPosition.y + screenHeight / 2f
        )
    }
    
    fun screenToWorld(screenPos: Vec2): Vec2 {
        return Vec2(
            screenPos.x + cameraPosition.x - screenWidth / 2f,
            screenPos.y + cameraPosition.y - screenHeight / 2f
        )
    }
}

@Composable
fun GameScreen() {
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    
    val engine = remember { GameEngine.getInstance(context) }
    val gameMode by remember { mutableStateOf(GameMode.MENU) }
    val showSettings by remember { mutableStateOf(false) }
    val showPause by remember { mutableStateOf(false) }
    val showGameOver by remember { mutableStateOf(false) }
    val showNewHighScore by remember { mutableStateOf(false) }
    val gameOverCountdown by remember { mutableStateOf(5f) }
    
    // Sync engine mode with UI state
    LaunchedEffect(engine.mode) {
        gameMode = engine.mode
    }
    
    // Game loop
    LaunchedEffect(Unit) {
        var lastTime = System.nanoTime()
        while (true) {
            val now = System.nanoTime()
            val deltaTime = min((now - lastTime) / 1_000_000_000f, 0.05f) // Cap at 50ms
            lastTime = now
            
            if (engine.mode == GameMode.PLAYING) {
                engine.update(deltaTime)
                engine.checkCollisions()
            }
            
            // Update UI state from engine
            gameMode = engine.mode
            
            if (engine.mode == GameMode.GAME_OVER && !showGameOver) {
                showGameOver = true
                gameOverCountdown = 5f
            }
            
            if (showGameOver && gameOverCountdown > 0f) {
                gameOverCountdown -= deltaTime
                if (gameOverCountdown <= 0f) {
                    engine.goToMenu()
                    showGameOver = false
                }
            }
            
            // Check for new high score
            if (engine.mode == GameMode.GAME_OVER && engine.score > engine.highScore && !showNewHighScore) {
                showNewHighScore = true
            }
            
            delay(8) // ~120 FPS target
        }
    }
    
    // Update screen dimensions
    LaunchedEffect(view) {
        view.doOnPreDraw {
            val width = view.width.toFloat()
            val height = view.height.toFloat()
            if (width > 0 && height > 0) {
                val safeArea = Rect(0f, 0f, width, height)
                // Try to get actual safe area
                try {
                    val insets = ViewCompat.getRootWindowInsets(view)
                    if (insets != null) {
                        safeArea.left = insets.getInsets(WindowInsetsCompat.Type.systemBars()).left.toFloat()
                        safeArea.top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top.toFloat()
                        safeArea.right = width - insets.getInsets(WindowInsetsCompat.Type.systemBars()).right.toFloat()
                        safeArea.bottom = height - insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom.toFloat()
                    }
                } catch (e: Exception) {}
                engine.updateScreenDimensions(width, height, safeArea)
            }
        }
    }
    
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0A1628))) {
        // Game Canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawBackground(engine)
            if (engine.mode == GameMode.PLAYING || engine.mode == GameMode.PAUSED) {
                drawEntities(engine)
                drawHUD(engine)
                drawVirtualJoystick(engine)
            }
        }
        
        // Touch handling for virtual joystick and tap-to-move
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInteropFilter { event ->
                    handleTouchEvent(engine, event, density)
                    true
                }
        )
        
        // Overlays
        when (gameMode) {
            GameMode.MENU -> MainMenuOverlay(engine, onStart = { engine.startNewGame() })
            GameMode.SETTINGS -> SettingsOverlay(engine, onClose = { engine.closeSettings() })
            GameMode.PAUSED -> PauseOverlay(engine, onResume = { engine.resume() }, onRestart = { engine.restart() }, onSettings = { engine.openSettings() }, onMenu = { engine.goToMenu() })
            GameMode.GAME_OVER -> GameOverOverlay(engine, onPlayAgain = { engine.restart(); showGameOver = false; showNewHighScore = false }, onMenu = { engine.goToMenu(); showGameOver = false; showNewHighScore = false }, showNewHighScore = showNewHighScore)
        }
    }
}

fun handleTouchEvent(engine: GameEngine, event: MotionEvent, density: androidx.compose.ui.platform.LocalDensity): Boolean {
    val action = event.actionMasked
    val pointerIndex = event.actionIndex
    val pointerId = event.getPointerId(pointerIndex)
    val x = event.getX(pointerIndex)
    val y = event.getY(pointerIndex)
    
    val leftThird = engine.screenWidth / 3f
    
    when (action) {
        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
            if (engine.joystickMode == JoystickMode.VIRTUAL && x < leftThird && engine.mode == GameMode.PLAYING) {
                engine.joystickActive = true
                engine.joystickBasePos = Vec2(x, y)
                engine.joystickStickPos = Vec2(x, y)
                engine.joystickVisible = true
                engine.joystickFadeAlpha = 1f
                return true
            } else if (engine.joystickMode == JoystickMode.TAP_TO_MOVE && engine.mode == GameMode.PLAYING) {
                val worldPos = engine.screenToWorld(Vec2(x, y))
                engine.tapToMoveTarget = worldPos
                engine.tapIndicatorTimer = 0.3f
                return true
            }
        }
        MotionEvent.ACTION_MOVE -> {
            if (engine.joystickActive && engine.joystickMode == JoystickMode.VIRTUAL) {
                val dx = x - engine.joystickBasePos.x
                val dy = y - engine.joystickBasePos.y
                val dist = sqrt(dx * dx + dy * dy)
                if (dist > engine.joystickRadius) {
                    val angle = atan2(dy, dx)
                    engine.joystickStickPos = engine.joystickBasePos + Vec2(cos(angle), sin(angle)) * engine.joystickRadius
                } else {
                    engine.joystickStickPos = Vec2(x, y)
                }
                
                val stickVec = engine.joystickStickPos - engine.joystickBasePos
                val stickDist = stickVec.length()
                if (stickDist > engine.joystickRadius * engine.joystickDeadZone) {
                    engine.joystickVector = (stickVec / stickDist) * min(1f, stickDist / engine.joystickRadius)
                } else {
                    engine.joystickVector = Vec2(0f, 0f)
                }
                return true
            }
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
            if (engine.joystickActive && engine.joystickMode == JoystickMode.VIRTUAL) {
                engine.joystickActive = false
                engine.joystickVector = Vec2(0f, 0f)
                engine.joystickFadeAlpha = 0f
                return true
            }
        }
    }
    return false
}

fun drawBackground(engine: GameEngine) {
    val drawContext = drawContext
    val canvas = drawContext.canvas
    val size = drawContext.size
    
    // Deep ocean background
    drawRect(Color(0xFF0A1628), size = size)
    
    // Parallax layers (simplified as colored bands)
    for (i in 0..2) {
        val alpha = when (i) { 0 -> 0.3f; 1 -> 0.5f; else -> 0.7f }
        val color = when (i) {
            0 -> Color(0xFF143C6E) // Mid Water
            1 -> Color(0xFF1E88A8) // Shallow Teal
            else -> Color(0xFF0A1628)
        }
        val offset = (engine.parallaxOffsets[i] % size.width).toFloat()
        drawRect(color.copy(alpha = alpha), size = size, topLeft = androidx.compose.ui.geometry.Offset(offset - size.width, 0f))
        drawRect(color.copy(alpha = alpha), size = size, topLeft = androidx.compose.ui.geometry.Offset(offset, 0f))
        drawRect(color.copy(alpha = alpha), size = size, topLeft = androidx.compose.ui.geometry.Offset(offset + size.width, 0f))
    }
    
    // World bounds indicator (subtle grid)
    val gridColor = Color.White.copy(alpha = 0.02f)
    val gridSpacing = 500f
    val camX = engine.cameraPosition.x
    val camY = engine.cameraPosition.y
    val halfW = size.width / 2f
    val halfH = size.height / 2f
    
    val startX = ((camX - halfW) / gridSpacing).floorToInt() * gridSpacing
    val endX = ((camX + halfW) / gridSpacing).ceilToInt() * gridSpacing
    val startY = ((camY - halfH) / gridSpacing).floorToInt() * gridSpacing
    val endY = ((camY + halfH) / gridSpacing).ceilToInt() * gridSpacing
    
    for (gx in (startX..endX).step(gridSpacing.toInt())) {
        val sx = gx - camX + halfW
        drawRect(gridColor, size = androidx.compose.ui.unit.Size(1f, size.height), topLeft = androidx.compose.ui.geometry.Offset(sx, 0f))
    }
    for (gy in (startY..endY).step(gridSpacing.toInt())) {
        val sy = gy - camY + halfH
        drawRect(gridColor, size = androidx.compose.ui.unit.Size(size.width, 1f), topLeft = androidx.compose.ui.geometry.Offset(0f, sy))
    }
}

fun drawEntities(engine: GameEngine) {
    val player = engine.playerEntity ?: return
    
    // Sort entities by Y for proper layering
    val sortedEntities = engine.entities.sortedBy { it.position.y }
    
    for (entity in sortedEntities) {
        if (!entity.alive) continue
        
        val screenPos = engine.worldToScreen(entity.position)
        val isPlayer = entity.isPlayer
        
        // Skip if off-screen (with margin)
        val margin = 100f
        if (screenPos.x < -margin || screenPos.x > engine.screenWidth + margin ||
            screenPos.y < -margin || screenPos.y > engine.screenHeight + margin) continue
        
        val td = engine.tierData[entity.tier - 1]
        val radius = td.size / 2f
        
        translate(screenPos.x, screenPos.y) {
            rotate(entity.rotation) {
                // Invincibility flash
                val flashAlpha = if (entity.invincibilityTimer > 0f) {
                    (entity.invincibilityTimer * 10f) % 1f
                } else 0f
                
                val bodyColor = if (isPlayer) td.color else {
                    entity.species?.let { s ->
                        engine.speciesData.find { it.species == s }?.color ?: Color.White
                    } ?: Color.White
                }
                
                if (entity.isHazard) {
                    drawHazard(entity, radius)
                } else {
                    // Fish body
                    drawCircle(
                        color = if (flashAlpha > 0.5f) Color.White else bodyColor,
                        radius = radius
                    )
                    
                    // Fish tail
                    drawCircle(
                        color = if (flashAlpha > 0.5f) Color.White else bodyColor.copy(alpha = 0.8f),
                        radius = radius * 0.6f,
                        center = androidx.compose.ui.geometry.Offset(-radius * 0.8f, 0f)
                    )
                    
                    // Fish eye (for player)
                    if (isPlayer) {
                        drawCircle(
                            color = Color.White,
                            radius = radius * 0.15f,
                            center = androidx.compose.ui.geometry.Offset(radius * 0.3f, -radius * 0.2f)
                        )
                        drawCircle(
                            color = Color.Black,
                            radius = radius * 0.07f,
                            center = androidx.compose.ui.geometry.Offset(radius * 0.3f, -radius * 0.2f)
                        )
                    }
                }
                
                // Tier indicator for AI fish
                if (!isPlayer && !entity.isHazard) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.5f),
                        radius = radius * 0.3f,
                        center = androidx.compose.ui.geometry.Offset(0f, -radius * 0.8f)
                    )
                    // Could draw tier number here
                }
            }
        }
    }
}

fun drawHazard(entity: Entity, radius: Float) {
    when (entity.hazardType) {
        HazardType.HOOK -> {
            val warning = entity.state == "warning"
            val color = if (warning) Color(0xFFFF3333).copy(alpha = 0.4f) else Color(0xFF636E72)
            // Hook line
            drawRect(
                color = color,
                size = androidx.compose.ui.unit.Size(4f, radius * 10f),
                topLeft = androidx.compose.ui.geometry.Offset(-2f, -radius * 5f)
            )
            // Hook curve
            drawCircle(
                color = color,
                radius = radius * 0.5f,
                center = androidx.compose.ui.geometry.Offset(0f, radius * 5f)
            )
        }
        HazardType.JELLYFISH -> {
            // Bell
            drawCircle(
                color = Color(0xFFA29BFE).copy(alpha = 0.7f),
                radius = radius
            )
            // Tentacles
            for (i in 0..3) {
                val angle = (i * 1.57f) + (entity.despawnTimer * 2f % 1.57f)
                val length = radius * 2f
                // Simplified tentacle as line
            }
        }
    }
}

fun drawHUD(engine: GameEngine) {
    val safeLeft = engine.safeLeft
    val safeTop = engine.safeTop
    val safeRight = engine.safeRight
    val safeBottom = engine.safeBottom
    val screenWidth = engine.screenWidth
    val screenHeight = engine.screenHeight
    
    translate(safeLeft, safeTop) {
        // Top HUD Bar
        val hudWidth = safeRight - safeLeft
        val hudHeight = 120f * (screenWidth / 2800f)
        
        // Background
        drawRoundRect(
            color = Color(0xFF0A1628).copy(alpha = 0.6f),
            size = androidx.compose.ui.unit.Size(hudWidth, hudHeight),
            cornerRadius = androidx.compose.ui.graphics.drawscope.CornerRadius(16f * (screenWidth / 2800f))
        )
        
        // Score (left)
        val scoreText = "Score: ${engine.score}"
        // Note: Text drawing in Canvas is limited, using simple drawRect for now
        // In a real implementation, use DrawScope.drawText with TextMeasurer
        
        // Hunger Bar (center)
        val barWidth = 300f * (screenWidth / 2800f)
        val barHeight = 16f * (screenWidth / 2800f)
        val barX = (hudWidth - barWidth) / 2f
        val barY = (hudHeight - barHeight) / 2f
        
        // Hunger track
        drawRoundRect(
            color = Color(0xFF0A1628).copy(alpha = 0.6f),
            size = androidx.compose.ui.unit.Size(barWidth, barHeight),
            cornerRadius = androidx.compose.ui.graphics.drawscope.CornerRadius(barHeight / 2f),
            topLeft = androidx.compose.ui.geometry.Offset(barX, barY)
        )
        
        // Hunger fill
        val hungerPct = engine.hunger / 100f
        val fillColor = if (hungerPct > 0.25f) Color(0xFF4ECDC4) else Color(0xFFFF6B6B)
        drawRoundRect(
            color = fillColor,
            size = androidx.compose.ui.unit.Size(barWidth * hungerPct, barHeight),
            cornerRadius = androidx.compose.ui.graphics.drawscope.CornerRadius(barHeight / 2f),
            topLeft = androidx.compose.ui.geometry.Offset(barX, barY)
        )
        
        // Tier Icon (left of hunger bar)
        val tierIconSize = 48f * (screenWidth / 2800f)
        val tierIconX = barX - tierIconSize - 16f * (screenWidth / 2800f)
        val tierIconY = (hudHeight - tierIconSize) / 2f
        val td = engine.tierData[engine.tier - 1]
        drawCircle(
            color = td.color,
            radius = tierIconSize / 2f,
            center = androidx.compose.ui.geometry.Offset(tierIconX + tierIconSize / 2f, tierIconY + tierIconSize / 2f)
        )
        
        // Pause Button (right)
        val pauseBtnSize = 96f * (screenWidth / 2800f)
        val pauseBtnX = hudWidth - pauseBtnSize - 16f * (screenWidth / 2800f)
        val pauseBtnY = (hudHeight - pauseBtnSize) / 2f
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.4f),
            size = androidx.compose.ui.unit.Size(pauseBtnSize, pauseBtnSize),
            cornerRadius = androidx.compose.ui.graphics.drawscope.CornerRadius(pauseBtnSize / 2f),
            topLeft = androidx.compose.ui.geometry.Offset(pauseBtnX, pauseBtnY)
        )
        // Pause icon (two bars)
        val iconW = pauseBtnSize * 0.15f
        val iconH = pauseBtnSize * 0.5f
        val iconGap = pauseBtnSize * 0.1f
        val iconX = pauseBtnX + (pauseBtnSize - iconW * 2 - iconGap) / 2f
        val iconY = pauseBtnY + (pauseBtnSize - iconH) / 2f
        drawRect(color = Color.White, size = androidx.compose.ui.unit.Size(iconW, iconH), topLeft = androidx.compose.ui.geometry.Offset(iconX, iconY))
        drawRect(color = Color.White, size = androidx.compose.ui.unit.Size(iconW, iconH), topLeft = androidx.compose.ui.geometry.Offset(iconX + iconW + iconGap, iconY))
    }
    
    // Health hearts (bottom left)
    val heartSize = 32f * (screenWidth / 2800f)
    val heartY = screenHeight - safeBottom - heartSize - 16f
    for (i in 0 until engine.maxHealth) {
        val heartX = safeLeft + 16f + i * (heartSize + 8f)
        val heartColor = if (i < engine.health) Color(0xFFFF6B6B) else Color(0xFF333333)
        drawCircle(
            color = heartColor,
            radius = heartSize / 2f,
            center = androidx.compose.ui.geometry.Offset(heartX + heartSize / 2f, heartY + heartSize / 2f)
        )
    }
}

fun drawVirtualJoystick(engine: GameEngine) {
    if (!engine.joystickVisible || engine.joystickFadeAlpha <= 0f) return
    if (engine.gamepadConnected) return
    if (engine.joystickMode == JoystickMode.TAP_TO_MOVE) return
    
    val alpha = engine.joystickFadeAlpha
    val baseRadius = engine.joystickRadius
    val stickRadius = baseRadius / 2f
    
    translate(engine.joystickBasePos.x, engine.joystickBasePos.y) {
        // Base
        drawCircle(
            color = Color.Black.copy(alpha = 0.3f * alpha),
            radius = baseRadius
        )
        // Stick
        val stickOffset = engine.joystickStickPos - engine.joystickBasePos
        translate(stickOffset.x, stickOffset.y) {
            drawCircle(
                color = Color.White.copy(alpha = 0.9f * alpha),
                radius = stickRadius
            )
        }
        // Dead zone indicator
        drawCircle(
            color = Color.White.copy(alpha = 0.1f * alpha),
            radius = baseRadius * engine.joystickDeadZone,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * alpha)
        )
    }
}

@Composable
fun MainMenuOverlay(engine: GameEngine, onStart: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Logo
            Canvas(modifier = Modifier.size(256.dp)) {
                val center = androidx.compose.ui.geometry.Offset(128f, 128f)
                drawCircle(Color(0xFF4ECDC4), radius = 100f, center = center)
                drawCircle(Color.White, radius = 30f, center = center + androidx.compose.ui.geometry.Offset(20f, -20f))
                drawCircle(Color.Black, radius = 10f, center = center + androidx.compose.ui.geometry.Offset(25f, -25f))
            }
            
            androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(32.dp))
            
            // High Score Chip
            Text(
                text = "Best: ${engine.highScore} • Tier ${engine.highScoreTier}",
                fontSize = 20.sp,
                color = Color(0xFFFFD166),
                fontWeight = FontWeight.Medium
            )
            
            androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(24.dp))
            
            // Play Button
            Button(
                onClick = onStart,
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .height(56.dp)
                    .padding(16.dp)
            ) {
                Text(text = "Play", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0A1628))
            }
            
            // Settings Button
            Button(
                onClick = { engine.openSettings() },
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .height(56.dp)
                    .padding(16.dp)
            ) {
                Text(text = "Settings", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
            
            // Credits Button
            androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(16.dp))
            Text(
                text = "Credits",
                fontSize = 16.sp,
                color = Color(0xFF4ECDC4),
                fontWeight = FontWeight.Medium
            )
            
            androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(32.dp))
            
            Text(
                text = "Tap-to-move in Settings • Gamepad supported",
                fontSize = 16.sp,
                color = Color(0xFFA8C0D0)
            )
        }
    }
}

@Composable
fun PauseOverlay(
    engine: GameEngine,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onSettings: () -> Unit,
    onMenu: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.6f)
                .padding(24.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = Color(0xFF0A1628).copy(alpha = 0.95f)
            )
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Text(text = "Paused", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD166))
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Button(onClick = onResume, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text(text = "Resume", fontSize = 22.sp, color = Color(0xFF0A1628))
                    }
                    Button(onClick = onRestart, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text(text = "Restart", fontSize = 22.sp, color = Color.White)
                    }
                }
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Button(onClick = onSettings, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text(text = "Settings", fontSize = 22.sp, color = Color.White)
                    }
                    Button(onClick = onMenu, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text(text = "Main Menu", fontSize = 22.sp, color = Color(0xFFFF6B6B))
                    }
                }
                
                // Sound toggles
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Music", fontSize = 20.sp, color = Color.White)
                        Switch(
                            checked = engine.musicVolume > 0f,
                            onCheckedChange = { engine.musicVolume = if (it) 0.8f else 0f },
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "SFX", fontSize = 20.sp, color = Color.White)
                        Switch(
                            checked = engine.sfxVolume > 0f,
                            onCheckedChange = { engine.sfxVolume = if (it) 1.0f else 0f },
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsOverlay(engine: GameEngine, onClose: () -> Unit) {
    var joystickMode by remember { mutableStateOf(engine.joystickMode) }
    var hapticsEnabled by remember { mutableStateOf(engine.hapticsEnabled) }
    var musicVolume by remember { mutableStateOf(engine.musicVolume * 100) }
    var sfxVolume by remember { mutableStateOf(engine.sfxVolume * 100) }
    
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.8f)
                .padding(24.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = Color(0xFF0A1628).copy(alpha = 0.95f)
            )
        ) {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Text(text = "Settings", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD166))
                
                // Controls Section
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(text = "Controls", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF4ECDC4))
                    
                    // Joystick Mode
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = "Joystick Mode", fontSize = 18.sp, color = Color.White)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Button(
                                onClick = { joystickMode = JoystickMode.VIRTUAL },
                                modifier = Modifier.weight(1f).height(48.dp),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                    containerColor = if (joystickMode == JoystickMode.VIRTUAL) Color(0xFF4ECDC4) else Color(0xFF143C6E)
                                )
                            ) {
                                Text(text = "Virtual Joystick", fontSize = 16.sp, color = if (joystickMode == JoystickMode.VIRTUAL) Color(0xFF0A1628) else Color.White)
                            }
                            Button(
                                onClick = { joystickMode = JoystickMode.TAP_TO_MOVE },
                                modifier = Modifier.weight(1f).height(48.dp),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                    containerColor = if (joystickMode == JoystickMode.TAP_TO_MOVE) Color(0xFF4ECDC4) else Color(0xFF143C6E)
                                )
                            ) {
                                Text(text = "Tap-to-Move", fontSize = 16.sp, color = if (joystickMode == JoystickMode.TAP_TO_MOVE) Color(0xFF0A1628) else Color.White)
                            }
                        }
                    }
                    
                    // Haptics
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Haptics", fontSize = 18.sp, color = Color.White)
                        Switch(
                            checked = hapticsEnabled,
                            onCheckedChange = { hapticsEnabled = it },
                            colors = androidx.compose.material3.SwitchDefaults.colors(
                                thumbColor = Color(0xFF4ECDC4),
                                trackColor = Color(0xFF4ECDC4).copy(alpha = 0.5f)
                            )
                        )
                    }
                }
                
                // Audio Section
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(text = "Audio", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF4ECDC4))
                    
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = "Music Volume: ${musicVolume.toInt()}", fontSize = 18.sp, color = Color.White)
                        Slider(
                            value = musicVolume.toFloat(),
                            onValueChange = { musicVolume = it.roundToInt() },
                            valueRange = 0f..100f,
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.SliderDefaults.colors(
                                thumbColor = Color(0xFF4ECDC4),
                                activeTrackColor = Color(0xFF4ECDC4)
                            )
                        )
                    }
                    
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = "SFX Volume: ${sfxVolume.toInt()}", fontSize = 18.sp, color = Color.White)
                        Slider(
                            value = sfxVolume.toFloat(),
                            onValueChange = { sfxVolume = it.roundToInt() },
                            valueRange = 0f..100f,
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.SliderDefaults.colors(
                                thumbColor = Color(0xFF4ECDC4),
                                activeTrackColor = Color(0xFF4ECDC4)
                            )
                        )
                    }
                }
                
                // Data Section
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(text = "Data", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF4ECDC4))
                    
                    Button(
                        onClick = { engine.resetHighScore() },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = Color.Transparent,
                            contentColor = Color(0xFFFF6B6B)
                        )
                    ) {
                        Text(text = "Reset High Score", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFF6B6B))
                    }
                }
                
                // About Section
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = "About", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF4ECDC4))
                    Text(text = "Fish Growth Game v1.0.0", fontSize = 16.sp, color = Color(0xFFA8C0D0))
                    Text(text = "Built with Jetpack Compose", fontSize = 16.sp, color = Color(0xFFA8C0D0))
                }
                
                // Close button
                Button(
                    onClick = {
                        engine.joystickMode = joystickMode
                        engine.hapticsEnabled = hapticsEnabled
                        engine.musicVolume = musicVolume / 100f
                        engine.sfxVolume = sfxVolume / 100f
                        onClose()
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = 16.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF4ECDC4)
                    )
                ) {
                    Text(text = "Done", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0A1628))
                }
            }
        }
    }
}

@Composable
fun GameOverOverlay(
    engine: GameEngine,
    onPlayAgain: () -> Unit,
    onMenu: () -> Unit,
    showNewHighScore: Boolean
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.7f)
                .padding(24.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = Color(0xFF0A1628).copy(alpha = 0.95f)
            )
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Text(text = "Game Over", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF6B6B))
                
                if (showNewHighScore) {
                    Text(text = "NEW HIGH SCORE!", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4ECDC4))
                }
                
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(text = "Final Score: ${engine.score}", fontSize = 28.sp, color = Color(0xFFFFD166), fontWeight = FontWeight.SemiBold)
                    Text(text = "Tier Reached: ${engine.tier}", fontSize = 28.sp, color = Color(0xFF4ECDC4), fontWeight = FontWeight.SemiBold)
                    Text(text = "Fish Eaten: ${engine.fishEaten}", fontSize = 20.sp, color = Color.White)
                    Text(text = "Time Survived: ${(engine.survivalTime / 60).toInt()}:${(engine.survivalTime % 60).toInt().toString().padStart(2, '0')}", fontSize = 20.sp, color = Color.White)
                }
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Button(onClick = onPlayAgain, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text(text = "Play Again", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0A1628))
                    }
                    Button(onClick = onMenu, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text(text = "Main Menu", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
                
                Text(
                    text = "Returning to menu in 5...",
                    fontSize = 16.sp,
                    color = Color(0xFFA8C0D0)
                )
            }
        }
    }
}