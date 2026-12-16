package org.ole.planet.myplanet.lite

import android.content.res.ColorStateList
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.ole.planet.myplanet.lite.dashboard.VoiceMarkdownFormatter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The Voices Markdown buttons (bold, italic, heading, lists, quote and link) for any [EditText],
 * with the same icons, color and behavior as the voice composer.
 */
internal object MarkdownEditorToolbar {
    private const val MAX_HEADING_LEVEL = 6

    fun create(editText: EditText): View {
        val context = editText.context
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(icon: Int, description: Int, action: () -> Unit) {
            val density = context.resources.displayMetrics.density
            val ripple = TypedValue().also {
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
            }
            row.addView(ImageButton(context).apply {
                val padding = (8 * density).roundToInt()
                setPadding(padding, padding, padding, padding)
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.C6F6F6F))
                setBackgroundResource(ripple.resourceId)
                contentDescription = context.getString(description)
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams((40 * density).roundToInt(), (40 * density).roundToInt()))
        }
        button(R.drawable.ic_format_bold_24, R.string.create_voice_format_bold_description) { wrap(editText, "**", "**") }
        button(R.drawable.ic_format_italic_24, R.string.create_voice_format_italic_description) { wrap(editText, "*", "*") }
        button(R.drawable.ic_format_heading_24, R.string.create_voice_format_heading_description) { heading(editText) }
        button(R.drawable.ic_format_list_bulleted_24, R.string.create_voice_format_bullet_description) {
            replaceSelection(editText) { selection, placeholder -> VoiceMarkdownFormatter.formatBullet(selection, placeholder) }
        }
        button(R.drawable.ic_format_list_numbered_24, R.string.create_voice_format_numbered_description) {
            replaceSelection(editText) { selection, placeholder -> VoiceMarkdownFormatter.formatNumberedList(selection, placeholder) }
        }
        button(R.drawable.ic_format_quote_24, R.string.create_voice_format_quote_description) {
            replaceSelection(editText) { selection, placeholder -> VoiceMarkdownFormatter.formatQuote(selection, placeholder) }
        }
        button(R.drawable.ic_insert_link_24, R.string.create_voice_format_link_description) { showLinkDialog(editText) }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(row)
        }
    }

    private fun selection(editText: EditText): Pair<Int, Int> {
        val start = max(0, editText.selectionStart)
        val end = max(0, editText.selectionEnd)
        return min(start, end) to max(start, end)
    }

    private fun wrap(editText: EditText, prefix: String, suffix: String) {
        val editable = editText.text ?: return
        val (start, end) = selection(editText)
        val selected = editable.subSequence(start, end).toString()
        val replacement = "$prefix$selected$suffix"
        editable.replace(start, end, replacement)
        val cursor = if (start != end) start + replacement.length else start + prefix.length
        editText.setSelection(cursor.coerceIn(0, editable.length))
    }

    private fun heading(editText: EditText) {
        val editable = editText.text ?: return
        val cursor = max(0, editText.selectionStart)
        var lineStart = cursor
        while (lineStart > 0 && editable[lineStart - 1] != '\n') lineStart--
        var prefixEnd = lineStart
        var hashes = 0
        while (prefixEnd < editable.length && editable[prefixEnd] == '#') { hashes++; prefixEnd++ }
        while (prefixEnd < editable.length && editable[prefixEnd] == ' ') prefixEnd++
        val level = if (hashes == 0) 1 else (hashes % MAX_HEADING_LEVEL) + 1
        val replacement = "#".repeat(level) + " "
        editable.replace(lineStart, prefixEnd, replacement)
        editText.setSelection((lineStart + replacement.length).coerceAtMost(editable.length))
    }

    private fun replaceSelection(editText: EditText, format: (String, String) -> String) {
        val editable = editText.text ?: return
        val (start, end) = selection(editText)
        val placeholder = editText.context.getString(R.string.create_voice_format_placeholder)
        val formatted = format(editable.subSequence(start, end).toString(), placeholder)
        editable.replace(start, end, formatted)
        editText.setSelection((start + formatted.length).coerceAtMost(editable.length))
    }

    private fun showLinkDialog(editText: EditText) {
        val context = editText.context
        val (start, end) = selection(editText)
        val selected = editText.text?.subSequence(start, end)?.toString().orEmpty()
        val spacing = (12 * context.resources.displayMetrics.density).roundToInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(spacing, spacing, spacing, spacing)
        }
        val titleInput = TextInputEditText(context).apply {
            setText(selected)
            setSelection(text?.length ?: 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val urlInput = TextInputEditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        container.addView(TextInputLayout(context).apply {
            hint = context.getString(R.string.create_voice_link_title_hint)
            addView(titleInput)
        })
        container.addView(TextInputLayout(context).apply {
            hint = context.getString(R.string.create_voice_link_url_hint)
            addView(urlInput)
        })
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.create_voice_link_dialog_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.create_voice_link_insert_button, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                val title = titleInput.text?.toString()?.trim().orEmpty()
                val url = urlInput.text?.toString()?.trim().orEmpty()
                if (title.isBlank() || url.isBlank()) {
                    Toast.makeText(context, R.string.create_voice_link_required_fields, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val editable = editText.text ?: return@setOnClickListener
                val safeStart = start.coerceIn(0, editable.length)
                val safeEnd = end.coerceIn(safeStart, editable.length)
                val replacement = "[$title]($url)"
                editable.replace(safeStart, safeEnd, replacement)
                editText.setSelection((safeStart + replacement.length).coerceAtMost(editable.length))
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}
