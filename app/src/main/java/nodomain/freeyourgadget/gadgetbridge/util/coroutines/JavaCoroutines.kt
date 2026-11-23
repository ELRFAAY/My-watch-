package nodomain.freeyourgadget.gadgetbridge.util.coroutines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.function.Consumer
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

/**
 * Lets Java code call a `suspend` function, which Java sees with a trailing [Continuation] parameter:
 * `JavaCoroutines.launch(scope, c -> useCase.invoke(a, b, c), result -> ...)`.
 *
 * On a `Dispatchers.Main.immediate` scope called from the main thread, a call that doesn't suspend has run, and so
 * has what follows it, before this returns. Called from inside a coroutine already running there, such as another
 * call's follow-up, it waits until that coroutine returns, so code that must come after the call goes in its
 * follow-up. A failure in either goes to the `scope` like any uncaught coroutine failure.
 *
 * It's only for Java callers, and goes once the last of them is converted to Kotlin.
 */
object JavaCoroutines {
    /**
     * Runs [call] in [scope], then [then] with its result.
     */
    @JvmStatic
    fun <T> launch(
        scope: CoroutineScope,
        call: @JvmSuppressWildcards (Continuation<T>) -> Any?,
        then: Consumer<T>,
    ): Job = scope.launch { then.accept(suspendCoroutineUninterceptedOrReturn { call(it) }) }

    /**
     * Runs [call], which has no result, in [scope].
     */
    @JvmStatic
    fun launch(scope: CoroutineScope, call: @JvmSuppressWildcards (Continuation<Unit>) -> Any?): Job =
        launch(scope, call) { }
}
