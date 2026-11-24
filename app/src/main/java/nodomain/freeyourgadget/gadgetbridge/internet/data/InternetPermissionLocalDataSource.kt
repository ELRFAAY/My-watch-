package nodomain.freeyourgadget.gadgetbridge.internet.data

import android.Manifest
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import nodomain.freeyourgadget.gadgetbridge.util.PermissionsUtils
import javax.inject.Inject

/**
 * The INTERNET permission, checked at runtime: only the Bangle.js build declares it, and GrapheneOS-like systems let
 * the user revoke it.
 */
class InternetPermissionLocalDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun isGranted(): Boolean {
        return PermissionsUtils.checkPermission(context, Manifest.permission.INTERNET)
    }
}
