package nodomain.freeyourgadget.gadgetbridge.internet.data

import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import nodomain.freeyourgadget.gadgetbridge.util.PermissionsUtils.PACKAGE_INTERNET_HELPER
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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

    private fun helperInstalled() {
        every {
            packageManager.getApplicationInfo(PACKAGE_INTERNET_HELPER, 0)
        } returns mockk()
    }
}
