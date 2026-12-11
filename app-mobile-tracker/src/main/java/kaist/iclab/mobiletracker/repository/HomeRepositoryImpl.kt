package kaist.iclab.mobiletracker.repository

import kotlinx.coroutines.flow.Flow

/**
 * Implementation of HomeRepository backed by [WatchSensorRepository].
 */
class HomeRepositoryImpl(
    private val watchSensorRepository: WatchSensorRepository
) : HomeRepository {

    override fun getWatchConnectionInfo(): Flow<WatchConnectionInfo> {
        return watchSensorRepository.getWatchConnectionInfo()
    }
}
