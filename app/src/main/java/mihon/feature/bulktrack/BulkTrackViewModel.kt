package mihon.feature.bulktrack

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.launch

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class BulkTrackViewModel(
    val manager: BulkTrackManager,
    trackerManager: TrackerManager,
) : ViewModel() {

    // Enhanced trackers only work with their own sources and bind without searching
    val trackers = trackerManager.loggedInTrackers().filterNot { it is EnhancedTracker }

    init {
        viewModelScope.launch { manager.restore() }
    }
}
