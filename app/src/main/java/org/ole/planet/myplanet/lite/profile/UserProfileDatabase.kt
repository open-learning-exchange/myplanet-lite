/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2025-11-17
 */

package org.ole.planet.myplanet.lite.profile

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.ole.planet.myplanet.lite.util.getBlobOrNull
import org.ole.planet.myplanet.lite.util.getStringOrNull
import androidx.core.database.sqlite.transaction

private const val DATABASE_NAME = ".user_profile_data.db"
private const val LEGACY_DATABASE_NAME = "user_profile.db"
private const val DATABASE_VERSION = 4
private const val TABLE_PROFILE = "user_profile"
private const val COLUMN_ID = "id"
private const val COLUMN_USERNAME = "username"
private const val COLUMN_FIRST_NAME = "first_name"
private const val COLUMN_MIDDLE_NAME = "middle_name"
private const val COLUMN_LAST_NAME = "last_name"
private const val COLUMN_EMAIL = "email"
private const val COLUMN_LANGUAGE = "language"
private const val COLUMN_PHONE_NUMBER = "phone_number"
private const val COLUMN_BIRTH_DATE = "birth_date"
private const val COLUMN_GENDER = "gender"
private const val COLUMN_LEVEL = "level"
private const val COLUMN_AVATAR = "avatar"
private const val COLUMN_REVISION = "revision"
private const val COLUMN_DERIVED_KEY = "derived_key"
private const val COLUMN_RAW_DOCUMENT = "raw_document"
private const val COLUMN_IS_USER_ADMIN = "is_user_admin"

private val SMALL_COLUMNS = arrayOf(
    COLUMN_ID,
    COLUMN_USERNAME,
    COLUMN_FIRST_NAME,
    COLUMN_MIDDLE_NAME,
    COLUMN_LAST_NAME,
    COLUMN_EMAIL,
    COLUMN_LANGUAGE,
    COLUMN_PHONE_NUMBER,
    COLUMN_BIRTH_DATE,
    COLUMN_GENDER,
    COLUMN_LEVEL,
    COLUMN_REVISION,
    COLUMN_DERIVED_KEY,
    COLUMN_IS_USER_ADMIN
)
private const val PROFILE_ROW_ID = 1

class UserProfileDatabase private constructor(
    context: Context,
) : SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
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
            """.trimIndent(),
        )
    }

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
    ) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE user_profile ADD COLUMN revision TEXT")
            db.execSQL("ALTER TABLE user_profile ADD COLUMN derived_key TEXT")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE user_profile ADD COLUMN raw_document TEXT")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE user_profile ADD COLUMN is_user_admin INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun saveProfile(profile: UserProfile) {
        val db = writableDatabase
        db.transaction {
            try {
                delete(TABLE_PROFILE, null, null)
                val values = ContentValues().apply {
                    put(COLUMN_ID, PROFILE_ROW_ID)
                    put(COLUMN_USERNAME, profile.username)
                    put(COLUMN_FIRST_NAME, profile.firstName)
                    put(COLUMN_MIDDLE_NAME, profile.middleName)
                    put(COLUMN_LAST_NAME, profile.lastName)
                    put(COLUMN_EMAIL, profile.email)
                    put(COLUMN_LANGUAGE, profile.language)
                    put(COLUMN_PHONE_NUMBER, profile.phoneNumber)
                    put(COLUMN_BIRTH_DATE, profile.birthDate)
                    put(COLUMN_GENDER, profile.gender)
                    put(COLUMN_LEVEL, profile.level)
                    put(COLUMN_AVATAR, profile.avatarImage)
                    put(COLUMN_REVISION, profile.revision)
                    put(COLUMN_DERIVED_KEY, profile.derivedKey)
                    put(COLUMN_RAW_DOCUMENT, profile.rawDocument)
                    put(COLUMN_IS_USER_ADMIN, if (profile.isUserAdmin) 1 else 0)
                }
                insertOrThrow(TABLE_PROFILE, null, values)
            } finally { }
        }
    }

    fun getProfile(includeLargeFields: Boolean = true): UserProfile? {
        val db = try {
            readableDatabase
        } catch (e: IllegalStateException) {
            return null
        }
        var cursor: Cursor? = null
        return try {
            cursor = db.query(
                TABLE_PROFILE,
                if (includeLargeFields) null else SMALL_COLUMNS,
                "$COLUMN_ID = ?",
                arrayOf(PROFILE_ROW_ID.toString()),
                null,
                null,
                null,
                "1"
            )
            if (cursor.moveToFirst()) {
                UserProfile(
                    username = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_USERNAME)),
                    firstName = cursor.getStringOrNull(COLUMN_FIRST_NAME),
                    middleName = cursor.getStringOrNull(COLUMN_MIDDLE_NAME),
                    lastName = cursor.getStringOrNull(COLUMN_LAST_NAME),
                    email = cursor.getStringOrNull(COLUMN_EMAIL),
                    language = cursor.getStringOrNull(COLUMN_LANGUAGE),
                    phoneNumber = cursor.getStringOrNull(COLUMN_PHONE_NUMBER),
                    birthDate = cursor.getStringOrNull(COLUMN_BIRTH_DATE),
                    gender = cursor.getStringOrNull(COLUMN_GENDER),
                    level = cursor.getStringOrNull(COLUMN_LEVEL),
                    avatarImage = if (includeLargeFields) cursor.getBlobOrNull(COLUMN_AVATAR) else null,
                    revision = cursor.getStringOrNull(COLUMN_REVISION),
                    derivedKey = cursor.getStringOrNull(COLUMN_DERIVED_KEY),
                    rawDocument = if (includeLargeFields) cursor.getStringOrNull(COLUMN_RAW_DOCUMENT) else null,
                    isUserAdmin = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_IS_USER_ADMIN)) != 0,
                )
            } else {
                null
            }
        } catch (e: IllegalStateException) {
            null
        } finally {
            cursor?.close()
        }
    }

    fun clearProfile() {
        val db = writableDatabase
        db.delete(TABLE_PROFILE, null, null)
    }

    companion object {
        @Volatile
        private var instance: UserProfileDatabase? = null

        fun getInstance(context: Context): UserProfileDatabase =
            instance ?: synchronized(this) {
                if (instance == null) {
                    migrateLegacyDatabase(context)
                }
                instance ?: UserProfileDatabase(context).also { instance = it }
            }

        private fun migrateLegacyDatabase(context: Context) {
            val legacyDbFile = context.getDatabasePath(LEGACY_DATABASE_NAME)
            if (legacyDbFile.exists()) {
                val newDbFile = context.getDatabasePath(DATABASE_NAME)
                legacyDbFile.renameTo(newDbFile)
            }
        }

        fun resetForTesting(context: Context) {
            instance?.close()
            instance = null
            context.deleteDatabase(DATABASE_NAME)
        }
    }
}
