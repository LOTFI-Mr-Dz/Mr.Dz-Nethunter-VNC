package com.lotfi.mrdzvnc

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.lotfi.mrdzvnc.net.RfbClient
import com.lotfi.mrdzvnc.net.WireGuardController
import com.lotfi.mrdzvnc.ui.FloatingAccentColor
import com.lotfi.mrdzvnc.ui.VncInputMode
import com.lotfi.mrdzvnc.ui.VncQualityMode
import com.lotfi.mrdzvnc.ui.VncScaleMode
import com.lotfi.mrdzvnc.ui.VncScrollBarMode
import com.lotfi.mrdzvnc.ui.VncSurface
import com.lotfi.mrdzvnc.ui.VncSurfaceController
import java.security.KeyStore
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

// Edit your About information here later:
private const val APP_NAME = "MR. DZ VNC"
private const val APP_VERSION = "1.5"
private const val DEVELOPER_NAME = "LOTFI Mr. Dz"
private const val DEVELOPER_EMAIL = "lotfidz0400@gmail.com"
private const val DEVELOPER_GITHUB = "https://github.com/LOTFI-Mr-Dz"
private const val DEVELOPER_BIO = "I build apps 📱 that look similar to other apps. Why? Simply because there were some bugs 🐞 for ages, so I decided to make my own app that functions better. Although I'm still new, practice makes perfect! 💪"

private val BrandLime = Color(0xFFB6E36B)

private enum class FloatingMenuPage { MAIN, INPUT_MODE, SCALING, SCROLL_BARS, ACCENT_COLOR }
private enum class VncOrientationMode { PORTRAIT, LANDSCAPE, AUTO }

private data class ConnectionProfile(
    val name: String,
    val host: String,
    val port: String,
    val password: String = ""
)

private object ProfileCrypto {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "mrdz_vnc_profile_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH = 12
    private const val TAG_LENGTH_BITS = 128

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encrypt(plain: String): String? {
        if (plain.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
            "enc:" + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Throwable) {
            null
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith("enc:")) return stored
        return try {
            val combined = Base64.decode(stored.removePrefix("enc:"), Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH) return ""
            val iv = combined.copyOfRange(0, IV_LENGTH)
            val ciphertext = combined.copyOfRange(IV_LENGTH, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }
}

private object VncSessionStore {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var tab by mutableIntStateOf(0)
    private val tabHistory = mutableListOf(0)

    var status by mutableStateOf("Not connected")
    var connected by mutableStateOf(false)
    var client by mutableStateOf<RfbClient?>(null)
    var frame by mutableIntStateOf(0)
    var autoReconnectEnabled by mutableStateOf(true)

    var cursorX: Int = 0
    var cursorY: Int = 0
    var cursorValid: Boolean = false

    private var lastHost: String = ""
    private var lastPort: Int = 5900
    private var lastPassword: String = ""
    private var hasActiveSessionTarget: Boolean = false
    private var manualDisconnect: Boolean = false
    private var reconnectJob: Job? = null
    private var lastClipboardText: String = ""
    private var lastScrollDispatchMs: Long = 0L

    fun navigateTo(target: Int) {
        if (target == tab) return
        if (target == 0) {
            tabHistory.clear()
            tabHistory.add(0)
        } else {
            tabHistory.remove(target)
            tabHistory.add(target)
        }
        tab = target
    }

    fun navigateBack() {
        if (tabHistory.size > 1) {
            tabHistory.removeAt(tabHistory.lastIndex)
            tab = tabHistory.last()
        } else {
            tabHistory.clear()
            tabHistory.add(0)
            tab = 0
        }
    }

    fun updateCursor(x: Int, y: Int) {
        cursorX = x
        cursorY = y
        cursorValid = true
    }

    fun scrollRemote(up: Boolean, steps: Int = 4) {
        val active = client ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastScrollDispatchMs < 48L) return
        lastScrollDispatchMs = now
        val x = if (cursorValid) cursorX else active.currentWidth() / 2
        val y = if (cursorValid) cursorY else active.currentHeight() / 2
        active.sendScroll(x, y, up = up, steps = steps)
    }

    fun scrollHorizontal(right: Boolean, steps: Int = 4) {
        val active = client ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastScrollDispatchMs < 48L) return
        lastScrollDispatchMs = now
        val x = if (cursorValid) cursorX else active.currentWidth() / 2
        val y = if (cursorValid) cursorY else active.currentHeight() / 2
        val button = if (right) 64 else 32
        repeat(steps.coerceIn(1, 6)) {
            active.sendPointer(x, y, button)
            active.sendPointer(x, y, 0)
        }
    }

    private fun installClipboard(appContext: Context, session: RfbClient) {
        session.onClipboardText = { clipText ->
            lastClipboardText = clipText
            scope.launch(Dispatchers.Main) {
                try {
                    val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("VNC clipboard", clipText))
                } catch (_: Exception) {}
            }
        }
    }

    fun syncLocalClipboardToRemote(context: Context) {
        val active = client ?: return
        if (!connected || !active.isConnected()) return
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip ?: return
            if (clip.itemCount <= 0) return
            val text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
            if (text.isNotEmpty() && text != lastClipboardText) {
                lastClipboardText = text
                active.sendClipboard(text)
            }
        } catch (_: Exception) {}
    }

    fun pasteClipboardNow(context: Context) {
        val active = client ?: return
        if (!connected || !active.isConnected()) return
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip ?: return
            if (clip.itemCount <= 0) return
            val text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
            if (text.isNotEmpty()) {
                lastClipboardText = text
                active.sendClipboard(text)
                active.sendText(text)
            }
        } catch (_: Exception) {}
    }

    fun onAppResumed(context: Context) {
        val appContext = context.applicationContext
        val active = client
        if (connected && active != null && active.isConnected()) {
            active.requestUpdate(incremental = false)
        } else if (!manualDisconnect && hasActiveSessionTarget && autoReconnectEnabled && reconnectJob?.isActive != true) {
            startReconnectLoop(appContext)
        }
    }

    fun disconnect(message: String = "Disconnected") {
        manualDisconnect = true
        hasActiveSessionTarget = false
        reconnectJob?.cancel()
        reconnectJob = null
        client?.close()
        client = null
        connected = false
        cursorValid = false
        status = message
    }

    fun connect(appContext: Context, host: String, port: Int, password: String) {
        scope.launch {
            reconnectJob?.cancel()
            reconnectJob = null
            client?.close()
            client = null
            connected = false
            status = "Connecting to $host:$port…"

            val next = RfbClient()
            try {
                withContext(Dispatchers.IO) { next.connect(host, port, password) }
                manualDisconnect = false
                hasActiveSessionTarget = true
                lastHost = host
                lastPort = port
                lastPassword = password
                cursorX = next.currentWidth() / 2
                cursorY = next.currentHeight() / 2
                cursorValid = true
                client = next
                connected = true
                frame++
                status = "Connected"
                navigateTo(1)
                installClipboard(appContext, next)
                watchSession(appContext, next)
            } catch (t: Throwable) {
                next.close()
                connected = false
                status = t.message ?: "Connection failed"
            }
        }
    }

    private fun watchSession(appContext: Context, session: RfbClient) {
        session.startUpdates(
            onFrame = { frame++ },
            onDisconnected = { reason ->
                if (!manualDisconnect && client === session) {
                    client = null
                    connected = false
                    status = "Connection lost: $reason"
                    if (autoReconnectEnabled && hasActiveSessionTarget) {
                        startReconnectLoop(appContext)
                    }
                }
            }
        )
    }

    private fun startReconnectLoop(appContext: Context) {
        val hostSnapshot = lastHost
        val portSnapshot = lastPort
        val passwordSnapshot = lastPassword
        if (hostSnapshot.isBlank()) return

        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            for (attempt in 1..5) {
                if (manualDisconnect) return@launch
                status = "Reconnecting ($attempt/5)…"
                delay(if (attempt == 1) 500L else attempt * 1_500L)
                val replacement = RfbClient()
                try {
                    withContext(Dispatchers.IO) {
                        replacement.connect(hostSnapshot, portSnapshot, passwordSnapshot)
                    }
                    if (manualDisconnect) {
                        replacement.close()
                        return@launch
                    }
                    installClipboard(appContext, replacement)
                    client = replacement
                    connected = true
                    frame++
                    status = "Reconnected"
                    watchSession(appContext, replacement)
                    return@launch
                } catch (failure: Throwable) {
                    replacement.close()
                    status = "Reconnect attempt $attempt failed: ${failure.message ?: "network unavailable"}"
                }
            }
            status = "Reconnect stopped after 5 attempts"
        }
    }
}

private fun applySystemBars(activity: Activity, inViewer: Boolean, dark: Boolean, connected: Boolean) {
    val w = activity.window ?: return
    val controller = WindowInsetsControllerCompat(w, w.decorView)
    if (inViewer) {
        WindowCompat.setDecorFitsSystemWindows(w, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = w.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            w.attributes = lp
        }
        @Suppress("DEPRECATION")
        w.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        w.navigationBarColor = android.graphics.Color.TRANSPARENT
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        if (connected) {
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    } else {
        WindowCompat.setDecorFitsSystemWindows(w, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = w.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            w.attributes = lp
        }
        val bar = if (dark) android.graphics.Color.rgb(16, 17, 22) else android.graphics.Color.rgb(236, 239, 244)
        @Suppress("DEPRECATION")
        w.statusBarColor = bar
        @Suppress("DEPRECATION")
        w.navigationBarColor = bar
        controller.show(WindowInsetsCompat.Type.systemBars())
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

private fun parseVncEndpoint(rawHost: String, rawPort: String): Pair<String, Int>? {
    var h = rawHost.trim()
    if (h.isEmpty()) return null
    var portFromHost: Int? = null

    if (h.startsWith("[")) {
        val close = h.indexOf(']')
        if (close < 0) return null
        val addr = h.substring(1, close)
        val rest = h.substring(close + 1).trim()
        if (rest.startsWith(":")) {
            val parsed = rest.substring(1).trim().toIntOrNull() ?: return null
            portFromHost = if (parsed in 0..99) 5900 + parsed else parsed
        } else if (rest.isNotEmpty()) {
            return null
        }
        h = addr
    } else {
        val firstColon = h.indexOf(':')
        val lastColon = h.lastIndexOf(':')
        if (firstColon >= 0 && firstColon == lastColon) {
            val suffix = h.substring(lastColon + 1).trim()
            val parsed = suffix.toIntOrNull() ?: return null
            portFromHost = if (parsed in 0..99) 5900 + parsed else parsed
            h = h.substring(0, lastColon).trim()
        }
    }

    if (h.isEmpty()) return null
    val finalPort = portFromHost ?: rawPort.trim().toIntOrNull() ?: return null
    if (finalPort !in 1..65535) return null
    return h to finalPort
}

private fun readProfiles(preferences: android.content.SharedPreferences): List<ConnectionProfile> = try {
    val array = org.json.JSONArray(preferences.getString("profiles", "[]"))
    (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val name = item.optString("name").trim()
        val host = item.optString("host").trim()
        val port = item.optString("port", "5900")
        val password = ProfileCrypto.decrypt(item.optString("password", ""))
        if (name.isBlank() || host.isBlank()) null else ConnectionProfile(name, host, port, password)
    }
} catch (_: Exception) {
    emptyList()
}

private fun writeProfiles(preferences: android.content.SharedPreferences, profiles: List<ConnectionProfile>): Boolean {
    val array = org.json.JSONArray()
    var allEncrypted = true
    profiles.forEach { profile ->
        val encrypted = ProfileCrypto.encrypt(profile.password)
        if (profile.password.isNotEmpty() && encrypted == null) allEncrypted = false
        array.put(
            org.json.JSONObject()
                .put("name", profile.name)
                .put("host", profile.host)
                .put("port", profile.port)
                .put("password", encrypted ?: "")
        )
    }
    preferences.edit().putString("profiles", array.toString()).apply()
    return allEncrypted
}

private fun inputModeLabel(mode: VncInputMode): String = when (mode) {
    VncInputMode.DIRECT_SWIPE_PAN -> "Direct, Swipe Pan"
    VncInputMode.DIRECT_HOLD_PAN -> "Direct, Hold Pan"
    VncInputMode.SIMULATED_TOUCHPAD -> "Simulated Touchpad"
    VncInputMode.SINGLE_HANDED -> "Single Handed"
}

private fun scaleModeLabel(mode: VncScaleMode): String = when (mode) {
    VncScaleMode.ZOOMABLE -> "Zoomable"
    VncScaleMode.FIT_TO_SCREEN -> "Fit to Screen"
    VncScaleMode.FILL_SCREEN -> "Fill Screen"
    VncScaleMode.ONE_TO_ONE -> "One to One"
}

private fun scrollBarModeLabel(mode: VncScrollBarMode): String = when (mode) {
    VncScrollBarMode.OFF -> "Off"
    VncScrollBarMode.VERTICAL_ONLY -> "Up & Down"
    VncScrollBarMode.HORIZONTAL_ONLY -> "Left & Right"
    VncScrollBarMode.BOTH -> "Both"
}

private fun accentColorLabel(color: FloatingAccentColor): String = when (color) {
    FloatingAccentColor.NORMAL -> "Normal"
    FloatingAccentColor.GREEN -> "Green"
    FloatingAccentColor.RED -> "Red"
}

private fun accentColorValue(color: FloatingAccentColor, dark: Boolean): Color = when (color) {
    FloatingAccentColor.NORMAL -> if (dark) Color(0xFFF1F3F7) else Color(0xFF111418)
    FloatingAccentColor.GREEN -> if (dark) Color(0xFF34D399) else Color(0xFF0E7A4A)
    FloatingAccentColor.RED -> if (dark) Color(0xFFF87171) else Color(0xFFB91C1C)
}

private fun qualityModeLabel(mode: VncQualityMode): String = when (mode) {
    VncQualityMode.AUTO -> "Auto"
    VncQualityMode.FHD_1080P -> "1080p"
    VncQualityMode.QHD_1440P -> "2K (1440p)"
    VncQualityMode.UHD_4K -> "4K UHD"
}

private fun orientationModeLabel(mode: VncOrientationMode): String = when (mode) {
    VncOrientationMode.PORTRAIT -> "Portrait"
    VncOrientationMode.LANDSCAPE -> "Landscape"
    VncOrientationMode.AUTO -> "Auto"
}

@Composable
private fun appTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.primary
)

@Composable
private fun appCardBorder(dark: Boolean): BorderStroke? =
    if (dark) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

private fun openExternalUri(context: Context, uriString: String, fallbackLabel: String, copyValue: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        copyToClipboard(context, fallbackLabel, copyValue)
    }
}

private fun copyToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}

private fun Modifier.tapOrDrag(
    onDrag: (dx: Float, dy: Float) -> Unit,
    onTap: () -> Unit
): Modifier = this.pointerInput(Unit) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var totalDx = 0f
        var totalDy = 0f
        var dragging = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull() ?: break
            if (!change.pressed) {
                if (!dragging) {
                    change.consume()
                    onTap()
                }
                break
            }
            val delta = change.positionChange()
            totalDx += delta.x
            totalDy += delta.y
            if (!dragging && hypot(totalDx, totalDy) > slop) {
                dragging = true
            }
            if (dragging) {
                change.consume()
                onDrag(delta.x, delta.y)
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("mrdz_vnc", Context.MODE_PRIVATE)
        val dark = prefs.getBoolean("dark", true)
        applySystemBars(this, inViewer = VncSessionStore.tab == 1, dark = dark, connected = VncSessionStore.connected)
        setContent { MrDzApp() }
    }

    override fun onResume() {
        super.onResume()
        VncSessionStore.onAppResumed(this)
        val prefs = getSharedPreferences("mrdz_vnc", Context.MODE_PRIVATE)
        applySystemBars(this, inViewer = VncSessionStore.tab == 1, dark = prefs.getBoolean("dark", true), connected = VncSessionStore.connected)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            VncSessionStore.syncLocalClipboardToRemote(this)
            val prefs = getSharedPreferences("mrdz_vnc", Context.MODE_PRIVATE)
            applySystemBars(this, inViewer = VncSessionStore.tab == 1, dark = prefs.getBoolean("dark", true), connected = VncSessionStore.connected)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (VncSessionStore.tab == 1 && VncSessionStore.connected) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        VncSessionStore.scrollRemote(up = true, steps = 4)
                    }
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        VncSessionStore.scrollRemote(up = false, steps = 4)
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

@Composable
private fun MrDzApp() {
    val context = LocalContext.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
    val preferences = remember { context.getSharedPreferences("mrdz_vnc", Context.MODE_PRIVATE) }
    val surfaceController = remember { VncSurfaceController() }

    var dark by remember { mutableStateOf(preferences.getBoolean("dark", true)) }
    var autoReconnect by remember { mutableStateOf(preferences.getBoolean("auto_reconnect", true)) }
    var orientationMode by remember {
        mutableStateOf(
            VncOrientationMode.entries.firstOrNull { it.name == preferences.getString("orientation_mode", "") }
                ?: if (preferences.getBoolean("portrait_lock", true)) VncOrientationMode.PORTRAIT else VncOrientationMode.AUTO
        )
    }
    var displayScale by remember {
        mutableFloatStateOf(if (preferences.getFloat("display_scale", 1f) >= 1.5f) 2f else 1f)
    }
    var scaleMode by remember {
        mutableStateOf(
            VncScaleMode.entries.firstOrNull { it.name == preferences.getString("scale_mode", "") }
                ?: VncScaleMode.ZOOMABLE
        )
    }
    var inputMode by remember {
        mutableStateOf(
            VncInputMode.entries.firstOrNull { it.name == preferences.getString("input_mode", "") }
                ?: VncInputMode.SIMULATED_TOUCHPAD
        )
    }
    var qualityMode by remember {
        mutableStateOf(
            VncQualityMode.entries.firstOrNull { it.name == preferences.getString("quality_mode", "") }
                ?: VncQualityMode.UHD_4K
        )
    }
    var mouseSensitivity by remember { mutableFloatStateOf(preferences.getFloat("mouse_sensitivity", 1.35f)) }
    var cursorScale by remember { mutableFloatStateOf(preferences.getFloat("cursor_scale", 1.0f)) }
    var showCursor by remember { mutableStateOf(preferences.getBoolean("show_cursor", true)) }
    var twoFingerRightClick by remember { mutableStateOf(preferences.getBoolean("two_finger_right_click", true)) }

    // Floating-only controls
    var autoKeyboard by remember { mutableStateOf(preferences.getBoolean("auto_keyboard", false)) }
    var scrollBarMode by remember {
        mutableStateOf(
            VncScrollBarMode.entries.firstOrNull { it.name == preferences.getString("scroll_bar_mode", "") }
                ?: if (preferences.getBoolean("edge_scroll_bar", true)) VncScrollBarMode.VERTICAL_ONLY else VncScrollBarMode.OFF
        )
    }
    var accentColor by remember {
        mutableStateOf(
            FloatingAccentColor.entries.firstOrNull { it.name == preferences.getString("accent_color", "") }
                ?: FloatingAccentColor.NORMAL
        )
    }
    var showCursorPreview by remember { mutableStateOf(preferences.getBoolean("show_cursor_preview", false)) }

    var host by remember { mutableStateOf(preferences.getString("host", "") ?: "") }
    var port by remember { mutableStateOf(preferences.getString("port", "5900") ?: "5900") }
    var profiles by remember { mutableStateOf(readProfiles(preferences)) }
    var password by remember { mutableStateOf("") }

    var floatingMenuOpen by remember { mutableStateOf(false) }
    var floatingMenuPage by remember { mutableStateOf(FloatingMenuPage.MAIN) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    var lastHomeBackMs by remember { mutableLongStateOf(0L) }

    var imeVisible by remember { mutableStateOf(false) }
    var imeHeightPx by remember { mutableIntStateOf(0) }
    var cursorBeforeText by remember { mutableStateOf("") }
    var cursorAfterText by remember { mutableStateOf("") }
    var cursorBubbleX by remember { mutableFloatStateOf(0f) }
    var cursorBubbleY by remember { mutableFloatStateOf(0f) }
    var cursorBubbleVisible by remember { mutableStateOf(false) }
    var ctrlArmed by remember { mutableStateOf(false) }

    val tab = VncSessionStore.tab
    val status = VncSessionStore.status
    val connected = VncSessionStore.connected
    val activeClient = VncSessionStore.client
    val frame = VncSessionStore.frame

    BackHandler(enabled = true) {
        when {
            floatingMenuOpen -> {
                if (floatingMenuPage != FloatingMenuPage.MAIN) floatingMenuPage = FloatingMenuPage.MAIN
                else floatingMenuOpen = false
            }
            showAboutDialog -> showAboutDialog = false
            showExitDialog -> showExitDialog = false
            tab != 0 -> VncSessionStore.navigateBack()
            else -> {
                val now = SystemClock.uptimeMillis()
                if (now - lastHomeBackMs <= 2_000L) {
                    lastHomeBackMs = 0L
                    showExitDialog = true
                } else {
                    lastHomeBackMs = now
                    Toast.makeText(context, "Press back again to exit", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val colors = if (dark) darkColorScheme(
        primary = BrandLime,
        onPrimary = Color(0xFF101116),
        secondary = Color(0xFF8DB7FF),
        onSecondary = Color(0xFF101116),
        background = Color(0xFF101116),
        onBackground = Color(0xFFF3F4F7),
        surface = Color(0xFF1B1D25),
        onSurface = Color(0xFFF3F4F7),
        surfaceVariant = Color(0xFF262A36),
        onSurfaceVariant = Color(0xFFB4B9C7),
        outline = Color(0xFF454B5C),
        outlineVariant = Color(0xFF2F3545),
        error = Color(0xFFFF8A80)
    ) else lightColorScheme(
        primary = Color(0xFF1E4D07),
        onPrimary = Color.White,
        secondary = Color(0xFF164A8A),
        onSecondary = Color.White,
        background = Color(0xFFECEFF4),
        onBackground = Color(0xFF111418),
        surface = Color.White,
        onSurface = Color(0xFF111418),
        surfaceVariant = Color(0xFFDDE3EC),
        onSurfaceVariant = Color(0xFF3A414C),
        outline = Color(0xFF5A6370),
        outlineVariant = Color(0xFFC5CDD8),
        error = Color(0xFFB3261E)
    )

    LaunchedEffect(
        dark, autoReconnect, orientationMode, displayScale, scaleMode, inputMode, qualityMode,
        mouseSensitivity, cursorScale, showCursor, twoFingerRightClick, autoKeyboard, scrollBarMode,
        accentColor, showCursorPreview, host, port
    ) {
        VncSessionStore.autoReconnectEnabled = autoReconnect
        preferences.edit()
            .putBoolean("dark", dark)
            .putBoolean("auto_reconnect", autoReconnect)
            .putString("orientation_mode", orientationMode.name)
            .putFloat("display_scale", displayScale)
            .putString("scale_mode", scaleMode.name)
            .putString("input_mode", inputMode.name)
            .putString("quality_mode", qualityMode.name)
            .putFloat("mouse_sensitivity", mouseSensitivity)
            .putFloat("cursor_scale", cursorScale)
            .putBoolean("show_cursor", showCursor)
            .putBoolean("two_finger_right_click", twoFingerRightClick)
            .putBoolean("auto_keyboard", autoKeyboard)
            .putString("scroll_bar_mode", scrollBarMode.name)
            .putString("accent_color", accentColor.name)
            .putBoolean("show_cursor_preview", showCursorPreview)
            .putString("host", host)
            .putString("port", port)
            .apply()
    }

    LaunchedEffect(tab, dark, connected, orientationMode) {
        if (tab != 1) {
            floatingMenuOpen = false
            floatingMenuPage = FloatingMenuPage.MAIN
            imeVisible = false
            imeHeightPx = 0
            cursorBubbleVisible = false
            ctrlArmed = false
        }
        (view.context as? Activity)?.let { activity ->
            activity.requestedOrientation = when (orientationMode) {
                VncOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                VncOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                VncOrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            }
            applySystemBars(activity, inViewer = tab == 1, dark = dark, connected = connected)
        }
    }

    MaterialTheme(colorScheme = colors) {
        if (tab == 1) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0C0D11))
            ) {
                val containerW = constraints.maxWidth
                val containerH = constraints.maxHeight
                val maxWidthDp = maxWidth
                val maxHeightDp = maxHeight
                val density = LocalDensity.current

                val keyStripDp = if (isLandscape) 30.dp else 36.dp
                val keyStripPx = with(density) { keyStripDp.toPx() }.roundToInt()
                val activeKeyStripPx = if (imeVisible) keyStripPx else 0
                val bottomReservedPx = if (imeVisible) imeHeightPx + keyStripPx else 0
                val imeHeightDp = with(density) { imeHeightPx.toDp() }

                val showVerticalRail = scrollBarMode == VncScrollBarMode.VERTICAL_ONLY || scrollBarMode == VncScrollBarMode.BOTH
                val showHorizontalRail = scrollBarMode == VncScrollBarMode.HORIZONTAL_ONLY || scrollBarMode == VncScrollBarMode.BOTH

                val btnSizeDp = if (isLandscape) 34.dp else 38.dp
                val stackWidthPx = with(density) { btnSizeDp.toPx() }
                val stackHeightPx = with(density) { (btnSizeDp * 2 + 1.dp).toPx() }
                val edgePadPx = with(density) { 10.dp.toPx() }
                val defaultX = remember(containerW, btnSizeDp) { edgePadPx }
                val defaultY = remember(containerH, btnSizeDp) {
                    (containerH - stackHeightPx - with(density) { if (isLandscape) 18.dp.toPx() else 36.dp.toPx() }).coerceAtLeast(edgePadPx)
                }

                var stackOffsetX by remember { mutableFloatStateOf(-1f) }
                var stackOffsetY by remember { mutableFloatStateOf(-1f) }

                val maxStackX = (containerW - stackWidthPx).coerceAtLeast(0f)
                val bottomGuardPx = if (showHorizontalRail && !imeVisible) with(density) { 30.dp.toPx() } else 0f
                val maxStackY = (containerH - bottomReservedPx - bottomGuardPx - stackHeightPx - edgePadPx).coerceAtLeast(edgePadPx)
                val currentX = (if (stackOffsetX < 0f) defaultX else stackOffsetX).coerceIn(0f, maxStackX)
                val currentY = (if (stackOffsetY < 0f) defaultY else stackOffsetY).coerceIn(0f, maxStackY)

                if (connected && activeClient != null) {
                    VncSurface(
                        client = activeClient,
                        controller = surfaceController,
                        modifier = Modifier.fillMaxSize(),
                        frameToken = frame,
                        scaleMode = scaleMode,
                        displayScale = displayScale,
                        inputMode = inputMode,
                        qualityMode = qualityMode,
                        mouseSensitivity = mouseSensitivity,
                        cursorScale = cursorScale,
                        showCursor = showCursor,
                        twoFingerRightClick = twoFingerRightClick,
                        autoKeyboard = autoKeyboard,
                        showCursorPreview = showCursorPreview,
                        accentColor = accentColor,
                        typingBarHeightPx = activeKeyStripPx,
                        ctrlArmed = ctrlArmed,
                        onCtrlConsumed = { ctrlArmed = false },
                        onImeChanged = { visible, heightPx ->
                            imeVisible = visible
                            imeHeightPx = heightPx
                            if (!visible) {
                                ctrlArmed = false
                                cursorBubbleVisible = false
                            }
                        },
                        onCursorContextChanged = { before, after, sx, sy, visible ->
                            cursorBeforeText = before
                            cursorAfterText = after
                            cursorBubbleX = sx
                            cursorBubbleY = sy
                            cursorBubbleVisible = visible
                        },
                        onCursorMoved = { x, y -> VncSessionStore.updateCursor(x, y) },
                        onUserInteract = {
                            if (floatingMenuOpen) {
                                floatingMenuOpen = false
                                floatingMenuPage = FloatingMenuPage.MAIN
                            }
                        }
                    )

                    if (showVerticalRail) {
                        val availableRailH = maxHeightDp - (if (imeVisible) imeHeightDp + keyStripDp + 24.dp else 96.dp)
                        if (availableRailH >= 72.dp) {
                            EdgeScrollRail(
                                isLandscape = isLandscape,
                                accentTint = accentColorValue(accentColor, dark = true),
                                onScroll = { up, steps -> VncSessionStore.scrollRemote(up = up, steps = steps) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = if (isLandscape) 18.dp else 48.dp, end = 4.dp)
                                    .height(availableRailH.coerceAtMost(if (isLandscape) 200.dp else 330.dp))
                            )
                        }
                    }

                    if (showHorizontalRail && !imeVisible) {
                        HorizontalScrollRail(
                            isLandscape = isLandscape,
                            accentTint = accentColorValue(accentColor, dark = true),
                            onScroll = { right, steps -> VncSessionStore.scrollHorizontal(right = right, steps = steps) },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 10.dp, bottom = 6.dp)
                                .width(if (isLandscape) 150.dp else 186.dp)
                        )
                    }

                    if (cursorBubbleVisible && imeVisible) {
                        val bubbleW = 196.dp
                        val bubbleWPx = with(density) { bubbleW.toPx() }
                        val bubbleHPx = with(density) { 26.dp.toPx() }
                        val bx = (cursorBubbleX - bubbleWPx / 2f).coerceIn(8f, (containerW - bubbleWPx - 8f).coerceAtLeast(8f))
                        val by = (cursorBubbleY - bubbleHPx - with(density) { 16.dp.toPx() }).coerceIn(8f, (containerH - bottomReservedPx - bubbleHPx - 8f).coerceAtLeast(8f))
                        Surface(
                            color = Color(0xB8181B22),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, accentColorValue(accentColor, dark = true).copy(alpha = 0.45f)),
                            modifier = Modifier
                                .offset { IntOffset(bx.roundToInt(), by.roundToInt()) }
                                .widthIn(max = maxWidthDp - 16.dp)
                                .width(bubbleW)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = cursorBeforeText,
                                    color = Color(0xFFDDE2EC),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Box(
                                    Modifier
                                        .padding(horizontal = 2.dp)
                                        .width(1.5.dp)
                                        .height(12.dp)
                                        .background(accentColorValue(accentColor, dark = true))
                                )
                                Text(
                                    text = cursorAfterText,
                                    color = Color(0xFF9AA3B5),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.DesktopAccessDisabled,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(if (isLandscape) 40.dp else 56.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "No active VNC session",
                                color = MaterialTheme.colorScheme.onBackground,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = if (isLandscape) 14.sp else 16.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { VncSessionStore.navigateTo(0) }) { Text("Open Home") }
                        }
                    }
                }

                // Quick keys strip above keyboard (no permanent preview bar; optional cursor-following bubble toggle).
                if (imeVisible && connected && activeClient != null) {
                    KeyStripBar(
                        dark = dark,
                        isLandscape = isLandscape,
                        ctrlArmed = ctrlArmed,
                        previewEnabled = showCursorPreview,
                        accentTint = accentColorValue(accentColor, dark = dark),
                        onToggleCtrl = { ctrlArmed = !ctrlArmed },
                        onTogglePreview = { showCursorPreview = !showCursorPreview },
                        onKey = { keysym, clear -> surfaceController.sendKey(keysym, clear) },
                        onHideKeyboard = { surfaceController.hideKeyboard() },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = imeHeightDp)
                            .fillMaxWidth()
                            .height(keyStripDp)
                    )
                }

                if (floatingMenuOpen) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clickable {
                                floatingMenuOpen = false
                                floatingMenuPage = FloatingMenuPage.MAIN
                            }
                    )

                    val popupWidthDp = if (isLandscape) 190.dp else 208.dp
                    val popupWidthPx = with(density) { popupWidthDp.toPx() }
                    val usableHeightPx = (containerH - bottomReservedPx).coerceAtLeast(180)
                    val maxPopupHeightDp = with(density) { (usableHeightPx - edgePadPx * 2f).toDp() }.coerceAtLeast(150.dp)
                    val estimatedPopupHeightPx = minOf(
                        with(density) { (if (isLandscape) 250.dp else 310.dp).toPx() },
                        with(density) { maxPopupHeightDp.toPx() }
                    )
                    val gapPx = with(density) { 8.dp.toPx() }
                    val popupX = (
                        if (currentX + stackWidthPx + gapPx + popupWidthPx <= containerW) {
                            currentX + stackWidthPx + gapPx
                        } else if (currentX - gapPx - popupWidthPx >= 0f) {
                            currentX - gapPx - popupWidthPx
                        } else {
                            (containerW - popupWidthPx) / 2f
                        }
                    ).coerceIn(
                        edgePadPx.coerceAtMost((containerW - popupWidthPx).coerceAtLeast(0f)),
                        (containerW - popupWidthPx - edgePadPx).coerceAtLeast(0f)
                    )
                    val popupY = (currentY - estimatedPopupHeightPx / 2f + stackHeightPx / 2f)
                        .coerceIn(edgePadPx, (usableHeightPx - estimatedPopupHeightPx - edgePadPx).coerceAtLeast(edgePadPx))

                    FloatingSettingsPopup(
                        dark = dark,
                        isLandscape = isLandscape,
                        page = floatingMenuPage,
                        onPageChange = { floatingMenuPage = it },
                        inputMode = inputMode,
                        onSelectInputMode = {
                            inputMode = it
                            floatingMenuOpen = false
                            floatingMenuPage = FloatingMenuPage.MAIN
                        },
                        scaleMode = scaleMode,
                        onSelectScaleMode = {
                            scaleMode = it
                            floatingMenuOpen = false
                            floatingMenuPage = FloatingMenuPage.MAIN
                        },
                        scrollBarMode = scrollBarMode,
                        onSelectScrollBarMode = {
                            scrollBarMode = it
                            floatingMenuOpen = false
                            floatingMenuPage = FloatingMenuPage.MAIN
                        },
                        accentColor = accentColor,
                        onSelectAccentColor = {
                            accentColor = it
                            floatingMenuOpen = false
                            floatingMenuPage = FloatingMenuPage.MAIN
                        },
                        autoKeyboard = autoKeyboard,
                        onToggleAutoKeyboard = { autoKeyboard = !autoKeyboard },
                        onPaste = {
                            floatingMenuOpen = false
                            floatingMenuPage = FloatingMenuPage.MAIN
                            VncSessionStore.pasteClipboardNow(context)
                        },
                        onResetView = {
                            floatingMenuOpen = false
                            floatingMenuPage = FloatingMenuPage.MAIN
                            surfaceController.resetView()
                        },
                        onHome = {
                            floatingMenuOpen = false
                            floatingMenuPage = FloatingMenuPage.MAIN
                            VncSessionStore.navigateTo(0)
                        },
                        onDisconnect = {
                            floatingMenuOpen = false
                            floatingMenuPage = FloatingMenuPage.MAIN
                            VncSessionStore.disconnect("Disconnected")
                        },
                        modifier = Modifier
                            .offset { IntOffset(popupX.roundToInt(), popupY.roundToInt()) }
                            .width(popupWidthDp)
                            .heightIn(max = maxPopupHeightDp)
                    )
                }

                // Smaller, more transparent draggable capsule: 3-dots on top, Keyboard below.
                val capsuleAlpha by animateFloatAsState(
                    targetValue = when {
                        floatingMenuOpen -> 0.92f
                        imeVisible -> 0.65f
                        else -> 0.34f
                    },
                    label = "capsuleAlpha"
                )
                val capsuleBg = if (dark) Color(0xCC1B1E26) else Color(0xD9FFFFFF)
                val capsuleBorder = if (dark) Color(0x663A3F4D) else Color(0x99BAC3D0)
                val capsuleIconTint = accentColorValue(accentColor, dark = dark)
                val kbActiveTint = MaterialTheme.colorScheme.primary

                val moveBy: (Float, Float) -> Unit = { dx, dy ->
                    val baseX = if (stackOffsetX < 0f) defaultX else stackOffsetX
                    val baseY = if (stackOffsetY < 0f) defaultY else stackOffsetY
                    stackOffsetX = (baseX + dx).coerceIn(0f, maxStackX)
                    stackOffsetY = (baseY + dy).coerceIn(0f, maxStackY)
                }

                Surface(
                    color = capsuleBg,
                    shape = RoundedCornerShape(btnSizeDp / 2),
                    border = BorderStroke(1.dp, capsuleBorder),
                    shadowElevation = if (floatingMenuOpen) 4.dp else 1.dp,
                    modifier = Modifier
                        .offset { IntOffset(currentX.roundToInt(), currentY.roundToInt()) }
                        .width(btnSizeDp)
                        .alpha(capsuleAlpha)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(btnSizeDp)
                                .tapOrDrag(
                                    onDrag = moveBy,
                                    onTap = {
                                        floatingMenuPage = FloatingMenuPage.MAIN
                                        floatingMenuOpen = !floatingMenuOpen
                                    }
                                )
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "Menu",
                                tint = capsuleIconTint,
                                modifier = Modifier.size(if (isLandscape) 17.dp else 19.dp)
                            )
                        }
                        HorizontalDivider(color = capsuleBorder, modifier = Modifier.padding(horizontal = 7.dp))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(btnSizeDp)
                                .tapOrDrag(
                                    onDrag = moveBy,
                                    onTap = {
                                        floatingMenuOpen = false
                                        floatingMenuPage = FloatingMenuPage.MAIN
                                        surfaceController.toggleKeyboard(delayMs = 80L)
                                    }
                                )
                        ) {
                            Icon(
                                if (imeVisible) Icons.Default.KeyboardHide else Icons.Default.Keyboard,
                                contentDescription = "Keyboard",
                                tint = if (imeVisible) kbActiveTint else capsuleIconTint,
                                modifier = Modifier.size(if (isLandscape) 16.dp else 18.dp)
                            )
                        }
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    CompactBottomBar(
                        dark = dark,
                        isLandscape = isLandscape,
                        selectedTab = tab,
                        onSelectTab = { VncSessionStore.navigateTo(it) }
                    )
                }
            ) { padding ->
                Crossfade(
                    targetState = tab,
                    animationSpec = tween(durationMillis = 160),
                    label = "tabCrossfade"
                ) { currentTab ->
                    when (currentTab) {
                        0 -> HomeScreen(
                            dark = dark,
                            isLandscape = isLandscape,
                            modifier = Modifier.padding(padding),
                            host = host,
                            setHost = { host = it },
                            port = port,
                            setPort = { port = it },
                            password = password,
                            setPassword = { password = it },
                            status = status,
                            connected = connected,
                            profiles = profiles,
                            onSaveProfile = { profileName ->
                                val cleanName = profileName.trim()
                                val endpoint = parseVncEndpoint(host, port)
                                if (cleanName.isNotEmpty() && host.isNotBlank()) {
                                    val savedHost = endpoint?.first ?: host.trim()
                                    val savedPort = endpoint?.second?.toString() ?: port.trim()
                                    val updated = ConnectionProfile(cleanName, savedHost, savedPort, password)
                                    profiles = (profiles.filterNot { it.name.equals(cleanName, true) } + updated).takeLast(8)
                                    val allEncrypted = writeProfiles(preferences, profiles)
                                    VncSessionStore.status = if (allEncrypted) {
                                        "Saved profile: $cleanName"
                                    } else {
                                        "Saved profile (device keystore unavailable; password not stored)"
                                    }
                                }
                            },
                            onSelectProfile = { profile ->
                                host = profile.host
                                port = profile.port
                                password = profile.password
                                VncSessionStore.status = "Loaded profile: ${profile.name}"
                            },
                            onUseProfile = { profile ->
                                host = profile.host
                                port = profile.port
                                password = profile.password
                                val endpoint = parseVncEndpoint(profile.host, profile.port)
                                if (endpoint == null) {
                                    VncSessionStore.status = "Invalid saved host or port"
                                } else {
                                    VncSessionStore.connect(context.applicationContext, endpoint.first, endpoint.second, profile.password)
                                }
                            },
                            onDeleteProfile = { profile ->
                                profiles = profiles.filterNot { it.name.equals(profile.name, true) }
                                writeProfiles(preferences, profiles)
                                VncSessionStore.status = "Deleted profile: ${profile.name}"
                            },
                            onConnect = {
                                val endpoint = parseVncEndpoint(host, port)
                                if (endpoint == null) {
                                    VncSessionStore.status = "Invalid host or port"
                                } else {
                                    val (cleanHost, parsedPort) = endpoint
                                    host = cleanHost
                                    port = parsedPort.toString()
                                    VncSessionStore.connect(context.applicationContext, cleanHost, parsedPort, password)
                                }
                            },
                            onDisconnect = { VncSessionStore.disconnect("Disconnected") }
                        )

                        else -> SettingsScreen(
                            dark = dark,
                            isLandscape = isLandscape,
                            modifier = Modifier.padding(padding),
                            setDark = { dark = it },
                            autoReconnect = autoReconnect,
                            setAutoReconnect = { autoReconnect = it },
                            orientationMode = orientationMode,
                            setOrientationMode = { orientationMode = it },
                            displayScale = displayScale,
                            setDisplayScale = { displayScale = it },
                            qualityMode = qualityMode,
                            setQualityMode = { qualityMode = it },
                            mouseSensitivity = mouseSensitivity,
                            setMouseSensitivity = { mouseSensitivity = it },
                            cursorScale = cursorScale,
                            setCursorScale = { cursorScale = it },
                            showCursor = showCursor,
                            setShowCursor = { showCursor = it },
                            twoFingerRightClick = twoFingerRightClick,
                            setTwoFingerRightClick = { twoFingerRightClick = it },
                            context = context,
                            onOpenAbout = { showAboutDialog = true }
                        )
                    }
                }
            }
        }

        if (showAboutDialog) {
            AboutDialog(
                context = context,
                onDismiss = { showAboutDialog = false }
            )
        }

        if (showExitDialog) {
            AlertDialog(
                onDismissRequest = { showExitDialog = false },
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                textContentColor = MaterialTheme.colorScheme.onSurface,
                title = { Text("Exit MR. DZ VNC?", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        if (connected) "Active VNC session will be disconnected and the app will close."
                        else "Are you sure you want to close the app?",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showExitDialog = false
                            VncSessionStore.disconnect("Disconnected")
                            (view.context as? Activity)?.finish()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = Color.White
                        )
                    ) { Text("EXIT") }
                },
                dismissButton = {
                    TextButton(onClick = { showExitDialog = false }) { Text("CANCEL") }
                }
            )
        }
    }
}

@Composable
private fun MrDzLogo(
    size: androidx.compose.ui.unit.Dp,
    cornerRadius: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    showBorder: Boolean = true
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color(0xFF000D18))
            .then(
                if (showBorder) {
                    Modifier.border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        shape
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.mrdz_logo),
            contentDescription = APP_NAME,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun SelectablePill(
    label: String,
    selected: Boolean,
    dark: Boolean,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else if (dark) {
        MaterialTheme.colorScheme.outline
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 7.dp else 9.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = if (compact) 11.5.sp else 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AboutContactRow(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = "Copy $label",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
        Icon(
            imageVector = Icons.Default.OpenInNew,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun AboutBodyContent(context: Context) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = DEVELOPER_NAME,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = DEVELOPER_BIO,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        AboutContactRow(
            icon = Icons.Default.Email,
            label = "Email",
            value = DEVELOPER_EMAIL,
            onClick = {
                openExternalUri(
                    context = context,
                    uriString = "mailto:$DEVELOPER_EMAIL",
                    fallbackLabel = "Email",
                    copyValue = DEVELOPER_EMAIL
                )
            },
            onCopy = { copyToClipboard(context, "Email", DEVELOPER_EMAIL) }
        )

        AboutContactRow(
            icon = Icons.Default.Code,
            label = "GitHub",
            value = DEVELOPER_GITHUB,
            onClick = {
                openExternalUri(
                    context = context,
                    uriString = DEVELOPER_GITHUB,
                    fallbackLabel = "GitHub",
                    copyValue = DEVELOPER_GITHUB
                )
            },
            onCopy = { copyToClipboard(context, "GitHub", DEVELOPER_GITHUB) }
        )
    }
}

@Composable
fun AboutDialog(
    onDismiss: () -> Unit,
    context: Context = LocalContext.current
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MrDzLogo(size = 40.dp, cornerRadius = 12.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(APP_NAME, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    Text(
                        text = "Version $APP_VERSION",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = { AboutBodyContent(context = context) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("CLOSE") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    context: Context = LocalContext.current
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("About", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MrDzLogo(size = 48.dp, cornerRadius = 14.dp, showBorder = false)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(APP_NAME, fontWeight = FontWeight.Black, fontSize = 20.sp)
                            Text(
                                text = "Version $APP_VERSION",
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    AboutBodyContent(context = context)
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    dark: Boolean,
    isLandscape: Boolean,
    modifier: Modifier,
    host: String,
    setHost: (String) -> Unit,
    port: String,
    setPort: (String) -> Unit,
    password: String,
    setPassword: (String) -> Unit,
    status: String,
    connected: Boolean,
    profiles: List<ConnectionProfile>,
    onSaveProfile: (String) -> Unit,
    onSelectProfile: (ConnectionProfile) -> Unit,
    onUseProfile: (ConnectionProfile) -> Unit,
    onDeleteProfile: (ConnectionProfile) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var profileName by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val fieldColors = appTextFieldColors()
    val cardBorder = appCardBorder(dark)

    @Composable
    fun QuickConnectionCard() {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            border = cardBorder
        ) {
            Column(Modifier.padding(if (isLandscape) 12.dp else 18.dp)) {
                Text(
                    "Quick connection",
                    fontSize = if (isLandscape) 14.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(if (isLandscape) 8.dp else 14.dp))
                if (isLandscape) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            host,
                            setHost,
                            Modifier.weight(0.72f),
                            label = { Text("VNC host / IP", fontSize = 11.sp) },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                            colors = fieldColors
                        )
                        OutlinedTextField(
                            port,
                            setPort,
                            Modifier.weight(0.28f),
                            label = { Text("Port", fontSize = 11.sp) },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                            colors = fieldColors
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = setPassword,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Password", fontSize = 11.sp) },
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }, modifier = Modifier.size(34.dp)) {
                                Icon(
                                    if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        colors = fieldColors
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showSaveDialog = true },
                            enabled = host.isNotBlank(),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(0.42f).height(42.dp)
                        ) {
                            Text("Save", fontSize = 12.sp, maxLines = 1)
                        }
                        Button(
                            onClick = if (connected) onDisconnect else onConnect,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(0.58f).height(42.dp)
                        ) {
                            Icon(if (connected) Icons.Default.LinkOff else Icons.Default.Bolt, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (connected) "DISCONNECT" else "CONNECT", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    if (connected) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { VncSessionStore.navigateTo(1) },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        ) {
                            Text("RETURN TO VIEWER", fontSize = 11.5.sp)
                        }
                    }
                } else {
                    OutlinedTextField(host, setHost, Modifier.fillMaxWidth(), label = { Text("VNC host / IP") }, singleLine = true, colors = fieldColors)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(port, setPort, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true, colors = fieldColors)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = setPassword,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        colors = fieldColors
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { showSaveDialog = true },
                        enabled = host.isNotBlank(),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save connection profile")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = if (connected) onDisconnect else onConnect,
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Icon(if (connected) Icons.Default.LinkOff else Icons.Default.Bolt, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (connected) "DISCONNECT" else "CONNECT TO VNC", fontWeight = FontWeight.Bold)
                    }
                    if (connected) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { VncSessionStore.navigateTo(1) },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("RETURN TO ACTIVE VIEWER")
                        }
                    }
                }
                Spacer(Modifier.height(if (isLandscape) 6.dp else 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .background(
                                if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                RoundedCornerShape(50)
                            )
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        status,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = if (isLandscape) 11.sp else 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    @Composable
    fun ProfilesSection() {
        Text(
            "SAVED PROFILES",
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            letterSpacing = 1.2.sp
        )
        Spacer(Modifier.height(if (isLandscape) 4.dp else 6.dp))
        if (profiles.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = cardBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "No saved profiles yet",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            profiles.forEach { profile ->
                Card(
                    onClick = { onSelectProfile(profile) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = if (isLandscape) 3.dp else 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = cardBorder
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (isLandscape) 10.dp else 14.dp,
                                end = 4.dp,
                                top = if (isLandscape) 5.dp else 8.dp,
                                bottom = if (isLandscape) 5.dp else 8.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                profile.name,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = if (isLandscape) 12.5.sp else 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val pwTag = if (profile.password.isNotEmpty()) " • PW" else ""
                            Text(
                                "${profile.host}:${profile.port}$pwTag",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = if (isLandscape) 10.5.sp else 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { onUseProfile(profile) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "USE",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (isLandscape) 11.5.sp else 13.sp
                            )
                        }
                        IconButton(
                            onClick = { onDeleteProfile(profile) },
                            modifier = Modifier.size(if (isLandscape) 32.dp else 40.dp)
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete profile",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(if (isLandscape) 17.dp else 20.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (isLandscape) {
        Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MrDzLogo(size = 34.dp, cornerRadius = 10.dp)
                Spacer(Modifier.width(10.dp))
                Text(APP_NAME, fontSize = 17.sp, fontWeight = FontWeight.Black, letterSpacing = 1.0.sp, color = MaterialTheme.colorScheme.onBackground)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1.12f)) { QuickConnectionCard() }
                Column(Modifier.weight(0.88f)) { ProfilesSection() }
            }
        }
    } else {
        Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MrDzLogo(size = 54.dp, cornerRadius = 14.dp)
                Spacer(Modifier.width(12.dp))
                Text(APP_NAME, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.onBackground)
            }
            Spacer(Modifier.height(24.dp))
            QuickConnectionCard()
            if (profiles.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                ProfilesSection()
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = { Text("Save connection profile") },
            text = {
                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text("Profile name") },
                    singleLine = true,
                    colors = fieldColors
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveProfile(profileName)
                    profileName = ""
                    showSaveDialog = false
                }) { Text("SAVE") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("CANCEL") }
            }
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    isLandscape: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = if (isLandscape) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = if (isLandscape) 12.5.sp else 14.sp,
                fontWeight = FontWeight.Medium
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = if (isLandscape) 10.5.sp else 11.5.sp
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsScreen(
    dark: Boolean,
    isLandscape: Boolean,
    modifier: Modifier,
    setDark: (Boolean) -> Unit,
    autoReconnect: Boolean,
    setAutoReconnect: (Boolean) -> Unit,
    orientationMode: VncOrientationMode,
    setOrientationMode: (VncOrientationMode) -> Unit,
    displayScale: Float,
    setDisplayScale: (Float) -> Unit,
    qualityMode: VncQualityMode,
    setQualityMode: (VncQualityMode) -> Unit,
    mouseSensitivity: Float,
    setMouseSensitivity: (Float) -> Unit,
    cursorScale: Float,
    setCursorScale: (Float) -> Unit,
    showCursor: Boolean,
    setShowCursor: (Boolean) -> Unit,
    twoFingerRightClick: Boolean,
    setTwoFingerRightClick: (Boolean) -> Unit,
    context: Context,
    onOpenAbout: () -> Unit
) {
    val cardBorder = appCardBorder(dark)
    val cardPad = if (isLandscape) 12.dp else 16.dp
    val titleSize = if (isLandscape) 13.sp else 15.sp
    val labelSize = if (isLandscape) 11.sp else 12.sp

    @Composable
    fun AppearanceCard() {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            border = cardBorder
        ) {
            Column(Modifier.fillMaxWidth().padding(cardPad)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(if (isLandscape) 18.dp else 20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Appearance & Session", fontWeight = FontWeight.Bold, fontSize = titleSize, color = MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.height(if (isLandscape) 6.dp else 10.dp))
                SettingsSwitchRow(
                    title = "Dark theme",
                    checked = dark,
                    onCheckedChange = setDark,
                    isLandscape = isLandscape
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = "Auto-reconnect",
                    subtitle = "Retry up to 5 times after a disconnect",
                    checked = autoReconnect,
                    onCheckedChange = setAutoReconnect,
                    isLandscape = isLandscape
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(if (isLandscape) 8.dp else 10.dp))
                Text("Orientation", fontSize = labelSize, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VncOrientationMode.entries.forEach { mode ->
                        SelectablePill(
                            label = orientationModeLabel(mode),
                            selected = orientationMode == mode,
                            dark = dark,
                            compact = isLandscape,
                            modifier = Modifier.weight(1f),
                            onClick = { setOrientationMode(mode) }
                        )
                    }
                }
            }
        }
    }

    @Composable
    fun DisplayCard() {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            border = cardBorder
        ) {
            Column(Modifier.fillMaxWidth().padding(cardPad)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.DesktopWindows, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(if (isLandscape) 18.dp else 20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Display", fontWeight = FontWeight.Bold, fontSize = titleSize, color = MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.height(if (isLandscape) 8.dp else 10.dp))
                Text("Resolution preset", fontSize = labelSize, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                val qualityRows = VncQualityMode.entries.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    qualityRows.forEach { rowItems ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowItems.forEach { mode ->
                                SelectablePill(
                                    label = qualityModeLabel(mode),
                                    selected = qualityMode == mode,
                                    dark = dark,
                                    compact = isLandscape,
                                    modifier = Modifier.weight(1f),
                                    onClick = { setQualityMode(mode) }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(if (isLandscape) 10.dp else 12.dp))
                Text("Desktop scale", fontSize = labelSize, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SelectablePill(
                        label = "1× (Normal)",
                        selected = displayScale < 1.5f,
                        dark = dark,
                        compact = isLandscape,
                        modifier = Modifier.weight(1f),
                        onClick = { setDisplayScale(1f) }
                    )
                    SelectablePill(
                        label = "2× (Larger)",
                        selected = displayScale >= 1.5f,
                        dark = dark,
                        compact = isLandscape,
                        modifier = Modifier.weight(1f),
                        onClick = { setDisplayScale(2f) }
                    )
                }
            }
        }
    }

    @Composable
    fun PointerCard() {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            border = cardBorder
        ) {
            Column(Modifier.fillMaxWidth().padding(cardPad)) {
                Text("Pointer & Touch", fontWeight = FontWeight.Bold, fontSize = titleSize, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(if (isLandscape) 6.dp else 10.dp))
                SettingsSwitchRow(
                    title = "Show cursor",
                    checked = showCursor,
                    onCheckedChange = setShowCursor,
                    isLandscape = isLandscape
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = "Two-finger tap right-click",
                    checked = twoFingerRightClick,
                    onCheckedChange = setTwoFingerRightClick,
                    isLandscape = isLandscape
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Cursor speed", fontSize = labelSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(String.format(Locale.US, "%.2f×", mouseSensitivity), fontSize = labelSize, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = mouseSensitivity.coerceIn(0.5f, 3.0f),
                    onValueChange = setMouseSensitivity,
                    valueRange = 0.5f..3.0f
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Cursor size", fontSize = labelSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(String.format(Locale.US, "%.2f×", cursorScale), fontSize = labelSize, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = cursorScale.coerceIn(0.6f, 2.0f),
                    onValueChange = setCursorScale,
                    valueRange = 0.6f..2.0f
                )
            }
        }
    }

    @Composable
    fun AboutCard() {
        Card(
            onClick = onOpenAbout,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            border = cardBorder
        ) {
            Row(
                Modifier.fillMaxWidth().padding(cardPad),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MrDzLogo(
                    size = if (isLandscape) 34.dp else 40.dp,
                    cornerRadius = 10.dp,
                    showBorder = false
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("About $APP_NAME", fontWeight = FontWeight.Bold, fontSize = titleSize, color = MaterialTheme.colorScheme.onSurface)
                    Text("Version $APP_VERSION • $DEVELOPER_NAME", fontSize = labelSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (isLandscape) {
        Column(
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Settings", fontSize = 18.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppearanceCard()
                    DisplayCard()
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PointerCard()
                    WireGuardCard(dark = dark, isLandscape = true, context = context)
                    AboutCard()
                }
            }
        }
    } else {
        Column(
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground)
            AppearanceCard()
            DisplayCard()
            PointerCard()
            WireGuardCard(dark = dark, isLandscape = false, context = context)
            AboutCard()
        }
    }
}

@Composable
private fun WireGuardCard(dark: Boolean, isLandscape: Boolean, context: Context) {
    val scope = rememberCoroutineScope()
    val controller = remember { WireGuardController(context) }
    var configText by remember { mutableStateOf("") }
    var configName by remember { mutableStateOf("No configuration imported") }
    var connected by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Import a .conf file") }

    fun activateTunnel() {
        if (configText.isBlank() || busy) return
        busy = true
        message = "Starting WireGuard…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) { controller.connect(configText) }
                connected = true
                message = "WireGuard tunnel connected."
            } catch (failure: Throwable) {
                connected = false
                message = failure.message ?: "Could not start WireGuard tunnel"
            } finally {
                busy = false
            }
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) activateTunnel()
        else message = "VPN permission was not granted"
    }
    val configPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: error("Unable to read selected file")
                    }
                    withContext(Dispatchers.IO) { com.wireguard.config.Config.parse(text.reader().buffered()) }
                    configText = text
                    configName = uri.lastPathSegment?.substringAfterLast('/') ?: "WireGuard config"
                    message = "Configuration loaded."
                } catch (failure: Throwable) {
                    message = "Invalid configuration: ${failure.message ?: "parse failed"}"
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = appCardBorder(dark)
    ) {
        Column(Modifier.fillMaxWidth().padding(if (isLandscape) 12.dp else 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.VpnKey,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(if (isLandscape) 18.dp else 22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "WireGuard VPN",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = if (isLandscape) 13.sp else 15.sp
                    )
                    Text("Optional", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.5.sp)
                }
                Text(
                    if (connected) "CONNECTED" else "OFF",
                    color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp
                )
            }
            Spacer(Modifier.height(if (isLandscape) 6.dp else 10.dp))
            Text(
                configName,
                fontSize = if (isLandscape) 11.sp else 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                message,
                fontSize = if (isLandscape) 11.sp else 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
            Spacer(Modifier.height(if (isLandscape) 8.dp else 12.dp))
            if (isLandscape) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { configPicker.launch(arrayOf("*/*")) },
                        enabled = !busy && !connected,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(38.dp)
                    ) {
                        Text("IMPORT .CONF", fontSize = 10.5.sp, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            if (connected) {
                                busy = true
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) { controller.disconnect() }
                                        connected = false
                                        message = "WireGuard disconnected"
                                    } catch (failure: Throwable) {
                                        message = failure.message ?: "Disconnect failed"
                                    } finally {
                                        busy = false
                                    }
                                }
                            } else {
                                val permissionIntent = VpnService.prepare(context)
                                if (permissionIntent == null) activateTunnel() else vpnPermissionLauncher.launch(permissionIntent)
                            }
                        },
                        enabled = !busy && (connected || configText.isNotBlank()),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(38.dp)
                    ) {
                        Text(
                            if (busy) "WAIT…" else if (connected) "DISCONNECT" else "CONNECT VPN",
                            fontSize = 10.5.sp,
                            maxLines = 1
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = { configPicker.launch(arrayOf("*/*")) },
                    enabled = !busy && !connected,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("IMPORT WIREGUARD .CONF", fontSize = 12.sp, maxLines = 1)
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        if (connected) {
                            busy = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { controller.disconnect() }
                                    connected = false
                                    message = "WireGuard disconnected"
                                } catch (failure: Throwable) {
                                    message = failure.message ?: "Disconnect failed"
                                } finally {
                                    busy = false
                                }
                            }
                        } else {
                            val permissionIntent = VpnService.prepare(context)
                            if (permissionIntent == null) activateTunnel() else vpnPermissionLauncher.launch(permissionIntent)
                        }
                    },
                    enabled = !busy && (connected || configText.isNotBlank()),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text(
                        if (busy) "WAIT…" else if (connected) "DISCONNECT VPN" else "CONNECT VPN",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactBottomBar(
    dark: Boolean,
    isLandscape: Boolean,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit
) {
    val items = listOf(
        Triple(0, Icons.Default.Home, "Home"),
        Triple(1, Icons.Default.DesktopWindows, "Viewer"),
        Triple(2, Icons.Default.Tune, "Settings")
    )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = appCardBorder(dark)
    ) {
        if (isLandscape) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEach { (id, icon, label) ->
                    val selected = selectedTab == id
                    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                            .clickable { onSelectTab(id) }
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(label, color = tint, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        } else {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                items.forEach { (id, icon, label) ->
                    NavigationBarItem(
                        selected = selectedTab == id,
                        onClick = { onSelectTab(id) },
                        icon = { Icon(icon, null) },
                        label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun EdgeScrollRail(
    isLandscape: Boolean,
    accentTint: Color,
    onScroll: (up: Boolean, steps: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val stepPx = with(density) { 14.dp.toPx() }
    val maxThumbTravelPx = with(density) { 38.dp.toPx() }
    var dragging by remember { mutableStateOf(false) }
    var accumDy by remember { mutableFloatStateOf(0f) }
    var thumbShiftPx by remember { mutableFloatStateOf(0f) }
    val railAlpha by animateFloatAsState(
        targetValue = if (dragging) 0.88f else 0.28f,
        label = "edgeRailAlpha"
    )
    val railWidth = if (isLandscape) 18.dp else 22.dp

    BoxWithConstraints(
        modifier = modifier
            .width(railWidth)
            .alpha(railAlpha),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(11.dp))
                .background(Color(0x9912151C))
                .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(11.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .clickable { onScroll(true, 5) }
            ) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Scroll up", tint = Color.White, modifier = Modifier.size(15.dp))
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                dragging = true
                                accumDy = 0f
                                thumbShiftPx = 0f
                            },
                            onDragEnd = {
                                dragging = false
                                accumDy = 0f
                                thumbShiftPx = 0f
                            },
                            onDragCancel = {
                                dragging = false
                                accumDy = 0f
                                thumbShiftPx = 0f
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                thumbShiftPx = (thumbShiftPx + dragAmount).coerceIn(-maxThumbTravelPx, maxThumbTravelPx)
                                accumDy += dragAmount
                                val absAccum = abs(accumDy)
                                if (absAccum >= stepPx) {
                                    val steps = (absAccum / stepPx).toInt().coerceIn(1, 5)
                                    onScroll(accumDy < 0f, steps)
                                    accumDy -= (if (accumDy > 0f) 1f else -1f) * steps * stepPx
                                }
                            }
                        )
                    }
            ) {
                Box(
                    Modifier
                        .offset { IntOffset(0, thumbShiftPx.roundToInt()) }
                        .width(4.dp)
                        .height(if (isLandscape) 26.dp else 38.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (dragging) accentTint else Color.White)
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .clickable { onScroll(false, 5) }
            ) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Scroll down", tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun HorizontalScrollRail(
    isLandscape: Boolean,
    accentTint: Color,
    onScroll: (right: Boolean, steps: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val stepPx = with(density) { 14.dp.toPx() }
    val maxThumbTravelPx = with(density) { 36.dp.toPx() }
    var dragging by remember { mutableStateOf(false) }
    var accumDx by remember { mutableFloatStateOf(0f) }
    var thumbShiftPx by remember { mutableFloatStateOf(0f) }
    val railAlpha by animateFloatAsState(
        targetValue = if (dragging) 0.88f else 0.28f,
        label = "horizRailAlpha"
    )
    val railHeight = if (isLandscape) 18.dp else 22.dp

    Box(
        modifier = modifier
            .height(railHeight)
            .alpha(railAlpha)
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0x9912151C))
            .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(11.dp))
    ) {
        Row(
            Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(24.dp)
                    .fillMaxHeight()
                    .clickable { onScroll(false, 4) }
            ) {
                Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Scroll left", tint = Color.White, modifier = Modifier.size(15.dp))
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragging = true
                                accumDx = 0f
                                thumbShiftPx = 0f
                            },
                            onDragEnd = {
                                dragging = false
                                accumDx = 0f
                                thumbShiftPx = 0f
                            },
                            onDragCancel = {
                                dragging = false
                                accumDx = 0f
                                thumbShiftPx = 0f
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                thumbShiftPx = (thumbShiftPx + dragAmount).coerceIn(-maxThumbTravelPx, maxThumbTravelPx)
                                accumDx += dragAmount
                                val absAccum = abs(accumDx)
                                if (absAccum >= stepPx) {
                                    val steps = (absAccum / stepPx).toInt().coerceIn(1, 5)
                                    onScroll(accumDx > 0f, steps)
                                    accumDx -= (if (accumDx > 0f) 1f else -1f) * steps * stepPx
                                }
                            }
                        )
                    }
            ) {
                Box(
                    Modifier
                        .offset { IntOffset(thumbShiftPx.roundToInt(), 0) }
                        .height(4.dp)
                        .width(if (isLandscape) 26.dp else 36.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (dragging) accentTint else Color.White)
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(24.dp)
                    .fillMaxHeight()
                    .clickable { onScroll(true, 4) }
            ) {
                Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Scroll right", tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun KeyStripBar(
    dark: Boolean,
    isLandscape: Boolean,
    ctrlArmed: Boolean,
    previewEnabled: Boolean,
    accentTint: Color,
    onToggleCtrl: () -> Unit,
    onTogglePreview: () -> Unit,
    onKey: (Int, Boolean) -> Unit,
    onHideKeyboard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (dark) Color(0xDC1B1E27) else Color(0xE6FFFFFF)
    val border = if (dark) Color(0x663A4152) else Color(0x99BAC3D0)
    val textColor = if (dark) Color(0xFFF3F4F7) else Color(0xFF111418)

    @Composable
    fun KeyChip(label: String, active: Boolean = false, onClick: () -> Unit) {
        val chipBg = if (active) accentTint else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
        val chipFg = if (active) Color(0xFF101116) else textColor
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(chipBg)
                .clickable(onClick = onClick)
                .padding(horizontal = if (isLandscape) 6.dp else 7.dp, vertical = 4.dp)
        ) {
            Text(label, fontSize = if (isLandscape) 10.sp else 11.sp, fontWeight = FontWeight.SemiBold, color = chipFg)
        }
    }

    Surface(color = bg, border = BorderStroke(1.dp, border), modifier = modifier) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(
                if (previewEnabled) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                contentDescription = "Cursor text bubble",
                tint = if (previewEnabled) accentTint else textColor.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(20.dp)
                    .clickable(onClick = onTogglePreview)
            )
            KeyChip("Esc") { onKey(0xFF1B, false) }
            KeyChip("Tab") { onKey(0xFF09, false) }
            KeyChip("Ctrl", active = ctrlArmed, onClick = onToggleCtrl)
            KeyChip("←") { onKey(0xFF51, false) }
            KeyChip("↑") { onKey(0xFF52, false) }
            KeyChip("↓") { onKey(0xFF54, false) }
            KeyChip("→") { onKey(0xFF53, false) }
            KeyChip("⏎") { onKey(0xFF0D, true) }
            Icon(
                Icons.Default.KeyboardHide,
                contentDescription = "Hide keyboard",
                tint = textColor.copy(alpha = 0.75f),
                modifier = Modifier
                    .size(20.dp)
                    .clickable(onClick = onHideKeyboard)
            )
        }
    }
}

@Composable
private fun FloatingSettingsPopup(
    dark: Boolean,
    isLandscape: Boolean,
    page: FloatingMenuPage,
    onPageChange: (FloatingMenuPage) -> Unit,
    inputMode: VncInputMode,
    onSelectInputMode: (VncInputMode) -> Unit,
    scaleMode: VncScaleMode,
    onSelectScaleMode: (VncScaleMode) -> Unit,
    scrollBarMode: VncScrollBarMode,
    onSelectScrollBarMode: (VncScrollBarMode) -> Unit,
    accentColor: FloatingAccentColor,
    onSelectAccentColor: (FloatingAccentColor) -> Unit,
    autoKeyboard: Boolean,
    onToggleAutoKeyboard: () -> Unit,
    onPaste: () -> Unit,
    onResetView: () -> Unit,
    onHome: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (dark) Color(0xCC1E222B) else Color(0xE0FFFFFF)
    val border = if (dark) Color(0x663A3F4D) else Color(0x99BAC3D0)
    val text = if (dark) Color(0xFFF1F3F7) else Color(0xFF111418)
    val muted = if (dark) Color(0xFFB0B6C6) else Color(0xFF424A56)
    val activeTint = accentColorValue(accentColor, dark = dark)
    val danger = if (dark) Color(0xFFFF8A80) else Color(0xFFB3261E)
    val itemVPad = if (isLandscape) 6.dp else 8.dp
    val titleSize = if (isLandscape) 12.sp else 13.sp
    val subSize = if (isLandscape) 9.5.sp else 10.5.sp

    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, border),
        shadowElevation = 4.dp,
        modifier = modifier
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (isLandscape) 4.dp else 6.dp)
        ) {
            when (page) {
                FloatingMenuPage.MAIN -> {
                    PopupMenuItem("Input Mode", inputModeLabel(inputMode), text, muted, itemVPad, titleSize, subSize) {
                        onPageChange(FloatingMenuPage.INPUT_MODE)
                    }
                    PopupMenuItem("Scaling", scaleModeLabel(scaleMode), text, muted, itemVPad, titleSize, subSize) {
                        onPageChange(FloatingMenuPage.SCALING)
                    }
                    PopupMenuItem("Scroll Bars", scrollBarModeLabel(scrollBarMode), text, muted, itemVPad, titleSize, subSize) {
                        onPageChange(FloatingMenuPage.SCROLL_BARS)
                    }
                    PopupMenuItem("Icon Color", accentColorLabel(accentColor), activeTint, muted, itemVPad, titleSize, subSize) {
                        onPageChange(FloatingMenuPage.ACCENT_COLOR)
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleAutoKeyboard)
                            .padding(horizontal = 12.dp, vertical = itemVPad),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto Keyboard", color = text, fontSize = titleSize, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Switch(
                            checked = autoKeyboard,
                            onCheckedChange = { onToggleAutoKeyboard() },
                            modifier = Modifier.height(26.dp)
                        )
                    }
                    HorizontalDivider(color = border, modifier = Modifier.padding(vertical = 3.dp))
                    PopupMenuItem("Paste Clipboard", null, text, muted, itemVPad, titleSize, subSize, onClick = onPaste)
                    PopupMenuItem("Reset View", null, text, muted, itemVPad, titleSize, subSize, onClick = onResetView)
                    HorizontalDivider(color = border, modifier = Modifier.padding(vertical = 3.dp))
                    PopupMenuItem("Home", null, text, muted, itemVPad, titleSize, subSize, onClick = onHome)
                    PopupMenuItem("Disconnect", null, danger, muted, itemVPad, titleSize, subSize, onClick = onDisconnect)
                }

                FloatingMenuPage.INPUT_MODE -> {
                    PopupHeader("Input Mode", muted, border, itemVPad, titleSize) { onPageChange(FloatingMenuPage.MAIN) }
                    VncInputMode.entries.forEach { mode ->
                        PopupRadioItem(inputModeLabel(mode), inputMode == mode, text, muted, activeTint, itemVPad, titleSize) {
                            onSelectInputMode(mode)
                        }
                    }
                }

                FloatingMenuPage.SCALING -> {
                    PopupHeader("Scaling", muted, border, itemVPad, titleSize) { onPageChange(FloatingMenuPage.MAIN) }
                    VncScaleMode.entries.forEach { mode ->
                        PopupRadioItem(scaleModeLabel(mode), scaleMode == mode, text, muted, activeTint, itemVPad, titleSize) {
                            onSelectScaleMode(mode)
                        }
                    }
                }

                FloatingMenuPage.SCROLL_BARS -> {
                    PopupHeader("Scroll Bars", muted, border, itemVPad, titleSize) { onPageChange(FloatingMenuPage.MAIN) }
                    VncScrollBarMode.entries.forEach { mode ->
                        PopupRadioItem(scrollBarModeLabel(mode), scrollBarMode == mode, text, muted, activeTint, itemVPad, titleSize) {
                            onSelectScrollBarMode(mode)
                        }
                    }
                }

                FloatingMenuPage.ACCENT_COLOR -> {
                    PopupHeader("Icon Color", muted, border, itemVPad, titleSize) { onPageChange(FloatingMenuPage.MAIN) }
                    FloatingAccentColor.entries.forEach { color ->
                        PopupRadioItem(accentColorLabel(color), accentColor == color, text, muted, accentColorValue(color, dark = dark), itemVPad, titleSize) {
                            onSelectAccentColor(color)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PopupHeader(
    title: String,
    mutedColor: Color,
    borderColor: Color,
    verticalPad: androidx.compose.ui.unit.Dp,
    fontSize: androidx.compose.ui.unit.TextUnit,
    onBack: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onBack)
            .padding(horizontal = 12.dp, vertical = verticalPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("‹  ", color = mutedColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(title, color = mutedColor, fontSize = fontSize, fontWeight = FontWeight.SemiBold)
    }
    HorizontalDivider(color = borderColor)
}

@Composable
private fun PopupMenuItem(
    title: String,
    subtitle: String?,
    textColor: Color,
    mutedColor: Color,
    verticalPad: androidx.compose.ui.unit.Dp,
    titleSize: androidx.compose.ui.unit.TextUnit,
    subSize: androidx.compose.ui.unit.TextUnit,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = verticalPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = textColor, fontSize = titleSize, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, color = mutedColor, fontSize = subSize)
            }
        }
        if (subtitle != null) {
            Text("›", color = mutedColor, fontSize = 16.sp)
        }
    }
}

@Composable
private fun PopupRadioItem(
    label: String,
    selected: Boolean,
    textColor: Color,
    mutedColor: Color,
    activeColor: Color,
    verticalPad: androidx.compose.ui.unit.Dp,
    fontSize: androidx.compose.ui.unit.TextUnit,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = verticalPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = textColor, fontSize = fontSize, modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .border(2.dp, if (selected) activeColor else mutedColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(activeColor, CircleShape)
                )
            }
        }
    }
}