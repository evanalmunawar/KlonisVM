package klonisvm.evanalmunawar.my.id

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** Tampilan KlonisVM. Ciri khasnya: bayangan berwarna di belakang ikon, warnanya per slot. */
object Ui {
    val BG = Color.parseColor("#14162B")
    val TEXT = Color.parseColor("#F2F2FA")
    val MUTED = Color.parseColor("#9A9DBA")
    val VIOLET = Color.parseColor("#6C5CE7")
    private val SLOT = listOf("#6C5CE7", "#00D2D3", "#FF9F6B", "#F368C0").map(Color::parseColor)

    fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    fun Context.shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    fun Context.text(s: String, size: Float, color: Int = TEXT) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
    }

    fun <T> adapter(items: List<T>, view: (T) -> View) = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(i: Int): Any? = items[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup?) = view(items[i])
    }

    fun Context.tile(icon: Drawable?, name: String, slot: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(12), dp(4), dp(12))
        addView(FrameLayout(context).apply {
            addView(View(context).apply { background = shape(SLOT[slot % SLOT.size], 16) },
                FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END))
            addView(ImageView(context).apply { setImageDrawable(icon) },
                FrameLayout.LayoutParams(dp(56), dp(56)))
        }, LinearLayout.LayoutParams(dp(64), dp(64)))
        addView(text(name, 13f).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, 0)
        })
        addView(text("Slot ${slot + 1}", 11f, MUTED).apply { gravity = Gravity.CENTER })
    }

    fun Context.appRow(icon: Drawable?, name: String) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(10), dp(20), dp(10))
        addView(ImageView(context).apply { setImageDrawable(icon) }, dp(40), dp(40))
        addView(text(name, 16f).apply { setPadding(dp(16), 0, 0, 0) })
    }
}
