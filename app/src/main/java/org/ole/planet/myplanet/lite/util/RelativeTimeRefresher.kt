package org.ole.planet.myplanet.lite.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.RecyclerView

internal class RelativeTimeRefresher(
    private val context: Context,
    private val adapter: RecyclerView.Adapter<*>,
) : DefaultLifecycleObserver {
    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }

    override fun onStart(owner: LifecycleOwner) {
        val filter =
            IntentFilter(Intent.ACTION_TIME_TICK).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
            }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
    }

    override fun onStop(owner: LifecycleOwner) {
        context.unregisterReceiver(receiver)
    }

    private fun refresh() {
        adapter.notifyItemRangeChanged(0, adapter.itemCount, PAYLOAD)
    }

    companion object {
        val PAYLOAD = Any()

        fun isTimeOnly(payloads: List<Any>): Boolean = payloads.isNotEmpty() && payloads.all { it === PAYLOAD }
    }
}
