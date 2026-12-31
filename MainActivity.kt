package com.fishgrowth.game

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.content.pm.ActivityInfo
import android.webkit.WebView
import android.webkit.WebSettings
import android.webkit.WebChromeClient
import android.util.TypedValue
import android.graphics.Color
import android.content.res.Configuration

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE

        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN,
            android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN
        )

        webView = WebView(this).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            setBackgroundColor(Color.TRANSPARENT)
            webChromeClient = WebChromeClient()
        }

        setContentView(webView)

        val htmlContent = getGameHtml()
        webView.loadDataWithBaseURL("file:///android_asset/", htmlContent, "text/html", "UTF-8", null)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    private fun hideSystemBars() {
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    private fun getGameHtml(): String {
        return """
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
    <title>Fish Growth Game</title>
    <style>
$getCss()
    </style>
</head>
<body>
    <div id="game-container">
        <canvas id="game-canvas"></canvas>
        <div id="hud-layer" class="canvas-layer">
            <div id="score-panel">
                <div id="score-icon"></div>
                <span id="score-label">0</span>
            </div>
            <div id="hunger-panel">
                <div id="hunger-bar-container">
                    <div id="hunger-bar-fill"></div>
                </div>
            </div>
            <div id="tier-panel">
                <div id="tier-icon"></div>
            </div>
            <div id="hp-panel">
                <div id="heart-1" class="heart full"></div>
                <div id="heart-2" class="heart full"></div>
                <div id="heart-3" class="heart full"></div>
            </div>
            <button id="pause-btn" class="icon-btn" aria-label="Pause"></button>
        </div>
        <div id="joystick-layer" class="canvas-layer">
            <div id="joystick-base">
                <div id="joystick-stick"></div>
            </div>
        </div>
        <div id="pause-overlay" class="overlay hidden">
            <div class="overlay-backdrop"></div>
            <div class="overlay-panel">
                <h2 id="pause-title">PAUSED</h2>
                <div class="button-column">
                    <button id="resume-btn" class="btn primary">Resume</button>
                    <button id="restart-btn" class="btn secondary">Restart</button>
                    <button id="settings-btn" class="btn secondary">Settings</button>
                    <button id="menu-btn" class="btn destructive">Main Menu</button>
                </div>
                <div class="sound-toggle-row">
                    <button id="music-toggle" class="icon-btn toggle" aria-label="Music"></button>
                    <button id="sfx-toggle" class="icon-btn toggle" aria-label="SFX"></button>
                </div>
                <p class="hint-line">Press Start or tap backdrop to resume</p>
            </div>
        </div>
        <div id="settings-overlay" class="overlay hidden">
            <div class="overlay-backdrop"></div>
            <div class="overlay-panel settings-panel">
                <div class="settings-header">
                    <h2>SETTINGS</h2>
                    <button id="settings-close" class="icon-btn" aria-label="Close"></button>
                </div>
                <div class="settings-section">
                    <label for="music-slider">Music Volume</label>
                    <input type="range" id="music-slider" class="slider" min="0" max="100" value="80">
                    <span id="music-value">80%</span>
                </div>
                <div class="settings-section">
                    <label for="sfx-slider">SFX Volume</label>
                    <input type="range" id="sfx-slider" class="slider" min="0" max="100" value="100">
                    <span id="sfx-value">100%</span>
                </div>
                <div class="settings-section">
                    <label>Haptics</label>
                    <label class="switch">
                        <input type="checkbox" id="haptics-switch" checked>
                        <span class="switch-slider"></span>
                    </label>
                </div>
                <div class="settings-section">
                    <fieldset class="radio-group">
                        <legend>Control Mode</legend>
                        <label class="radio-option">
                            <input type="radio" name="control-mode" id="joystick-radio" value="0" checked>
                            <span class="radio-custom"></span>
                            Virtual Joystick
                        </label>
                        <label class="radio-option">
                            <input type="radio" name="control-mode" id="tap-radio" value="1">
                            <span class="radio-custom"></span>
                            Tap-to-Move
                        </label>
                    </fieldset>
                </div>
                <div class="settings-section">
                    <button id="reset-highscore-btn" class="btn destructive">Reset High Score</button>
                </div>
                <div class="settings-footer">
                    <p>v1.0.0 - All assets licensed</p>
                </div>
            </div>
        </div>
        <div id="game-over-overlay" class="overlay hidden">
            <div class="overlay-backdrop"></div>
            <div class="overlay-panel">
                <h2 id="game-over-title">GAME OVER</h2>
                <div class="stats-grid">
                    <div class="stat-item">
                        <span class="stat-label">Score</span>
                        <span id="final-score" class="stat-value gold">0</span>
                    </div>
                    <div class="stat-item">
                        <span class="stat-label">Tier Reached</span>
                        <span id="final-tier" class="stat-value cyan">1</span>
                    </div>
                    <div class="stat-item">
                        <span class="stat-label">Fish Eaten</span>
                        <span id="final-eaten" class="stat-value">0</span>
                    </div>
                    <div class="stat-item">
                        <span class="stat-label">Time</span>
                        <span id="final-time" class="stat-value">00:00</span>
                    </div>
                </div>
                <div id="highscore-banner" class="highscore-banner hidden">
                    <span>NEW HIGH SCORE!</span>
                </div>
                <div class="button-row">
                    <button id="play-again-btn" class="btn primary">Play Again</button>
                    <button id="gameover-menu-btn" class="btn secondary">Main Menu</button>
                </div>
                <p class="tip-line">Sharks patrol the deep — avoid until Tier 8+</p>
            </div>
        </div>
        <div id="main-menu" class="screen">
            <div id="parallax-bg">
                <div class="parallax-layer layer-0"></div>
                <div class="parallax-layer layer-1"></div>
                <div class="parallax-layer layer-2"></div>
            </div>
            <h1 id="main-title">FISH GROWTH</h1>
            <p id="main-subtitle">Eat. Grow. Survive.</p>
            <div class="button-column">
                <button id="play-btn" class="btn primary">Play</button>
                <button id="main-settings-btn" class="btn secondary">Settings</button>
                <button id="quit-btn" class="btn tertiary">Quit</button>
            </div>
            <div class="bottom-bar">
                <p id="highscore-line">Best: — • Tier —</p>
                <p id="version-text">v1.0.0</p>
            </div>
        </div>
        <div id="boot-screen" class="screen">
            <div id="boot-logo"></div>
            <p id="boot-version">v1.0.0</p>
        </div>
    </div>
    <script>
$getJs()
    </script>
</body>
</html>
        """.trimIndent()
    }

    private fun getCss(): String {
        return """
* { margin: 0; padding: 0; box-sizing: border-box; }
html, body { width: 100%; height: 100%; overflow: hidden; background: #001D3D; font-family: 'Nunito', 'NotoSans', sans-serif; touch-action: none; -webkit-tap-highlight-color: transparent; }
#game-container { width: 100vw; height: 100vh; position: relative; display: flex; align-items: center; justify-content: center; }
#game-canvas { width: 100%; height: 100%; display: block; }
.canvas-layer { position: absolute; top: 0; left: 0; width: 100%; height: 100%; pointer-events: none; }
.canvas-layer > * { pointer-events: auto; }
#hud-layer { z-index: 10; padding: env(safe-area-inset-top, 10%) env(safe-area-inset-right, 10%) env(safe-area-inset-bottom, 10%) env(safe-area-inset-left, 10%); display: grid; grid-template-areas: "score hunger tier hp pause"; grid-template-columns: auto 1fr auto auto auto; align-items: start; gap: 12px; }
#score-panel { grid-area: score; background: rgba(0,29,61,0.8); border-radius: 12px; padding: 8px 16px; display: flex; align-items: center; gap: 8px; min-width: 120px; }
#score-icon { width: 32px; height: 32px; background: #FFD60A; border-radius: 50%; box-shadow: 0 0 8px #FFD60A; flex-shrink: 0; }
#score-label { color: #FFF; font-family: 'Nunito', sans-serif; font-weight: 700; font-size: 24px; white-space: nowrap; }
#hunger-panel { grid-area: hunger; justify-self: center; width: 300px; max-width: 40vw; }
#hunger-bar-container { width: 100%; height: 16px; background: rgba(0,29,61,0.8); border: 2px solid #001D3D; border-radius: 10px; overflow: hidden; }
#hunger-bar-fill { width: 100%; height: 100%; background: linear-gradient(90deg, #00F5D4, #00B4D8); border-radius: 8px; transition: width 0.1s linear, background 0.3s; }
#hunger-bar-fill.low { background: #FF6B6B; animation: pulse 1s infinite; }
@keyframes pulse { 0%, 100% { opacity: 1; } 50% { opacity: 0.6; } }
#tier-panel { grid-area: tier; justify-self: end; width: 64px; height: 64px; background: rgba(0,29,61,0.8); border-radius: 12px; display: flex; align-items: center; justify-content: center; }
#tier-icon { width: 48px; height: 48px; background: #00F5D4; border-radius: 50%; transition: transform 0.2s cubic-bezier(0.34, 1.56, 0.64, 1); }
#tier-icon.pop { transform: scale(1.2); }
#hp-panel { grid-area: hp; justify-self: end; display: flex; gap: 6px; }
.heart { width: 32px; height: 32px; background: #3D3D3D; mask: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z'/%3E%3C/svg%3E") center/contain; transition: background 0.2s; }
.heart.full { background: #FF6B6B; }
.heart.empty { background: #3D3D3D; }
.heart.shatter { animation: shatter 0.6s forwards; }
@keyframes shatter { 0% { transform: scale(1); opacity: 1; } 100% { transform: scale(0); opacity: 0; } }
.heart.blink { animation: blink 0.1s infinite; }
@keyframes blink { 0%, 100% { opacity: 1; } 50% { opacity: 0.3; } }
#pause-btn { grid-area: pause; width: 48px; height: 48px; background: rgba(0,29,61,0.8); border: none; border-radius: 12px; display: flex; align-items: center; justify-content: center; cursor: pointer; }
#pause-btn::before { content: ''; width: 24px; height: 24px; background: #FFF; mask: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M6 19h4V5H6v14zm8-14v14h4V5h-4z'/%3E%3C/svg%3E") center/contain; transition: transform 0.1s; }
#pause-btn:active::before { transform: rotate(90deg); }
#joystick-layer { z-index: 5; pointer-events: none; }
#joystick-base { position: absolute; bottom: env(safe-area-inset-bottom, 10%); left: env(safe-area-inset-left, 10%); width: 180px; height: 180px; border-radius: 50%; background: rgba(0,29,61,0.5); display: flex; align-items: center; justify-content: center; opacity: 0; transform: scale(0.8); transition: opacity 0.1s, transform 0.1s; pointer-events: auto; touch-action: none; }
#joystick-base.visible { opacity: 1; transform: scale(1); }
#joystick-stick { width: 90px; height: 90px; border-radius: 50%; background: rgba(0,180,216,0.8); position: relative; transition: transform 0.05s linear; }
.overlay { position: fixed; top: 0; left: 0; width: 100%; height: 100%; z-index: 100; display: flex; align-items: center; justify-content: center; padding: 20px; }
.overlay.hidden { display: none !important; }
.overlay-backdrop { position: absolute; top: 0; left: 0; width: 100%; height: 100%; background: rgba(0,0,0,0.7); animation: fadeIn 0.15s; }
.overlay-panel { position: relative; background: rgba(0,29,61,0.95); border-radius: 24px; box-shadow: 0 8px 32px rgba(0,0,0,0.6); padding: 40px; width: 100%; max-width: 600px; max-height: 90vh; overflow-y: auto; text-align: center; border: 1px solid rgba(0,180,216,0.3); }
.settings-panel { max-width: 700px; max-height: 95vh; }
@keyframes fadeIn { from { opacity: 0; } to { opacity: 1; } }
#pause-title, #game-over-title { color: #00F5D4; font-family: 'Nunito', sans-serif; font-weight: 700; font-size: 36px; margin-bottom: 24px; }
#game-over-title { color: #FF6B6B; font-size: 48px; }
.button-column { display: flex; flex-direction: column; gap: 16px; margin-bottom: 24px; }
.button-row { display: flex; gap: 16px; justify-content: center; flex-wrap: wrap; margin-top: 24px; }
.btn { padding: 16px 32px; border: none; border-radius: 12px; font-family: 'Nunito', sans-serif; font-weight: 600; font-size: 24px; cursor: pointer; transition: transform 0.1s, background 0.1s; min-width: 180px; }
.btn:active { transform: scale(0.98); }
.btn.primary { background: #0077B6; color: #FFF; }
.btn.primary:hover { background: #00B4D8; }
.btn.secondary { background: #023E8A; color: #FFF; }
.btn.secondary:hover { background: #0077B6; }
.btn.destructive { background: #FF6B6B; color: #FFF; }
.btn.destructive:hover { background: #FF3333; }
.btn.tertiary { background: transparent; color: #FFF80; text-decoration: underline; padding: 12px 24px; }
.icon-btn { width: 48px; height: 48px; border: none; background: rgba(0,29,61,0.8); border-radius: 12px; display: flex; align-items: center; justify-content: center; cursor: pointer; color: #FFF; }
.icon-btn.toggle::before { content: '🔊'; font-size: 24px; }
.icon-btn.toggle.off::before { content: '🔇'; }
.sound-toggle-row { display: flex; gap: 24px; justify-content: center; margin-bottom: 16px; }
.hint-line, .tip-line { color: #FFF99; font-size: 16px; margin-top: 16px; font-family: 'Nunito', sans-serif; }
.settings-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 32px; }
.settings-header h2 { color: #00F5D4; font-family: 'Nunito', sans-serif; font-weight: 700; font-size: 36px; }
.settings-section { margin-bottom: 24px; text-align: left; }
.settings-section label { display: block; color: #FFF; font-family: 'Nunito', sans-serif; font-size: 20px; margin-bottom: 12px; }
.settings-section legend { color: #FFF; font-family: 'Nunito', sans-serif; font-size: 20px; margin-bottom: 12px; }
.slider { width: 100%; height: 8px; -webkit-appearance: none; appearance: none; background: #001D3D; border-radius: 4px; outline: none; }
.slider::-webkit-slider-thumb { -webkit-appearance: none; appearance: none; width: 24px; height: 24px; border-radius: 50%; background: #00F5D4; cursor: pointer; transition: transform 0.1s; box-shadow: 0 2px 8px rgba(0,0,0,0.4); }
.slider::-webkit-slider-thumb:hover { transform: scale(1.1); }
.switch { position: relative; display: inline-block; width: 60px; height: 36px; }
.switch input { opacity: 0; width: 0; height: 0; }
.switch-slider { position: absolute; cursor: pointer; top: 0; left: 0; right: 0; bottom: 0; background: #023E8A; transition: .4s; border-radius: 36px; }
.switch-slider:before { position: absolute; content: ""; height: 28px; width: 28px; left: 4px; bottom: 4px; background: white; transition: .4s; border-radius: 50%; }
.switch input:checked + .switch-slider { background: #00B4D8; }
.switch input:checked + .switch-slider:before { transform: translateX(24px); }
.radio-group { display: flex; flex-direction: column; gap: 12px; }
.radio-option { display: flex; align-items: center; gap: 16px; padding: 16px; background: rgba(0,29,61,0.5); border-radius: 12px; cursor: pointer; transition: background 0.2s; }
.radio-option:hover { background: rgba(0,180,216,0.25); }
.radio-option input { display: none; }
.radio-custom { width: 24px; height: 24px; border: 2px solid #00B4D8; border-radius: 50%; position: relative; transition: all 0.2s; }
.radio-option input:checked + .radio-custom { background: #00B4D8; }
.radio-option input:checked + .radio-custom::after { content: ''; position: absolute; top: 50%; left: 50%; transform: translate(-50%, -50%); width: 10px; height: 10px; border-radius: 50%; background: #001D3D; }
.settings-footer { margin-top: 32px; color: #FFF99; font-size: 16px; }
.stats-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 16px; margin-bottom: 24px; }
.stat-item { background: rgba(0,29,61,0.8); padding: 16px; border-radius: 12px; }
.stat-label { display: block; color: #FFFCC; font-family: 'Nunito', sans-serif; font-size: 18px; margin-bottom: 4px; }
.stat-value { color: #FFF; font-family: 'Nunito', sans-serif; font-weight: 700; font-size: 28px; }
.stat-value.gold { color: #FFD60A; }
.stat-value.cyan { color: #00F5D4; }
.highscore-banner { background: linear-gradient(90deg, #FFD60A, #FFA500); color: #001D3D; padding: 16px; border-radius: 12px; font-family: 'Nunito', sans-serif; font-weight: 700; font-size: 24px; margin-bottom: 24px; animation: popIn 0.3s cubic-bezier(0.34, 1.56, 0.64, 1); }
@keyframes popIn { 0% { transform: scale(0); opacity: 0; } 100% { transform: scale(1); opacity: 1; } }
.screen { position: absolute; top: 0; left: 0; width: 100%; height: 100%; display: flex; flex-direction: column; align-items: center; justify-content: center; background: #001D3D; z-index: 50; }
#parallax-bg { position: absolute; top: 0; left: 0; width: 100%; height: 100%; overflow: hidden; z-index: 0; }
.parallax-layer { position: absolute; top: 0; left: 0; width: 200%; height: 100%; background-size: cover; background-repeat: repeat-x; }
.layer-0 { background: #001D3D; z-index: 0; }
.layer-1 { background: linear-gradient(180deg, #003566 0%, #001D3D 100%); z-index: 1; opacity: 0.6; animation: scrollBg 60s linear infinite; }
.layer-2 { background: radial-gradient(ellipse at bottom, #0077B6 0%, transparent 70%); z-index: 2; opacity: 0.4; animation: scrollBg 30s linear infinite; }
@keyframes scrollBg { 0% { transform: translateX(0); } 100% { transform: translateX(-50%); } }
#main-title { color: #00F5D4; font-family: 'Nunito', sans-serif; font-weight: 700; font-size: 72px; text-shadow: 0 0 4px #001D3D, 0 4px 8px #00000080; z-index: 10; margin-bottom: 8px; letter-spacing: 2px; }
#main-subtitle { color: #FFFCC; font-family: 'Nunito', sans-serif; font-weight: 400; font-size: 24px; z-index: 10; margin-bottom: 48px; }
.button-column { z-index: 10; width: 100%; max-width: 400px; }
.bottom-bar { position: absolute; bottom: 60px; left: 0; right: 0; display: flex; flex-direction: column; align-items: center; gap: 8px; z-index: 10; }
#highscore-line { color: #FFD60A; font-family: 'Nunito', sans-serif; font-size: 20px; }
#version-text { color: #FFF99; font-family: 'Roboto', sans-serif; font-weight: 500; font-size: 14px; }
#boot-screen { background: #001D3D; }
#boot-logo { width: 256px; height: 256px; background: #00B4D8; border-radius: 50%; box-shadow: 0 0 64px #00B4D8, 0 0 128px #00B4D840; animation: fadeIn 0.6s, fadeOut 0.3s 1.4s forwards; }
@keyframes fadeOut { to { opacity: 0; } }
#boot-version { position: absolute; bottom: 80px; left: 0; right: 0; color: #FFF80; font-family: 'Roboto', sans-serif; font-weight: 500; font-size: 16px; text-align: center; }
        """.trimIndent()
    }

    private fun getJs(): String {
        return """
const GameState = {
    score: 0, tier: 1, hp: 3, hunger: 100, time: 0, fishEaten: 0, highScore: 0, highTier: 0, paused: false, gameRunning: false,
    initNewGame() { this.score = 0; this.tier = 1; this.hp = 3; this.hunger = 100; this.time = 0; this.fishEaten = 0; this.paused = false; this.gameRunning = true; },
    addScore(base, preyTier) { this.score += Math.floor(base * (this.tier / preyTier)); HUD.updateScore(this.score); this.checkTierUp(); },
    consumeFood() { this.hunger = Math.min(100, this.hunger + 15); HUD.updateHunger(this.hunger); },
    takeDamage() { if (this.invincible) return; this.hp--; this.invincible = true; setTimeout(() => this.invincible = false, 500); HUD.updateHP(this.hp); if (this.checkDeath()) GameOver.show(); },
    checkDeath() { return this.hp <= 0; },
    tickHunger(delta) { this.hunger -= delta * (100/30); if (this.hunger <= 0) { this.hunger = 0; this.hp -= delta; HUD.updateHP(this.hp); if (this.checkDeath()) GameOver.show(); } HUD.updateHunger(this.hunger); },
    tierUp() { this.tier++; Player.applyTier(this.tier); HUD.updateTier(this.tier); InputManager.vibrateTierUp(); },
    saveHighScore() { if (this.score > this.highScore) { this.highScore = this.score; this.highTier = this.tier; localStorage.setItem('highscore', JSON.stringify({score: this.highScore, tier: this.highTier})); } },
    loadHighScore() { const data = localStorage.getItem('highscore'); if (data) { const parsed = JSON.parse(data); this.highScore = parsed.score || 0; this.highTier = parsed.tier || 0; } MainMenu.updateHighScore(); },
    resetHighScore() { this.highScore = 0; this.highTier = 0; localStorage.removeItem('highscore'); MainMenu.updateHighScore(); }
};

const AudioServer = {
    musicVolume: -3, sfxVolume: 0, musicPlaying: false,
    playMusic(track, fade=1.0) { console.log('Play music:', track); },
    playSfx(name) { console.log('Play SFX:', name); },
    setMusicVolume(db) { this.musicVolume = db; localStorage.setItem('musicVolume', db); },
    setSfxVolume(db) { this.sfxVolume = db; localStorage.setItem('sfxVolume', db); },
    duckMaster(amountDb=-20, duration=0.2) { console.log('Duck master'); },
    restoreMaster(duration=0.2) { console.log('Restore master'); },
    load() { this.musicVolume = parseFloat(localStorage.getItem('musicVolume')) || -3; this.sfxVolume = parseFloat(localStorage.getItem('sfxVolume')) || 0; }
};

const InputManager = {
    moveVector: {x: 0, y: 0}, controlMode: 0, hapticsEnabled: true, gamepadConnected: false, joystickActive: false, joystickCenter: {x: 0, y: 0}, tapTarget: null,
    getMoveVector() { return this.moveVector; },
    setControlMode(mode) { this.controlMode = mode; localStorage.setItem('controlMode', mode); VirtualJoystick.updateVisibility(); },
    setHapticsEnabled(enabled) { this.hapticsEnabled = enabled; localStorage.setItem('haptics', enabled); },
    vibrateEat() { if (this.hapticsEnabled && navigator.vibrate) navigator.vibrate(12); },
    vibrateTierUp() { if (this.hapticsEnabled && navigator.vibrate) navigator.vibrate(12); },
    vibrateDeath() { if (this.hapticsEnabled && navigator.vibrate) navigator.vibrate([0,30,10,30]); },
    load() { this.controlMode = parseInt(localStorage.getItem('controlMode')) || 0; this.hapticsEnabled = localStorage.getItem('haptics') !== 'false'; },
    directionChanged(vec) { this.moveVector = vec; }
};

const Settings = {
    load() { InputManager.load(); AudioServer.load(); },
    save() { localStorage.setItem('settings', JSON.stringify({musicVolume: AudioServer.musicVolume, sfxVolume: AudioServer.sfxVolume, haptics: InputManager.hapticsEnabled, controlMode: InputManager.controlMode})); },
    getMusicVolume() { return AudioServer.musicVolume; },
    getSfxVolume() { return AudioServer.sfxVolume; },
    getHaptics() { return InputManager.hapticsEnabled; },
    getControlMode() { return InputManager.controlMode; }
};

const TierData = {
    tiers: [
        {size: 32, speed: 120, turnRate: 4.0}, {size: 40, speed: 135, turnRate: 4.5},
        {size: 50, speed: 150, turnRate: 5.0}, {size: 64, speed: 170, turnRate: 5.5},
        {size: 80, speed: 190, turnRate: 6.0}, {size: 96, speed: 210, turnRate: 6.5},
        {size: 112, speed: 230, turnRate: 7.0}, {size: 128, speed: 250, turnRate: 7.2},
        {size: 160, speed: 270, turnRate: 7.5}, {size: 192, speed: 285, turnRate: 7.7},
        {size: 224, speed: 295, turnRate: 7.9}, {size: 256, speed: 300, turnRate: 8.0}
    ],
    getTierData(tier) { return this.tiers[Math.max(1, Math.min(12, tier)) - 1]; }
};

const SpeciesData = {
    species: {
        minnow: {tierMin: 1, tierMax: 3, behavior: 'wander', baseScore: 10, color: '#00F5D4'},
        perch: {tierMin: 2, tierMax: 5, behavior: 'flee', baseScore: 25, color: '#00B4D8'},
        bass: {tierMin: 4, tierMax: 7, behavior: 'chase', baseScore: 50, color: '#0077B6'},
        pike: {tierMin: 6, tierMax: 9, behavior: 'ambush', baseScore: 100, color: '#023E8A'},
        shark: {tierMin: 8, tierMax: 11, behavior: 'patrol', baseScore: 200, color: '#FF6B6B'}
    },
    getSpeciesData(name) { return this.species[name]; },
    getRandomForTier(tier) { const valid = Object.entries(this.species).filter(([_, s]) => tier >= s.tierMin && tier <= s.tierMax); if (valid.length === 0) return null; const weights = valid.map(([_, s]) => 1 / (Math.abs(s.tierMin - tier) + 1)); let sum = 0, r = Math.random() * weights.reduce((a,b)=>a+b,0); for (let i=0; i<valid.length; i++) { sum += weights[i]; if (r <= sum) return valid[i]; } return valid[0]; }
};

const Spawner = {
    timer: null, activeFish: [],
    start(playerTier) { this.stop(); this.spawnLoop(playerTier); },
    stop() { if (this.timer) clearTimeout(this.timer); },
    spawnLoop(playerTier) { if (!GameState.gameRunning) return; this.spawnFish(playerTier); const delay = 800 + Math.random() * 700; this.timer = setTimeout(() => this.spawnLoop(playerTier), delay); },
    spawnFish(playerTier) { if (this.activeFish.length >= 30) return; const speciesEntry = SpeciesData.getRandomForTier(playerTier); if (!speciesEntry) return; const [name, data] = speciesEntry; const tier = data.tierMin + Math.floor(Math.random() * (data.tierMax - data.tierMin + 1)); const side = Math.floor(Math.random() * 4); let x, y; const margin = 200; const worldW = 11200, worldH = 7008; switch(side) { case 0: x = -margin; y = Math.random() * worldH; break; case 1: x = worldW + margin; y = Math.random() * worldH; break; case 2: x = Math.random() * worldW; y = -margin; break; case 3: x = Math.random() * worldW; y = worldH + margin; break; } const fish = new Fish(x, y, tier, name, data); this.activeFish.push(fish); fish.onDespawn = () => { const idx = this.activeFish.indexOf(fish); if (idx > -1) this.activeFish.splice(idx, 1); }; },
    update(delta, playerX, playerY) { this.activeFish.forEach(fish => fish.update(delta, playerX, playerY)); }
};

const CameraController = {
    x: 0, y: 0, target: null, smoothing: 0.08, limits: {x: 0, y: 0, w: 11200, h: 7008},
    setTarget(node) { this.target = node; },
    setLimits(rect) { this.limits = rect; },
    setSmoothing(s) { this.smoothing = s; },
    update() { if (!this.target) return; const targetX = this.target.x - canvas.width/2; const targetY = this.target.y - canvas.height/2; this.x += (targetX - this.x) * this.smoothing; this.y += (targetY - this.y) * this.smoothing; this.x = Math.max(this.limits.x, Math.min(this.limits.x + this.limits.w - canvas.width, this.x)); this.y = Math.max(this.limits.y, Math.min(this.limits.y + this.limits.h - canvas.height, this.y)); }
};

class FishBase {
    constructor(x, y, tier, speciesName, speciesData) { this.x = x; this.y = y; this.tier = tier; this.speciesName = speciesName; this.speciesData = speciesData; this.tierData = TierData.getTierData(tier); this.size = this.tierData.size; this.speed = this.tierData.speed; this.turnRate = this.tierData.turnRate; this.rotation = 0; this.targetRotation = 0; this.alive = true; this.despawnTimer = 20; this.spawnX = x; this.spawnY = y; }
    moveToward(targetX, targetY, delta) { const dx = targetX - this.x; const dy = targetY - this.y; const dist = Math.hypot(dx, dy); if (dist < 1) return; this.targetRotation = Math.atan2(dy, dx); let diff = this.targetRotation - this.rotation; while (diff > Math.PI) diff -= 2*Math.PI; while (diff < -Math.PI) diff += 2*Math.PI; this.rotation += diff * Math.min(1, this.turnRate * delta); this.x += Math.cos(this.rotation) * this.speed * delta; this.y += Math.sin(this.rotation) * this.speed * delta; }
    despawnCheck() { this.despawnTimer -= 1/60; const dx = this.x - this.spawnX; const dy = this.y - this.spawnY; if (this.despawnTimer <= 0 || Math.hypot(dx, dy) > Math.max(canvas.width, canvas.height) * 2) { this.alive = false; if (this.onDespawn) this.onDespawn(); } }
}

class Player extends FishBase {
    constructor(x, y) { super(x, y, 1, 'player', {}); this.invincible = false; this.color = '#00F5D4'; }
    update(delta) { if (!GameState.gameRunning) return; const input = InputManager.getMoveVector(); if (input.x !== 0 || input.y !== 0) { const targetX = this.x + input.x * 100; const targetY = this.y + input.y * 100; this.moveToward(targetX, targetY, delta); } GameState.tickHunger(delta); }
    applyTier(tier) { this.tier = tier; this.tierData = TierData.getTierData(tier); this.size = this.tierData.size; this.speed = this.tierData.speed; this.turnRate = this.tierData.turnRate; }
    draw(ctx) { ctx.save(); ctx.translate(this.x, this.y); ctx.rotate(this.rotation); ctx.fillStyle = this.color; ctx.beginPath(); ctx.ellipse(0, 0, this.size/2, this.size/3, 0, 0, Math.PI*2); ctx.fill(); ctx.fillStyle = '#FFF'; ctx.beginPath(); ctx.ellipse(this.size/3, -this.size/6, this.size/8, this.size/10, 0, 0, Math.PI*2); ctx.fill(); ctx.restore(); }
}

class Fish extends FishBase {
    constructor(x, y, tier, speciesName, speciesData) { super(x, y, tier, speciesName, speciesData); this.color = speciesData.color; this.behaviorTimer = 0; this.patrolPoints = []; this.generatePatrol(); }
    generatePatrol() { for (let i=0; i<4; i++) { this.patrolPoints.push({x: Math.random()*11200, y: Math.random()*7008}); } this.patrolIndex = 0; }
    update(delta, playerX, playerY) { if (!this.alive) return; this.behaviorTimer -= delta; const dx = playerX - this.x; const dy = playerY - this.y; const dist = Math.hypot(dx, dy); let targetX = this.x, targetY = this.y; switch(this.speciesData.behavior) { case 'wander': if (this.behaviorTimer <= 0) { targetX = this.x + (Math.random()-0.5)*500; targetY = this.y + (Math.random()-0.5)*500; this.behaviorTimer = 2+Math.random()*3; } break; case 'flee': if (dist < 400) { targetX = this.x - dx/dist*300; targetY = this.y - dy/dist*300; } else if (this.behaviorTimer <= 0) { targetX = this.x + (Math.random()-0.5)*500; targetY = this.y + (Math.random()-0.5)*500; this.behaviorTimer = 2+Math.random()*3; } break; case 'chase': if (this.tier > GameState.tier && dist < 500) { targetX = playerX; targetY = playerY; } else if (this.behaviorTimer <= 0) { targetX = this.x + (Math.random()-0.5)*500; targetY = this.y + (Math.random()-0.5)*500; this.behaviorTimer = 3+Math.random()*4; } break; case 'ambush': if (dist < 300 && this.tier >= GameState.tier) { targetX = playerX; targetY = playerY; this.speed = this.tierData.speed * 1.5; } else { this.speed = this.tierData.speed; if (this.behaviorTimer <= 0) { targetX = this.x + (Math.random()-0.5)*200; targetY = this.y + (Math.random()-0.5)*200; this.behaviorTimer = 4+Math.random()*5; } } break; case 'patrol': targetX = this.patrolPoints[this.patrolIndex].x; targetY = this.patrolPoints[this.patrolIndex].y; if (dist < 400 && this.tier > GameState.tier) { targetX = playerX; targetY = playerY; } if (Math.hypot(this.x-targetX, this.y-targetY) < 100) { this.patrolIndex = (this.patrolIndex+1)%this.patrolPoints.length; } break; } this.moveToward(targetX, targetY, delta); this.despawnCheck(); }
    draw(ctx) { ctx.save(); ctx.translate(this.x, this.y); ctx.rotate(this.rotation); ctx.fillStyle = this.color; ctx.beginPath(); ctx.ellipse(0, 0, this.size/2, this.size/3, 0, 0, Math.PI*2); ctx.fill(); ctx.restore(); }
}

class Hook {
    constructor(x) { this.x = x; this.y = -100; this.state = 'warning'; this.timer = 3; this.width = 8; this.color = '#FF6B6B'; }
    update(delta, playerX, playerY) { if (this.state === 'warning') { this.timer -= delta; if (this.timer <= 0) this.state = 'strike'; } else if (this.state === 'strike') { this.y += 2000 * delta; if (this.y > 7108) this.alive = false; const dx = Math.abs(playerX - this.x); if (dx < this.width/2 + Player.size/2 && this.y > Player.y - Player.size/2 && this.y < Player.y + Player.size/2) { GameState.takeDamage(); InputManager.vibrateDeath(); } } }
    draw(ctx) { ctx.save(); ctx.strokeStyle = this.state === 'warning' ? 'rgba(255,107,107,0.5)' : '#FF6B6B'; ctx.lineWidth = this.width; ctx.beginPath(); ctx.moveTo(this.x, this.y); ctx.lineTo(this.x, this.y + (this.state==='warning'?200:7000)); ctx.stroke(); ctx.restore(); }
}

class Jellyfish {
    constructor(x, y) { this.x = x; this.y = y; this.size = 60; this.color = '#FF6B6B80'; this.driftX = (Math.random()-0.5)*20; this.driftY = (Math.random()-0.5)*20; this.pulse = 0; this.alive = true; }
    update(delta, playerX, playerY) { this.x += this.driftX * delta; this.y += this.driftY * delta; this.pulse += delta * 2; this.size = 50 + Math.sin(this.pulse)*10; const dx = playerX - this.x; const dy = playerY - this.y; const dist = Math.hypot(dx, dy); if (dist < this.size/2 + Player.size/2) { GameState.takeDamage(); const knockback = 200; Player.x += (dx/dist) * knockback; Player.y += (dy/dist) * knockback; InputManager.vibrateDeath(); } }
    draw(ctx) { ctx.save(); ctx.translate(this.x, this.y); ctx.fillStyle = this.color; ctx.beginPath(); ctx.ellipse(0, 0, this.size/2, this.size/3, 0, 0, Math.PI*2); ctx.fill(); for (let i=0; i<4; i++) { const angle = (i/4)*Math.PI*2 + this.pulse; const len = this.size*0.8; ctx.strokeStyle = this.color; ctx.lineWidth = 3; ctx.beginPath(); ctx.moveTo(0,0); ctx.lineTo(Math.cos(angle)*len, Math.sin(angle)*len); ctx.stroke(); } ctx.restore(); }
}

const HUD = {
    updateScore(value) { document.getElementById('score-label').textContent = value.toLocaleString(); },
    updateHunger(pct) { const fill = document.getElementById('hunger-bar-fill'); fill.style.width = pct + '%'; fill.classList.toggle('low', pct <= 20); },
    updateTier(tier) { const icon = document.getElementById('tier-icon'); icon.classList.add('pop'); setTimeout(() => icon.classList.remove('pop'), 200); },
    updateHP(hp) { for (let i=1; i<=3; i++) { const heart = document.getElementById('heart-'+i); heart.classList.toggle('full', i <= hp); heart.classList.toggle('empty', i > hp); heart.classList.remove('shatter', 'blink'); } if (GameState.invincible) { document.querySelectorAll('.heart.full').forEach(h => h.classList.add('blink')); } else { document.querySelectorAll('.heart.full').forEach(h => h.classList.remove('blink')); } }
};

const VirtualJoystick = {
    base: document.getElementById('joystick-base'), stick: document.getElementById('joystick-stick'), active: false, startPos: {x:0,y:0}, deadZone: 0.15,
    init() { this.base.addEventListener('touchstart', e => this.onTouchStart(e), {passive:false}); this.base.addEventListener('touchmove', e => this.onTouchMove(e), {passive:false}); this.base.addEventListener('touchend', e => this.onTouchEnd(e)); document.addEventListener('touchstart', e => this.onGlobalTouchStart(e), {passive:true}); window.addEventListener('gamepadconnected', () => { InputManager.gamepadConnected = true; this.hide(); }); window.addEventListener('gamepaddisconnected', () => { InputManager.gamepadConnected = false; }); },
    onGlobalTouchStart(e) { if (InputManager.controlMode !== 0 || InputManager.gamepadConnected) return; const touch = e.touches[0]; if (touch.clientX < window.innerWidth/3) { this.show(touch.clientX, touch.clientY); } },
    show(x, y) { this.active = true; this.startPos = {x, y}; this.base.style.left = (x - this.base.offsetWidth/2) + 'px'; this.base.style.bottom = (window.innerHeight - y - this.base.offsetHeight/2) + 'px'; this.base.classList.add('visible'); },
    hide() { this.active = false; this.base.classList.remove('visible'); this.stick.style.transform = 'translate(-50%, -50%)'; InputManager.directionChanged({x:0,y:0}); },
    onTouchStart(e) { e.preventDefault(); const touch = e.touches[0]; this.startPos = {x: touch.clientX, y: touch.clientY}; },
    onTouchMove(e) { if (!this.active) return; e.preventDefault(); const touch = e.touches[0]; let dx = touch.clientX - this.startPos.x; let dy = touch.clientY - this.startPos.y; const maxRadius = this.base.offsetWidth/2 * 0.85; const dist = Math.hypot(dx, dy); if (dist > maxRadius) { dx = dx/dist * maxRadius; dy = dy/dist * maxRadius; } this.stick.style.transform = \`translate(calc(-50% + \${dx}px), calc(-50% + \${dy}px))\`; if (dist > maxRadius * this.deadZone) { InputManager.directionChanged({x: dx/maxRadius, y: dy/maxRadius}); } else { InputManager.directionChanged({x:0,y:0}); } },
    onTouchEnd(e) { this.hide(); },
    updateVisibility() { if (InputManager.controlMode !== 0 || InputManager.gamepadConnected) this.hide(); },
    getVector() { return InputManager.moveVector; }
};

const PauseOverlay = {
    el: document.getElementById('pause-overlay'),
    show() { GameState.paused = true; this.el.classList.remove('hidden'); document.getElementById('resume-btn').focus(); },
    hide() { GameState.paused = false; this.el.classList.add('hidden'); },
    onResumePressed() { this.hide(); },
    onRestartPressed() { Gameplay.restart(); },
    onSettingsPressed() { this.hide(); SettingsOverlay.show(); },
    onMenuPressed() { if (confirm('Return to Main Menu?')) { this.hide(); Gameplay.stop(); MainMenu.show(); } }
};

const SettingsOverlay = {
    el: document.getElementById('settings-overlay'),
    show() { this.el.classList.remove('hidden'); this.loadValues(); document.getElementById('settings-close').focus(); },
    hide() { this.el.classList.add('hidden'); Settings.save(); PauseOverlay.show(); },
    loadValues() { document.getElementById('music-slider').value = Math.round((AudioServer.musicVolume + 20) * 5); document.getElementById('music-value').textContent = document.getElementById('music-slider').value + '%'; document.getElementById('sfx-slider').value = Math.round((AudioServer.sfxVolume + 20) * 5); document.getElementById('sfx-value').textContent = document.getElementById('sfx-slider').value + '%'; document.getElementById('haptics-switch').checked = InputManager.hapticsEnabled; document.getElementById('joystick-radio').checked = InputManager.controlMode === 0; document.getElementById('tap-radio').checked = InputManager.controlMode === 1; },
    onSliderChanged() { const musicVal = parseInt(document.getElementById('music-slider').value); const sfxVal = parseInt(document.getElementById('sfx-slider').value); AudioServer.setMusicVolume((musicVal/5)-20); AudioServer.setSfxVolume((sfxVal/5)-20); document.getElementById('music-value').textContent = musicVal + '%'; document.getElementById('sfx-value').textContent = sfxVal + '%'; },
    onHapticsToggled() { InputManager.setHapticsEnabled(document.getElementById('haptics-switch').checked); },
    onControlModeChanged() { const mode = document.getElementById('joystick-radio').checked ? 0 : 1; InputManager.setControlMode(mode); },
    onResetHighScore() { if (confirm('Reset high score?')) { GameState.resetHighScore(); } }
};

const GameOver = {
    el: document.getElementById('game-over-overlay'),
    show(finalScore, tier, fishEaten, time) { document.getElementById('final-score').textContent = finalScore.toLocaleString(); document.getElementById('final-tier').textContent = tier; document.getElementById('final-eaten').textContent = fishEaten; const mins = Math.floor(time/60); const secs = Math.floor(time%60); document.getElementById('final-time').textContent = \`\${mins.toString().padStart(2,'0')}:\${secs.toString().padStart(2,'0')}\`; if (finalScore > GameState.highScore) { document.getElementById('highscore-banner').classList.remove('hidden'); } else { document.getElementById('highscore-banner').classList.add('hidden'); } this.el.classList.remove('hidden'); document.getElementById('play-again-btn').focus(); },
    onPlayAgain() { this.el.classList.add('hidden'); Gameplay.restart(); },
    onMenu() { this.el.classList.add('hidden'); Gameplay.stop(); MainMenu.show(); }
};

const MainMenu = {
    el: document.getElementById('main-menu'),
    show() { GameState.gameRunning = false; this.el.style.display = 'flex'; this.updateHighScore(); document.getElementById('play-btn').focus(); },
    hide() { this.el.style.display = 'none'; },
    updateHighScore() { const line = document.getElementById('highscore-line'); if (GameState.highScore > 0) { line.textContent = \`Best: \${GameState.highScore.toLocaleString()} • Tier \${GameState.highTier}\`; } else { line.textContent = 'Best: — • Tier —'; } },
    onPlay() { this.hide(); Gameplay.start(); },
    onSettings() { this.hide(); SettingsOverlay.show(); },
    onQuit() { if (confirm('Quit game?')) { navigator.app.exitApp ? navigator.app.exitApp() : window.close(); } }
};

const BootScreen = {
    el: document.getElementById('boot-screen'),
    show() { this.el.style.display = 'flex'; setTimeout(() => { this.hide(); MainMenu.show(); }, 1500); this.el.addEventListener('click', () => { this.hide(); MainMenu.show(); }, {once:true}); },
    hide() { this.el.style.display = 'none'; }
};

const Gameplay = {
    canvas: document.getElementById('game-canvas'), ctx: null, player: null, hazards: [], animationId: null, lastTime: 0,
    init() { this.ctx = this.canvas.getContext('2d'); this.resize(); window.addEventListener('resize', () => this.resize()); VirtualJoystick.init(); Settings.load(); GameState.loadHighScore(); },
    resize() { const dpr = window.devicePixelRatio || 1; this.canvas.width = window.innerWidth * dpr; this.canvas.height = window.innerHeight * dpr; this.canvas.style.width = window.innerWidth + 'px'; this.canvas.style.height = window.innerHeight + 'px'; this.ctx.scale(dpr, dpr); CameraController.limits = {x:0, y:0, w:11200, h:7008}; },
    start() { GameState.initNewGame(); this.player = new Player(5600, 3504); CameraController.setTarget(this.player); Spawner.start(1); this.hazards = []; this.spawnHazards(); this.lastTime = performance.now(); GameState.gameRunning = true; this.loop(); },
    restart() { this.stop(); this.start(); },
    stop() { GameState.gameRunning = false; Spawner.stop(); if (this.animationId) cancelAnimationFrame(this.animationId); GameState.saveHighScore(); },
    spawnHazards() { setInterval(() => { if (!GameState.gameRunning) return; if (Math.random() < 0.3) { const x = Math.random() * 11200; this.hazards.push(new Hook(x)); } else { const x = Math.random() * 11200; const y = Math.random() * 7008; this.hazards.push(new Jellyfish(x, y)); } }, 5000); },
    loop(time) { if (!GameState.gameRunning) return; const delta = Math.min((time - this.lastTime) / 1000, 1/30); this.lastTime = time; GameState.time += delta; this.update(delta); this.render(); this.animationId = requestAnimationFrame(t => this.loop(t)); },
    update(delta) { if (GameState.paused) return; this.player.update(delta); Spawner.update(delta, this.player.x, this.player.y); CameraController.update(); this.hazards = this.hazards.filter(h => h.alive && (h.update(delta, this.player.x, this.player.y), true)); Spawner.activeFish = Spawner.activeFish.filter(f => f.alive); },
    render() { const ctx = this.ctx; ctx.setTransform(1,0,0,1,0,0); ctx.clearRect(0,0,this.canvas.width,this.canvas.height); ctx.save(); ctx.translate(-CameraController.x, -CameraController.y); ctx.fillStyle = '#001D3D'; ctx.fillRect(CameraController.x, CameraController.y, this.canvas.width, this.canvas.height); this.drawBackground(ctx); Spawner.activeFish.forEach(fish => fish.draw(ctx)); this.player.draw(ctx); this.hazards.forEach(h => h.draw(ctx)); ctx.restore(); },
    drawBackground(ctx) { const layers = 3; for (let i=0; i<layers; i++) { const offsetX = (CameraController.x * (0.05 + i*0.1)) % 2800; ctx.fillStyle = i===0 ? '#001D3D' : i===1 ? '#003566' : '#0077B6'; ctx.globalAlpha = i===0 ? 1 : i===1 ? 0.6 : 0.4; for (let x=-2800; x<11200+2800; x+=2800) { ctx.fillRect(x-offsetX, 0, 2800, 7008); } } ctx.globalAlpha = 1; }
};

const Player = new Player(0,0);

document.addEventListener('DOMContentLoaded', () => { Gameplay.init(); BootScreen.show(); document.getElementById('play-btn').addEventListener('click', MainMenu.onPlay); document.getElementById('main-settings-btn').addEventListener('click', MainMenu.onSettings); document.getElementById('quit-btn').addEventListener('click', MainMenu.onQuit); document.getElementById('pause-btn').addEventListener('click', PauseOverlay.show); document.getElementById('resume-btn').addEventListener('click', PauseOverlay.onResumePressed); document.getElementById('restart-btn').addEventListener('click', PauseOverlay.onRestartPressed); document.getElementById('settings-btn').addEventListener('click', PauseOverlay.onSettingsPressed); document.getElementById('menu-btn').addEventListener('click', PauseOverlay.onMenuPressed); document.getElementById('music-toggle').addEventListener('click', e => { e.target.classList.toggle('off'); }); document.getElementById('sfx-toggle').addEventListener('click', e => { e.target.classList.toggle('off'); }); document.getElementById('settings-close').addEventListener('click', SettingsOverlay.hide); document.getElementById('music-slider').addEventListener('input', SettingsOverlay.onSliderChanged); document.getElementById('sfx-slider').addEventListener('input', SettingsOverlay.onSliderChanged); document.getElementById('haptics-switch').addEventListener('change', SettingsOverlay.onHapticsToggled); document.getElementById('joystick-radio').addEventListener('change', SettingsOverlay.onControlModeChanged); document.getElementById('tap-radio').addEventListener('change', SettingsOverlay.onControlModeChanged); document.getElementById('reset-highscore-btn').addEventListener('click', SettingsOverlay.onResetHighScore); document.getElementById('play-again-btn').addEventListener('click', GameOver.onPlayAgain); document.getElementById('gameover-menu-btn').addEventListener('click', GameOver.onMenu); document.querySelectorAll('.overlay-backdrop').forEach(bg => bg.addEventListener('click', e => { if (e.target === bg) { if (!document.getElementById('pause-overlay').classList.contains('hidden')) PauseOverlay.onResumePressed(); else if (!document.getElementById('game-over-overlay').classList.contains('hidden')) GameOver.onMenu(); } })); window.addEventListener('gamepadconnected', e => { InputManager.gamepadConnected = true; VirtualJoystick.updateVisibility(); }); window.addEventListener('gamepaddisconnected', e => { InputManager.gamepadConnected = false; VirtualJoystick.updateVisibility(); }); setInterval(() => { if (InputManager.gamepadConnected) { const gp = navigator.getGamepads()[e.gamepad.index]; if (gp) { const x = gp.axes[0]; const y = gp.axes[1]; if (Math.abs(x) > 0.15 || Math.abs(y) > 0.15) InputManager.directionChanged({x, y}); else InputManager.directionChanged({x:0,y:0}); if (gp.buttons[9].pressed) PauseOverlay.show(); } } }, 16); });
        """.trimIndent()
    }
}