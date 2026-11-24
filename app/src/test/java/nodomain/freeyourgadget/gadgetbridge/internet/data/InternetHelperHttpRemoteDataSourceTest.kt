package nodomain.freeyourgadget.gadgetbridge.internet.data

import android.content.Context
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import android.os.RemoteException
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import nodomain.freeyourgadget.gadgetbridge.util.PermissionsUtils
import nodomain.freeyourgadget.gadgetbridge.util.PermissionsUtils.PACKAGE_INTERNET_HELPER
import nodomain.freeyourgadget.internethelper.aidl.http.HttpRequest
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpCallback
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

class InternetHelperHttpRemoteDataSourceTest {
    private val packageManager = mockk<PackageManager>()
    private val context = mockk<Context>(relaxed = true) {
        every { packageManager } returns this@InternetHelperHttpRemoteDataSourceTest.packageManager
    }
    private val dataSource = InternetHelperHttpRemoteDataSource(context)

    @Test
    fun `doesn't bind when the Internet Helper isn't installed`() {
        every {
            packageManager.getApplicationInfo(PACKAGE_INTERNET_HELPER, 0)
        } throws PackageManager.NameNotFoundException()

        dataSource.register()

        verify(exactly = 0) { context.bindService(any(), any<ServiceConnection>(), any<Int>()) }
        assertFalse(dataSource.ensureBound())
    }

    @Test
    fun `binds when the Internet Helper is installed`() {
        helperInstalled()

        dataSource.register()

        verify(exactly = 1) { context.bindService(any(), any<ServiceConnection>(), Context.BIND_AUTO_CREATE) }
    }

    @Test
    fun `is bound once the service connects, and binds no more`() {
        helperInstalled()
        val serviceConnection = slot<ServiceConnection>()
        every { context.bindService(any(), capture(serviceConnection), any<Int>()) } returns true

        dataSource.register()
        serviceConnection.captured.onServiceConnected(null, mockk<IBinder>(relaxed = true))

        assertTrue(dataSource.ensureBound())
        assertNotNull(dataSource.getHttpService())
        verify(exactly = 1) { context.bindService(any(), any<ServiceConnection>(), any<Int>()) }
    }

    @Test
    fun `binds again after the service disconnects`() {
        helperInstalled()
        val serviceConnection = slot<ServiceConnection>()
        every { context.bindService(any(), capture(serviceConnection), any<Int>()) } returns true
        dataSource.register()
        serviceConnection.captured.onServiceConnected(null, mockk<IBinder>(relaxed = true))

        serviceConnection.captured.onServiceDisconnected(null)

        assertNull(dataSource.getHttpService())
        assertFalse(dataSource.ensureBound())
        verify(exactly = 2) { context.bindService(any(), any<ServiceConnection>(), any<Int>()) }
    }

    @Test
    fun `unregister unbinds the connection it bound`() {
        helperInstalled()
        val serviceConnection = slot<ServiceConnection>()
        every { context.bindService(any(), capture(serviceConnection), any<Int>()) } returns true
        dataSource.register()
        serviceConnection.captured.onServiceConnected(null, mockk<IBinder>(relaxed = true))

        dataSource.unregister()

        verify { context.unbindService(serviceConnection.captured) }
        assertNull(dataSource.getHttpService())
    }

    @Test
    fun `unregister doesn't unbind when no bind was started`() {
        every {
            packageManager.getApplicationInfo(PACKAGE_INTERNET_HELPER, 0)
        } throws PackageManager.NameNotFoundException()
        dataSource.register()

        dataSource.unregister()

        verify(exactly = 0) { context.unbindService(any()) }
    }

    @Test
    fun `unregister doesn't unbind when the bind was refused`() {
        helperInstalled()
        every { context.bindService(any(), any<ServiceConnection>(), any<Int>()) } throws SecurityException()
        dataSource.register()
        assertFalse(dataSource.ensureBound())

        dataSource.unregister()

        verify(exactly = 0) { context.unbindService(any()) }
    }

    @Test
    fun `ensureBoundBlocking doesn't bind when the Internet Helper isn't installed`() {
        every {
            packageManager.getApplicationInfo(PACKAGE_INTERNET_HELPER, 0)
        } throws PackageManager.NameNotFoundException()

        assertFalse(dataSource.ensureBoundBlocking())

        verify(exactly = 0) { context.bindService(any(), any<ServiceConnection>(), any<Int>()) }
    }

    @Test
    fun `ensureBoundBlocking doesn't bind when the Internet Helper is disabled`() {
        every {
            packageManager.getApplicationInfo(PACKAGE_INTERNET_HELPER, 0)
        } returns ApplicationInfo().apply { enabled = false }

        assertFalse(dataSource.ensureBoundBlocking())

        verify(exactly = 0) { context.bindService(any(), any<ServiceConnection>(), any<Int>()) }
    }

    @Test
    fun `ensureBoundBlocking doesn't bind without the Internet Helper permission`() {
        helperInstalled()
        every {
            context.checkPermission(PermissionsUtils.CUSTOM_PERM_INTERNET_HELPER, any(), any())
        } returns PackageManager.PERMISSION_DENIED

        assertFalse(dataSource.ensureBoundBlocking())

        verify(exactly = 0) { context.bindService(any(), any<ServiceConnection>(), any<Int>()) }
    }

    @Test
    fun `ensureBoundBlocking returns at once when the service is connected`() {
        helperInstalled()
        connectTo(mockk())

        assertTrue(dataSource.ensureBoundBlocking())

        verify(exactly = 1) { context.bindService(any(), any<ServiceConnection>(), any<Int>()) }
    }

    @Test
    fun `ensureBoundBlocking waits for the service to connect`() {
        helperInstalled()
        helperPermitted()
        every { context.bindService(any(), any<ServiceConnection>(), any<Int>()) } answers {
            val serviceConnection = secondArg<ServiceConnection>()
            thread {
                Thread.sleep(50)
                serviceConnection.onServiceConnected(null, binderFor(mockk()))
            }
            true
        }

        assertTrue(dataSource.ensureBoundBlocking())
    }

    @Test
    fun `ensureBoundBlocking gives up when the service doesn't connect in time`() {
        helperInstalled()
        helperPermitted()
        every { context.bindService(any(), any<ServiceConnection>(), any<Int>()) } returns true

        assertFalse(dataSource.ensureBoundBlocking(timeoutMs = 10))
    }

    @Test
    fun `send returns null when the Internet Helper can't be bound`() {
        every {
            packageManager.getApplicationInfo(PACKAGE_INTERNET_HELPER, 0)
        } throws PackageManager.NameNotFoundException()

        assertNull(dataSource.send(uri(URL), HttpRequest.Method.GET, body = null))
    }

    @Test
    fun `send forwards the request to the helper's HTTP service`() {
        helperInstalled()
        val httpService = mockk<IHttpService>()
        val request = slot<HttpRequest>()
        every { httpService.send(capture(request), any()) } answers {
            secondArg<IHttpCallback>().onException("refused")
        }
        connectTo(httpService)

        val response = dataSource.send(
            uri(URL),
            HttpRequest.Method.POST,
            mapOf("Accept" to "text/html"),
            body = null,
            allowInsecure = true,
        )

        assertNull(response)
        assertEquals(URL, request.captured.url)
        assertSame(HttpRequest.Method.POST, request.captured.method)
        assertEquals(mapOf("Accept" to "text/html"), request.captured.headers)
        assertNull(request.captured.body)
        assertTrue(request.captured.allowInsecure)
    }

    @Test
    fun `send returns null when the helper's HTTP service throws`() {
        helperInstalled()
        val httpService = mockk<IHttpService>()
        every { httpService.send(any(), any()) } throws RemoteException()
        connectTo(httpService)

        assertNull(dataSource.send(uri(URL), HttpRequest.Method.GET, body = null))
    }

    private fun helperInstalled() {
        every {
            packageManager.getApplicationInfo(PACKAGE_INTERNET_HELPER, 0)
        } returns ApplicationInfo().apply { enabled = true }
    }

    private fun helperPermitted() {
        every {
            context.checkPermission(PermissionsUtils.CUSTOM_PERM_INTERNET_HELPER, any(), any())
        } returns PackageManager.PERMISSION_GRANTED
    }

    private fun connectTo(httpService: IHttpService) {
        val serviceConnection = slot<ServiceConnection>()
        every { context.bindService(any(), capture(serviceConnection), any<Int>()) } returns true
        dataSource.register()
        serviceConnection.captured.onServiceConnected(null, binderFor(httpService))
    }

    private fun binderFor(httpService: IHttpService) = mockk<IBinder> {
        every { queryLocalInterface(any()) } returns httpService
    }

    private fun uri(value: String) = mockk<Uri> {
        every { this@mockk.toString() } returns value
    }

    private companion object {
        const val URL = "https://example.org/apps"
    }
}
