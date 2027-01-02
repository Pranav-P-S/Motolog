package com.example.speedometer

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.os.Build.VERSION.SDK_INT
import android.provider.Settings.Global
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface.BOLD
import android.view.View
import android.view.WindowInsets.Type
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
import android.widget.EditText
import android.widget.FrameLayout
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

/** Asks for one line of text. */
fun Activity.askText(title: Int, hint: Int, value: String, ok: Int, maxLength: Int, done: (String) -> Unit) {
    val input = EditText(this)
    input.hint = getString(hint)
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    input.filters = arrayOf(InputFilter.LengthFilter(maxLength))
    input.setText(value)
    input.selectAll()
    val margin = (20 * resources.displayMetrics.density).toInt()
    val frame = FrameLayout(this)
    frame.setPadding(margin, 0, margin, 0)
    frame.addView(input)
    val dialog = AlertDialog.Builder(this)
        .setTitle(title)
        .setView(frame)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(ok) { _, _ -> done(input.text.toString().trim()) }
        .create()
    dialog.window?.setSoftInputMode(SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    input.requestFocus()
}

/** Sets text only when it differs, sparing a layout pass. */
fun TextView.show(value: CharSequence) {
    if (!text.contentEquals(value)) text = value
}

/**
 * How long this phone wants animations to take: 1 is as designed and 0 switches them off. Never longer than
 * designed, as what is shown would then trail behind the truth.
 */
val Context.animationScale: Float
    get() = if (!ValueAnimator.areAnimatorsEnabled()) 0f
    else Global.getFloat(contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f).coerceIn(0f, 1f)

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
