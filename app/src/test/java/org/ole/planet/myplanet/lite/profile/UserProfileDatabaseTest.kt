package org.ole.planet.myplanet.lite.profile

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UserProfileDatabaseTest {

    private lateinit var database: UserProfileDatabase
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = UserProfileDatabase.getInstance(context)
        database.clearProfile()
    }

    @After
    fun teardown() {
        UserProfileDatabase.resetForTesting(context)
    }

    private fun createDummyProfile(username: String, isAdmin: Boolean = false): UserProfile {
        return UserProfile(
            username = username,
            firstName = "John",
            middleName = "M",
            lastName = "Doe",
            email = "john.doe@example.com",
            language = "en",
            phoneNumber = "1234567890",
            birthDate = "1990-01-01",
            gender = "Male",
            level = "Beginner",
            avatarImage = byteArrayOf(1, 2, 3),
            revision = "rev-1",
            derivedKey = "key123",
            rawDocument = "{\"doc\": \"dummy\"}",
            isUserAdmin = isAdmin
        )
    }

    @Test
    fun `test save and get profile with avatar larger than cursor window`() {
        val largeAvatar = ByteArray(3 * 1024 * 1024 + 7) { (it % 251).toByte() }
        val largeRaw = "{\"doc\": \"" + "é".repeat(1_100_000) + "\"}"
        val profile = createDummyProfile("bigUser").copy(avatarImage = largeAvatar, rawDocument = largeRaw)
        database.saveProfile(profile)

        val retrieved = database.getProfile()

        assertEquals("bigUser", retrieved?.username)
        assertTrue(largeAvatar.contentEquals(retrieved?.avatarImage))
        assertEquals(largeRaw, retrieved?.rawDocument)
    }

    @Test
    fun `test getProfile returns null when empty`() {
        assertNull(database.getProfile())
    }

    @Test
    fun `test save and get profile`() {
        val profile = createDummyProfile("testuser", true)
        database.saveProfile(profile)

        val retrieved = database.getProfile()
        assertEquals(profile.username, retrieved?.username)
        assertEquals(profile.firstName, retrieved?.firstName)
        assertEquals(profile.middleName, retrieved?.middleName)
        assertEquals(profile.lastName, retrieved?.lastName)
        assertEquals(profile.email, retrieved?.email)
        assertEquals(profile.language, retrieved?.language)
        assertEquals(profile.phoneNumber, retrieved?.phoneNumber)
        assertEquals(profile.birthDate, retrieved?.birthDate)
        assertEquals(profile.gender, retrieved?.gender)
        assertEquals(profile.level, retrieved?.level)
        assertTrue(retrieved?.avatarImage?.contentEquals(profile.avatarImage) == true)
        assertEquals(profile.revision, retrieved?.revision)
        assertEquals(profile.derivedKey, retrieved?.derivedKey)
        assertEquals(profile.rawDocument, retrieved?.rawDocument)
        assertEquals(profile.isUserAdmin, retrieved?.isUserAdmin)
    }

    @Test
    fun `test saveProfile overwrites existing profile`() {
        val profile1 = createDummyProfile("user1")
        database.saveProfile(profile1)

        val profile2 = createDummyProfile("user2", true)
        database.saveProfile(profile2)

        val retrieved = database.getProfile()
        assertEquals("user2", retrieved?.username)
        assertTrue(retrieved?.isUserAdmin == true)
    }

    @Test
    fun `test clearProfile`() {
        val profile = createDummyProfile("testuser")
        database.saveProfile(profile)

        database.clearProfile()
        assertNull(database.getProfile())
    }


    @Test
    fun `test save and get profile with null fields`() {
        val profile = UserProfile(
            username = "nulluser",
            firstName = null,
            middleName = null,
            lastName = null,
            email = null,
            language = null,
            phoneNumber = null,
            birthDate = null,
            gender = null,
            level = null,
            avatarImage = null,
            revision = null,
            derivedKey = null,
            rawDocument = null,
            isUserAdmin = false
        )
        database.saveProfile(profile)
        val retrieved = database.getProfile()
        assertEquals(profile, retrieved)
    }


    @Test
    fun `test getInstance returns singleton`() {
        val instance1 = UserProfileDatabase.getInstance(context)
        val instance2 = UserProfileDatabase.getInstance(context)
        assertTrue(instance1 === instance2)
    }

    @Test
    fun `test onUpgrade from old versions`() {
        val mockDb = mock(SQLiteDatabase::class.java)

        // Upgrade from v1 to v4
        database.onUpgrade(mockDb, 1, 4)

        verify(mockDb).execSQL("ALTER TABLE user_profile ADD COLUMN revision TEXT")
        verify(mockDb).execSQL("ALTER TABLE user_profile ADD COLUMN derived_key TEXT")
        verify(mockDb).execSQL("ALTER TABLE user_profile ADD COLUMN raw_document TEXT")
        verify(mockDb).execSQL("ALTER TABLE user_profile ADD COLUMN is_user_admin INTEGER NOT NULL DEFAULT 0")
    }

    @Test
    fun `test onUpgrade from v2 to v4`() {
        val mockDb = mock(SQLiteDatabase::class.java)

        // Upgrade from v2 to v4
        database.onUpgrade(mockDb, 2, 4)

        verify(mockDb).execSQL("ALTER TABLE user_profile ADD COLUMN raw_document TEXT")
        verify(mockDb).execSQL("ALTER TABLE user_profile ADD COLUMN is_user_admin INTEGER NOT NULL DEFAULT 0")
    }

    @Test
    fun `test onUpgrade from v3 to v4`() {
        val mockDb = mock(SQLiteDatabase::class.java)

        // Upgrade from v3 to v4
        database.onUpgrade(mockDb, 3, 4)

        verify(mockDb).execSQL("ALTER TABLE user_profile ADD COLUMN is_user_admin INTEGER NOT NULL DEFAULT 0")
    }

    @Test
    fun `test onCreate executes correct table creation`() {
        val mockDb = mock(SQLiteDatabase::class.java)
        database.onCreate(mockDb)

        val createTableSql = """
            CREATE TABLE user_profile (
                id INTEGER PRIMARY KEY,
                username TEXT NOT NULL,
                first_name TEXT,
                middle_name TEXT,
                last_name TEXT,
                email TEXT,
                language TEXT,
                phone_number TEXT,
                birth_date TEXT,
                gender TEXT,
                level TEXT,
                avatar BLOB,
                revision TEXT,
                derived_key TEXT,
                raw_document TEXT,
                is_user_admin INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()

        verify(mockDb).execSQL(createTableSql)
    }

    @Test
    fun `test saveProfile exception ends transaction`() {
        val mockDb = mock(SQLiteDatabase::class.java)
        val dbSpy = org.mockito.Mockito.spy(UserProfileDatabase.getInstance(context))
        org.mockito.Mockito.doReturn(mockDb).`when`(dbSpy).writableDatabase

        org.mockito.Mockito.doThrow(IllegalStateException("Simulated exception")).`when`(mockDb).delete(
            org.mockito.kotlin.any(),
            org.mockito.kotlin.anyOrNull(),
            org.mockito.kotlin.anyOrNull()
        )

        val profile = createDummyProfile("user_ex")
        try {
            dbSpy.saveProfile(profile)
        } catch (e: Exception) {
            // Expected
        }

        verify(mockDb).beginTransaction()
        verify(mockDb).endTransaction()
    }

    @Test
    fun `test getProfile returns null on readableDatabase IllegalStateException`() {
        val dbSpy = org.mockito.Mockito.spy(UserProfileDatabase.getInstance(context))
        org.mockito.Mockito.doThrow(IllegalStateException("Mocked Exception")).`when`(dbSpy).readableDatabase

        val result = dbSpy.getProfile()
        assertNull(result)
    }

    @Test
    fun `test getProfile returns null on db query IllegalStateException`() {
        val mockDb = mock(SQLiteDatabase::class.java)
        val dbSpy = org.mockito.Mockito.spy(UserProfileDatabase.getInstance(context))
        org.mockito.Mockito.doReturn(mockDb).`when`(dbSpy).readableDatabase

        org.mockito.Mockito.doThrow(IllegalStateException("Mocked Exception")).`when`(mockDb).query(
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.isNull(),
            org.mockito.ArgumentMatchers.isNull(),
            org.mockito.ArgumentMatchers.isNull(),
            org.mockito.ArgumentMatchers.anyString()
        )

        val result = dbSpy.getProfile()
        assertNull(result)
    }
}
