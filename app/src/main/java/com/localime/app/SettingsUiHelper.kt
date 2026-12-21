// File: app/src/main/java/com/localime/app/SettingsUiHelper.kt
package com.localime.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Compact native View builders for SettingsActivity so all 7 settings pages
 * share uniform Material-like cards, spacing, and accessible 48dp touch targets.
 */
object SettingsUiHelper {

    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt()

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
        onClick: () -> Unit
    ) {
        val ctx = parent.context
        val card = createCard(parent, topMarginDp = 10f).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(ctx, 64f)
            val padH = dp(ctx, 16f)
            val padV = dp(ctx, 14f)
            setPadding(padH, padV, padH, padV)
            setOnClickListener { onClick() }
        }

        val badgeView = TextView(ctx).apply {
            text = badge
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(ctx, R.color.brand_secondary_bg))
            }
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 40f), dp(ctx, 40f))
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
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
    ): Switch {
        val ctx = parent.context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 50f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(ctx, 10f)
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

        val sw = Switch(ctx).apply {
            isChecked = checked
            minWidth = dp(ctx, 48f)
            minHeight = dp(ctx, 48f)
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }

        row.addView(textCol)
        row.addView(sw)
        parent.addView(row)
        return sw
    }

    fun addChipChoiceRow(
        parent: LinearLayout,
        title: String,
        options: List<Pair<String, String>>,
        selectedKey: String,
        onSelected: (String) -> Unit
    ) {
        val ctx = parent.context
        parent.addView(TextView(ctx).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        })

        val chipsContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(ctx, 8f)
            }
        }

        // Wrap into multiple rows of max 3 items so labels never crowd on compact phones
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
                        if (index > 0) topMargin = dp(ctx, 6f)
                    }
                }
                parent.addView(currentRow)
            }
            val (key, label) = pair
            val isSelected = key == selectedKey
            val chip = TextView(ctx).apply {
                text = label
                gravity = Gravity.CENTER
                minHeight = dp(ctx, 40f)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = if (isSelected) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
                setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        if (isSelected) R.color.text_on_primary else R.color.brand_secondary_text
                    )
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(ctx, 10f).toFloat()
                    setColor(
                        ContextCompat.getColor(
                            ctx,
                            if (isSelected) R.color.brand_primary else R.color.brand_secondary_bg
                        )
                    )
                }
                setPadding(dp(ctx, 8f), dp(ctx, 6f), dp(ctx, 8f), dp(ctx, 6f))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index % rowLimit > 0) marginStart = dp(ctx, 6f)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { onSelected(key) }
            }
            currentRow?.addView(chip)
        }
        if (chipsContainer.childCount > 0) {
            parent.addView(chipsContainer)
        }
    }

    fun addSliderRow(
        parent: LinearLayout,
        title: String,
        valueText: String,
        min: Int,
        max: Int,
        current: Int,
        formatValue: (Int) -> String,
        onChanged: (Int) -> Unit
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

        val seekBar = SeekBar(ctx).apply {
            this.max = (max - min).coerceAtLeast(1)
            progress = (current - min).coerceIn(0, this.max)
            minimumHeight = dp(ctx, 44f)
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
                    if (fromUser) onChanged(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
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
                    setTextColor(Color.rgb(0xC5, 0x22, 0x1F))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(ctx, 12f).toFloat()
                        setColor(Color.argb(30, 0xC5, 0x22, 0x1F))
                        setStroke(dp(ctx, 1f), Color.argb(90, 0xC5, 0x22, 0x1F))
                    }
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
            setOnClickListener { onClick() }
        }.also { parent.addView(it) }
    }
}
