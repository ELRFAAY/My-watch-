package nodomain.freeyourgadget.gadgetbridge.internet.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InternetPermissionLocalDataSourceTest {
    private val context = mockk<Context>()
    private val dataSource = InternetPermissionLocalDataSource(context)

    @Test
    fun `is granted with the internet permission`() {
        internetPermission(PackageManager.PERMISSION_GRANTED)

        assertTrue(dataSource.isGranted())
    }

    @Test
    fun `isn't granted without the internet permission`() {
        internetPermission(PackageManager.PERMISSION_DENIED)

        assertFalse(dataSource.isGranted())
    }

    private fun internetPermission(result: Int) {
        every { context.checkPermission(Manifest.permission.INTERNET, any(), any()) } returns result
    }
}
