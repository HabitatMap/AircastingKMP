package pl.llp.aircasting.explore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pl.llp.aircasting.domain.ExploreFilters
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.MapCluster
import pl.llp.aircasting.domain.MapItem
import pl.llp.aircasting.domain.MapStation
import pl.llp.aircasting.domain.MapViewport
import pl.llp.aircasting.domain.MeasurementType
import pl.llp.aircasting.domain.Thresholds
import pl.llp.aircasting.domain.ThresholdsRepository
import pl.llp.aircasting.domain.levelFor
import pl.llp.aircasting.home.LocationProvider
import kotlin.time.Duration.Companion.milliseconds

import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import pl.llp.aircasting.domain.SensorThreshold
import pl.llp.aircasting.domain.resultCount

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class ExploreViewModel(
  private val repository: ExploreMapRepository,
  thresholds: ThresholdsRepository,
  location: LocationProvider,
  private val places: PlaceSearch,
) : ViewModel() {
  private val viewport = MutableStateFlow<MapViewport?>(null)
  private val filters = MutableStateFlow(ExploreFilters())
  private val startCentre = MutableStateFlow<GeoLocation?>(null)
  /** The filter sheet's working copy; null = sheet closed. Only [confirmFilters] moves it into [filters]. */
  private val draft = MutableStateFlow<ExploreFilters?>(null)
  private val placeQuery = MutableStateFlow("")
  /** Where the map should jump; the map calls [onFlownTo] once it has. */
  private val flyTo = MutableStateFlow<FlyTo?>(null)
  /** The open callout's cluster, by location: a refetch rebuilds the marker, the cell stays put. */
  private val selectedCluster = MutableStateFlow<GeoLocation?>(null)

  init {
    // Once per ViewModel, not per subscription: coming back to the tab must not re-query.
    viewModelScope.launch { startCentre.value = location.current() }
  }

  private val sheet: Flow<FilterSheet?> = combine(draft, viewport, ::Pair)
    .flatMapLatest { (draft, viewport) ->
      when {
        draft == null -> flowOf(null)
        viewport == null -> flowOf(FilterSheet(draft))
        else -> flow {
          emit(FilterSheet(draft))
          emit(FilterSheet(draft, fetch(viewport, draft)?.items?.resultCount()))
        }
      }
    }

  private val loaded: Flow<Loaded> = combine(viewport.filterNotNull(), filters, ::Pair)
    .debounce(CAMERA_SETTLE)
    .mapLatest { (viewport, filters) -> fetch(viewport, filters) }
    .runningFold(Loaded(filters.value, emptyList(), failed = false)) { previous, result ->
      result ?: previous.copy(failed = true)
    }

  /** Blank clears at once; typing waits for a pause, and a newer query drops the lookup in flight. */
  private val suggestions: Flow<List<PlaceSuggestion>> = placeQuery
    .debounce { if (it.isBlank()) 0.milliseconds else TYPING_SETTLE }
    .mapLatest { if (it.isBlank()) emptyList() else places.suggestions(it) }


  private val mapState: Flow<ExploreUiState> =
    combine(loaded, filters, thresholds.observe(), startCentre, sheet) { loaded, filters, all, centre, sheet ->
      ExploreUiState(
        filters = filters,
        markers = loaded.items.toMarkers(loaded.filters.colourType, all),
        error = loaded.failed,
        startCentre = centre,
        sheet = sheet,
      )
    }

  val state: StateFlow<ExploreUiState> =
    combine(mapState, suggestions, flyTo, viewport, selectedCluster) { state, suggestions, flyTo, camera, selected ->
      state.copy(
        suggestions = suggestions,
        flyTo = flyTo?.location,
        flyToZoom = flyTo?.zoom ?: USER_ZOOM,
        camera = camera,
        selectedCluster = selected?.let { at -> state.markers.filterIsInstance<ExploreMarker.Dot>().find { it.location == at } },
      )
    }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExploreUiState())

  fun searchPlaces(query: String) {
    placeQuery.value = query
  }

  fun selectPlace(suggestion: PlaceSuggestion) {
    placeQuery.value = ""
    viewModelScope.launch { places.location(suggestion.id)?.let { flyTo.value = FlyTo(it, USER_ZOOM) } }
  }

  /** First tap on a cluster: open its callout (count, average, zoom-in button). */
  fun selectCluster(cluster: ExploreMarker.Dot) {
    selectedCluster.value = cluster.location
  }

  /** A tap on the map, off any marker. */
  fun dismissCluster() {
    selectedCluster.value = null
  }

  /**
   * The callout's zoom-in: centre on the cluster, [CLUSTER_ZOOM_STEP] levels closer. The server only
   * sends the members' mean location, not their bounds, so there's nothing to fit the camera to; each
   * level halves the server's grid cell, so three usually split the cluster.
   */
  fun zoomIntoCluster() {
    val at = selectedCluster.value ?: return
    val zoom = (viewport.value?.zoom?.toFloat() ?: USER_ZOOM) + CLUSTER_ZOOM_STEP
    flyTo.value = FlyTo(at, zoom.coerceAtMost(UNCLUSTERED_ZOOM))
    selectedCluster.value = null
  }

  fun onFlownTo() {
    flyTo.value = null
  }

  fun onCameraIdle(viewport: MapViewport) {
    this.viewport.value = viewport
  }

  fun applyFilters(filters: ExploreFilters) {
    this.filters.value = filters
  }

  fun openFilters() {
    draft.value = filters.value
  }

  /** Ignored once the sheet has closed, so a late tap can't reopen it. */
  fun editFilters(edited: ExploreFilters) {
    if (draft.value != null) draft.value = edited
  }

  /** `Done` and `Show N results`. */
  fun confirmFilters() {
    draft.value?.let { filters.value = it }
    draft.value = null
  }

  /** `Cancel`, swipe down, scrim tap. */
  fun dismissFilters() {
    draft.value = null
  }

  /** Null on failure. Cancellation is rethrown so mapLatest can drop a stale request. */
  private suspend fun fetch(viewport: MapViewport, filters: ExploreFilters): Loaded? = try {
    Loaded(filters, repository.mapItems(viewport, filters), failed = false)
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    log.w(e) { "Map fetch failed for $viewport" }
    null
  }

  /** Items plus the filters they were fetched with — their values belong to those filters. */
  private data class Loaded(val filters: ExploreFilters, val items: List<MapItem>, val failed: Boolean)

  private data class FlyTo(val location: GeoLocation, val zoom: Float)

  private companion object {
    const val CLUSTER_ZOOM_STEP = 3f
    /** The map's zoom from which the server sends no clusters (server's 16 + ExploreMapApi's CLUSTER_ZOOM_OFFSET). */
    const val UNCLUSTERED_ZOOM = 17f
    val CAMERA_SETTLE = 300.milliseconds
    val TYPING_SETTLE = 300.milliseconds
    val log = Logger.withTag("Explore")
  }
}

/**
 * Each item draws as what it is: the server clusters per grid cell, so one response can mix clusters
 * (dots, design frame 4) with lone stations (pills, frames 1–3). Both are coloured only when one type is selected.
 */
private fun List<MapItem>.toMarkers(colourType: MeasurementType?, thresholds: Thresholds): List<ExploreMarker> =
  map { item ->
    when (item) {
      is MapCluster -> ExploreMarker.Dot(item.location, item.count, item.value, colourType?.let { item.levelFor(it, thresholds) })
      is MapStation -> ExploreMarker.Station(item, colourType?.let { item.levelFor(it, thresholds) })
    }
  }