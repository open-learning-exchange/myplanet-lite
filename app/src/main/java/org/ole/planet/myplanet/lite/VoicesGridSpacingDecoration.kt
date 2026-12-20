package org.ole.planet.myplanet.lite

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Adds a horizontal gap between the columns of the voices feed when it uses more than one column. */
internal class VoicesGridSpacingDecoration(private val spanCount: Int) : RecyclerView.ItemDecoration() {
    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        val params = view.layoutParams as? GridLayoutManager.LayoutParams
        if (params == null || spanCount <= 1 || params.spanSize == spanCount) {
            outRect.set(0, 0, 0, 0)
            return
        }
        val halfSpacing = view.resources.getDimensionPixelSize(R.dimen.dashboard_card_spacing) / 2
        val column = params.spanIndex
        outRect.left = if (column == 0) 0 else halfSpacing
        outRect.right = if (column == spanCount - 1) 0 else halfSpacing
    }
}
