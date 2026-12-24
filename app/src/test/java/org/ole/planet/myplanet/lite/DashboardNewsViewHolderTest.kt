package org.ole.planet.myplanet.lite

import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import io.noties.markwon.Markwon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.kotlin.mock
import org.ole.planet.myplanet.lite.dashboard.DashboardNewsRepository.NewsDocument
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DashboardNewsViewHolderTest {

    private lateinit var view: View
    private lateinit var viewHolder: DashboardNewsViewHolder
    private lateinit var markwon: Markwon
    private lateinit var avatarBinder: (ImageView, String?, Boolean) -> Unit
    private lateinit var imageBinder: (ImageView, String) -> Unit
    private lateinit var onImageClicked: (DashboardNewsItem, Int) -> Unit
    private lateinit var onPostClicked: (DashboardNewsItem) -> Unit
    private lateinit var onDeleteClicked: (DashboardNewsItem) -> Unit
    private lateinit var onShareClicked: (DashboardNewsItem) -> Unit
    private lateinit var onEditClicked: (DashboardNewsItem) -> Unit
    private lateinit var onAuthorClicked: (DashboardNewsItem) -> Unit

    private fun createDummyItem(
        message: String? = "Test Message",
        commentCount: Int = 5,
        canEdit: Boolean = false,
        canDelete: Boolean = false,
        canShare: Boolean = false,
        imagePaths: List<String> = emptyList(),
        timestamp: Long = 0L,
    ): DashboardNewsItem {
        return DashboardNewsItem(
            id = "1",
            author = "Test Author",
            username = "testuser",
            message = message,
            hasAvatar = true,
            imagePaths = imagePaths,
            commentCount = commentCount,
            timestamp = timestamp,
            canEdit = canEdit,
            canDelete = canDelete,
            canShare = canShare,
            document = mock(NewsDocument::class.java)
        )
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.setTheme(R.style.Theme_MyPlanetLite)
        view = LayoutInflater.from(context).inflate(R.layout.item_dashboard_post, null, false)

        markwon = mock(Markwon::class.java)
        avatarBinder = mock()
        imageBinder = mock()
        onImageClicked = mock()
        onPostClicked = mock()
        onDeleteClicked = mock()
        onShareClicked = mock()
        onEditClicked = mock()
        onAuthorClicked = mock()

        viewHolder = DashboardNewsViewHolder(
            view, markwon, avatarBinder, imageBinder, onImageClicked, onPostClicked,
            onDeleteClicked, onShareClicked, onEditClicked, onAuthorClicked
        )
    }

    @Test
    fun `bind with null or blank message hides body view`() {
        val item = createDummyItem(message = "")
        viewHolder.bind(item)

        val bodyView = view.findViewById<TextView>(R.id.postBody)
        assertEquals(View.GONE, bodyView.visibility)
        assertEquals("", bodyView.text.toString())
        assertFalse(bodyView.hasOnClickListeners())
    }

    @Test
    fun `bind with message shows and sets markdown`() {
        val item = createDummyItem(message = "**Bold**")
        viewHolder.bind(item)

        val bodyView = view.findViewById<TextView>(R.id.postBody)
        assertEquals(View.VISIBLE, bodyView.visibility)
        verify(markwon).setMarkdown(bodyView, "**Bold**")
        assertTrue(bodyView.hasOnClickListeners())

        bodyView.performClick()
        verify(onPostClicked).invoke(item)
    }

    @Test
    fun `bind sets text properties`() {
        val item = createDummyItem(timestamp = System.currentTimeMillis() - 90_000L)
        viewHolder.bind(item)

        val authorView = view.findViewById<TextView>(R.id.postAuthor)
        val metadataView = view.findViewById<TextView>(R.id.postMetadata)
        val commentCountView = view.findViewById<TextView>(R.id.postCommentsCount)

        assertEquals("Test Author", authorView.text.toString())
        assertEquals("@testuser • 1 minute ago", metadataView.text.toString())
        assertEquals("5", commentCountView.text.toString())
    }

    @Test
    fun `time only bind advances the label without rebinding the post`() {
        val item = createDummyItem(timestamp = System.currentTimeMillis() - 90_000L)
        viewHolder.bind(item)
        viewHolder.bindTime(item.copy(timestamp = item.timestamp - 8 * 60_000L))

        assertEquals("@testuser • 9 minutes ago", view.findViewById<TextView>(R.id.postMetadata).text.toString())
        verify(avatarBinder, times(1)).invoke(view.findViewById(R.id.postAvatar), item.username, item.hasAvatar)
    }

    @Test
    fun `bind invokes avatarBinder and sets click listeners for author info`() {
        val item = createDummyItem()
        viewHolder.bind(item)

        val avatarView = view.findViewById<ImageView>(R.id.postAvatar)
        val authorView = view.findViewById<TextView>(R.id.postAuthor)
        val metadataView = view.findViewById<TextView>(R.id.postMetadata)

        verify(avatarBinder).invoke(avatarView, item.username, item.hasAvatar)

        assertTrue(avatarView.hasOnClickListeners())
        assertTrue(authorView.hasOnClickListeners())
        assertTrue(metadataView.hasOnClickListeners())

        avatarView.performClick()
        authorView.performClick()
        metadataView.performClick()

        verify(onAuthorClicked, times(3)).invoke(item)
    }

    @Test
    fun `bind sets up comments click listeners`() {
        val item = createDummyItem()
        viewHolder.bind(item)

        val commentsIconView = view.findViewById<ImageView>(R.id.postCommentsIcon)
        val commentCountView = view.findViewById<TextView>(R.id.postCommentsCount)
        val commentsContainer = view.findViewById<View>(R.id.postCommentsContainer)

        commentsIconView.performClick()
        commentCountView.performClick()
        commentsContainer.performClick()

        verify(onPostClicked, times(3)).invoke(item)
    }

    @Test
    fun `bind sets up actions correctly when enabled`() {
        val item = createDummyItem(canEdit = true, canDelete = true, canShare = true)
        viewHolder.bind(item)

        val editAction = view.findViewById<View>(R.id.postActionEdit)
        val deleteAction = view.findViewById<View>(R.id.postActionDelete)
        val shareAction = view.findViewById<View>(R.id.postActionShare)

        assertTrue(editAction.isEnabled)
        assertEquals(1f, editAction.alpha)
        editAction.performClick()
        verify(onEditClicked).invoke(item)

        assertTrue(deleteAction.isEnabled)
        assertEquals(1f, deleteAction.alpha)
        deleteAction.performClick()
        verify(onDeleteClicked).invoke(item)

        assertTrue(shareAction.isEnabled)
        assertEquals(1f, shareAction.alpha)
        shareAction.performClick()
        verify(onShareClicked).invoke(item)
    }

    @Test
    fun `bind disables actions correctly when disabled`() {
        val item = createDummyItem(canEdit = false, canDelete = false, canShare = false)
        viewHolder.bind(item)

        val editAction = view.findViewById<View>(R.id.postActionEdit)
        val deleteAction = view.findViewById<View>(R.id.postActionDelete)
        val shareAction = view.findViewById<View>(R.id.postActionShare)

        assertFalse(editAction.isEnabled)
        assertFalse(deleteAction.isEnabled)
        assertFalse(shareAction.isEnabled)

        assertFalse(editAction.hasOnClickListeners())
        assertFalse(deleteAction.hasOnClickListeners())
        assertFalse(shareAction.hasOnClickListeners())
    }

    @Test
    fun `bind hides edit and delete with their dividers without permission`() {
        viewHolder.bind(createDummyItem(canEdit = false, canDelete = false, canShare = true))

        assertActionVisibility(edit = View.GONE, delete = View.GONE)
    }

    @Test
    fun `bind shows only delete for admin on posts from others`() {
        viewHolder.bind(createDummyItem(canEdit = false, canDelete = true, canShare = true))

        assertActionVisibility(edit = View.GONE, delete = View.VISIBLE)
    }

    @Test
    fun `bind restores edit and delete when a recycled view shows an own post`() {
        viewHolder.bind(createDummyItem(canEdit = false, canDelete = false, canShare = true))
        viewHolder.bind(createDummyItem(canEdit = true, canDelete = true, canShare = true))

        assertActionVisibility(edit = View.VISIBLE, delete = View.VISIBLE)
    }

    private fun assertActionVisibility(edit: Int, delete: Int) {
        assertEquals(edit, view.findViewById<View>(R.id.postActionEdit).visibility)
        assertEquals(edit, view.findViewById<View>(R.id.postActionEditDivider).visibility)
        assertEquals(delete, view.findViewById<View>(R.id.postActionDelete).visibility)
        assertEquals(delete, view.findViewById<View>(R.id.postActionDeleteDivider).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.postActionShare).visibility)
    }
}
