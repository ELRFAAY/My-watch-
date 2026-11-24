package nodomain.freeyourgadget.gadgetbridge.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import nodomain.freeyourgadget.gadgetbridge.activities.debug.data.DatabaseDebugRepository
import nodomain.freeyourgadget.gadgetbridge.activities.debug.data.DatabaseDebugRepositoryImpl
import nodomain.freeyourgadget.gadgetbridge.internet.data.DefaultInternetAccessRepository
import nodomain.freeyourgadget.gadgetbridge.internet.data.DefaultInternetHelperRepository
import nodomain.freeyourgadget.gadgetbridge.internet.data.InternetAccessRepository
import nodomain.freeyourgadget.gadgetbridge.internet.data.InternetHelperRepository
import nodomain.freeyourgadget.gadgetbridge.util.ui.data.ThemeRepository
import nodomain.freeyourgadget.gadgetbridge.util.ui.data.ThemeRepositoryImpl
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    abstract fun bindDatabaseDebugRepository(impl: DatabaseDebugRepositoryImpl): DatabaseDebugRepository

    @Binds
    abstract fun bindInternetAccessRepository(impl: DefaultInternetAccessRepository): InternetAccessRepository

    @Binds
    abstract fun bindInternetHelperRepository(impl: DefaultInternetHelperRepository): InternetHelperRepository

    @Binds
    @Singleton
    abstract fun bindThemeRepository(impl: ThemeRepositoryImpl): ThemeRepository
}
