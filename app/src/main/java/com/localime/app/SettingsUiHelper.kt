// File: app/src/main/java/com/localime/app/SettingsUiHelper.kt
package com.localime.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

/**
 * Native View builders for SettingsActivity with:
 * - Corner-clipped Material ripples on every interactive element
 * - Minimum 48dp touch targets across rows, chips, swatches, and buttons
 * - In-place state handles so taps never destroy/rebuild the View tree
 * - SwitchCompat full-row clickability & separated slider preview/commit callbacks
 */
object SettingsUiHelper {

    class SwitchRowHandle(
        private val switchView: SwitchCompat,
        private val listenerGuard: (Boolean) -> Unit
    ) {
        fun setCheckedSilently(checked: Boolean) {
            listenerGuard(true)
            switchView.isChecked = checked
            listenerGuard(false)
        }
    }

    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun createRoundedMask(context: Context, cornerRadiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, cornerRadiusDp).toFloat()
            setColor(Color.WHITE)
        }

    fun createRippleDrawable(
        context: Context,
        content: GradientDrawable,
        cornerRadiusDp: Float,
        rippleColor: Int
    ): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(rippleColor),
        content,
        createRoundedMask(context, cornerRadiusDp)
    )

    fun createNeutralRowRipple(context: Context, cornerRadiusDp: Float = 10f): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(ContextCompat.getColor(context, R.color.ripple_neutral)),
            null,
            createRoundedMask(context, cornerRadiusDp)
        )

    fun createDangerButtonDrawable(context: Context, cornerRadiusDp: Float = 12f): RippleDrawable {
        val content = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, cornerRadiusDp).toFloat()
            setColor(ContextCompat.getColor(context, R.color.danger_bg))
            setStroke(dp(context, 1f).coerceAtLeast(1), ContextCompat.getColor(context, R.color.danger_border))
        }
        return createRippleDrawable(
            context = context,
            content = content,
            cornerRadiusDp = cornerRadiusDp,
            rippleColor = ContextCompat.getColor(context, R.color.ripple_danger)
        )
    }

    fun createCard(parent: LinearLayout, topMarginDp: Float = 12f): LinearLayout {
        val context = parent.context
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            val pad = dp(context, 16f)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(context, topMarginDp)
            }
        }
    }

    fun addSectionLabel(parent: LinearLayout, text: String, topMarginDp: Float = 14f) {
        val ctx = parent.context
        val tv = TextView(ctx).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.brand_secondary_text))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(ctx, topMarginDp)
                marginStart = dp(ctx, 4f)
                bottomMargin = dp(ctx, 2f)
            }
        }
        parent.addView(tv)
    }

    fun addDivider(parent: LinearLayout, marginVerticalDp: Float = 10f) {
        val ctx = parent.context
        val div = View(ctx).apply {
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_border))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, 1f).coerceAtLeast(1)
            ).apply {
                val mv = dp(ctx, marginVerticalDp)
                topMargin = mv
                bottomMargin = mv
            }
        }
        parent.addView(div)
    }

    fun addInfoText(
        parent: LinearLayout,
        text: String,
        textSizeSp: Float = 12.5f,
        isSecondary: Boolean = true,
        isBold: Boolean = false,
        topMarginDp: Float = 4f
    ): TextView {
        val ctx = parent.context
        val tv = TextView(ctx).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (isSecondary) R.color.text_secondary else R.color.text_primary
                )
            )
            if (isBold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setLineSpacing(0f, 1.25f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(ctx, topMarginDp)
            }
        }
        parent.addView(tv)
        return tv
    }

    fun addNavItem(
        parent: LinearLayout,
        badge: String,
        title: String,
        subtitle: String,
        onClick: (View) -> Unit
    ) {
        val ctx = parent.context
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card_clickable)
            isClickable = true
            isFocusable = true
            minimumHeight = dp(ctx, 68f)
            val padH = dp(ctx, 16f)
            val padV = dp(ctx, 14f)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(ctx, 10f)
            }
            setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onClick(view)
            }
        }

        val badgeView = TextView(ctx).apply {
            text = badge
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ContextCompat.getColor(ctx, R.color.brand_secondary_text))
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(ctx, R.color.brand_secondary_bg))
            }
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 42f), dp(ctx, 42f))
        }

        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(ctx, 14f)
                marginEnd = dp(ctx, 8f)
            }
        }

        textCol.addView(TextView(ctx).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        })

        textCol.addView(TextView(ctx).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(ctx, 2f)
            }
        })

        val chevron = TextView(ctx).apply {
            text = "›"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
        }

        card.addView(badgeView)
        card.addView(textCol)
        card.addView(chevron)
        parent.addView(card)
    }

    fun addSwitchRow(
        parent: LinearLayout,
        title: String,
        subtitle: String? = null,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ): SwitchRowHandle {
        val ctx = parent.context
        var suppressCallback = false

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 52f)
            background = createNeutralRowRipple(ctx, cornerRadiusDp = 10f)
            isClickable = true
            isFocusable = true
            setPadding(dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 2f), dp(ctx, 4f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(ctx, 12f)
            }
        }
        textCol.addView(TextView(ctx).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        })
        if (!subtitle.isNullOrEmpty()) {
            textCol.addView(TextView(ctx).apply {
                text = subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(ctx, 2f) }
            })
        }

        val sw = SwitchCompat(ctx).apply {
            isChecked = checked
            minWidth = dp(ctx, 48f)
            minHeight = dp(ctx, 48f)
            setOnCheckedChangeListener { view, isChecked ->
                if (suppressCallback) return@setOnCheckedChangeListener
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onToggle(isChecked)
            }
        }

        row.setOnClickListener {
            sw.toggle()
        }

        row.addView(textCol)
        row.addView(sw)
        parent.addView(row)
        return SwitchRowHandle(sw) { suppress -> suppressCallback = suppress }
    }

    private data class ChipSlot(
        val key: String,
        val view: TextView,
        val bg: GradientDrawable,
        val ripple: RippleDrawable
    )

    fun addChipChoiceRow(
        parent: LinearLayout,
        title: String,
        options: List<Pair<String, String>>,
        selectedKey: String,
        onSelected: (String) -> Unit
    ) {
        val ctx = parent.context
        val colorPrimary = ContextCompat.getColor(ctx, R.color.brand_primary)
        val colorSecondaryBg = ContextCompat.getColor(ctx, R.color.brand_secondary_bg)
        val colorOnPrimary = ContextCompat.getColor(ctx, R.color.text_on_primary)
        val colorSecondaryText = ContextCompat.getColor(ctx, R.color.brand_secondary_text)
        val rippleOnPrimary = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.ripple_on_primary))
        val rippleAccent = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.ripple_accent))

        parent.addView(TextView(ctx).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        })

        var activeKey = selectedKey
        val slots = ArrayList<ChipSlot>(options.size)

        fun applyChipStyle(slot: ChipSlot, isSelected: Boolean) {
            slot.bg.setColor(if (isSelected) colorPrimary else colorSecondaryBg)
            slot.ripple.setColor(if (isSelected) rippleOnPrimary else rippleAccent)
            slot.view.setTextColor(if (isSelected) colorOnPrimary else colorSecondaryText)
            slot.view.typeface = if (isSelected) {
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            } else {
                Typeface.DEFAULT
            }
            slot.view.isSelected = isSelected
        }

        var currentRow: LinearLayout? = null
        val rowLimit = if (options.size <= 3) options.size else if (options.size == 4) 2 else 3
        for ((index, pair) in options.withIndex()) {
            if (index % rowLimit == 0) {
                currentRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(ctx, if (index == 0) 8f else 6f)
                    }
                }
                parent.addView(currentRow)
            }
            val (key, label) = pair
            val isSelected = key == activeKey
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, 10f).toFloat()
            }
            val ripple = createRippleDrawable(
                context = ctx,
                content = bg,
                cornerRadiusDp = 10f,
                rippleColor = ContextCompat.getColor(ctx, R.color.ripple_accent)
            )
            val chip = TextView(ctx).apply {
                text = label
                gravity = Gravity.CENTER
                minHeight = dp(ctx, 48f)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                background = ripple
                setPadding(dp(ctx, 8f), dp(ctx, 6f), dp(ctx, 8f), dp(ctx, 6f))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index % rowLimit > 0) marginStart = dp(ctx, 6f)
                }
                isClickable = true
                isFocusable = true
            }
            val slot = ChipSlot(key, chip, bg, ripple)
            applyChipStyle(slot, isSelected)
            slots.add(slot)

            chip.setOnClickListener { view ->
                if (activeKey == key) return@setOnClickListener
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val prevKey = activeKey
                activeKey = key
                for (s in slots) {
                    if (s.key == prevKey) applyChipStyle(s, false)
                    else if (s.key == activeKey) applyChipStyle(s, true)
                }
                onSelected(key)
            }
            currentRow?.addView(chip)
        }
    }

    /**
     * Slider row that separates live in-memory preview ([onPreview]) from
     * SharedPreferences persistence ([onCommit] on finger lift / optional flush).
     */
    fun addSliderRow(
        parent: LinearLayout,
        title: String,
        valueText: String,
        min: Int,
        max: Int,
        current: Int,
        formatValue: (Int) -> String,
        flushRegistry: MutableList<() -> Unit>? = null,
        onPreview: ((Int) -> Unit)? = null,
        onCommit: (Int) -> Unit
    ) {
        val ctx = parent.context
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        header.addView(TextView(ctx).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val valueTv = TextView(ctx).apply {
            text = valueText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.brand_primary))
        }
        header.addView(valueTv)
        parent.addView(header)

        var pendingValue: Int? = null
        val commitPending: () -> Unit = {
            val v = pendingValue
            if (v != null) {
                pendingValue = null
                onCommit(v)
            }
        }
        flushRegistry?.add(commitPending)

        val seekBar = SeekBar(ctx).apply {
            this.max = (max - min).coerceAtLeast(1)
            progress = (current - min).coerceIn(0, this.max)
            minimumHeight = dp(ctx, 48f)
            val padV = dp(ctx, 8f)
            setPadding(paddingLeft, padV, paddingRight, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(ctx, 2f)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p
                    valueTv.text = formatValue(v)
                    if (fromUser) {
                        pendingValue = v
                        onPreview?.invoke(v)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    commitPending()
                }
            })
        }
        parent.addView(seekBar)
    }

    fun addButton(
        parent: LinearLayout,
        text: String,
        isPrimary: Boolean = false,
        isDanger: Boolean = false,
        topMarginDp: Float = 10f,
        onClick: () -> Unit
    ): Button {
        val ctx = parent.context
        return Button(ctx).apply {
            this.text = text
            isAllCaps = false
            stateListAnimator = null
            minHeight = dp(ctx, 48f)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            when {
                isDanger -> {
                    setTextColor(ContextCompat.getColor(ctx, R.color.danger_text))
                    background = createDangerButtonDrawable(ctx, 12f)
                }
                isPrimary -> {
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_on_primary))
                    setBackgroundResource(R.drawable.bg_button_primary)
                }
                else -> {
                    setTextColor(ContextCompat.getColor(ctx, R.color.brand_secondary_text))
                    setBackgroundResource(R.drawable.bg_button_secondary)
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(ctx, topMarginDp)
            }
            setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onClick()
            }
        }.also { parent.addView(it) }
    }
}
