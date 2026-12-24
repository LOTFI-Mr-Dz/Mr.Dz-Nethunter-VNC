package com.lotfi.mrdzvnc.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.lotfi.mrdzvnc.display.DisplayGeometry
import com.lotfi.mrdzvnc.net.RfbClient
import kotlin.math.abs
import kotlin.math.hypot

enum class VncScaleMode { ZOOMABLE, FIT_TO_SCREEN, FILL_SCREEN, ONE_TO_ONE }
enum class VncInputMode { DIRECT_SWIPE_PAN, DIRECT_HOLD_PAN, SIMULATED_TOUCHPAD, SINGLE_HANDED }
enum class VncQualityMode { AUTO, FHD_1080P, QHD_1440P, UHD_4K }
enum class VncScrollBarMode { OFF, VERTICAL_ONLY, HORIZONTAL_ONLY, BOTH }
enum class FloatingAccentColor { NORMAL, GREEN, RED }

class VncSurfaceController {
    internal var view: VncCanvasView? = null

    fun resetView() {
        view?.resetView()
    }

    fun showKeyboard(delayMs: Long = 0L) {
        val target = view ?: return
        if (!target.isAttachedToWindow) return
        val action = Runnable {
            if (!target.isAttachedToWindow) return@Runnable
            target.requestFocus()
            target.markTypingCursor(true)
            val imm = target.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)
        }
        if (delayMs > 0L) target.postDelayed(action, delayMs) else target.post(action)
    }

    fun hideKeyboard() {
        val target = view ?: return
        val imm = target.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(target.windowToken, 0)
    }

    fun toggleKeyboard(delayMs: Long = 0L) {
        val target = view ?: return
        if (!target.isAttachedToWindow) return
        val imm = target.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        val imeVisible = ViewCompat.getRootWindowInsets(target)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (imeVisible) {
            imm.hideSoftInputFromWindow(target.windowToken, 0)
        } else {
            showKeyboard(delayMs)
        }
    }

    fun sendKey(keysym: Int, clearPreview: Boolean = false) {
        view?.sendSpecialKey(keysym, clearPreview)
    }

    fun clearPreview() {
        view?.clearTypedPreview()
    }
}

@Composable
fun VncSurface(
    client: RfbClient,
    controller: VncSurfaceController,
    modifier: Modifier = Modifier,
    frameToken: Int = 0,
    scaleMode: VncScaleMode = VncScaleMode.ZOOMABLE,
    displayScale: Float = 1f,
    inputMode: VncInputMode = VncInputMode.SIMULATED_TOUCHPAD,
    qualityMode: VncQualityMode = VncQualityMode.AUTO,
    mouseSensitivity: Float = 1.35f,
    cursorScale: Float = 1.0f,
    showCursor: Boolean = true,
    twoFingerRightClick: Boolean = true,
    autoKeyboard: Boolean = false,
    showCursorPreview: Boolean = false,
    accentColor: FloatingAccentColor = FloatingAccentColor.NORMAL,
    typingBarHeightPx: Int = 0,
    ctrlArmed: Boolean = false,
    onCtrlConsumed: () -> Unit = {},
    onImeChanged: (Boolean, Int) -> Unit = { _, _ -> },
    onCursorContextChanged: (before: String, after: String, screenX: Float, screenY: Float, visible: Boolean) -> Unit = { _, _, _, _, _ -> },
    onCursorMoved: (Int, Int) -> Unit = { _, _ -> },
    onUserInteract: () -> Unit = {}
) {
    AndroidView(
        modifier = modifier.clipToBounds(),
        factory = { context ->
            VncCanvasView(context, client).also { controller.view = it }
        },
        update = { view ->
            controller.view = view
            view.setClient(client)
            view.configure(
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
                typingBarHeightPx = typingBarHeightPx,
                ctrlArmed = ctrlArmed,
                onCtrlConsumed = onCtrlConsumed,
                onImeChanged = onImeChanged,
                onCursorContextChanged = onCursorContextChanged,
                onCursorMoved = onCursorMoved,
                onUserInteract = onUserInteract
            )
            if (frameToken >= 0) view.invalidate()
        }
    )
}

internal class VncCanvasView(context: Context, private var client: RfbClient) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val bgPaint = Paint().apply {
        color = 0xFF0C0D11.toInt()
        style = Paint.Style.FILL
    }
    private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE6FFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val cursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xEE101116.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val textCursorOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC101116.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val textCursorInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val longRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB6E36B.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
    }
    private val cursorPath = Path()

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong().coerceAtLeast(320L)
    private val doubleTapSlop = ViewConfiguration.get(context).scaledDoubleTapSlop.toFloat()
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong().coerceAtLeast(430L)

    private var scaleMode = VncScaleMode.ZOOMABLE
    private var displayScale = 1f
    private var inputMode = VncInputMode.SIMULATED_TOUCHPAD
    private var qualityMode = VncQualityMode.AUTO
    private var mouseSensitivity = 1.35f
    private var cursorScale = 1.0f
    private var showCursor = true
    private var twoFingerRightClick = true
    private var autoKeyboard = false
    private var showCursorPreview = false
    private var accentColor = FloatingAccentColor.NORMAL
    private var typingBarHeightPx = 0
    private var ctrlArmed = false
    private var onCtrlConsumed: () -> Unit = {}
    private var onImeChanged: (Boolean, Int) -> Unit = { _, _ -> }
    private var onCursorContextChanged: (String, String, Float, Float, Boolean) -> Unit = { _, _, _, _, _ -> }
    private var onCursorMoved: (Int, Int) -> Unit = { _, _ -> }
    private var onUserInteract: () -> Unit = {}

    private var imeInsetBottomPx = 0
    private var imeVisible = false
    private var isTypingCursor = false
    private var lastPointerMoveMs = 0L
    private var isHandCursor = false

    private val beforeBuffer = StringBuilder()
    private val afterBuffer = StringBuilder()
    private var composingText = ""
    private var lastDrawOx = 0f
    private var lastDrawOy = 0f
    private var lastDrawSx = 1f
    private var lastDrawSy = 1f

    private var zoomLevel = 1f
    private var panX = 0f
    private var panY = 0f

    private var cursorX = 0f
    private var cursorY = 0f
    private var cursorInitialized = false

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var didMove = false
    private var longPressFired = false
    private var isDragging = false
    private var isScaling = false
    private var multiTouchGesture = false
    private var didTwoFingerMove = false
    private var twoFingerDownTime = 0L
    private var twoFingerStartX = 0f
    private var twoFingerStartY = 0f
    private var lastTwoFingerX = 0f
    private var lastTwoFingerY = 0f
    private var scrollAccumulator = 0f
    private var lastScrollSendMs = 0L

    private var lastTapTimeMs = 0L
    private var lastTapScreenX = 0f
    private var lastTapScreenY = 0f
    private var lastTapRemoteX = 0
    private var lastTapRemoteY = 0

    private var lastResizeWidth = 0
    private var lastResizeHeight = 0
    private var longPressRunnable: Runnable? = null
    private var autoKbRunnable: Runnable? = null
    private var hoverDetectRunnable: Runnable? = null

    private val patchWidth = 84
    private val patchHeight = 44

    init {
        isFocusable = true
        isFocusableInTouchMode = true

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val visible = insets.isVisible(WindowInsetsCompat.Type.ime()) && ime > 0
            val changed = (ime != imeInsetBottomPx) || (visible != imeVisible)
            imeInsetBottomPx = ime
            imeVisible = visible
            if (!visible) {
                isTypingCursor = false
            }
            if (changed) {
                onImeChanged(visible, ime)
                if (visible) {
                    isTypingCursor = true
                    ensureCursorVisibleAboveKeyboard()
                } else {
                    settlePan()
                }
                emitCursorContext()
                invalidate()
            }
            insets
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
    }

    fun markTypingCursor(active: Boolean) {
        isTypingCursor = active
        if (active) {
            lastPointerMoveMs = 0L
            isHandCursor = false
        }
        emitCursorContext()
        invalidate()
    }

    fun clearTypedPreview() {
        beforeBuffer.clear()
        afterBuffer.clear()
        composingText = ""
        emitCursorContext()
    }

    private fun pushBeforeText(delta: String) {
        if (delta.isEmpty()) return
        for (ch in delta) {
            when (ch) {
                '\n', '\r' -> beforeBuffer.clear()
                '\b' -> dropLastCodePoint(beforeBuffer)
                else -> beforeBuffer.append(ch)
            }
        }
        trimBuffer(beforeBuffer, maxChars = 48)
        emitCursorContext()
    }

    private fun shiftAfterToBefore(count: Int) {
        if (count <= 0 || afterBuffer.isEmpty()) return
        repeat(count) {
            if (afterBuffer.isEmpty()) return@repeat
            val ch = afterBuffer[0]
            afterBuffer.deleteCharAt(0)
            beforeBuffer.append(ch)
        }
        trimBuffer(beforeBuffer, maxChars = 48)
        trimBuffer(afterBuffer, maxChars = 48)
        emitCursorContext()
    }

    private fun shiftBeforeToAfter(count: Int) {
        if (count <= 0 || beforeBuffer.isEmpty()) return
        repeat(count) {
            if (beforeBuffer.isEmpty()) return@repeat
            val last = beforeBuffer.length - 1
            val ch = beforeBuffer[last]
            beforeBuffer.deleteCharAt(last)
            afterBuffer.insert(0, ch)
        }
        trimBuffer(beforeBuffer, maxChars = 48)
        trimBuffer(afterBuffer, maxChars = 48)
        emitCursorContext()
    }

    private fun dropLastCodePoints(buffer: StringBuilder, count: Int) {
        if (count <= 0 || buffer.isEmpty()) return
        repeat(count) { dropLastCodePoint(buffer) }
        emitCursorContext()
    }

    private fun dropLastCodePoint(sb: StringBuilder) {
        if (sb.isEmpty()) return
        val lastIdx = sb.length - 1
        if (lastIdx > 0 && Character.isLowSurrogate(sb[lastIdx]) && Character.isHighSurrogate(sb[lastIdx - 1])) {
            sb.delete(lastIdx - 1, sb.length)
        } else {
            sb.deleteCharAt(lastIdx)
        }
    }

    private fun trimBuffer(sb: StringBuilder, maxChars: Int) {
        if (sb.length > maxChars) {
            sb.delete(0, sb.length - maxChars)
        }
    }

    private fun emitCursorContext() {
        val active = showCursorPreview && (imeVisible || isTypingCursor)
        if (!active) {
            onCursorContextChanged("", "", 0f, 0f, false)
            return
        }
        val beforeTail = beforeBuffer.toString().takeLast(24) + composingText
        val afterHead = afterBuffer.toString().take(24)
        val sx = lastDrawOx + cursorX * lastDrawSx
        val sy = lastDrawOy + cursorY * lastDrawSy
        val hasContent = beforeTail.isNotEmpty() || afterHead.isNotEmpty()
        onCursorContextChanged(beforeTail, afterHead, sx, sy, hasContent)
    }

    fun sendSpecialKey(keysym: Int, clearPreview: Boolean = false) {
        isTypingCursor = true
        lastPointerMoveMs = 0L
        isHandCursor = false
        if (ctrlArmed && keysym != 0xFFE3) {
            client.sendKey(0xFFE3, true)
            client.sendKey(keysym, true)
            client.sendKey(keysym, false)
            client.sendKey(0xFFE3, false)
            ctrlArmed = false
            onCtrlConsumed()
        } else {
            client.sendKey(keysym, true)
            client.sendKey(keysym, false)
        }
        if (clearPreview) {
            clearTypedPreview()
        } else {
            when (keysym) {
                0xFF08 -> dropLastCodePoints(beforeBuffer, 1)
                0xFFFF -> dropLastCodePoints(afterBuffer, 1)
                0xFF51 -> shiftBeforeToAfter(1)
                0xFF53 -> shiftAfterToBefore(1)
                0xFF0D -> beforeBuffer.clear()
            }
        }
        ensureCursorVisibleAboveKeyboard()
        emitCursorContext()
        invalidate()
    }

    private fun sendTextRespectingCtrl(text: String) {
        if (text.isEmpty()) return
        isTypingCursor = true
        lastPointerMoveMs = 0L
        isHandCursor = false
        if (ctrlArmed) {
            val first = text[0]
            val keysym = if (first.code <= 0xFF) first.lowercaseChar().code else (0x01000000 or first.code)
            client.sendKey(0xFFE3, true)
            client.sendKey(keysym, true)
            client.sendKey(keysym, false)
            client.sendKey(0xFFE3, false)
            ctrlArmed = false
            onCtrlConsumed()
            if (text.length > 1) {
                val rest = text.substring(1)
                client.sendText(rest)
                pushBeforeText(rest)
            }
        } else {
            client.sendText(text)
            pushBeforeText(text)
        }
        ensureCursorVisibleAboveKeyboard()
        invalidate()
    }

    fun setClient(nextClient: RfbClient) {
        if (client === nextClient) return
        cancelPendingLongPress()
        cancelAutoKeyboard()
        cancelHoverDetection()
        client = nextClient
        zoomLevel = 1f
        panX = 0f
        panY = 0f
        isDragging = false
        longPressFired = false
        didMove = false
        isHandCursor = false
        cursorInitialized = false
        lastResizeWidth = 0
        lastResizeHeight = 0
        clearTypedPreview()
        if (width > 0 && height > 0) requestViewportSize(width, height)
        invalidate()
    }

    fun configure(
        scaleMode: VncScaleMode,
        displayScale: Float,
        inputMode: VncInputMode,
        qualityMode: VncQualityMode,
        mouseSensitivity: Float,
        cursorScale: Float,
        showCursor: Boolean,
        twoFingerRightClick: Boolean,
        autoKeyboard: Boolean,
        showCursorPreview: Boolean,
        accentColor: FloatingAccentColor,
        typingBarHeightPx: Int,
        ctrlArmed: Boolean,
        onCtrlConsumed: () -> Unit,
        onImeChanged: (Boolean, Int) -> Unit,
        onCursorContextChanged: (String, String, Float, Float, Boolean) -> Unit,
        onCursorMoved: (Int, Int) -> Unit,
        onUserInteract: () -> Unit
    ) {
        val clampedDisplayScale = displayScale.coerceIn(1f, 3f)
        val scaleChanged = this.scaleMode != scaleMode
        val displayScaleChanged = abs(this.displayScale - clampedDisplayScale) > 0.01f
        val qualityChanged = this.qualityMode != qualityMode
        val barHeightChanged = this.typingBarHeightPx != typingBarHeightPx
        val previewChanged = this.showCursorPreview != showCursorPreview
        this.scaleMode = scaleMode
        this.displayScale = clampedDisplayScale
        this.inputMode = inputMode
        this.qualityMode = qualityMode
        this.mouseSensitivity = mouseSensitivity.coerceIn(0.4f, 3.5f)
        this.cursorScale = cursorScale.coerceIn(0.6f, 2.0f)
        this.showCursor = showCursor
        this.twoFingerRightClick = twoFingerRightClick
        this.autoKeyboard = autoKeyboard
        this.showCursorPreview = showCursorPreview
        this.accentColor = accentColor
        this.typingBarHeightPx = typingBarHeightPx.coerceAtLeast(0)
        this.ctrlArmed = ctrlArmed
        this.onCtrlConsumed = onCtrlConsumed
        this.onImeChanged = onImeChanged
        this.onCursorContextChanged = onCursorContextChanged
        this.onCursorMoved = onCursorMoved
        this.onUserInteract = onUserInteract

        longRingPaint.color = when (accentColor) {
            FloatingAccentColor.NORMAL -> 0xFFB6E36B.toInt()
            FloatingAccentColor.GREEN -> 0xFF34D399.toInt()
            FloatingAccentColor.RED -> 0xFFF87171.toInt()
        }

        if (scaleChanged || displayScaleChanged) {
            zoomLevel = 1f
            panX = 0f
            panY = 0f
            if (imeVisible) ensureCursorVisibleAboveKeyboard()
            invalidate()
        } else if (barHeightChanged && imeVisible) {
            ensureCursorVisibleAboveKeyboard()
            invalidate()
        }
        if (previewChanged) {
            emitCursorContext()
            invalidate()
        }
        if (qualityChanged && width > 0 && height > 0) {
            lastResizeWidth = 0
            lastResizeHeight = 0
            requestViewportSize(width, height)
        }
    }

    fun resetView() {
        zoomLevel = 1f
        panX = 0f
        panY = 0f
        val size = bitmapSize()
        if (size != null) {
            cursorX = size.first / 2f
            cursorY = size.second / 2f
            cursorInitialized = true
            onCursorMoved(cursorX.toInt(), cursorY.toInt())
        }
        if (imeVisible) ensureCursorVisibleAboveKeyboard()
        emitCursorContext()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelPendingLongPress()
        cancelAutoKeyboard()
        cancelHoverDetection()
        super.onDetachedFromWindow()
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            private fun sendBackspaces(count: Int) {
                repeat(count.coerceAtLeast(0)) {
                    client.sendKey(0xFF08, true)
                    client.sendKey(0xFF08, false)
                }
            }

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val value = text?.toString().orEmpty()
                if (composingText.isNotEmpty()) {
                    sendBackspaces(composingText.codePointCount(0, composingText.length))
                    composingText = ""
                    emitCursorContext()
                }
                if (value.isNotEmpty()) {
                    sendTextRespectingCtrl(value)
                }
                return true
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val next = text?.toString().orEmpty()
                isTypingCursor = true
                lastPointerMoveMs = 0L
                isHandCursor = false
                var prefix = 0
                val minLen = minOf(composingText.length, next.length)
                while (prefix < minLen && composingText[prefix] == next[prefix]) prefix++
                if (prefix > 0 && prefix < composingText.length && Character.isHighSurrogate(composingText[prefix - 1])) {
                    prefix--
                }
                if (prefix < composingText.length) {
                    val removed = composingText.substring(prefix)
                    sendBackspaces(removed.codePointCount(0, removed.length))
                }
                if (prefix < next.length) {
                    client.sendText(next.substring(prefix))
                }
                composingText = next
                emitCursorContext()
                ensureCursorVisibleAboveKeyboard()
                invalidate()
                return true
            }

            override fun finishComposingText(): Boolean {
                if (composingText.isNotEmpty()) {
                    pushBeforeText(composingText)
                    composingText = ""
                    emitCursorContext()
                }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                isTypingCursor = true
                lastPointerMoveMs = 0L
                isHandCursor = false
                if (composingText.isNotEmpty()) composingText = ""
                if (beforeLength > 0) {
                    sendBackspaces(beforeLength)
                    dropLastCodePoints(beforeBuffer, beforeLength)
                }
                if (afterLength > 0) {
                    repeat(afterLength) {
                        client.sendKey(0xFFFF, true)
                        client.sendKey(0xFFFF, false)
                    }
                    dropLastCodePoints(afterBuffer, afterLength)
                }
                ensureCursorVisibleAboveKeyboard()
                invalidate()
                return true
            }

            override fun performEditorAction(editorAction: Int): Boolean {
                sendSpecialKey(0xFF0D, clearPreview = true)
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                return when (event.action) {
                    KeyEvent.ACTION_DOWN -> onKeyDown(event.keyCode, event)
                    KeyEvent.ACTION_UP -> onKeyUp(event.keyCode, event)
                    else -> super.sendKeyEvent(event)
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val keysym = keySym(event) ?: return super.onKeyDown(keyCode, event)
        isTypingCursor = true
        lastPointerMoveMs = 0L
        isHandCursor = false
        if (ctrlArmed && keysym != 0xFFE3) {
            client.sendKey(0xFFE3, true)
            client.sendKey(keysym, true)
            client.sendKey(keysym, false)
            client.sendKey(0xFFE3, false)
            ctrlArmed = false
            onCtrlConsumed()
            ensureCursorVisibleAboveKeyboard()
            invalidate()
            return true
        }
        client.sendKey(keysym, true)
        when (keyCode) {
            KeyEvent.KEYCODE_DEL -> dropLastCodePoints(beforeBuffer, 1)
            KeyEvent.KEYCODE_FORWARD_DEL -> dropLastCodePoints(afterBuffer, 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> shiftBeforeToAfter(1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> shiftAfterToBefore(1)
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> clearTypedPreview()
            else -> {
                val unicode = event.unicodeChar
                if (unicode >= 32) pushBeforeText(String(Character.toChars(unicode)))
            }
        }
        ensureCursorVisibleAboveKeyboard()
        invalidate()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val keysym = keySym(event) ?: return super.onKeyUp(keyCode, event)
        client.sendKey(keysym, false)
        return true
    }

    private fun keySym(event: KeyEvent): Int? = when (event.keyCode) {
        KeyEvent.KEYCODE_DEL -> 0xFF08
        KeyEvent.KEYCODE_FORWARD_DEL -> 0xFFFF
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 0xFF0D
        KeyEvent.KEYCODE_TAB -> 0xFF09
        KeyEvent.KEYCODE_ESCAPE -> 0xFF1B
        KeyEvent.KEYCODE_DPAD_LEFT -> 0xFF51
        KeyEvent.KEYCODE_DPAD_UP -> 0xFF52
        KeyEvent.KEYCODE_DPAD_RIGHT -> 0xFF53
        KeyEvent.KEYCODE_DPAD_DOWN -> 0xFF54
        KeyEvent.KEYCODE_HOME -> 0xFF50
        KeyEvent.KEYCODE_MOVE_END -> 0xFF57
        KeyEvent.KEYCODE_PAGE_UP -> 0xFF55
        KeyEvent.KEYCODE_PAGE_DOWN -> 0xFF56
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> 0xFFE1
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> 0xFFE3
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> 0xFFE9
        else -> {
            val unicode = event.unicodeChar
            if (unicode == 0) null
            else if (unicode <= 0xFF) unicode
            else (0x01000000 or unicode)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) requestViewportSize(w, h)
    }

    private fun effectiveHeight(): Int {
        if (!imeVisible || imeInsetBottomPx <= 0) return height
        return (height - imeInsetBottomPx - typingBarHeightPx).coerceAtLeast((height * 0.22f).toInt().coerceAtLeast(80))
    }

    private fun computeTargetDesktopSize(w: Int, h: Int, quality: VncQualityMode): Pair<Int, Int> {
        if (quality == VncQualityMode.AUTO) {
            val auto = DisplayGeometry.fromViewport(w, h, maxDimension = 2400)
            return auto.width to auto.height
        }
        val maxEdge = when (quality) {
            VncQualityMode.FHD_1080P -> 1920
            VncQualityMode.QHD_1440P -> 2560
            VncQualityMode.UHD_4K -> 3840
            VncQualityMode.AUTO -> 2400
        }
        val targetW: Int
        val targetH: Int
        if (h >= w) {
            targetH = maxEdge
            targetW = ((maxEdge.toLong() * w) / h).toInt()
        } else {
            targetW = maxEdge
            targetH = ((maxEdge.toLong() * h) / w).toInt()
        }
        return (targetW.coerceIn(320, 8192) and -2) to (targetH.coerceIn(240, 8192) and -2)
    }

    private fun requestViewportSize(w: Int, h: Int) {
        val (targetW, targetH) = computeTargetDesktopSize(w, h, qualityMode)
        if (targetW != lastResizeWidth || targetH != lastResizeHeight) {
            lastResizeWidth = targetW
            lastResizeHeight = targetH
            post { client.setDesktopSize(targetW, targetH) }
        }
    }

    private fun bitmapSize(): Pair<Int, Int>? {
        val bmp = client.bitmap() ?: return null
        return synchronized(bmp) {
            if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) null
            else bmp.width to bmp.height
        }
    }

    private fun ensureCursorInitialized(bmpW: Int, bmpH: Int) {
        if (!cursorInitialized) {
            cursorX = bmpW / 2f
            cursorY = bmpH / 2f
            cursorInitialized = true
            onCursorMoved(cursorX.toInt(), cursorY.toInt())
        } else {
            cursorX = cursorX.coerceIn(0f, (bmpW - 1).toFloat())
            cursorY = cursorY.coerceIn(0f, (bmpH - 1).toFloat())
        }
    }

    private fun scalesFor(bmpW: Int, bmpH: Int, zoom: Float = zoomLevel): Pair<Float, Float> {
        if (width <= 0 || height <= 0 || bmpW <= 0 || bmpH <= 0) return 1f to 1f
        val totalZoom = zoom * displayScale
        return when (scaleMode) {
            VncScaleMode.FIT_TO_SCREEN -> {
                val s = DisplayGeometry.fitScale(width, height, bmpW, bmpH) * totalZoom
                s to s
            }
            VncScaleMode.ZOOMABLE -> {
                val s = maxOf(width.toFloat() / bmpW, height.toFloat() / bmpH) * totalZoom
                s to s
            }
            VncScaleMode.FILL_SCREEN -> {
                (width.toFloat() / bmpW) * totalZoom to (height.toFloat() / bmpH) * totalZoom
            }
            VncScaleMode.ONE_TO_ONE -> {
                totalZoom to totalZoom
            }
        }
    }

    private fun originX(scaleX: Float, bmpW: Int): Float =
        if (bmpW * scaleX <= width + 0.5f) (width - bmpW * scaleX) / 2f else panX

    private fun originY(scaleY: Float, bmpH: Int): Float {
        val visH = effectiveHeight()
        return if (bmpH * scaleY <= visH + 0.5f) (visH - bmpH * scaleY) / 2f else panY
    }

    private fun canPan(bmpW: Int, bmpH: Int, scaleX: Float, scaleY: Float): Boolean {
        val visH = effectiveHeight()
        return bmpW * scaleX > width + 1f || bmpH * scaleY > visH + 1f
    }

    private fun sendThrottledScroll(up: Boolean, steps: Int) {
        val now = SystemClock.uptimeMillis()
        if (now - lastScrollSendMs < 48L) return
        lastScrollSendMs = now
        client.sendScroll(cursorX.toInt(), cursorY.toInt(), up = up, steps = steps)
    }

    private fun cancelPendingLongPress() {
        longPressRunnable?.let { removeCallbacks(it) }
        longPressRunnable = null
    }

    private fun cancelAutoKeyboard() {
        autoKbRunnable?.let { removeCallbacks(it) }
        autoKbRunnable = null
    }

    private fun cancelHoverDetection() {
        hoverDetectRunnable?.let { removeCallbacks(it) }
        hoverDetectRunnable = null
    }

    private fun scheduleClickableHandDetection() {
        cancelHoverDetection()
        if (imeVisible || isDragging || longPressFired) {
            isHandCursor = false
            return
        }
        val before = capturePatch(cursorX.toInt(), cursorY.toInt()) ?: return
        val check = Runnable {
            if (!isAttachedToWindow || imeVisible || isDragging || longPressFired) return@Runnable
            val after = capturePatchAt(before.left, before.top, before.w, before.h) ?: return@Runnable
            val changed = patchChangedRatio(before, after)
            val clickableHint = changed in 0.008f..0.34f || hasClickableBorderContrast(after)
            if (clickableHint != isHandCursor) {
                isHandCursor = clickableHint
                invalidate()
            }
        }
        hoverDetectRunnable = check
        postDelayed(check, 220L)
    }

    private fun ensureCursorVisibleAboveKeyboard() {
        val size = bitmapSize() ?: return
        val scales = scalesFor(size.first, size.second)
        val sx = scales.first
        val sy = scales.second
        val visH = effectiveHeight()
        val scaledW = size.first * sx
        val scaledH = size.second * sy
        val marginX = 40f * density
        val marginTop = 24f * density
        val marginBottom = 42f * density

        if (scaledW > width + 1f) {
            val screenX = panX + cursorX * sx
            if (screenX < marginX) {
                panX = (panX + (marginX - screenX)).coerceIn(width - scaledW, 0f)
            } else if (screenX > width - marginX) {
                panX = (panX - (screenX - (width - marginX))).coerceIn(width - scaledW, 0f)
            }
        } else {
            panX = 0f
        }

        if (scaledH > visH + 1f) {
            val screenY = panY + cursorY * sy
            if (screenY < marginTop) {
                panY = (panY + (marginTop - screenY)).coerceIn(visH - scaledH, 0f)
            } else if (screenY > visH - marginBottom) {
                panY = (panY - (screenY - (visH - marginBottom))).coerceIn(visH - scaledH, 0f)
            }
        } else {
            panY = 0f
        }
    }

    private data class PixelPatch(val left: Int, val top: Int, val w: Int, val h: Int, val pixels: IntArray)

    private fun capturePatch(rx: Int, ry: Int): PixelPatch? {
        val bmp = client.bitmap() ?: return null
        return synchronized(bmp) {
            if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return@synchronized null
            val w = patchWidth.coerceAtMost(bmp.width)
            val h = patchHeight.coerceAtMost(bmp.height)
            val left = (rx - w / 2).coerceIn(0, bmp.width - w)
            val top = (ry - h / 2).coerceIn(0, bmp.height - h)
            val pixels = IntArray(w * h)
            try {
                bmp.getPixels(pixels, 0, w, left, top, w, h)
                PixelPatch(left, top, w, h, pixels)
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun capturePatchAt(left: Int, top: Int, w: Int, h: Int): PixelPatch? {
        val bmp = client.bitmap() ?: return null
        return synchronized(bmp) {
            if (bmp.isRecycled || left + w > bmp.width || top + h > bmp.height) return@synchronized null
            val pixels = IntArray(w * h)
            try {
                bmp.getPixels(pixels, 0, w, left, top, w, h)
                PixelPatch(left, top, w, h, pixels)
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun patchChangedRatio(before: PixelPatch, after: PixelPatch): Float {
        if (before.w != after.w || before.h != after.h) return 0f
        val total = (after.w * after.h).coerceAtLeast(1)
        var changed = 0
        for (i in 0 until total) {
            val c1 = before.pixels[i]
            val c2 = after.pixels[i]
            val diff = maxOf(
                abs(Color.red(c1) - Color.red(c2)),
                abs(Color.green(c1) - Color.green(c2)),
                abs(Color.blue(c1) - Color.blue(c2))
            )
            if (diff > 20) changed++
        }
        return changed.toFloat() / total
    }

    private fun hasClickableBorderContrast(patch: PixelPatch): Boolean {
        val w = patch.w
        val h = patch.h
        if (w < 16 || h < 16) return false
        val cx = w / 2
        val cy = h / 2
        val center = luma(patch.pixels[cy * w + cx])
        var edgeHits = 0
        for (x in 0 until w) {
            if (abs(luma(patch.pixels[x]) - center) > 48) edgeHits++
            if (abs(luma(patch.pixels[(h - 1) * w + x]) - center) > 48) edgeHits++
        }
        return edgeHits > w * 0.65f
    }

    private fun luma(color: Int): Int =
        (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000

    private fun chroma(color: Int): Int {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return maxOf(r, g, b) - minOf(r, g, b)
    }

    private fun looksLikeTextInput(before: PixelPatch, after: PixelPatch): Boolean {
        val w = after.w
        val h = after.h
        if (before.w != w || before.h != h || w < 24 || h < 18) return false
        val total = w * h

        var changed = 0
        var minX = w
        var maxX = -1
        var minY = h
        var maxY = -1
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val c1 = before.pixels[rowOff + x]
                val c2 = after.pixels[rowOff + x]
                val diff = maxOf(
                    abs(Color.red(c1) - Color.red(c2)),
                    abs(Color.green(c1) - Color.green(c2)),
                    abs(Color.blue(c1) - Color.blue(c2))
                )
                if (diff > 22) {
                    changed++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        val changedRatio = changed.toFloat() / total
        if (changedRatio > 0.42f) return false

        if (changed > 0 && changedRatio in 0.0015f..0.28f) {
            val spanW = maxX - minX + 1
            val spanH = maxY - minY + 1
            val isThinCaret = spanW in 1..4 && spanH in 8..34
            val isTerminalBlock = spanW in 4..16 && spanH in 10..26
            val isFocusOutline = spanW >= (w * 0.45f).toInt() && spanH in 14..42 && changedRatio <= 0.22f
            if (isThinCaret || isTerminalBlock || isFocusOutline) return true
        }

        val cy = h / 2
        val xStart = (w * 0.1f).toInt()
        val xEnd = (w * 0.9f).toInt()
        val sampleCount = (xEnd - xStart).coerceAtLeast(1)
        val centerLumas = IntArray(sampleCount) { i -> luma(after.pixels[cy * w + xStart + i]) }
        val sorted = centerLumas.copyOf().apply { sort() }
        val medianLuma = sorted[sorted.size / 2]
        val flatCount = centerLumas.count { abs(it - medianLuma) <= 20 }
        if (flatCount >= (sampleCount * 0.65f).toInt()) {
            var topEdge = -1
            for (dy in 4..20) {
                val y = cy - dy
                if (y < 0) break
                var edgeHits = 0
                for (x in xStart until xEnd) {
                    if (abs(luma(after.pixels[y * w + x]) - medianLuma) >= 16) edgeHits++
                }
                if (edgeHits >= (sampleCount * 0.55f).toInt()) {
                    topEdge = y
                    break
                }
            }
            var bottomEdge = -1
            for (dy in 4..20) {
                val y = cy + dy
                if (y >= h) break
                var edgeHits = 0
                for (x in xStart until xEnd) {
                    if (abs(luma(after.pixels[y * w + x]) - medianLuma) >= 16) edgeHits++
                }
                if (edgeHits >= (sampleCount * 0.55f).toInt()) {
                    bottomEdge = y
                    break
                }
            }
            if (topEdge >= 0 && bottomEdge >= 0) {
                val boxH = bottomEdge - topEdge
                if (boxH in 16..40) return true
            }
        }

        var darkNeutral = 0
        var brightText = 0
        for (i in 0 until total) {
            val c = after.pixels[i]
            val l = luma(c)
            if (l < 52 && chroma(c) < 38) darkNeutral++
            else if (l > 110) brightText++
        }
        val darkRatio = darkNeutral.toFloat() / total
        val textRatio = brightText.toFloat() / total
        if (darkRatio >= 0.68f && textRatio in 0.025f..0.26f) return true

        return false
    }

    private fun scheduleSmartAutoKeyboard(before: PixelPatch?) {
        cancelAutoKeyboard()
        if (!autoKeyboard || imeVisible || before == null) return
        val check = Runnable {
            if (!isAttachedToWindow || !autoKeyboard || imeVisible) return@Runnable
            val after = capturePatchAt(before.left, before.top, before.w, before.h) ?: return@Runnable
            if (looksLikeTextInput(before, after)) {
                requestFocus()
                isTypingCursor = true
                lastPointerMoveMs = 0L
                isHandCursor = false
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                emitCursorContext()
                invalidate()
            }
        }
        autoKbRunnable = check
        postDelayed(check, 260L)
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            isScaling = true
            didTwoFingerMove = true
            longPressFired = false
            cancelPendingLongPress()
            cancelAutoKeyboard()
            cancelHoverDetection()
            if (isDragging) {
                client.sendPointer(cursorX.toInt(), cursorY.toInt(), 0)
                isDragging = false
            }
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val size = bitmapSize() ?: return false
            val oldZoom = zoomLevel
            val newZoom = (zoomLevel * detector.scaleFactor).coerceIn(1f, 5f)
            if (newZoom == oldZoom) return true

            val oldScales = scalesFor(size.first, size.second, oldZoom)
            val oldOx = originX(oldScales.first, size.first)
            val oldOy = originY(oldScales.second, size.second)
            val remoteFocusX = (detector.focusX - oldOx) / oldScales.first
            val remoteFocusY = (detector.focusY - oldOy) / oldScales.second

            zoomLevel = newZoom
            val newScales = scalesFor(size.first, size.second, newZoom)
            val newScaledW = size.first * newScales.first
            val newScaledH = size.second * newScales.second
            val visH = effectiveHeight()
            panX = if (newScaledW <= width) 0f else (detector.focusX - remoteFocusX * newScales.first).coerceIn(width - newScaledW, 0f)
            panY = if (newScaledH <= visH) 0f else (detector.focusY - remoteFocusY * newScales.second).coerceIn(visH - newScaledH, 0f)
            invalidate()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            isScaling = false
            if (zoomLevel < 1.03f) zoomLevel = 1f
            settlePan()
        }
    })

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        var drawOx = 0f
        var drawOy = 0f
        var drawSx = 1f
        var drawSy = 1f
        var hasFrame = false

        val bmp = client.bitmap()
        if (bmp != null) {
            synchronized(bmp) {
                if (!bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
                    ensureCursorInitialized(bmp.width, bmp.height)
                    val scales = scalesFor(bmp.width, bmp.height)
                    drawSx = scales.first
                    drawSy = scales.second
                    if (drawSx > 0f && drawSy > 0f) {
                        val scaledW = bmp.width * drawSx
                        val scaledH = bmp.height * drawSy
                        val visH = effectiveHeight()
                        if (!isScaling && !didMove) {
                            panX = if (scaledW <= width) 0f else panX.coerceIn(width - scaledW, 0f)
                            panY = if (scaledH <= visH) 0f else panY.coerceIn(visH - scaledH, 0f)
                        }
                        drawOx = originX(drawSx, bmp.width)
                        drawOy = originY(drawSy, bmp.height)
                        val bmpSave = canvas.save()
                        canvas.translate(drawOx, drawOy)
                        canvas.scale(drawSx, drawSy)
                        try {
                            canvas.drawBitmap(bmp, 0f, 0f, paint)
                            hasFrame = true
                        } catch (_: Throwable) {
                            hasFrame = false
                        }
                        canvas.restoreToCount(bmpSave)
                    }
                }
            }
        }

        lastDrawOx = drawOx
        lastDrawOy = drawOy
        lastDrawSx = drawSx
        lastDrawSy = drawSy

        if (hasFrame && showCursor) {
            val sx = drawOx + cursorX * drawSx
            val sy = drawOy + cursorY * drawSy
            val recentlyMoved = (SystemClock.uptimeMillis() - lastPointerMoveMs) < 900L && lastPointerMoveMs > 0L
            val showTextBeam = (imeVisible || isTypingCursor) && !recentlyMoved && !isDragging && !longPressFired && !isHandCursor

            if (showTextBeam) {
                val halfH = 8.0f * density
                val tick = 2.6f * density
                val top = sy - halfH
                val bottom = sy + halfH
                canvas.drawLine(sx, top, sx, bottom, textCursorOuterPaint)
                canvas.drawLine(sx - tick, top, sx + tick, top, textCursorOuterPaint)
                canvas.drawLine(sx - tick, bottom, sx + tick, bottom, textCursorOuterPaint)
                canvas.drawLine(sx, top, sx, bottom, textCursorInnerPaint)
                canvas.drawLine(sx - tick, top, sx + tick, top, textCursorInnerPaint)
                canvas.drawLine(sx - tick, bottom, sx + tick, bottom, textCursorInnerPaint)
            } else if (isHandCursor && !isDragging && !longPressFired) {
                drawHandCursor(canvas, sx, sy, density * cursorScale.coerceIn(0.85f, 1.5f))
            } else {
                val u = density * cursorScale
                if (longPressFired || isDragging) {
                    canvas.drawCircle(sx, sy, 9.5f * u, longRingPaint)
                }
                cursorPath.reset()
                cursorPath.moveTo(sx, sy)
                cursorPath.lineTo(sx, sy + 10.6f * u)
                cursorPath.lineTo(sx + 2.7f * u, sy + 8.3f * u)
                cursorPath.lineTo(sx + 4.4f * u, sy + 12.0f * u)
                cursorPath.lineTo(sx + 6.0f * u, sy + 11.2f * u)
                cursorPath.lineTo(sx + 4.2f * u, sy + 7.6f * u)
                cursorPath.lineTo(sx + 7.7f * u, sy + 7.6f * u)
                cursorPath.close()
                canvas.drawPath(cursorPath, cursorStrokePaint)
                canvas.drawPath(cursorPath, cursorFillPaint)
            }
        }

        canvas.restoreToCount(save)
    }

    private fun drawHandCursor(canvas: Canvas, x: Float, y: Float, u: Float) {
        cursorPath.reset()
        cursorPath.moveTo(x + 2.5f * u, y)
        cursorPath.lineTo(x + 4.8f * u, y)
        cursorPath.lineTo(x + 5.3f * u, y + 5.6f * u)
        cursorPath.lineTo(x + 7.5f * u, y + 5.3f * u)
        cursorPath.lineTo(x + 8.1f * u, y + 6.6f * u)
        cursorPath.lineTo(x + 9.9f * u, y + 6.4f * u)
        cursorPath.lineTo(x + 10.6f * u, y + 7.8f * u)
        cursorPath.lineTo(x + 12.3f * u, y + 7.8f * u)
        cursorPath.lineTo(x + 12.0f * u, y + 12.8f * u)
        cursorPath.lineTo(x + 9.6f * u, y + 15.6f * u)
        cursorPath.lineTo(x + 3.7f * u, y + 15.6f * u)
        cursorPath.lineTo(x + 1.2f * u, y + 11.2f * u)
        cursorPath.lineTo(x + 0.2f * u, y + 9.4f * u)
        cursorPath.lineTo(x + 1.6f * u, y + 8.4f * u)
        cursorPath.lineTo(x + 2.7f * u, y + 9.7f * u)
        cursorPath.close()
        canvas.drawPath(cursorPath, cursorStrokePaint)
        canvas.drawPath(cursorPath, cursorFillPaint)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val size = bitmapSize() ?: return super.onGenericMotionEvent(event)
        if ((event.source and InputDevice.SOURCE_MOUSE) != InputDevice.SOURCE_MOUSE) {
            return super.onGenericMotionEvent(event)
        }
        onUserInteract()
        val scales = scalesFor(size.first, size.second)
        mapScreenToCursor(event.x, event.y, size.first, size.second, scales.first, scales.second)
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_MOVE -> {
                lastPointerMoveMs = SystemClock.uptimeMillis()
                client.sendPointer(cursorX.toInt(), cursorY.toInt(), mouseButtons(event.buttonState))
                scheduleClickableHandDetection()
                invalidate()
                return true
            }
            MotionEvent.ACTION_SCROLL -> {
                sendThrottledScroll(event.getAxisValue(MotionEvent.AXIS_VSCROLL) > 0, steps = 2)
                return true
            }
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                client.sendPointer(cursorX.toInt(), cursorY.toInt(), mouseButtons(event.buttonState))
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    private fun mouseButtons(state: Int): Int =
        (if (state and MotionEvent.BUTTON_PRIMARY != 0) 1 else 0) or
        (if (state and MotionEvent.BUTTON_TERTIARY != 0) 2 else 0) or
        (if (state and MotionEvent.BUTTON_SECONDARY != 0) 4 else 0)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        val size = bitmapSize() ?: return true
        ensureCursorInitialized(size.first, size.second)
        val scales = scalesFor(size.first, size.second)
        val sx = scales.first
        val sy = scales.second

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onUserInteract()
                requestFocus()
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                didMove = false
                longPressFired = false
                isDragging = false
                multiTouchGesture = false
                didTwoFingerMove = false
                scrollAccumulator = 0f

                cancelPendingLongPress()
                cancelAutoKeyboard()
                cancelHoverDetection()
                val lp = Runnable {
                    if (!didMove && !multiTouchGesture && !isScaling) {
                        longPressFired = true
                        isHandCursor = false
                        if (inputMode == VncInputMode.DIRECT_SWIPE_PAN || inputMode == VncInputMode.DIRECT_HOLD_PAN) {
                            mapScreenToCursor(downX, downY, size.first, size.second, sx, sy)
                        }
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        invalidate()
                    }
                }
                longPressRunnable = lp
                postDelayed(lp, longPressTimeout)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelPendingLongPress()
                cancelAutoKeyboard()
                cancelHoverDetection()
                longPressFired = false
                isHandCursor = false
                if (isDragging) {
                    client.sendPointer(cursorX.toInt(), cursorY.toInt(), 0)
                    isDragging = false
                }
                multiTouchGesture = true
                if (event.pointerCount == 2) {
                    didTwoFingerMove = false
                    twoFingerDownTime = SystemClock.uptimeMillis()
                    twoFingerStartX = (event.getX(0) + event.getX(1)) / 2f
                    twoFingerStartY = (event.getY(0) + event.getY(1)) / 2f
                    lastTwoFingerX = twoFingerStartX
                    lastTwoFingerY = twoFingerStartY
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2 && !isScaling) {
                    val midX = (event.getX(0) + event.getX(1)) / 2f
                    val midY = (event.getY(0) + event.getY(1)) / 2f
                    val dx = midX - lastTwoFingerX
                    val dy = midY - lastTwoFingerY
                    if (!didTwoFingerMove && hypot(midX - twoFingerStartX, midY - twoFingerStartY) > touchSlop) {
                        didTwoFingerMove = true
                    }
                    if (didTwoFingerMove) {
                        val visH = effectiveHeight()
                        if (canPan(size.first, size.second, sx, sy)) {
                            val scaledW = size.first * sx
                            val scaledH = size.second * sy
                            panX = if (scaledW <= width) 0f else resistedPan(panX + dx, width - scaledW, 0f)
                            panY = if (scaledH <= visH) 0f else resistedPan(panY + dy, visH - scaledH, 0f)
                            invalidate()
                        } else {
                            scrollAccumulator += dy
                            if (abs(scrollAccumulator) >= 24f) {
                                sendThrottledScroll(up = scrollAccumulator > 0, steps = 1)
                                scrollAccumulator = 0f
                            }
                        }
                    }
                    lastTwoFingerX = midX
                    lastTwoFingerY = midY
                } else if (event.pointerCount == 1 && !multiTouchGesture && !isScaling) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (!didMove && hypot(event.x - downX, event.y - downY) > touchSlop) {
                        didMove = true
                        isHandCursor = false
                        cancelPendingLongPress()
                        cancelAutoKeyboard()
                        if (longPressFired && !isDragging) {
                            isDragging = true
                            client.sendPointer(cursorX.toInt(), cursorY.toInt(), 1)
                        }
                    }
                    if (didMove) {
                        when (inputMode) {
                            VncInputMode.SIMULATED_TOUCHPAD, VncInputMode.SINGLE_HANDED -> {
                                lastPointerMoveMs = SystemClock.uptimeMillis()
                                val boost = if (inputMode == VncInputMode.SINGLE_HANDED) 1.2f else 1.0f
                                cursorX = (cursorX + (dx * mouseSensitivity * boost) / sx).coerceIn(0f, (size.first - 1).toFloat())
                                cursorY = (cursorY + (dy * mouseSensitivity * boost) / sy).coerceIn(0f, (size.second - 1).toFloat())
                                val marginDp = if (inputMode == VncInputMode.SINGLE_HANDED) 44f else 24f
                                autoPanForCursor(size.first, size.second, sx, sy, marginDp * density)
                                onCursorMoved(cursorX.toInt(), cursorY.toInt())
                                client.sendPointer(cursorX.toInt(), cursorY.toInt(), if (isDragging) 1 else 0)
                                scheduleClickableHandDetection()
                                invalidate()
                            }
                            VncInputMode.DIRECT_SWIPE_PAN -> {
                                if (isDragging) {
                                    lastPointerMoveMs = SystemClock.uptimeMillis()
                                    mapScreenToCursor(event.x, event.y, size.first, size.second, sx, sy)
                                    client.sendPointer(cursorX.toInt(), cursorY.toInt(), 1)
                                    invalidate()
                                } else if (canPan(size.first, size.second, sx, sy)) {
                                    val scaledW = size.first * sx
                                    val scaledH = size.second * sy
                                    val visH = effectiveHeight()
                                    panX = if (scaledW <= width) 0f else resistedPan(panX + dx, width - scaledW, 0f)
                                    panY = if (scaledH <= visH) 0f else resistedPan(panY + dy, visH - scaledH, 0f)
                                    invalidate()
                                } else {
                                    scrollAccumulator += dy
                                    if (abs(scrollAccumulator) >= 24f) {
                                        sendThrottledScroll(up = scrollAccumulator > 0, steps = 1)
                                        scrollAccumulator = 0f
                                    }
                                }
                            }
                            VncInputMode.DIRECT_HOLD_PAN -> {
                                lastPointerMoveMs = SystemClock.uptimeMillis()
                                mapScreenToCursor(event.x, event.y, size.first, size.second, sx, sy)
                                if (!isDragging) isDragging = true
                                client.sendPointer(cursorX.toInt(), cursorY.toInt(), 1)
                                invalidate()
                            }
                        }
                    }
                    lastX = event.x
                    lastY = event.y
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (twoFingerRightClick &&
                    !didTwoFingerMove &&
                    !isScaling &&
                    event.pointerCount == 2 &&
                    (SystemClock.uptimeMillis() - twoFingerDownTime) < 320L
                ) {
                    didTwoFingerMove = true
                    if (inputMode == VncInputMode.DIRECT_SWIPE_PAN || inputMode == VncInputMode.DIRECT_HOLD_PAN) {
                        val midX = (event.getX(0) + event.getX(1)) / 2f
                        val midY = (event.getY(0) + event.getY(1)) / 2f
                        mapScreenToCursor(midX, midY, size.first, size.second, sx, sy)
                    }
                    client.sendRightClick(cursorX.toInt(), cursorY.toInt())
                    invalidate()
                }
                scrollAccumulator = 0f
                return true
            }

            MotionEvent.ACTION_UP -> {
                cancelPendingLongPress()
                if (isDragging) {
                    client.sendPointer(cursorX.toInt(), cursorY.toInt(), 0)
                    isDragging = false
                    longPressFired = false
                    invalidate()
                } else if (longPressFired && !didMove && !multiTouchGesture && !isScaling) {
                    client.sendRightClick(cursorX.toInt(), cursorY.toInt())
                    longPressFired = false
                    invalidate()
                } else if (!didMove && !multiTouchGesture && !isScaling) {
                    val now = SystemClock.uptimeMillis()
                    val isDirect = inputMode == VncInputMode.DIRECT_SWIPE_PAN || inputMode == VncInputMode.DIRECT_HOLD_PAN
                    val isDouble = (now - lastTapTimeMs) <= doubleTapTimeout &&
                        (!isDirect || hypot(event.x - lastTapScreenX, event.y - lastTapScreenY) <= doubleTapSlop)

                    if (isDouble) {
                        cancelAutoKeyboard()
                        cursorX = lastTapRemoteX.toFloat().coerceIn(0f, (size.first - 1).toFloat())
                        cursorY = lastTapRemoteY.toFloat().coerceIn(0f, (size.second - 1).toFloat())
                        onCursorMoved(cursorX.toInt(), cursorY.toInt())
                        client.sendTap(cursorX.toInt(), cursorY.toInt())
                        lastTapTimeMs = 0L
                    } else {
                        if (isDirect) {
                            mapScreenToCursor(event.x, event.y, size.first, size.second, sx, sy)
                        }
                        val beforePatch = if (autoKeyboard && !imeVisible) {
                            capturePatch(cursorX.toInt(), cursorY.toInt())
                        } else null
                        lastTapTimeMs = now
                        lastTapScreenX = event.x
                        lastTapScreenY = event.y
                        lastTapRemoteX = cursorX.toInt()
                        lastTapRemoteY = cursorY.toInt()
                        client.sendTap(cursorX.toInt(), cursorY.toInt())
                        if (imeVisible) {
                            lastPointerMoveMs = 0L
                            isTypingCursor = true
                            emitCursorContext()
                        } else {
                            scheduleSmartAutoKeyboard(beforePatch)
                            scheduleClickableHandDetection()
                        }
                    }
                    invalidate()
                }
                longPressFired = false
                settlePan()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelPendingLongPress()
                cancelAutoKeyboard()
                cancelHoverDetection()
                if (isDragging) {
                    client.sendPointer(cursorX.toInt(), cursorY.toInt(), 0)
                    isDragging = false
                }
                longPressFired = false
                isHandCursor = false
                didMove = true
                settlePan()
                return true
            }
        }
        return true
    }

    private fun autoPanForCursor(bmpW: Int, bmpH: Int, sx: Float, sy: Float, marginPx: Float) {
        val scaledW = bmpW * sx
        if (scaledW > width + 1f) {
            val screenCursorX = panX + cursorX * sx
            if (screenCursorX < marginPx) {
                panX = (panX + (marginPx - screenCursorX)).coerceIn(width - scaledW, 0f)
            } else if (screenCursorX > width - marginPx) {
                panX = (panX - (screenCursorX - (width - marginPx))).coerceIn(width - scaledW, 0f)
            }
        }
        val scaledH = bmpH * sy
        val visH = effectiveHeight()
        if (scaledH > visH + 1f) {
            val screenCursorY = panY + cursorY * sy
            if (screenCursorY < marginPx) {
                panY = (panY + (marginPx - screenCursorY)).coerceIn(visH - scaledH, 0f)
            } else if (screenCursorY > visH - marginPx) {
                panY = (panY - (screenCursorY - (visH - marginPx))).coerceIn(visH - scaledH, 0f)
            }
        }
    }

    private fun mapScreenToCursor(x: Float, y: Float, bmpW: Int, bmpH: Int, sx: Float, sy: Float) {
        if (sx <= 0f || sy <= 0f || bmpW <= 0 || bmpH <= 0) return
        val ox = originX(sx, bmpW)
        val oy = originY(sy, bmpH)
        cursorX = ((x - ox) / sx).coerceIn(0f, (bmpW - 1).toFloat())
        cursorY = ((y - oy) / sy).coerceIn(0f, (bmpH - 1).toFloat())
        onCursorMoved(cursorX.toInt(), cursorY.toInt())
    }

    private fun resistedPan(value: Float, minEdge: Float, maxEdge: Float): Float {
        val low = minOf(minEdge, maxEdge)
        val high = maxOf(minEdge, maxEdge)
        return when {
            value < low -> low + (value - low) * 0.22f
            value > high -> high + (value - high) * 0.22f
            else -> value
        }
    }

    private fun settlePan() {
        val size = bitmapSize() ?: return
        val scales = scalesFor(size.first, size.second)
        val scaledW = size.first * scales.first
        val scaledH = size.second * scales.second
        val visH = effectiveHeight()
        val targetX = if (scaledW <= width) 0f else panX.coerceIn(width - scaledW, 0f)
        val targetY = if (scaledH <= visH) 0f else panY.coerceIn(visH - scaledH, 0f)
        val dx = targetX - panX
        val dy = targetY - panY
        if (abs(dx) < 0.5f && abs(dy) < 0.5f) {
            panX = targetX
            panY = targetY
            emitCursorContext()
            invalidate()
        } else {
            panX += dx * 0.34f
            panY += dy * 0.34f
            emitCursorContext()
            invalidate()
            postOnAnimation { settlePan() }
        }
    }
}