package io.github.personan1.trainingloop.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.personan1.trainingloop.data.TEST_SDK
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Long exports go as a cached file: an Intent extra over ~1 MB crashes with TransactionTooLargeException. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [TEST_SDK])
class TextShareTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun shortTextGoesInline() {
        val intent = TextShare.sendIntent(context, "Squat 5 × 100 kg")
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("text/plain", intent.type)
        assertEquals("Squat 5 × 100 kg", intent.getStringExtra(Intent.EXTRA_TEXT))
        assertNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
    }

    @Test
    fun longTextGoesAsAFile() {
        // All of History: 3000 workouts of ~600 characters, far over the Binder limit as UTF-16.
        // (FileProvider caches its roots per process, so one test makes the file: Robolectric gives each a new dir.)
        val text = "Squat 5 × 100 kg, 🏆\n".repeat(90_000)
        assertTrue(text.length > TextShare.INLINE_LIMIT)
        val intent = TextShare.sendIntent(context, text)
        assertNull(intent.getStringExtra(Intent.EXTRA_TEXT))
        val uri = assertNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("${context.packageName}.files", uri.authority)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val read = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
        assertEquals(text, read)
    }

    @Test
    fun theLimitIsInclusive() {
        val text = "x".repeat(10)
        assertEquals(text, TextShare.sendIntent(context, text, inlineLimit = 10).getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun sharingStartsTheChooser() {
        TextShare.share(context, "Squat 5 × 100 kg")
        val started = assertNotNull(shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity)
        assertEquals(Intent.ACTION_CHOOSER, started.action)
    }
}
