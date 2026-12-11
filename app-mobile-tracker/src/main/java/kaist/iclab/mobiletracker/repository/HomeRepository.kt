package kaist.iclab.mobiletracker.repository

import kotlinx.coroutines.flow.Flow

/**
 * Repository interface for Home screen data.
 * Abstracts the data layer from the ViewModel.
 */
interface HomeRepository {
    /**
     * Returns a reactive flow of the watch connection info including device names.
     */
    fun getWatchConnectionInfo(): Flow<WatchConnectionInfo>
}
