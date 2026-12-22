package org.ole.planet.myplanet.lite

import android.view.View
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.recyclerview.widget.RecyclerView

class CourseEmptyViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
    private val messageView: TextView = itemView.findViewById(R.id.dashboardCourseEmptyMessage)

    fun bind(@StringRes messageRes: Int) {
        messageView.setText(messageRes)
    }
}
