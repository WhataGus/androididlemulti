package app.pokeidledeck

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * As contas em grade 2×2, ou uma só ampliada. As outras continuam vivas (só invisíveis), como no deck do Windows.
 */
class DeckGrid(ctx: Context) : ViewGroup(ctx) {
    /** Índice da conta ampliada, ou -1 para a grade. */
    var expanded = -1
        set(value) {
            field = value
            for (i in 0 until childCount) {
                getChildAt(i).visibility = if (value < 0 || value == i) View.VISIBLE else View.INVISIBLE
            }
            requestLayout()
        }

    private fun cell(i: Int, w: Int, h: Int): IntArray {
        if (expanded >= 0) return intArrayOf(0, 0, w, h)
        val col = i % 2
        val row = i / 2
        val left = if (col == 0) 0 else w / 2
        val right = if (col == 0) w / 2 else w
        val top = if (row == 0) 0 else h / 2
        val bottom = if (row == 0) h / 2 else h
        return intArrayOf(left, top, right, bottom)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            val c = cell(i, w, h)
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(c[2] - c[0], MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(c[3] - c[1], MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        for (i in 0 until childCount) {
            val c = cell(i, w, h)
            getChildAt(i).layout(c[0], c[1], c[2], c[3])
        }
    }
}
