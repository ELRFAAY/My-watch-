/*  Copyright (C) 2025 Arjan Schrijver

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.internet.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.webkit.WebResourceResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import nodomain.freeyourgadget.gadgetbridge.util.AndroidUtils
import nodomain.freeyourgadget.gadgetbridge.util.PermissionsUtils
import nodomain.freeyourgadget.internethelper.aidl.http.HttpRequest
import nodomain.freeyourgadget.internethelper.aidl.http.HttpResponse
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpCallback
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpService
import org.jsoup.Jsoup
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The connection to the Internet Helper's HTTP service, through which builds without direct internet access go
 * online.
 */
@Singleton
class InternetHelperHttpRemoteDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var httpServiceBound = false
    private var bindStarted = false
    private var httpService: IHttpService? = null

    // Signalled when the (asynchronous) service connection completes, so callers can wait for it.
    @Volatile
    private var bindLatch: CountDownLatch? = null

    private val httpServiceConnection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(className: ComponentName?, service: IBinder?) {
            LOG.info("Internet helper service successfully bound")
            httpServiceBound = true
            httpService = IHttpService.Stub.asInterface(service)
            bindLatch?.countDown()
        }

        override fun onServiceDisconnected(className: ComponentName?) {
            LOG.info("Internet helper service unbound")
            httpService = null
            httpServiceBound = false
        }
    }

    /**
     * Starts binding when the app starts, so that the helper is ready on first use. [unregister] undoes it.
     */
    fun register() {
        ensureBound()
    }

    fun unregister() {
        if (bindStarted) {
            context.unbindService(httpServiceConnection)
        }
        bindStarted = false
        httpServiceBound = false
        httpService = null
    }

    fun getHttpService(): IHttpService? {
        return httpService
    }

    fun ensureBound(): Boolean {
        if (!httpServiceBound) {
            val internetHelperPkg = "nodomain.freeyourgadget.internethelper"
            val internetHelperCls = "$internetHelperPkg.HttpService"
            try {
                context.packageManager.getApplicationInfo(internetHelperPkg, 0)
                val intent = Intent()
                intent.component = ComponentName(internetHelperPkg, internetHelperCls)

                val intent1 = Intent("nodomain.freeyourgadget.internethelper.HttpService")
                intent1.setPackage("nodomain.freeyourgadget.internethelper")
                context.bindService(intent1, httpServiceConnection, Context.BIND_AUTO_CREATE)
                bindStarted = true
                LOG.info("Internet helper binding initiated")
            } catch (_: PackageManager.NameNotFoundException) {
                LOG.info("Internet helper not installed, only mimicked HTTP requests will work")
            } catch (_: SecurityException) {
                LOG.info("Permission for internet helper not granted, only mimicked HTTP requests will work")
            }
        }
        return httpServiceBound
    }

    /**
     * Ensures the helper service is bound and waits (up to [timeoutMs]) for the asynchronous
     * connection to complete. Without this, the first request after process start races the bind
     * and fails even though the helper is installed and permitted. Returns true once usable.
     */
    fun ensureBoundBlocking(timeoutMs: Long = 3000): Boolean {
        if (httpService != null) return true
        if (!AndroidUtils.isPackageInstalled(context, PermissionsUtils.PACKAGE_INTERNET_HELPER)
            || !PermissionsUtils.checkPermission(context, PermissionsUtils.CUSTOM_PERM_INTERNET_HELPER)
        ) return false
        val latch = CountDownLatch(1)
        bindLatch = latch
        ensureBound()
        if (httpService != null) return true
        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return httpService != null
    }

    @Throws(RemoteException::class, InterruptedException::class)
    fun send(
        webRequest: Uri,
        method: HttpRequest.Method,
        requestHeaders: Map<String, String> = emptyMap(),
        body: ByteArray?,
        allowInsecure: Boolean = false,
    ): WebResourceResponse? {
        if (httpService == null) {
            // The bind is asynchronous — give it a moment to connect before giving up.
            ensureBoundBlocking()
        }
        if (httpService == null) {
            LOG.error("Internet helper is not available")
            return null
        }

        val latch = CountDownLatch(1)
        var result: WebResourceResponse? = null

        // Create pipe to stream request body
        val pipeRead: ParcelFileDescriptor?
        val pipeWrite: ParcelFileDescriptor?
        if (body != null) {
            val pipes = ParcelFileDescriptor.createPipe()
            pipeRead = pipes[0]
            pipeWrite = pipes[1]
        } else {
            pipeRead = null
            pipeWrite = null
        }

        val request = HttpRequest(
            webRequest.toString(),
            method,
            requestHeaders,
            pipeRead,
            allowInsecure,
        )

        LOG.debug("Forwarding {} request to {} to internet helper app", method.name, webRequest)

        try {
            httpService?.send(request, object : IHttpCallback.Stub() {
                override fun onResponse(response: HttpResponse) {
                    try {
                        result = toWebResourceResponse(response)
                    } catch (e: Exception) {
                        LOG.error("Error processing HTTP response", e)
                    } finally {
                        latch.countDown()
                    }
                }

                override fun onException(message: String?) {
                    LOG.error("Request failed: $message")
                    result = null
                    latch.countDown()
                }
            })

            // Write the body to the pipe, if any
            if (pipeWrite != null) {
                ParcelFileDescriptor.AutoCloseOutputStream(pipeWrite).use { outputStream ->
                    outputStream.write(body)
                }
            }
        } catch (e: RemoteException) {
            LOG.error("Error sending request to InternetHelper", e)
            latch.countDown()
            return null
        } finally {
            try {
                pipeRead?.close()
                pipeWrite?.close()
            } catch (e: IOException) {
                LOG.error("Failed to close pipe", e)
            }
        }

        latch.await()
        return result
    }

    private fun toWebResourceResponse(response: HttpResponse): WebResourceResponse {
        val headers = response.headers.toMap()
        val contentType = response.headers["content-type"]
            ?.substringBefore(";")
            ?.trim()
            ?: "application/octet-stream"
        val encoding = response.headers["content-encoding"] ?: "UTF-8"
        val inputStream = ParcelFileDescriptor.AutoCloseInputStream(response.body)

        return if (contentType.equals("text/html", ignoreCase = true)) {
            val rawHtml = inputStream.bufferedReader(Charset.forName(encoding)).use { it.readText() }
            val cleanedHtml = Jsoup.parse(rawHtml).html()
            WebResourceResponse(
                contentType,
                encoding,
                response.status,
                "OK",
                headers,
                cleanedHtml.byteInputStream()
            )
        } else {
            WebResourceResponse(
                contentType,
                encoding,
                response.status,
                "OK",
                headers,
                inputStream
            )
        }
    }

    companion object {
        private val LOG: Logger = LoggerFactory.getLogger(InternetHelperHttpRemoteDataSource::class.java)
    }
}
