package io.github.personan1.trainingloop.ui.common

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

/**
 * The system share sheet with plain text (iOS `ShareLink`). A long text — all of History can run to megabytes —
 * goes as a file from the cache: an Intent extra over Binder's ~1 MB limit throws `TransactionTooLargeException`.
 */
object TextShare {
    /** Characters sent inline; an extra is parcelled as UTF-16, so 100 000 is ~200 KB, well under the limit. */
    const val INLINE_LIMIT = 100_000

    private const val FILE_NAME = "TrainingLoop.txt"

    /** The ACTION_SEND intent for [text]: inline up to [inlineLimit] characters, a cached file over it. */
    fun sendIntent(context: Context, text: String, inlineLimit: Int = INLINE_LIMIT): Intent {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        if (text.length <= inlineLimit) return send.putExtra(Intent.EXTRA_TEXT, text)
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, FILE_NAME).apply { writeText(text) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return send
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TITLE, FILE_NAME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri(FILE_NAME, uri) }
    }

    /** Opens the chooser; a failure (no app, too large anyway) leaves the app running. */
    fun share(context: Context, text: String) {
        try {
            val send = sendIntent(context, text)
            val chooser = Intent.createChooser(send, null).addFlags(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (error: Exception) {
            Log.w("TextShare", "Share failed", error)
        }
    }
}
