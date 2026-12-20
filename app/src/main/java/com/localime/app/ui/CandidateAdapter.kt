// File: app/src/main/java/com/localime/app/ui/CandidateAdapter.kt
package com.localime.app.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.localime.app.engine.Candidate
import com.localime.app.engine.CandidateSourceType

class CandidateAdapter(
    private val style: DisplayStyle,
    private val onCandidateClick: (Candidate) -> Unit
) : RecyclerView.Adapter<CandidateAdapter.CandidateViewHolder>() {

    enum class DisplayStyle {
        HORIZONTAL_STRIP,
        GRID_EXPANDED
    }

    private val items = ArrayList<Candidate>()
    private var theme: KeyboardTheme = KeyboardTheme.light(glassBlurActive = false)
    private var isPredictionMode: Boolean = false

    fun submitList(newItems: List<Candidate>, predictionMode: Boolean = false) {
        items.clear()
        items.addAll(newItems)
        isPredictionMode = predictionMode
        notifyDataSetChanged()
    }

    fun updateTheme(newTheme: KeyboardTheme) {
        theme = newTheme
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CandidateViewHolder {
        val context = parent.context
        val density = context.resources.displayMetrics.density

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = if (style == DisplayStyle.HORIZONTAL_STRIP) {
                RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            } else {
                RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (46 * density).toInt()
                ).apply {
                    val margin = (3 * density).toInt()
                    setMargins(margin, margin, margin, margin)
                }
            }
        }

        val labelView = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                if (style == DisplayStyle.HORIZONTAL_STRIP) 16f else 15.5f
            )
            val padH = if (style == DisplayStyle.HORIZONTAL_STRIP) (12 * density).toInt() else (6 * density).toInt()
            setPadding(padH, 0, padH, 0)
            minWidth = (48 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(
                if (style == DisplayStyle.HORIZONTAL_STRIP) ViewGroup.LayoutParams.WRAP_CONTENT else 0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (style == DisplayStyle.HORIZONTAL_STRIP) 0f else 1f
            )
        }

        val separator = if (style == DisplayStyle.HORIZONTAL_STRIP) {
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (1 * density).toInt().coerceAtLeast(1),
                    (18 * density).toInt()
                )
            }
        } else {
            null
        }

        container.addView(labelView)
        if (separator != null) {
            container.addView(separator)
        }

        return CandidateViewHolder(container, labelView, separator)
    }

    override fun onBindViewHolder(holder: CandidateViewHolder, position: Int) {
        val candidate = items[position]
        val density = holder.itemView.resources.displayMetrics.density
        val isPrimary = position == 0 && !isPredictionMode &&
            candidate.sourceType != CandidateSourceType.BIGRAM_PREDICT

        holder.labelView.text = candidate.displayWord
        holder.labelView.setTextColor(
            if (isPrimary) theme.stripBadgeTextColor else theme.textColor
        )
        holder.labelView.typeface = if (isPrimary) {
            Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        } else {
            Typeface.DEFAULT
        }

        if (style == DisplayStyle.HORIZONTAL_STRIP) {
            val rippleColor = ColorStateList.valueOf(theme.funcKeyPressedColor)
            val mask = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 6f * density
                setColor(Color.WHITE)
            }
            holder.itemView.background = RippleDrawable(rippleColor, null, mask)
            holder.separator?.visibility = if (position < items.lastIndex) View.VISIBLE else View.GONE
            holder.separator?.setBackgroundColor(theme.keyBorderOuterColor)
        } else {
            val cellBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 6f * density
                setColor(if (isPrimary) theme.stripBadgeBgColor else theme.keyBgColor)
                setStroke((0.8f * density).toInt().coerceAtLeast(1), theme.keyBorderOuterColor)
            }
            val rippleColor = ColorStateList.valueOf(theme.funcKeyPressedColor)
            holder.itemView.background = RippleDrawable(rippleColor, cellBg, null)
        }

        holder.itemView.setOnClickListener {
            onCandidateClick(candidate)
        }
    }

    class CandidateViewHolder(
        itemView: View,
        val labelView: TextView,
        val separator: View?
    ) : RecyclerView.ViewHolder(itemView)
}
