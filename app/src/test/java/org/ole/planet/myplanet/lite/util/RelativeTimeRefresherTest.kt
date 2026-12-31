package org.ole.planet.myplanet.lite.util

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RelativeTimeRefresherTest {
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private class FakeAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 3

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            object : RecyclerView.ViewHolder(View(parent.context)) {}

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    @Test
    fun `refreshes on start and every minute until stopped`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val adapter = FakeAdapter()
        val refreshes = mutableListOf<Triple<Int, Int, Any?>>()
        adapter.registerAdapterDataObserver(
            object : RecyclerView.AdapterDataObserver() {
                override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) {
                    refreshes += Triple(positionStart, itemCount, payload)
                }
            },
        )
        val owner = Owner()
        owner.registry.addObserver(RelativeTimeRefresher(context, adapter))

        tick(context)
        assertEquals(0, refreshes.size)

        owner.registry.currentState = Lifecycle.State.RESUMED
        assertEquals(listOf(Triple(0, 3, RelativeTimeRefresher.PAYLOAD)), refreshes)

        tick(context)
        assertEquals(2, refreshes.size)

        owner.registry.currentState = Lifecycle.State.CREATED
        tick(context)
        assertEquals(2, refreshes.size)

        owner.registry.currentState = Lifecycle.State.RESUMED
        assertEquals(3, refreshes.size)
    }

    private fun tick(context: Context) {
        context.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        ShadowLooper.idleMainLooper()
    }
}
