package nodomain.freeyourgadget.gadgetbridge.internet.data

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultInternetAccessRepositoryTest {
    private val internetPermissionLocalDataSource = mockk<InternetPermissionLocalDataSource>()
    private val internetHelperHttpRemoteDataSource = mockk<InternetHelperHttpRemoteDataSource>()
    private val repository = DefaultInternetAccessRepository(
        internetPermissionLocalDataSource,
        internetHelperHttpRemoteDataSource,
    )

    @Test
    fun `has direct access when the internet permission is granted`() {
        every { internetPermissionLocalDataSource.isGranted() } returns true

        assertTrue(repository.hasDirectAccess())
    }

    @Test
    fun `has no direct access when the internet permission isn't granted`() {
        every { internetPermissionLocalDataSource.isGranted() } returns false

        assertFalse(repository.hasDirectAccess())
    }

    @Test
    fun `direct access answers without the Internet Helper`() {
        every { internetPermissionLocalDataSource.isGranted() } returns true

        assertTrue(repository.hasAccess())
        verify(exactly = 0) { internetHelperHttpRemoteDataSource.ensureBound() }
    }

    @Test
    fun `without direct access, access is whether the Internet Helper is bound`() {
        every { internetPermissionLocalDataSource.isGranted() } returns false
        every { internetHelperHttpRemoteDataSource.ensureBound() } returnsMany listOf(true, false)

        assertTrue(repository.hasAccess())
        assertFalse(repository.hasAccess())
    }
}
