package com.yourlogarithm.applock.lock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.animation.CycleInterpolator
import android.view.animation.TranslateAnimation
import com.yourlogarithm.applock.data.PinStore
import kotlin.math.min

/**
 * PIN entry driven purely by the five D-pad keys, drawn by hand.
 *
 * Four digit slots: up/down cycles the digit under the cursor, left/right moves the cursor,
 * centre submits, back gives up. Remotes that happen to have a numeric keypad can also type
 * digits directly.
 *
 * The wheel deliberately needs no focus traversal: an accessibility overlay window cannot be
 * relied on to take input focus on every TV firmware, so keys are pushed in from outside via
 * [handleKey] (the accessibility service's key filter) rather than pulled in by this view.
 */
class PinWheelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Called with the 4 typed digits when the user submits. */
    var onSubmit: (String) -> Unit = {}

    /** Called when the user presses back instead of unlocking. */
    var onCancel: () -> Unit = {}

    var title: String = ""
        set(value) {
            field = value
            invalidate()
        }

    var subtitle: String = ""
        set(value) {
            field = value
            invalidate()
        }

    private val digits = IntArray(PinStore.PIN_LENGTH) { EMPTY }
    private var cursor = 0
    private var message: String = ""
    private var messageIsError = false
    private var cooldownEndsAt = 0L
    private var busy = false

    /**
     * Entered digits are masked. The one slot being dialled is shown for [REVEAL_MILLIS] only,
     * because a wheel is unusable if you cannot see the digit you are turning to; everything
     * already entered stays hidden from anyone else in the room.
     */
    private var revealIndex = NO_REVEAL
    private var revealUntil = 0L

    private val maskRunnable = Runnable {
        revealIndex = NO_REVEAL
        invalidate()
    }

    private val density = resources.displayMetrics.density

    // Fully opaque: at 0xF0 the locked app's UI was still faintly readable through the overlay.
    private val scrimPaint = Paint().apply { color = 0xFF0A0A0Fu.toInt() }
    private val slotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1C1C22u.toInt() }
    private val slotFillActive = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B2B36u.toInt() }
    private val slotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF3A3A46u.toInt()
        strokeWidth = 2f * density
    }
    private val slotStrokeActive = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ACCENT
        strokeWidth = 3f * density
    }
    private val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6B6B7Bu.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val arrowPaintActive = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ACCENT
        textAlign = Paint.Align.CENTER
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFA0A0B0u.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF77778Au.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val messagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private val slotRect = RectF()

    private val cooldownTick = object : Runnable {
        override fun run() {
            val left = cooldownRemaining()
            if (left <= 0L) {
                message = ""
                messageIsError = false
                invalidate()
            } else {
                message = context.getString(
                    com.yourlogarithm.applock.R.string.lock_cooldown,
                    formatDuration(left),
                )
                messageIsError = true
                invalidate()
                postDelayed(this, 500L)
            }
        }
    }

    init {
        setWillNotDraw(false)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    /** Wipe entered digits, e.g. when the lock screen is shown for a different app. */
    fun reset() {
        digits.fill(EMPTY)
        cursor = 0
        message = ""
        messageIsError = false
        busy = false
        mask()
        invalidate()
    }

    fun showError(text: String) {
        message = text
        messageIsError = true
        digits.fill(EMPTY)
        cursor = 0
        mask()
        shake()
        invalidate()
    }

    fun showInfo(text: String) {
        message = text
        messageIsError = false
        invalidate()
    }

    /**
     * Key derivation is running. Input is swallowed meanwhile so a second submit cannot queue
     * another (slow) derivation behind the first.
     */
    fun setBusy(value: Boolean) {
        busy = value
        if (value) {
            message = context.getString(com.yourlogarithm.applock.R.string.lock_checking)
            messageIsError = false
        } else if (!messageIsError) {
            message = ""
        }
        invalidate()
    }

    /** Block input for [millis]; shows a live countdown. */
    fun startCooldown(millis: Long) {
        cooldownEndsAt = SystemClock.elapsedRealtime() + millis
        digits.fill(EMPTY)
        cursor = 0
        mask()
        removeCallbacks(cooldownTick)
        post(cooldownTick)
    }

    fun cooldownRemaining(): Long =
        (cooldownEndsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)

    /**
     * Feed a key press in. Returns true if the wheel consumed it, which the caller uses to keep
     * the key away from the app underneath.
     */
    fun handleKey(keyCode: Int): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            onCancel()
            return true
        }

        // While cooling down or hashing, swallow everything except back: brute forcing gains
        // nothing, and a second submit must not stack another derivation behind the first.
        if (busy || cooldownRemaining() > 0L) return true

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> cycle(+1)
            KeyEvent.KEYCODE_DPAD_DOWN -> cycle(-1)
            KeyEvent.KEYCODE_DPAD_LEFT -> moveCursor(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveCursor(+1)

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A,
            -> submit()

            KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_FORWARD_DEL,
            -> clearCurrent()

            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ->
                typeDigit(keyCode - KeyEvent.KEYCODE_0)

            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 ->
                typeDigit(keyCode - KeyEvent.KEYCODE_NUMPAD_0)

            // Anything else (volume, channel, menu, home is not deliverable here) is swallowed
            // so the locked app underneath stays untouched.
            else -> return true
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = handleKey(keyCode)

    private fun cycle(delta: Int) {
        val current = digits[cursor]
        digits[cursor] = when {
            current == EMPTY && delta > 0 -> 0
            current == EMPTY -> 9
            else -> ((current + delta) + 10) % 10
        }
        message = ""
        reveal(cursor)
        invalidate()
    }

    private fun moveCursor(delta: Int) {
        cursor = (cursor + delta).coerceIn(0, PinStore.PIN_LENGTH - 1)
        mask()
        invalidate()
    }

    private fun typeDigit(digit: Int) {
        // Typed on a numeric remote: the user already knows what they pressed, so never echo it.
        digits[cursor] = digit
        mask()
        if (cursor < PinStore.PIN_LENGTH - 1) {
            cursor++
            invalidate()
        } else {
            invalidate()
            submit()
        }
    }

    private fun clearCurrent() {
        if (digits[cursor] == EMPTY && cursor > 0) cursor--
        digits[cursor] = EMPTY
        mask()
        invalidate()
    }

    private fun submit() {
        mask()
        if (digits.any { it == EMPTY }) {
            showError(context.getString(com.yourlogarithm.applock.R.string.lock_incomplete))
            return
        }
        onSubmit(digits.joinToString(separator = "") { it.toString() })
    }

    private fun reveal(index: Int) {
        revealIndex = index
        revealUntil = SystemClock.elapsedRealtime() + REVEAL_MILLIS
        removeCallbacks(maskRunnable)
        postDelayed(maskRunnable, REVEAL_MILLIS)
    }

    private fun mask() {
        revealIndex = NO_REVEAL
        removeCallbacks(maskRunnable)
    }

    private fun shake() {
        startAnimation(
            TranslateAnimation(0f, 12f * density, 0f, 0f).apply {
                duration = 320
                interpolator = CycleInterpolator(3f)
            },
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        val short = min(width, height).toFloat()
        val slotW = (short * 0.13f).coerceIn(48f * density, 120f * density)
        val slotH = slotW * 1.35f
        val gap = slotW * 0.28f
        val totalW = slotW * PinStore.PIN_LENGTH + gap * (PinStore.PIN_LENGTH - 1)
        val left0 = (width - totalW) / 2f
        val top = (height - slotH) / 2f

        titlePaint.textSize = short * 0.062f
        subtitlePaint.textSize = short * 0.040f
        digitPaint.textSize = slotH * 0.55f
        arrowPaint.textSize = slotW * 0.34f
        arrowPaintActive.textSize = slotW * 0.34f
        hintPaint.textSize = short * 0.034f
        messagePaint.textSize = short * 0.038f

        val centerX = width / 2f
        canvas.drawText(title, centerX, top - slotH * 0.62f, titlePaint)
        if (subtitle.isNotEmpty()) {
            canvas.drawText(subtitle, centerX, top - slotH * 0.26f, subtitlePaint)
        }

        for (i in 0 until PinStore.PIN_LENGTH) {
            val left = left0 + i * (slotW + gap)
            val active = i == cursor
            slotRect.set(left, top, left + slotW, top + slotH)
            val radius = slotW * 0.16f
            canvas.drawRoundRect(slotRect, radius, radius, if (active) slotFillActive else slotFill)
            canvas.drawRoundRect(
                slotRect,
                radius,
                radius,
                if (active) slotStrokeActive else slotStroke,
            )

            val cx = slotRect.centerX()
            val revealed = i == revealIndex && SystemClock.elapsedRealtime() < revealUntil
            val glyph = when {
                digits[i] == EMPTY -> "–"
                revealed -> digits[i].toString()
                else -> "●"
            }
            val metrics = digitPaint.fontMetrics
            canvas.drawText(
                glyph,
                cx,
                slotRect.centerY() - (metrics.ascent + metrics.descent) / 2f,
                digitPaint,
            )

            val arrows = if (active) arrowPaintActive else arrowPaint
            canvas.drawText("▲", cx, top - slotH * 0.08f, arrows)
            canvas.drawText("▼", cx, top + slotH + slotH * 0.26f, arrows)
        }

        val hintY = top + slotH + slotH * 0.85f
        canvas.drawText(
            context.getString(com.yourlogarithm.applock.R.string.lock_hint),
            centerX,
            hintY,
            hintPaint,
        )

        if (message.isNotEmpty()) {
            messagePaint.color = if (messageIsError) ERROR else 0xFFA0A0B0u.toInt()
            canvas.drawText(message, centerX, hintY + short * 0.075f, messagePaint)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(cooldownTick)
        removeCallbacks(maskRunnable)
        super.onDetachedFromWindow()
    }

    private fun formatDuration(millis: Long): String {
        val totalSeconds = ((millis + 999L) / 1000L).toInt()
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return if (minutes > 0) "%d:%02d".format(minutes, seconds) else "${seconds}s"
    }

    private companion object {
        const val EMPTY = -1
        const val NO_REVEAL = -1

        /** How long the digit being dialled stays visible before it is masked. */
        const val REVEAL_MILLIS = 800L

        val ACCENT = 0xFF4C8DFFu.toInt()
        val ERROR = 0xFFFF6B6Bu.toInt()
    }
}
