package universe.constellation.orion.viewer.test.engine.exceptions

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Ignore
import org.junit.Test
import universe.constellation.orion.viewer.android.isAtLeastLollipop
import universe.constellation.orion.viewer.djvu.DjvuDocument
import universe.constellation.orion.viewer.prefs.OrionApplication
import universe.constellation.orion.viewer.test.framework.BaseTest
import universe.constellation.orion.viewer.test.framework.BookDescription
import java.io.File

class DjvuExceptionTest : BaseTest() {

    companion object {
        @BeforeClass
        @JvmStatic
        fun init() {
            runBlocking {
                OrionApplication.initDjvuResources(InstrumentationRegistry.getInstrumentation().targetContext)
                    ?.join()
            }
        }
    }

    private fun openFailure(path: String): String {
        val document = try {
            DjvuDocument(path)
        } catch (e: RuntimeException) {
            // Preserve the original stack if the constructor failed outside the decoder.
            if (e.javaClass != RuntimeException::class.java) throw e
            return e.message ?: throw e
        }
        document.destroy()
        throw AssertionError("Unexpectedly opened $path")
    }

    @Test
    fun testFailOnNonExistingFile() {
        val message = openFailure("1234578910.djvu")
        assertTrue(message, message.contains("No such file or directory"))
    }

    @Test
    fun testFailOnEmptyFile() {
        val empty = File.createTempFile("empty", ".djvu")
        try {
            val message = openFailure(empty.absolutePath)
            if (isAtLeastLollipop()) {
                assertEquals("Unexpected End Of File.", message)
            } else {
                assertTrue(message, message.contains("EOF"))
            }
        } finally {
            empty.delete()
        }
    }


    @Test
    @Ignore
    fun testWrongPage() {
        val doc = DjvuDocument(BookDescription.DJVU_SPEC.asPath())
        try {
            testIncorrectPageNum(doc, 1000)
        } finally {
            doc.destroy()
        }
    }

    private fun testIncorrectPageNum(doc: DjvuDocument, page: Int) {
        try {
            doc.createPage(page).getPageSize()
        } catch (e: Exception) {
            val message = e.message ?: throw e
            assertTrue(message, message.contains("page 1000 of 762"))
            return
        }
        fail("Expecting exception to be thrown above")
    }
}
