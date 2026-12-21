// File: app/src/main/java/com/localime/app/ui/FloatingCandidatePopup.kt
package com.localime.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.localime.app.engine.Candidate
import kotlin.math.roundToInt

/**
 * Cursor-following floating candidate pill shown when a physical keyboard is connected
 * and [com.localime.app.data.HwBarMode.FLOATING_CURSOR] is selected.
 *
 * Uses an in-IME-token PopupWindow (no SYSTEM_ALERT_WINDOW permission required).
 */
class FloatingCandidatePopup(
    private val context: Context,
    private val onCandidateClick: (Candidate) -> Unit
) {
    private val density = context.resources.displayMetrics.density
    private var popupWindow: PopupWindow? = null
    private var rootCard: LinearLayout? = null
    private var pinyinView: TextView? = null
    private var candidatesScroll: HorizontalScrollView? = null
    private var candidatesRow: LinearLayout? = null
    private var bgDrawable: GradientDrawable? = null

    fun isShowing(): Boolean = popupWindow?.isShowing == true

    fun showOrUpdate(
        anchor: View,
        screenX: Float,
        cursorTopY: Float,
        cursorBottomY: Float,
        pinyin: String,
        candidates: List<Candidate>,
        theme: KeyboardTheme,
        scalePercent: Int,
        fontSp: Float,
        showIndexBadges: Boolean
    ) {
        if (anchor.windowToken == null || (pinyin.isEmpty() && candidates.isEmpty())) {
            dismiss()
            return
        }

        val scale = scalePercent.coerceIn(80, 140) / 100f
        val root = ensureViews()
        val cardBg = bgDrawable ?: return
        cardBg.setColor(
            Color.argb(
                245,
                Color.red(theme.backgroundColor),
                Color.green(theme.backgroundColor),
                Color.blue(theme.backgroundColor)
            )
        )
        cardBg.setStroke(
            (1f * density).toInt().coerceAtLeast(1),
            if (theme.isDark) Color.argb(72, 0xFF, 0xFF, 0xFF) else Color.argb(56, 0x1F, 0x29, 0x37)
        )

        val pv = pinyinView ?: return
        if (pinyin.isNotEmpty()) {
            pv.visibility = View.VISIBLE
            pv.text = pinyin
            pv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f * scale)
            pv.setTextColor(theme.stripBadgeTextColor)
        } else {
            pv.visibility = View.GONE
        }

        val row = candidatesRow ?: return
        row.removeAllViews()
        val displayList = candidates.take(9)
        displayList.forEachIndexed { idx, candidate ->
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    (8f * density * scale).roundToInt(),
                    (4f * density * scale).roundToInt(),
                    (8f * density * scale).roundToInt(),
                    (4f * density * scale).roundToInt()
                )
                isClickable = true
                isFocusable = false
                setOnClickListener { onCandidateClick(candidate) }
            }
            if (showIndexBadges) {
                chip.addView(TextView(context).apply {
                    text = "${idx + 1}"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f * scale)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(if (idx == 0) theme.stripBadgeTextColor else theme.secondaryTextColor)
                    setPadding(0, 0, (3f * density * scale).roundToInt(), 0)
                })
            }
            chip.addView(TextView(context).apply {
                text = candidate.displayWord
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = (140f * density * scale).roundToInt()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp.coerceIn(13f, 22f) * scale)
                typeface = if (idx == 0 && showIndexBadges) {
                    Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                } else {
                    Typeface.DEFAULT
                }
                setTextColor(if (idx == 0 && showIndexBadges) theme.stripBadgeTextColor else theme.textColor)
            })
            row.addView(chip)
        }
        candidatesScroll?.scrollTo(0, 0)

        root.measure(
            View.MeasureSpec.makeMeasureSpec((context.resources.displayMetrics.widthPixels * 0.92f).toInt(), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val popupW = root.measuredWidth.coerceAtLeast((80f * density).roundToInt())
        val popupH = root.measuredHeight.coerceAtLeast((36f * density).roundToInt())

        val screenW = context.resources.displayMetrics.widthPixels
        val screenH = context.resources.displayMetrics.heightPixels
        val margin = (8f * density).roundToInt()
        val targetX = screenX.roundToInt().coerceIn(margin, (screenW - popupW - margin).coerceAtLeast(margin))
        val aboveY = (cursorTopY - popupH - (10f * density)).roundToInt()
        val targetY = if (aboveY >= margin) {
            aboveY
        } else {
            (cursorBottomY + (10f * density)).roundToInt().coerceIn(margin, (screenH - popupH - margin).coerceAtLeast(margin))
        }

        val popup = popupWindow ?: PopupWindow(
            root,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            false
        ).apply {
            isFocusable = false
            isTouchable = true
            isOutsideTouchable = false
            isClippingEnabled = false
            elevation = 12f * density
            animationStyle = 0
            popupWindow = this
        }

        try {
            if (popup.isShowing) {
                popup.update(targetX, targetY, popupW, popupH)
            } else {
                popup.width = popupW
                popup.height = popupH
                popup.showAtLocation(anchor, Gravity.TOP or Gravity.START, targetX, targetY)
            }
        } catch (_: RuntimeException) {
            dismiss()
        }
    }

    fun dismiss() {
        val popup = popupWindow ?: return
        if (popup.isShowing) {
            try {
                popup.dismiss()
            } catch (_: RuntimeException) {
                // Ignore window detach race
            }
        }
    }

    private fun ensureViews(): LinearLayout {
        rootCard?.let { return it }
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * density
        }
        bgDrawable = bg

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            elevation = 10f * density
            val padH = (10f * density).roundToInt()
            val padV = (6f * density).roundToInt()
            setPadding(padH, padV, padH, padV)
        }

        val pv = TextView(context).apply {
            singleLineTrue()
            ellipsize = TextUtils.TruncateAt.START
            includeFontPadding = false
            setPadding((6f * density).roundToInt(), 0, (6f * density).roundToInt(), (2f * density).roundToInt())
            visibility = View.GONE
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scroll.addView(row)

        card.addView(pv)
        card.addView(scroll)

        rootCard = card
        pinyinView = pv
        candidatesScroll = scroll
        candidatesRow = row
        return card
    }

    private fun TextView.singleLineTrue() {
        maxLines = 1
        setSingleLine(true)
    }
}
