package nodomain.freeyourgadget.gadgetbridge.internet.data

import javax.inject.Inject

class DefaultInternetAccessRepository @Inject constructor(
    private val internetPermissionLocalDataSource: InternetPermissionLocalDataSource,
    private val internetHelperHttpRemoteDataSource: InternetHelperHttpRemoteDataSource,
) : InternetAccessRepository {
    override fun hasDirectAccess(): Boolean {
        return internetPermissionLocalDataSource.isGranted()
    }

    override fun hasAccess(): Boolean {
        return hasDirectAccess() || internetHelperHttpRemoteDataSource.ensureBound()
    }
}
