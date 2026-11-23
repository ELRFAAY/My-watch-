package nodomain.freeyourgadget.gadgetbridge.util.coroutines

import android.app.Application
import android.os.Looper
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.coroutines.Continuation

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class JavaCoroutinesTest {
    private val failures = mutableListOf<Throwable>()
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, failure -> failures += failure }
    )

    @After
    fun tearDown() {
        scope.cancel()
    }

    /**
     * Calls [function] the way Java does: with the continuation as its last argument.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T> callFromJava(function: suspend () -> T, then: (T) -> Unit) =
        JavaCoroutines.launch<T>(scope, { continuation -> (function as (Continuation<T>) -> Any?)(continuation) }, then)

    @Test
    fun aCallThatDoesNotSuspendIsDoneBeforeTheJavaCallReturns() {
        val seen = mutableListOf<Int>()

        val job = callFromJava({ 42 }) { seen += it }

        // The main looper is paused and never runs here: everything happened in this frame.
        assertTrue(job.isCompleted)
        assertEquals(listOf(42), seen)
    }

    @Test
    fun aCallThatSuspendsIsDoneOnTheMainLooper() {
        val seen = mutableListOf<Int>()
        callFromJava({
            yield()
            42
        }) { seen += it }
        assertEquals(emptyList<Int>(), seen)

        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(42), seen)
    }

    @Test
    fun aFailingCallReachesTheScope() {
        val seen = mutableListOf<Int>()

        callFromJava<Int>({ throw IllegalStateException("call") }) { seen += it }

        assertEquals(emptyList<Int>(), seen)
        assertEquals(listOf("call"), failures.map { it.message })
    }

    @Test
    fun aFailureInWhatFollowsReachesTheScope() {
        callFromJava({ 42 }) { throw IllegalStateException("then") }

        assertEquals(listOf("then"), failures.map { it.message })
    }

    @Test
    fun aCallStartedInsideWhatFollowsRunsAfterItReturns() {
        val seen = mutableListOf<String>()

        callFromJava({ 1 }) {
            callFromJava({ seen += "inner call" }) { seen += "inner follow-up" }
            seen += "rest of outer follow-up"
        }

        assertEquals(listOf("rest of outer follow-up", "inner call", "inner follow-up"), seen)
    }

    @Test
    fun aCallWithoutAResultIsDone() {
        var called = false

        val job = JavaCoroutines.launch(scope) { _: Continuation<Unit> ->
            called = true
            Unit
        }

        assertTrue(job.isCompleted)
        assertTrue(called)
    }
}
