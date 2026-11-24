package nodomain.freeyourgadget.gadgetbridge.internet.data

import android.net.Uri
import android.webkit.WebResourceResponse
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import nodomain.freeyourgadget.internethelper.aidl.http.HttpRequest
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpCallback
import nodomain.freeyourgadget.internethelper.aidl.http.IHttpService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultInternetHelperRepositoryTest {
    private val remoteDataSource = mockk<InternetHelperHttpRemoteDataSource>()
    private val httpService = mockk<IHttpService>()
    private val repository = DefaultInternetHelperRepository(remoteDataSource)

    @Test
    fun `the version is the bound HTTP service's version`() {
        every { remoteDataSource.getHttpService() } returns httpService
        every { httpService.version() } returns 3

        assertEquals(3, repository.getVersion())
    }

    @Test
    fun `there's no version when the HTTP service isn't bound`() {
        every { remoteDataSource.getHttpService() } returns null

        assertNull(repository.getVersion())
    }

    @Test
    fun `a streamed request goes to the bound HTTP service`() {
        val request = mockk<HttpRequest>()
        val callback = mockk<IHttpCallback>()
        every { remoteDataSource.getHttpService() } returns httpService
        every { httpService.send(request, callback) } just runs

        assertTrue(repository.send(request, callback))
        verify { httpService.send(request, callback) }
    }

    @Test
    fun `a streamed request isn't sent when the HTTP service isn't bound`() {
        every { remoteDataSource.getHttpService() } returns null

        assertFalse(repository.send(mockk<HttpRequest>(), mockk<IHttpCallback>()))
    }

    @Test
    fun `registering and unregistering bind and unbind the HTTP service`() {
        every { remoteDataSource.register() } just runs
        every { remoteDataSource.unregister() } just runs

        repository.register()
        verify { remoteDataSource.register() }
        repository.unregister()
        verify { remoteDataSource.unregister() }
    }

    @Test
    fun `available is whether the HTTP service is bound`() {
        every { remoteDataSource.ensureBound() } returnsMany listOf(true, false)

        assertTrue(repository.isAvailable())
        assertFalse(repository.isAvailable())
    }

    @Test
    fun `waiting for availability waits for the bind up to the timeout`() {
        every { remoteDataSource.ensureBoundBlocking(500) } returns true

        assertTrue(repository.awaitAvailable(500))
    }

    @Test
    fun `waiting for availability waits 3 seconds by default`() {
        every { remoteDataSource.ensureBoundBlocking(3000) } returns false

        assertFalse(repository.awaitAvailable())
    }

    @Test
    fun `a request returns the HTTP service's response`() {
        val uri = mockk<Uri>()
        val body = byteArrayOf(1, 2)
        val headers = mapOf("Accept" to "text/plain")
        val response = mockk<WebResourceResponse>()
        every { remoteDataSource.send(uri, HttpRequest.Method.POST, headers, body, true) } returns response

        assertSame(response, repository.send(uri, HttpRequest.Method.POST, headers, body, true))
    }

    @Test
    fun `a request without headers or insecure connections sends none`() {
        val uri = mockk<Uri>()
        every { remoteDataSource.send(uri, HttpRequest.Method.GET, emptyMap(), null, false) } returns null

        assertNull(repository.send(uri, HttpRequest.Method.GET, body = null))
    }
}
