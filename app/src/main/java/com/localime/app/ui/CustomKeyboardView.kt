// File: app/src/main/java/com/localime/app/ui/CustomKeyboardView.kt
package com.localime.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.PopupWindow
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class CustomKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface KeyboardActionListener {
        fun onKey(key: KeySpec, committedText: String)
        fun onBackspace()
        fun onDeleteWord()
        fun onCursorMove(offset: Int)
        fun onEnter()
        fun onSwitchLanguage()
        fun onSwitchSymbolMode(target: KeyboardLayoutType)
        fun onShiftStateChanged(state: ShiftState)
    }

    private data class KeyRect(
        val spec: KeySpec,
        val hitRect: RectF,
        val drawRect: RectF
    )

    companion object {
        private const val SHIFT_DOUBLE_TAP_MS = 300L
        private const val LONG_PRESS_SECONDARY_MS = 350L
        private const val BACKSPACE_INITIAL_DELAY_MS = 400L
        private const val BACKSPACE_SLOW_INTERVAL_MS = 80L
        private const val BACKSPACE_FAST_INTERVAL_MS = 40L
        private const val BACKSPACE_SLOW_COUNT = 5
        private const val SPACE_CURSOR_STEP_DP = 24f
        private const val BACKSPACE_WORD_SWIPE_DP = 36f
        private const val KEYBOARD_HEIGHT_PORTRAIT_DP = 240f
        private const val KEYBOARD_HEIGHT_LANDSCAPE_DP = 186f
        private const val ROW_VERTICAL_GAP_DP = 6f
        private const val KEY_HORIZONTAL_GAP_DP = 3f
        private const val SIDE_PADDING_DP = 4f
        private const val TOP_PADDING_DP = 8f
        private const val BOTTOM_PADDING_DP = 8f
    }

    private val density = resources.displayMetrics.density
    private val spaceCursorStepPx = SPACE_CURSOR_STEP_DP * density
    private val backspaceWordSwipePx = BACKSPACE_WORD_SWIPE_DP * density
    private val horizontalGapPx = KEY_HORIZONTAL_GAP_DP * density
    private val verticalGapPx = ROW_VERTICAL_GAP_DP * density
    private val sidePaddingPx = SIDE_PADDING_DP * density
    private val topPaddingPx = TOP_PADDING_DP * density
    private val bottomPaddingPx = BOTTOM_PADDING_DP * density
    private val shadowOffsetPx = 1.4f * density
    private val topHighlightInsetPx = 0.8f * density

    private val handler = Handler(Looper.getMainLooper())
    private val keyRects = ArrayList<KeyRect>(40)
    private val shadowRect = RectF()
    private val iconPath = Path()
    private val windowLocation = IntArray(2)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = (1f * density).coerceAtLeast(1f)
    }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (0.75f * density).coerceAtLeast(1f)
    }
    private val topRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (1f * density).coerceAtLeast(1f)
    }
    private val primaryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val secondaryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = 10f * resources.displayMetrics.scaledDensity
    }
    private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.9f * density
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var theme: KeyboardTheme = KeyboardTheme.fromConfiguration(resources.configuration)
    private var currentLayoutType: KeyboardLayoutType = KeyboardLayoutType.ZH_PINYIN
    private var lastAlphaLayoutType: KeyboardLayoutType = KeyboardLayoutType.ZH_PINYIN
    private var shiftState: ShiftState = ShiftState.OFF
    private var enterLabel: String = "↵"
    private var actionListener: KeyboardActionListener? = null

    private var cornerRadiusPx: Float = theme.keyCornerRadiusDp * density
    private var heightScale: Float = 1.0f
    private var normalKeyShader: LinearGradient? = null
    private var funcKeyShader: LinearGradient? = null
    private var bgGradientShader: LinearGradient? = null
    private val bgGradientMatrix = Matrix()
    private var gradientPhase: Float = 0f
    private var gradientAnimator: ValueAnimator? = null

    // Touch & gesture state
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var pressedKey: KeyRect? = null
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var lastSpaceSwipeX: Float = 0f
    private var spaceSwiped: Boolean = false
    private var secondaryTriggered: Boolean = false
    private var lastShiftTapTimeMs: Long = 0L
    private var backspaceRepeated: Boolean = false
    private var backspaceWordDeleted: Boolean = false
    private var backspaceRepeatCount: Int = 0

    // Popup preview
    private var previewPopup: PopupWindow? = null
    private var previewTextView: TextView? = null
    private var previewBgDrawable: GradientDrawable? = null

    private val longPressSecondaryRunnable = Runnable {
        val key = pressedKey ?: return@Runnable
        val secondary = key.spec.secondaryLabel ?: return@Runnable
        secondaryTriggered = true
        triggerHaptic()
        showKeyPreview(key, secondary)
        actionListener?.onKey(key.spec, secondary)
    }

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            val key = pressedKey ?: return
            if (key.spec.type != KeyType.BACKSPACE || backspaceWordDeleted) return
            backspaceRepeated = true
            backspaceRepeatCount++
            triggerHaptic()
            actionListener?.onBackspace()
            val nextDelay = if (backspaceRepeatCount < BACKSPACE_SLOW_COUNT) {
                BACKSPACE_SLOW_INTERVAL_MS
            } else {
                BACKSPACE_FAST_INTERVAL_MS
            }
            handler.postDelayed(this, nextDelay)
        }
    }

    init {
        isClickable = true
        isFocusable = false
        isHapticFeedbackEnabled = true
        applyThemeColors()
    }

    fun setKeyboardActionListener(listener: KeyboardActionListener?) {
        actionListener = listener
    }

    fun getLayoutType(): KeyboardLayoutType = currentLayoutType

    fun getShiftState(): ShiftState = shiftState

    fun setShiftState(state: ShiftState) {
        if (shiftState != state) {
            shiftState = state
            invalidate()
        }
    }

    fun setLayout(type: KeyboardLayoutType) {
        if (currentLayoutType == type) return
        cancelActiveGestures()
        if (type == KeyboardLayoutType.EN_QWERTY || type == KeyboardLayoutType.ZH_PINYIN) {
            lastAlphaLayoutType = type
        } else {
            // Reset shift when entering symbols
            if (shiftState != ShiftState.OFF) {
                shiftState = ShiftState.OFF
                actionListener?.onShiftStateChanged(shiftState)
            }
        }
        currentLayoutType = type
        recomputeKeyRects(width, height)
        invalidate()
    }

    fun setEnterLabel(label: String) {
        if (enterLabel != label) {
            enterLabel = label
            invalidate()
        }
    }

    fun setHeightScale(percent: Int) {
        val clamped = percent.coerceIn(78, 126) / 100f
        if (abs(clamped - heightScale) > 0.005f) {
            heightScale = clamped
            requestLayout()
        }
    }

    fun updateTheme(newTheme: KeyboardTheme) {
        theme = newTheme
        cornerRadiusPx = newTheme.keyCornerRadiusDp * density
        applyThemeColors()
        rebuildShaders(width, height)
        updateGradientAnimationState()
        invalidate()
    }

    private fun applyThemeColors() {
        bgPaint.color = theme.backgroundColor
        dividerPaint.color = theme.topDividerColor
        shadowPaint.color = theme.keyShadowColor
        borderPaint.color = theme.keyBorderOuterColor
        topRimPaint.color = theme.keyBorderTopColor
        secondaryTextPaint.color = theme.secondaryTextColor

        previewBgDrawable?.apply {
            setColor(theme.popupBgColor)
            setStroke((1f * density).toInt().coerceAtLeast(1), theme.popupBorderColor)
        }
        previewTextView?.setTextColor(theme.popupTextColor)
    }

    private fun rebuildShaders(viewWidth: Int, viewHeight: Int) {
        if (viewHeight <= 0) return
        val w = viewWidth.coerceAtLeast(1).toFloat()
        val h = viewHeight.toFloat()

        val gradColors = theme.bgGradientColors
        bgGradientShader = if (gradColors.size >= 2) {
            LinearGradient(
                0f,
                0f,
                w,
                h,
                gradColors,
                null,
                Shader.TileMode.MIRROR
            )
        } else {
            null
        }

        sheenPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h,
            theme.backgroundSheenTop,
            theme.backgroundSheenBottom,
            Shader.TileMode.CLAMP
        )
        val rowHeight = ((viewHeight - topPaddingPx - bottomPaddingPx) / 4f).coerceAtLeast(1f)
        normalKeyShader = LinearGradient(
            0f,
            0f,
            0f,
            rowHeight,
            theme.keyBgHighlightColor,
            theme.keyBgColor,
            Shader.TileMode.CLAMP
        )
        funcKeyShader = LinearGradient(
            0f,
            0f,
            0f,
            rowHeight,
            theme.funcKeyBgHighlightColor,
            theme.funcKeyBgColor,
            Shader.TileMode.CLAMP
        )
    }

    private fun updateGradientAnimationState() {
        val shouldRun = theme.isAnimatedGradient && isAttachedToWindow && visibility == View.VISIBLE
        if (shouldRun) {
            if (gradientAnimator == null) {
                gradientAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 7500L
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.RESTART
                    interpolator = LinearInterpolator()
                    addUpdateListener { anim ->
                        gradientPhase = anim.animatedValue as Float
                        invalidate()
                    }
                }
            }
            if (gradientAnimator?.isStarted == false) {
                gradientAnimator?.start()
            }
        } else {
            gradientAnimator?.cancel()
            gradientAnimator = null
            gradientPhase = 0f
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = MeasureSpec.getSize(widthMeasureSpec)
        val isLandscape = resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val baseHeightDp = if (isLandscape) KEYBOARD_HEIGHT_LANDSCAPE_DP else KEYBOARD_HEIGHT_PORTRAIT_DP
        val desiredHeight = (baseHeightDp * heightScale * density).roundToInt()

        val finalHeight = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(desiredWidth, finalHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders(w, h)
        recomputeKeyRects(w, h)
    }

    private fun recomputeKeyRects(totalWidth: Int, totalHeight: Int) {
        keyRects.clear()
        if (totalWidth <= 0 || totalHeight <= 0) return

        val rows = KeyboardLayouts.getLayout(currentLayoutType)
        if (rows.isEmpty()) return

        val contentWidth = (totalWidth - sidePaddingPx * 2f).coerceAtLeast(1f)
        val contentHeight = (totalHeight - topPaddingPx - bottomPaddingPx).coerceAtLeast(1f)
        val rowHeight = contentHeight / rows.size

        for (rowIndex in rows.indices) {
            val row = rows[rowIndex]
            val rowTop = topPaddingPx + rowIndex * rowHeight
            val rowBottom = rowTop + rowHeight

            val totalWeight = row.fold(0f) { acc, spec -> acc + spec.weight }
            val isAlphaMiddleRow = rowIndex == 1 &&
                (currentLayoutType == KeyboardLayoutType.EN_QWERTY ||
                    currentLayoutType == KeyboardLayoutType.ZH_PINYIN)

            val rowHorizontalInset = if (isAlphaMiddleRow) {
                contentWidth * 0.05f
            } else {
                0f
            }
            val rowAvailableWidth = (contentWidth - rowHorizontalInset * 2f).coerceAtLeast(1f)
            var cursorX = sidePaddingPx + rowHorizontalInset

            for (keyIndex in row.indices) {
                val spec = row[keyIndex]
                val keyCellWidth = rowAvailableWidth * (spec.weight / totalWeight)

                // Expand hit rect of edge keys in row 2 slightly to avoid dead edge taps
                val hitLeft = if (isAlphaMiddleRow && keyIndex == 0) sidePaddingPx else cursorX
                val hitRight = if (isAlphaMiddleRow && keyIndex == row.lastIndex) {
                    totalWidth - sidePaddingPx
                } else {
                    cursorX + keyCellWidth
                }

                val hitRect = RectF(hitLeft, rowTop, hitRight, rowBottom)
                val drawRect = RectF(
                    cursorX + horizontalGapPx,
                    rowTop + verticalGapPx * 0.5f,
                    cursorX + keyCellWidth - horizontalGapPx,
                    rowBottom - verticalGapPx * 0.5f
                )

                keyRects.add(KeyRect(spec, hitRect, drawRect))
                cursorX += keyCellWidth
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 1. Rich solid / multi-stop gradient / animated flowing background
        val shader = bgGradientShader
        if (shader != null) {
            if (theme.isAnimatedGradient) {
                val angle = (gradientPhase * 2.0 * Math.PI).toFloat()
                val shiftX = cos(angle) * width * 0.65f
                val shiftY = sin(angle) * height * 0.55f
                bgGradientMatrix.reset()
                bgGradientMatrix.setTranslate(shiftX, shiftY)
                shader.setLocalMatrix(bgGradientMatrix)
            } else {
                bgGradientMatrix.reset()
                shader.setLocalMatrix(bgGradientMatrix)
            }
            bgPaint.shader = shader
        } else {
            bgPaint.shader = null
            bgPaint.color = theme.backgroundColor
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        bgPaint.shader = null
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), sheenPaint)
        canvas.drawLine(0f, 0.5f, width.toFloat(), 0.5f, dividerPaint)

        // 2. Keys
        for (i in keyRects.indices) {
            val keyRect = keyRects[i]
            val isPressed = keyRect === pressedKey
            drawKey(canvas, keyRect, isPressed)
        }
    }

    private fun drawKey(canvas: Canvas, keyRect: KeyRect, isPressed: Boolean) {
        val spec = keyRect.spec
        val rect = keyRect.drawRect

        val isAccentEnter = spec.type == KeyType.ENTER && enterLabel != "↵"
        val isShiftActive = spec.type == KeyType.SHIFT && shiftState != ShiftState.OFF
        val isFuncKey = spec.type == KeyType.SHIFT ||
            spec.type == KeyType.BACKSPACE ||
            spec.type == KeyType.MODE_SYMBOL ||
            spec.type == KeyType.MODE_SYMBOL_MORE ||
            spec.type == KeyType.LANG_SWITCH ||
            spec.type == KeyType.ENTER

        // Subtle soft shadow underneath unpressed keycap
        if (!isPressed) {
            shadowRect.set(rect.left, rect.top + shadowOffsetPx, rect.right, rect.bottom + shadowOffsetPx)
            canvas.drawRoundRect(shadowRect, cornerRadiusPx, cornerRadiusPx, shadowPaint)
        }

        // Keycap fill
        keyPaint.shader = null
        when {
            isAccentEnter || isShiftActive -> {
                keyPaint.color = if (isPressed) theme.accentKeyPressedColor else theme.accentKeyBgColor
            }
            isPressed && isFuncKey -> keyPaint.color = theme.funcKeyPressedColor
            isPressed -> keyPaint.color = theme.keyPressedColor
            isFuncKey -> {
                keyPaint.color = theme.funcKeyBgColor
                keyPaint.shader = funcKeyShader
            }
            else -> {
                keyPaint.color = theme.keyBgColor
                keyPaint.shader = normalKeyShader
            }
        }

        // Slight visual press offset for tactile feel
        val drawTopOffset = if (isPressed) 0.8f * density else 0f
        if (drawTopOffset > 0f) {
            canvas.save()
            canvas.translate(0f, drawTopOffset)
        }

        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, keyPaint)
        keyPaint.shader = null

        // Outer hairline border + specular top glass highlight (user-toggleable)
        if (theme.showKeyBorder) {
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, borderPaint)
            canvas.drawLine(
                rect.left + cornerRadiusPx,
                rect.top + topHighlightInsetPx,
                rect.right - cornerRadiusPx,
                rect.top + topHighlightInsetPx,
                topRimPaint
            )
        }

        // Foreground label or vector icon
        val contentColor = if (isAccentEnter || isShiftActive) theme.accentKeyTextColor else theme.textColor
        when (spec.type) {
            KeyType.SHIFT -> drawShiftIcon(canvas, rect, contentColor)
            KeyType.BACKSPACE -> drawBackspaceIcon(canvas, rect, contentColor)
            KeyType.ENTER -> drawEnterContent(canvas, rect, contentColor)
            KeyType.SPACE -> drawSpaceContent(canvas, rect, contentColor, isPressed && spaceSwiped)
            else -> drawTextKeyContent(canvas, rect, spec, contentColor)
        }

        if (drawTopOffset > 0f) {
            canvas.restore()
        }
    }

    private fun drawTextKeyContent(canvas: Canvas, rect: RectF, spec: KeySpec, color: Int) {
        val displayLabel = getDisplayLabel(spec)
        primaryTextPaint.color = color
        primaryTextPaint.typeface = when (spec.type) {
            KeyType.MODE_SYMBOL, KeyType.MODE_SYMBOL_MORE, KeyType.LANG_SWITCH ->
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            else -> Typeface.DEFAULT
        }
        primaryTextPaint.textSize = when (spec.type) {
            KeyType.MODE_SYMBOL, KeyType.MODE_SYMBOL_MORE -> 13f * resources.displayMetrics.scaledDensity
            KeyType.LANG_SWITCH -> 12.5f * resources.displayMetrics.scaledDensity
            KeyType.COMMA, KeyType.PERIOD -> 20f * resources.displayMetrics.scaledDensity
            else -> {
                if (currentLayoutType == KeyboardLayoutType.EN_QWERTY ||
                    currentLayoutType == KeyboardLayoutType.ZH_PINYIN
                ) {
                    21f * resources.displayMetrics.scaledDensity
                } else {
                    18.5f * resources.displayMetrics.scaledDensity
                }
            }
        }

        val fontMetrics = primaryTextPaint.fontMetrics
        val baseline = rect.centerY() - (fontMetrics.ascent + fontMetrics.descent) * 0.5f
        canvas.drawText(displayLabel, rect.centerX(), baseline, primaryTextPaint)

        val secondary = spec.secondaryLabel
        if (!secondary.isNullOrEmpty()) {
            canvas.drawText(
                secondary,
                rect.right - 4.5f * density,
                rect.top + 11.5f * density,
                secondaryTextPaint
            )
        }
    }

    private fun drawSpaceContent(
        canvas: Canvas,
        rect: RectF,
        color: Int,
        showingCursorSwipe: Boolean
    ) {
        primaryTextPaint.color = if (showingCursorSwipe) theme.accentKeyBgColor else theme.secondaryTextColor
        primaryTextPaint.typeface = Typeface.DEFAULT
        primaryTextPaint.textSize = 12.5f * resources.displayMetrics.scaledDensity
        val label = if (showingCursorSwipe) "◄   光标   ►" else currentLayoutLabelForSpace()
        val fontMetrics = primaryTextPaint.fontMetrics
        val baseline = rect.centerY() - (fontMetrics.ascent + fontMetrics.descent) * 0.5f
        canvas.drawText(label, rect.centerX(), baseline, primaryTextPaint)
    }

    private fun currentLayoutLabelForSpace(): String = when (currentLayoutType) {
        KeyboardLayoutType.ZH_PINYIN -> "拼音"
        KeyboardLayoutType.EN_QWERTY -> "English"
        KeyboardLayoutType.SYMBOL_PAGE_1, KeyboardLayoutType.SYMBOL_PAGE_2 ->
            if (lastAlphaLayoutType == KeyboardLayoutType.ZH_PINYIN) "空格" else "Space"
    }

    private fun drawEnterContent(canvas: Canvas, rect: RectF, color: Int) {
        if (enterLabel != "↵") {
            primaryTextPaint.color = color
            primaryTextPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            primaryTextPaint.textSize = 13.5f * resources.displayMetrics.scaledDensity
            val fontMetrics = primaryTextPaint.fontMetrics
            val baseline = rect.centerY() - (fontMetrics.ascent + fontMetrics.descent) * 0.5f
            canvas.drawText(enterLabel, rect.centerX(), baseline, primaryTextPaint)
            return
        }

        // Clean return arrow icon
        val cx = rect.centerX()
        val cy = rect.centerY()
        val w = 8f * density
        val h = 4.5f * density
        iconStrokePaint.color = color
        iconPath.reset()
        iconPath.moveTo(cx + w, cy - h)
        iconPath.lineTo(cx + w, cy + h * 0.35f)
        iconPath.lineTo(cx - w, cy + h * 0.35f)
        canvas.drawPath(iconPath, iconStrokePaint)

        iconPath.reset()
        iconPath.moveTo(cx - w + 4f * density, cy - h * 0.45f)
        iconPath.lineTo(cx - w, cy + h * 0.35f)
        iconPath.lineTo(cx - w + 4f * density, cy + h * 1.15f)
        canvas.drawPath(iconPath, iconStrokePaint)
    }

    private fun drawShiftIcon(canvas: Canvas, rect: RectF, color: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY() - if (shiftState == ShiftState.CAPS_LOCK) 1.5f * density else 0f
        val halfHead = 7.5f * density
        val stemHalf = 3.2f * density
        val topY = cy - 7.5f * density
        val midY = cy + 0.5f * density
        val bottomY = cy + 6.5f * density

        iconPath.reset()
        iconPath.moveTo(cx, topY)
        iconPath.lineTo(cx + halfHead, midY)
        iconPath.lineTo(cx + stemHalf, midY)
        iconPath.lineTo(cx + stemHalf, bottomY)
        iconPath.lineTo(cx - stemHalf, bottomY)
        iconPath.lineTo(cx - stemHalf, midY)
        iconPath.lineTo(cx - halfHead, midY)
        iconPath.close()

        if (shiftState == ShiftState.OFF) {
            iconStrokePaint.color = color
            canvas.drawPath(iconPath, iconStrokePaint)
        } else {
            iconFillPaint.color = color
            canvas.drawPath(iconPath, iconFillPaint)
            if (shiftState == ShiftState.CAPS_LOCK) {
                val barY = bottomY + 3.8f * density
                iconStrokePaint.color = color
                canvas.drawLine(cx - 6f * density, barY, cx + 6f * density, barY, iconStrokePaint)
            }
        }
    }

    private fun drawBackspaceIcon(canvas: Canvas, rect: RectF, color: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val leftX = cx - 9.5f * density
        val bodyLeftX = cx - 4f * density
        val rightX = cx + 9f * density
        val halfH = 6.2f * density

        iconPath.reset()
        iconPath.moveTo(leftX, cy)
        iconPath.lineTo(bodyLeftX, cy - halfH)
        iconPath.lineTo(rightX, cy - halfH)
        iconPath.lineTo(rightX, cy + halfH)
        iconPath.lineTo(bodyLeftX, cy + halfH)
        iconPath.close()

        iconStrokePaint.color = color
        canvas.drawPath(iconPath, iconStrokePaint)

        val xCenter = (bodyLeftX + rightX) * 0.5f - 0.5f * density
        val xHalf = 2.6f * density
        canvas.drawLine(xCenter - xHalf, cy - xHalf, xCenter + xHalf, cy + xHalf, iconStrokePaint)
        canvas.drawLine(xCenter + xHalf, cy - xHalf, xCenter - xHalf, cy + xHalf, iconStrokePaint)
    }

    private fun getDisplayLabel(spec: KeySpec): String {
        if (spec.type == KeyType.CHAR &&
            (currentLayoutType == KeyboardLayoutType.EN_QWERTY ||
                currentLayoutType == KeyboardLayoutType.ZH_PINYIN) &&
            spec.label.length == 1 &&
            spec.label[0].isLetter()
        ) {
            return if (shiftState != ShiftState.OFF) {
                spec.label.uppercase()
            } else {
                spec.label.lowercase()
            }
        }
        return spec.label
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val index = event.actionIndex
                activePointerId = event.getPointerId(index)
                startKeyPress(event.getX(index), event.getY(index))
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Fast rollover typing: commit current active key immediately before handling new tap
                finishActiveKey(cancelled = false)
                val index = event.actionIndex
                activePointerId = event.getPointerId(index)
                startKeyPress(event.getX(index), event.getY(index))
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val pointerIndex = event.findPointerIndex(activePointerId)
                if (pointerIndex >= 0) {
                    handleMove(event.getX(pointerIndex), event.getY(pointerIndex))
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val pointerId = event.getPointerId(event.actionIndex)
                if (pointerId == activePointerId) {
                    finishActiveKey(cancelled = false)
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                finishActiveKey(cancelled = false)
                activePointerId = MotionEvent.INVALID_POINTER_ID
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                finishActiveKey(cancelled = true)
                activePointerId = MotionEvent.INVALID_POINTER_ID
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun startKeyPress(x: Float, y: Float) {
        cancelTimers()
        downX = x
        downY = y
        lastSpaceSwipeX = x
        spaceSwiped = false
        secondaryTriggered = false
        backspaceRepeated = false
        backspaceWordDeleted = false
        backspaceRepeatCount = 0

        val key = findKeyAt(x, y)
        pressedKey = key
        invalidate()

        if (key == null) {
            dismissKeyPreview()
            return
        }

        triggerHaptic()

        when (key.spec.type) {
            KeyType.CHAR, KeyType.COMMA, KeyType.PERIOD -> {
                showKeyPreview(key, getDisplayLabel(key.spec))
                if (!key.spec.secondaryLabel.isNullOrEmpty()) {
                    handler.postDelayed(longPressSecondaryRunnable, LONG_PRESS_SECONDARY_MS)
                }
            }

            KeyType.BACKSPACE -> {
                handler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
            }

            else -> {
                dismissKeyPreview()
            }
        }
    }

    private fun handleMove(x: Float, y: Float) {
        val current = pressedKey ?: return

        when (current.spec.type) {
            KeyType.SPACE -> {
                val deltaX = x - lastSpaceSwipeX
                if (abs(deltaX) >= spaceCursorStepPx) {
                    val steps = (deltaX / spaceCursorStepPx).toInt()
                    if (steps != 0) {
                        spaceSwiped = true
                        lastSpaceSwipeX += steps * spaceCursorStepPx
                        val direction = if (steps > 0) 1 else -1
                        repeat(abs(steps)) {
                            triggerHaptic()
                            actionListener?.onCursorMove(direction)
                        }
                        invalidate()
                    }
                }
            }

            KeyType.BACKSPACE -> {
                if (!backspaceWordDeleted && (downX - x) >= backspaceWordSwipePx) {
                    backspaceWordDeleted = true
                    handler.removeCallbacks(backspaceRepeatRunnable)
                    triggerHaptic()
                    actionListener?.onDeleteWord()
                }
            }

            else -> {
                // Cancel secondary long press only if finger moves far off the key
                if (!secondaryTriggered) {
                    val hit = findKeyAt(x, y)
                    if (hit != null && hit !== current) {
                        handler.removeCallbacks(longPressSecondaryRunnable)
                        pressedKey = hit
                        downX = x
                        downY = y
                        invalidate()
                        if (hit.spec.type == KeyType.CHAR ||
                            hit.spec.type == KeyType.COMMA ||
                            hit.spec.type == KeyType.PERIOD
                        ) {
                            showKeyPreview(hit, getDisplayLabel(hit.spec))
                            if (!hit.spec.secondaryLabel.isNullOrEmpty()) {
                                handler.postDelayed(longPressSecondaryRunnable, LONG_PRESS_SECONDARY_MS)
                            }
                        } else {
                            dismissKeyPreview()
                        }
                    }
                }
            }
        }
    }

    private fun finishActiveKey(cancelled: Boolean) {
        cancelTimers()
        dismissKeyPreview()

        val key = pressedKey
        pressedKey = null
        val wasSpaceSwiped = spaceSwiped
        val wasSecondaryTriggered = secondaryTriggered
        val wasBackspaceRepeated = backspaceRepeated
        val wasBackspaceWordDeleted = backspaceWordDeleted

        spaceSwiped = false
        secondaryTriggered = false
        backspaceRepeated = false
        backspaceWordDeleted = false
        backspaceRepeatCount = 0

        invalidate()

        if (cancelled || key == null) return

        val spec = key.spec
        when (spec.type) {
            KeyType.CHAR -> {
                if (!wasSecondaryTriggered) {
                    val text = getDisplayLabel(spec)
                    actionListener?.onKey(spec, text)
                    if (shiftState == ShiftState.SINGLE_CAPS) {
                        shiftState = ShiftState.OFF
                        actionListener?.onShiftStateChanged(shiftState)
                        invalidate()
                    }
                }
            }

            KeyType.COMMA, KeyType.PERIOD -> {
                if (!wasSecondaryTriggered) {
                    actionListener?.onKey(spec, spec.label)
                }
            }

            KeyType.SPACE -> {
                if (!wasSpaceSwiped) {
                    actionListener?.onKey(spec, " ")
                }
            }

            KeyType.BACKSPACE -> {
                if (!wasBackspaceRepeated && !wasBackspaceWordDeleted) {
                    actionListener?.onBackspace()
                }
            }

            KeyType.SHIFT -> handleShiftTap()

            KeyType.ENTER -> actionListener?.onEnter()

            KeyType.LANG_SWITCH -> actionListener?.onSwitchLanguage()

            KeyType.MODE_SYMBOL -> {
                val target = when (currentLayoutType) {
                    KeyboardLayoutType.SYMBOL_PAGE_1, KeyboardLayoutType.SYMBOL_PAGE_2 -> {
                        if (spec.label == "?123") {
                            KeyboardLayoutType.SYMBOL_PAGE_1
                        } else {
                            lastAlphaLayoutType
                        }
                    }
                    else -> KeyboardLayoutType.SYMBOL_PAGE_1
                }
                actionListener?.onSwitchSymbolMode(target)
            }

            KeyType.MODE_SYMBOL_MORE -> {
                actionListener?.onSwitchSymbolMode(KeyboardLayoutType.SYMBOL_PAGE_2)
            }
        }
    }

    private fun handleShiftTap() {
        val now = System.currentTimeMillis()
        shiftState = when (shiftState) {
            ShiftState.OFF -> {
                lastShiftTapTimeMs = now
                ShiftState.SINGLE_CAPS
            }
            ShiftState.SINGLE_CAPS -> {
                if (now - lastShiftTapTimeMs <= SHIFT_DOUBLE_TAP_MS) {
                    lastShiftTapTimeMs = 0L
                    ShiftState.CAPS_LOCK
                } else {
                    lastShiftTapTimeMs = 0L
                    ShiftState.OFF
                }
            }
            ShiftState.CAPS_LOCK -> {
                lastShiftTapTimeMs = 0L
                ShiftState.OFF
            }
        }
        actionListener?.onShiftStateChanged(shiftState)
        invalidate()
    }

    private fun findKeyAt(x: Float, y: Float): KeyRect? {
        for (i in keyRects.indices) {
            val kr = keyRects[i]
            if (kr.hitRect.contains(x, y)) {
                return kr
            }
        }
        return null
    }

    private fun showKeyPreview(key: KeyRect, label: String) {
        if (windowToken == null) return

        val popupWidth = (key.drawRect.width() * 1.45f).coerceAtLeast(48f * density).roundToInt()
        val popupHeight = (key.drawRect.height() * 1.38f).coerceAtLeast(56f * density).roundToInt()

        val textView = previewTextView ?: TextView(context).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            elevation = 8f * density
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * density
                setColor(theme.popupBgColor)
                setStroke((1f * density).toInt().coerceAtLeast(1), theme.popupBorderColor)
            }
            previewBgDrawable = bg
            background = bg
            setTextColor(theme.popupTextColor)
            previewTextView = this
        }

        textView.text = label
        textView.setTextColor(theme.popupTextColor)

        val popup = previewPopup ?: PopupWindow(
            textView,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            false
        ).apply {
            isTouchable = false
            isFocusable = false
            isOutsideTouchable = false
            animationStyle = 0
            elevation = 10f * density
            previewPopup = this
        }

        popup.width = popupWidth
        popup.height = popupHeight

        getLocationInWindow(windowLocation)
        val rawX = (windowLocation[0] + key.drawRect.centerX() - popupWidth * 0.5f).roundToInt()
        val clampedX = rawX.coerceIn(
            (4 * density).roundToInt(),
            (windowLocation[0] + width - popupWidth - (4 * density).roundToInt()).coerceAtLeast(0)
        )
        val popupY = (windowLocation[1] + key.drawRect.top - popupHeight - 8f * density).roundToInt()

        if (popup.isShowing) {
            popup.update(clampedX, popupY, popupWidth, popupHeight)
        } else {
            try {
                popup.showAtLocation(this, Gravity.NO_GRAVITY, clampedX, popupY)
            } catch (_: RuntimeException) {
                // Window token may become invalid during rapid detach transitions.
            }
        }
    }

    private fun dismissKeyPreview() {
        previewPopup?.let { popup ->
            if (popup.isShowing) {
                try {
                    popup.dismiss()
                } catch (_: RuntimeException) {
                    // Ignore detach race during IME window teardown.
                }
            }
        }
    }

    private fun triggerHaptic() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun cancelTimers() {
        handler.removeCallbacks(longPressSecondaryRunnable)
        handler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun cancelActiveGestures() {
        cancelTimers()
        dismissKeyPreview()
        pressedKey = null
        activePointerId = MotionEvent.INVALID_POINTER_ID
        spaceSwiped = false
        secondaryTriggered = false
        backspaceRepeated = false
        backspaceWordDeleted = false
        backspaceRepeatCount = 0
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateGradientAnimationState()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateGradientAnimationState()
    }

    override fun onDetachedFromWindow() {
        gradientAnimator?.cancel()
        gradientAnimator = null
        cancelActiveGestures()
        super.onDetachedFromWindow()
    }
}
