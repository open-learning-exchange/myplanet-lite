package org.ole.planet.myplanet.lite

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object CourseStepsPayloadStore {
    private const val DIRECTORY = "course_wizard_steps"
    private val MAX_AGE_MS = TimeUnit.DAYS.toMillis(7)

    fun encode(steps: List<CourseItem.LessonStep>): ByteArray {
        val output = ByteArrayOutputStream()
        ObjectOutputStream(output).use { it.writeObject(ArrayList(steps)) }
        return output.toByteArray()
    }

    fun save(
        context: Context,
        bytes: ByteArray,
    ): String? {
        val directory = directory(context)
        deleteExpired(directory)
        val file = File(directory, "${UUID.randomUUID()}.bin")
        return try {
            directory.mkdirs()
            file.writeBytes(bytes)
            file.name
        } catch (_: IOException) {
            file.delete()
            null
        }
    }

    fun load(
        context: Context,
        name: String,
    ): List<CourseItem.LessonStep> {
        val file = resolve(context, name) ?: return emptyList()
        return runCatching {
            ObjectInputStream(file.inputStream().buffered()).use { input ->
                (input.readObject() as? List<*>)?.filterIsInstance<CourseItem.LessonStep>()
            }
        }.getOrNull().orEmpty()
    }

    fun delete(
        context: Context,
        name: String,
    ) {
        resolve(context, name)?.delete()
    }

    private fun resolve(
        context: Context,
        name: String,
    ): File? = name.takeIf { it.isNotBlank() && it == File(it).name }?.let { File(directory(context), it) }

    private fun directory(context: Context): File = File(context.noBackupFilesDir, DIRECTORY)

    private fun deleteExpired(directory: File) {
        val oldestAllowed = System.currentTimeMillis() - MAX_AGE_MS
        directory.listFiles()?.filter { it.lastModified() < oldestAllowed }?.forEach { it.delete() }
    }
}
