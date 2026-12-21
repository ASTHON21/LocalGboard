// File: app/src/main/java/com/localime/app/ui/CandidateAdapter.kt
package com.localime.app.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
    private var showIndexBadges: Boolean = false
    private var fontSizeSp: Float = if (style == DisplayStyle.HORIZONTAL_STRIP) 16f else 15.5f

    fun submitList(
        newItems: List<Candidate>,
        predictionMode: Boolean = false,
        showNumberBadges: Boolean = false
    ) {
        items.clear()
        items.addAll(newItems)
        isPredictionMode = predictionMode
        showIndexBadges = showNumberBadges && !predictionMode
        notifyDataSetChanged()
    }

    fun updateTheme(newTheme: KeyboardTheme) {
        theme = newTheme
        notifyDataSetChanged()
    }

    fun setFontSizeSp(sp: Float) {
        val clamped = sp.coerceIn(13f, 22f)
        if (clamped != fontSizeSp) {
            fontSizeSp = clamped
            notifyDataSetChanged()
        }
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

        val cellFrame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                if (style == DisplayStyle.HORIZONTAL_STRIP) ViewGroup.LayoutParams.WRAP_CONTENT else 0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (style == DisplayStyle.HORIZONTAL_STRIP) 0f else 1f
            )
        }

        val labelView = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
            val padStart = if (style == DisplayStyle.HORIZONTAL_STRIP) (12 * density).toInt() else (6 * density).toInt()
            val padEnd = if (style == DisplayStyle.HORIZONTAL_STRIP) (14 * density).toInt() else (12 * density).toInt()
            setPadding(padStart, 0, padEnd, 0)
            minWidth = (48 * density).toInt()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }

        val indexBadge = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            includeFontPadding = false
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val padH = (3 * density).toInt()
            val padTop = (3 * density).toInt()
            setPadding(padH, padTop, padH, 0)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            )
        }

        cellFrame.addView(labelView)
        cellFrame.addView(indexBadge)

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

        container.addView(cellFrame)
        if (separator != null) {
            container.addView(separator)
        }

        return CandidateViewHolder(container, labelView, indexBadge, separator)
    }

    override fun onBindViewHolder(holder: CandidateViewHolder, position: Int) {
        val candidate = items[position]
        val density = holder.itemView.resources.displayMetrics.density
        val isPrimary = position == 0 && !isPredictionMode &&
            candidate.sourceType != CandidateSourceType.BIGRAM_PREDICT
        val isShortcut = candidate.sourceType == CandidateSourceType.PERSONAL_SHORTCUT

        holder.labelView.text = candidate.displayWord
        holder.labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
        holder.labelView.maxWidth = if (style == DisplayStyle.HORIZONTAL_STRIP) {
            (220 * density).toInt()
        } else {
            Int.MAX_VALUE
        }
        holder.labelView.setTextColor(
            when {
                isPrimary || isShortcut -> theme.stripBadgeTextColor
                else -> theme.textColor
            }
        )
        holder.labelView.typeface = if (isPrimary || isShortcut) {
            Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        } else {
            Typeface.DEFAULT
        }

        // Top-right 1..9 badge strictly while actively composing pinyin (never on post-commit predictions)
        if (showIndexBadges && !isPredictionMode && position in 0..8) {
            holder.indexBadge.visibility = View.VISIBLE
            holder.indexBadge.text = (position + 1).toString()
            holder.indexBadge.setTextColor(
                if (isPrimary) theme.stripBadgeTextColor else theme.secondaryTextColor
            )
            holder.indexBadge.alpha = if (isPrimary) 0.92f else 0.72f
        } else {
            holder.indexBadge.visibility = View.GONE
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
                setColor(if (isPrimary || isShortcut) theme.stripBadgeBgColor else theme.keyBgColor)
                if (theme.showKeyBorder) {
                    setStroke((0.8f * density).toInt().coerceAtLeast(1), theme.keyBorderOuterColor)
                }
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
        val indexBadge: TextView,
        val separator: View?
    ) : RecyclerView.ViewHolder(itemView)
}
