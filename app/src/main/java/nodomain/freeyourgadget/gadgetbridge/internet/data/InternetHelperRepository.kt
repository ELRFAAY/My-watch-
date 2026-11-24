package nodomain.freeyourgadget.gadgetbridge.internet.data

import android.net.Uri
import android.os.RemoteException
import android.webkit.WebResourceResponse
import nodomain.freeyourgadget.internethelper.aidl.http.HttpRequest
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpCallback

/**
 * The Internet Helper's HTTP service, through which builds without direct internet access go online.
 */
interface InternetHelperRepository {
    /** Starts binding the HTTP service when the app starts, so that it's ready on first use. [unregister] undoes it. */
    fun register()

    fun unregister()

    /** Whether the HTTP service is bound. Starts binding it if it isn't. */
    fun isAvailable(): Boolean

    /** Whether the HTTP service is bound, waiting up to [timeoutMs] for a bind to complete. */
    fun awaitAvailable(timeoutMs: Long = 3000): Boolean

    /** The HTTP service's version, or `null` when it isn't bound. */
    fun getVersion(): Int?

    /**
     * Sends a request through the HTTP service and waits for its response. Returns `null` when the service isn't
     * available or the request fails.
     */
    @Throws(RemoteException::class, InterruptedException::class)
    fun send(
        webRequest: Uri,
        method: HttpRequest.Method,
        requestHeaders: Map<String, String> = emptyMap(),
        body: ByteArray?,
        allowInsecure: Boolean = false,
    ): WebResourceResponse?

    /**
     * Sends [request] to the HTTP service, which answers through [callback]. For callers that stream the request
     * body or read the raw response. Returns `false`, without sending, when the service isn't bound.
     */
    @Throws(RemoteException::class)
    fun send(request: HttpRequest, callback: IHttpCallback): Boolean
}
