package com.piwza.applejuice.ui

import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.GridLayout
import android.widget.TextView

/** A 3×4 phone keypad, used by the dial pad and by the in-call tone pad. */
object Keypad {

    private val KEYS = charArrayOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#')
    private val LETTERS = mapOf(
        '2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL",
        '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ", '0' to "+",
    )

    fun build(
        grid: GridLayout,
        textColor: Int,
        subColor: Int,
        keyHeightDp: Int,
        textSizeSp: Float,
        onKey: (Char) -> Unit,
        onLongZero: (() -> Unit)? = null,
    ) {
        val ctx = grid.context
        grid.removeAllViews()
        grid.columnCount = 3
        val ripple = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        val keyHeight = ctx.dp(keyHeightDp)

        KEYS.forEachIndexed { index, key ->
            val letters = LETTERS[key].orEmpty()
            val label = if (letters.isEmpty()) key.toString() else "$key\n$letters"
            val text = SpannableString(label)
            if (letters.isNotEmpty()) {
                val start = label.indexOf('\n') + 1
                text.setSpan(RelativeSizeSpan(0.38f), start, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(ForegroundColorSpan(subColor), start, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val view = TextView(ctx)
            view.text = text
            view.gravity = Gravity.CENTER
            view.setTextColor(textColor)
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            view.includeFontPadding = false
            view.setLineSpacing(0f, 0.9f)
            view.setBackgroundResource(ripple.resourceId)
            view.isClickable = true
            view.isFocusable = true
            view.contentDescription = key.toString()
            view.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onKey(key)
            }
            if (key == '0' && onLongZero != null) {
                view.setOnLongClickListener {
                    onLongZero.invoke()
                    true
                }
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(index / 3, 1f),
                GridLayout.spec(index % 3, 1f),
            )
            params.width = 0
            params.height = keyHeight
            grid.addView(view, params)
        }
    }
}
