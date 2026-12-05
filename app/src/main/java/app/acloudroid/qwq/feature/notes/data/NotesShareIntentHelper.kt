package app.acloudroid.qwq.feature.notes.data

import android.content.Intent

/**
 * Pure normalization & Intent extraction helpers for incoming system Share Sheet
 * payloads destined for iCloud Notes.
 */
object NotesShareIntentHelper {

    data class SharedNoteInput(
        val title: String,
        val bodyText: String,
    )

    fun extractSharedSubject(intent: Intent?): String {
        if (intent == null) return ""
        return intent.getStringExtra(Intent.EXTRA_SUBJECT)
            ?: intent.getStringExtra(Intent.EXTRA_TITLE)
            ?: ""
    }

    fun extractSharedText(intent: Intent?): String {
        if (intent == null) return ""
        val extraText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!extraText.isNullOrBlank()) return extraText

        val htmlText = intent.getStringExtra(Intent.EXTRA_HTML_TEXT)
        if (!htmlText.isNullOrBlank()) return htmlText

        val clipData = intent.clipData ?: return ""
        val parts = buildList {
            for (i in 0 until clipData.itemCount) {
                val item = clipData.getItemAt(i)
                val text = item?.text?.toString()
                if (!text.isNullOrBlank()) {
                    add(text)
                }
            }
        }
        return parts.joinToString("\n")
    }

    fun normalizeSharedNoteInput(
        subject: String?,
        bodyText: String?,
        attachmentsCount: Int,
    ): SharedNoteInput {
        val cleanSubject = subject.orEmpty().trim()
        val cleanBody = bodyText.orEmpty().trimEnd()
        if (cleanSubject.isNotEmpty() || cleanBody.isNotBlank() || attachmentsCount == 0) {
            return SharedNoteInput(
                title = cleanSubject,
                bodyText = cleanBody,
            )
        }
        return SharedNoteInput(
            title = "",
            bodyText = "",
        )
    }
}
