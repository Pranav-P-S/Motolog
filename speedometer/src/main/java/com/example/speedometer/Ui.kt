package com.example.speedometer

import android.app.Activity
import android.graphics.Color
import android.os.Build.VERSION.SDK_INT
import android.text.SpannableStringBuilder
import android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface.BOLD
import android.view.View
import android.view.WindowInsets.Type
import android.widget.TextView

/** Draws behind the system bars and reports the space they cover: left, top, right, bottom. */
fun Activity.edgeToEdge(root: View, apply: (Int, Int, Int, Int) -> Unit) {
    showBars(darkIcons = false)
    root.setOnApplyWindowInsetsListener { _, insets ->
        if (SDK_INT >= 30) {
            val i = insets.getInsets(Type.systemBars() or Type.displayCutout())
            apply(i.left, i.top, i.right, i.bottom)
        } else {
            @Suppress("DEPRECATION")
            insets.run { apply(systemWindowInsetLeft, systemWindowInsetTop, systemWindowInsetRight, systemWindowInsetBottom) }
        }
        insets
    }
}

/** [darkIcons] suits a light background. */
@Suppress("DEPRECATION") // the replacement needs Android 11; this still works everywhere
fun Activity.showBars(darkIcons: Boolean) {
    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
        if (darkIcons) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
}

/** Sets text only when it differs, sparing a layout pass. */
fun TextView.show(value: CharSequence) {
    if (!text.contentEquals(value)) text = value
}

var View.visible
    get() = visibility == View.VISIBLE
    set(value) {
        visibility = if (value) View.VISIBLE else View.GONE
    }

/** "value / unit / label" with the value large and white. */
fun TextView.tile(value: String, unit: String, label: Int, scale: Float = 1.7f, color: Int = Color.WHITE) {
    val name = context.getString(label)
    val plain = if (unit.isEmpty()) "$value\n$name" else "$value\n$unit\n$name"
    if (text.contentEquals(plain)) return
    text = SpannableStringBuilder(plain).apply {
        setSpan(RelativeSizeSpan(scale), 0, value.length, SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(BOLD), 0, value.length, SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(color), 0, plain.length - name.length, SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
