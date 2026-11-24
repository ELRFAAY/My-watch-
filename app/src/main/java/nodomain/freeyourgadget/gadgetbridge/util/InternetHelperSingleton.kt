package nodomain.freeyourgadget.gadgetbridge.util

import android.net.Uri
import android.os.RemoteException
import android.webkit.WebResourceResponse
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.internet.data.InternetHelperRepository
import nodomain.freeyourgadget.internethelper.aidl.http.HttpRequest
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpService

/**
 * In an activity: an `@Inject` field of [InternetHelperRepository] (the activity needs `@AndroidEntryPoint`).
 * In a fragment: an `@Inject` field of [InternetHelperRepository] (the fragment needs
 * `@AndroidEntryPoint`; any `AbstractGBActivity` can host it).
 */
@Deprecated("Use Hilt DI to inject InternetHelperRepository instead.")
object InternetHelperSingleton {
    private val repository: InternetHelperRepository
        get() = GBApplication.app().internetHelperRepository

    /**
     * The repository doesn't hand out the bound service: use [InternetHelperRepository.getVersion], or
     * [InternetHelperRepository.send] with a request and a callback.
     */
    fun getHttpService(): IHttpService? {
        return GBApplication.app().internetHelperHttpRemoteDataSource.getHttpService()
    }

    fun ensureInternetHelperBound(): Boolean {
        return repository.isAvailable()
    }

    fun ensureInternetHelperBoundBlocking(timeoutMs: Long = 3000): Boolean {
        return repository.awaitAvailable(timeoutMs)
    }

    @Throws(RemoteException::class, InterruptedException::class)
    fun send(
        webRequest: Uri,
        method: HttpRequest.Method,
        requestHeaders: Map<String, String> = emptyMap(),
        body: ByteArray?,
        allowInsecure: Boolean = false,
    ): WebResourceResponse? {
        return repository.send(webRequest, method, requestHeaders, body, allowInsecure)
    }
}
