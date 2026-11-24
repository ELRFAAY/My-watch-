package nodomain.freeyourgadget.gadgetbridge.internet.data

import android.net.Uri
import android.webkit.WebResourceResponse
import nodomain.freeyourgadget.internethelper.aidl.http.HttpRequest
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpCallback
import javax.inject.Inject

class DefaultInternetHelperRepository @Inject constructor(
    private val remoteDataSource: InternetHelperHttpRemoteDataSource,
) : InternetHelperRepository {
    override fun register() {
        remoteDataSource.register()
    }

    override fun unregister() {
        remoteDataSource.unregister()
    }

    override fun isAvailable(): Boolean {
        return remoteDataSource.ensureBound()
    }

    override fun awaitAvailable(timeoutMs: Long): Boolean {
        return remoteDataSource.ensureBoundBlocking(timeoutMs)
    }

    override fun getVersion(): Int? {
        return remoteDataSource.getHttpService()?.version()
    }

    override fun send(
        webRequest: Uri,
        method: HttpRequest.Method,
        requestHeaders: Map<String, String>,
        body: ByteArray?,
        allowInsecure: Boolean,
    ): WebResourceResponse? {
        return remoteDataSource.send(webRequest, method, requestHeaders, body, allowInsecure)
    }

    override fun send(request: HttpRequest, callback: IHttpCallback): Boolean {
        val httpService = remoteDataSource.getHttpService() ?: return false
        httpService.send(request, callback)
        return true
    }
}
