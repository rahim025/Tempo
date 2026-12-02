package com.rahim.tempo

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

fun Context.setCheck(tv: TextView, on: Boolean) {
    tv.text = if (on) "✓" else ""
    tv.background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        if (on) setColor(Pal.IND) else { setColor(0x55000000); setStroke(dp(2), Color.WHITE) }
    }
}

class FilesAdapter(private val ctx: Context, private val grid: Boolean, private val onSel: () -> Unit) :
    RecyclerView.Adapter<FilesAdapter.VH>() {

    var data: List<Item> = emptyList()

    class VH(v: View, val img: ImageView, val name: TextView?, val info: TextView, val chk: TextView) : RecyclerView.ViewHolder(v)

    override fun getItemCount() = data.size

    private fun chk() = TextView(ctx).apply {
        gravity = Gravity.CENTER; textSize = 13f; setTextColor(Color.WHITE)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
        val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Pal.card) }
        val info = ctx.label("", if (grid) 11f else 12f, if (grid) Color.WHITE else Pal.mut)
        val c = chk()
        if (grid) {
            val side = (ctx.resources.displayMetrics.widthPixels - ctx.dp(8)) / 3
            val cell = FrameLayout(ctx).apply {
                layoutParams = RecyclerView.LayoutParams(side, side).apply { setMargins(ctx.dp(1), ctx.dp(1), ctx.dp(1), ctx.dp(1)) }
            }
            cell.addView(img, FrameLayout.LayoutParams(-1, -1))
            cell.addView(info, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(ctx.dp(6), 0, 0, ctx.dp(4)) })
            cell.addView(c, FrameLayout.LayoutParams(ctx.dp(24), ctx.dp(24), Gravity.TOP or Gravity.END).apply { setMargins(0, ctx.dp(6), ctx.dp(6), 0) })
            return VH(cell, img, null, info, c)
        }
        val name = ctx.label("", 15f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(8))
            layoutParams = RecyclerView.LayoutParams(-1, -2)
        }
        row.addView(img, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(12), 0, ctx.dp(8), 0) }
        col.addView(name); col.addView(info)
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(c, LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24)))
        return VH(row, img, name, info, c)
    }

    override fun onBindViewHolder(h: VH, pos: Int) {
        val it = data[pos]
        Thumbs.load(ctx, it, h.img)
        h.name?.text = it.name
        h.info.text = if (grid) (if (it.kind == 1) dur(it.dur) else "") else fmt(it.size) + (if (it.kind == 2) " · " + dur(it.dur) else "")
        ctx.setCheck(h.chk, Sel.has(it))
        h.itemView.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p >= 0) { Sel.toggle(data[p]); ctx.setCheck(h.chk, Sel.has(data[p])); onSel() }
        }
    }
}
