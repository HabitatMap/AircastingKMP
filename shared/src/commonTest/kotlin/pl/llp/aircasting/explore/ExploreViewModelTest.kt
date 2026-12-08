package pl.llp.aircasting.explore

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import pl.llp.aircasting.domain.ExploreSource
import pl.llp.aircasting.domain.ExploreFilters
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.GeoSquare
import pl.llp.aircasting.domain.MapCluster
import pl.llp.aircasting.domain.MapStation
import pl.llp.aircasting.domain.MapStream
import pl.llp.aircasting.domain.MapViewport
import pl.llp.aircasting.domain.MeasurementLevel
import pl.llp.aircasting.domain.MeasurementType
import pl.llp.aircasting.domain.SensorThreshold
import pl.llp.aircasting.home.FakeLocationProvider
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ExploreViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  /** As production (`threshold_sets`): one PM2.5 family, government PM2.5 aliased into it. */
  private val thresholds = FakeThresholdsRepository(
    listOf(SensorThreshold("AirBeam-PM2.5", 0, 9, 35, 55, 150)),
    aliases = mapOf("Government-PM2.5" to "AirBeam-PM2.5"),
  )

  /** stateIn(WhileSubscribed) only runs while someone collects — the screen, here the test. */
  private fun TestScope.subscribe(vm: ExploreViewModel) {
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
  }

  @Test
  fun fetches_nothing_until_the_map_reports_a_viewport() = runTest {
    val repo = FakeExploreMapRepository()
    subscribe(ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch()))

    advanceUntilIdle()

    assertEquals(emptyList(), repo.calls)
  }

  @Test
  fun fetches_once_for_the_last_viewport_after_the_camera_settles() = runTest {
    val repo = FakeExploreMapRepository()
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)

    vm.onCameraIdle(NYC)
    advanceTimeBy(100) // still panning
    vm.onCameraIdle(NEWARK)
    advanceUntilIdle()

    assertEquals(listOf(NEWARK to ExploreFilters()), repo.calls)
  }

  @Test
  fun a_new_viewport_cancels_the_request_in_flight() = runTest {
    val repo = FakeExploreMapRepository { viewport, _ ->
      if (viewport == NYC) delay(5_000) // slow response
      emptyList()
    }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)

    vm.onCameraIdle(NYC)
    advanceTimeBy(1_000) // debounce passed, NYC request in flight
    vm.onCameraIdle(NEWARK)
    advanceUntilIdle()

    assertEquals(listOf(NEWARK), repo.completed)
  }

  @Test
  fun applying_filters_refetches_with_them() = runTest {
    val repo = FakeExploreMapRepository()
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    val govOzone = ExploreFilters(ExploreSource.Government, setOf(MeasurementType.Ozone, MeasurementType.NitrogenDioxide))
    vm.applyFilters(govOzone)
    advanceUntilIdle()

    assertEquals(listOf(NYC to ExploreFilters(), NYC to govOzone), repo.calls)
    assertEquals(govOzone, vm.state.value.filters)
  }

  @Test
  fun with_one_type_selected_each_station_is_coloured_through_its_own_sensors_family() = runTest {
    val repo = FakeExploreMapRepository { _, _ -> listOf(AIRBEAM_12, GOV_12) }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)

    vm.applyFilters(PM_ONLY)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    // Different sensor names, one family: Government-PM2.5 resolves to AirBeam-PM2.5 (low 9), so 12 is MEDIUM for both.
    assertEquals(
      listOf(
        ExploreMarker.Station(AIRBEAM_12, MeasurementLevel.MEDIUM),
        ExploreMarker.Station(GOV_12, MeasurementLevel.MEDIUM),
      ),
      vm.state.value.markers,
    )
  }
  @Test
  fun a_mixed_response_keeps_lone_stations_as_stations_next_to_cluster_dots() = runTest {
    // The server clusters per grid cell, so one response mixes clusters with lone stations (live at zoom 10).
    val repo = FakeExploreMapRepository { _, _ -> listOf(AIRBEAM_12, GOV_12, CLUSTER) }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)

    vm.applyFilters(PM_ONLY)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    assertEquals(
      listOf(
        ExploreMarker.Station(AIRBEAM_12, MeasurementLevel.MEDIUM),
        ExploreMarker.Station(GOV_12, MeasurementLevel.MEDIUM),
        ExploreMarker.Dot(CLUSTER.location, count = 37, value = 20, level = MeasurementLevel.MEDIUM),
      ),

      vm.state.value.markers,
    )
  }

  @Test
  fun with_one_type_selected_a_cluster_is_coloured_by_that_types_family() = runTest {
    // 20 sits between AirBeam-PM2.5's low 9 and medium 35.
    val repo = FakeExploreMapRepository { _, _ -> listOf(CLUSTER) }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)

    vm.applyFilters(PM_ONLY)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    assertEquals(
      listOf(ExploreMarker.Dot(CLUSTER.location, count = 37, value = 20, level = MeasurementLevel.MEDIUM)),
      vm.state.value.markers,
    )
  }

  @Test
  fun with_all_types_selected_a_cluster_stays_uncoloured() = runTest {
    val showAll = CLUSTER.copy(value = null)
    val repo = FakeExploreMapRepository { _, _ -> listOf(showAll) }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)

    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    assertEquals(
      listOf(ExploreMarker.Dot(showAll.location, count = 37, value = null, level = null)),
      vm.state.value.markers,
    )
  }

  @Test
  fun tapping_a_cluster_opens_its_callout() = runTest {
    val vm = vmShowing(CLUSTER)

    vm.selectCluster(clusterDot(vm))

    advanceUntilIdle()

    assertEquals(clusterDot(vm), vm.state.value.selectedCluster)
  }

  @Test
  fun a_map_tap_closes_the_callout() = runTest {
    val vm = vmShowing(CLUSTER)
    vm.selectCluster(clusterDot(vm))
    advanceUntilIdle()

    vm.dismissCluster()
    advanceUntilIdle()

    assertNull(vm.state.value.selectedCluster)
  }

  @Test
  fun zoom_in_flies_three_levels_closer_to_the_cluster_and_closes_the_callout() = runTest {
    val vm = vmShowing(CLUSTER) // NYC is at zoom 10
    vm.selectCluster(clusterDot(vm))
    advanceUntilIdle()

    vm.zoomIntoCluster()
    advanceUntilIdle()

    assertEquals(CLUSTER.location, vm.state.value.flyTo)
    assertEquals(13f, vm.state.value.flyToZoom)
    assertNull(vm.state.value.selectedCluster)
  }

  @Test
  fun zoom_in_stops_at_the_level_where_the_map_no_longer_clusters() = runTest {
    val vm = vmShowing(CLUSTER, at = NYC.copy(zoom = 16.0))
    vm.selectCluster(clusterDot(vm))
    advanceUntilIdle()

    vm.zoomIntoCluster()
    advanceUntilIdle()

    assertEquals(17f, vm.state.value.flyToZoom)
  }

  @Test
  fun the_callout_closes_when_its_cluster_leaves_the_map() = runTest {
    val repo = FakeExploreMapRepository { viewport, _ -> if (viewport == NYC) listOf(CLUSTER) else emptyList() }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()
    vm.selectCluster(clusterDot(vm))
    advanceUntilIdle()

    vm.onCameraIdle(NEWARK)
    advanceUntilIdle()

    assertNull(vm.state.value.selectedCluster)
  }

  private fun TestScope.vmShowing(cluster: MapCluster, at: MapViewport = NYC): ExploreViewModel {
    val vm = ExploreViewModel(FakeExploreMapRepository { _, _ -> listOf(cluster) }, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.onCameraIdle(at)
    advanceUntilIdle()
    return vm
  }

  private fun clusterDot(vm: ExploreViewModel) = vm.state.value.markers.filterIsInstance<ExploreMarker.Dot>().single()

  @Test
  fun with_all_or_several_types_selected_stations_are_uncoloured() = runTest {
    // Defensive: even if a value arrived, two selected types give no single threshold to apply.
    val repo = FakeExploreMapRepository { _, _ -> listOf(AIRBEAM_12) }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    assertEquals(listOf(ExploreMarker.Station(AIRBEAM_12, level = null)), vm.state.value.markers)

    vm.applyFilters(ExploreFilters(measurementTypes = setOf(MeasurementType.ParticulateMatter, MeasurementType.Ozone)))
    advanceUntilIdle()

    assertEquals(listOf(ExploreMarker.Station(AIRBEAM_12, level = null)), vm.state.value.markers)
  }

  @Test
  fun a_threshold_edit_recolours_every_source_in_the_family_without_refetching() = runTest {
    val repo = FakeExploreMapRepository { _, _ -> listOf(AIRBEAM_12, GOV_12) }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.applyFilters(PM_ONLY)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    thresholds.save(SensorThreshold("AirBeam-PM2.5", 0, 20, 35, 55, 150))
    advanceUntilIdle()

    // One PM2.5 slider: the government station follows the AirBeam edit.
    assertEquals(
      listOf(ExploreMarker.Station(AIRBEAM_12, MeasurementLevel.LOW), ExploreMarker.Station(GOV_12, MeasurementLevel.LOW)),
      vm.state.value.markers,
    )
    assertEquals(1, repo.calls.size)
  }

  @Test
  fun a_failed_fetch_keeps_the_last_markers_and_flags_the_error() = runTest {
    var offline = false
    val repo = FakeExploreMapRepository { _, _ ->
      if (offline) error("offline")
      listOf(AIRBEAM_12)
    }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.applyFilters(PM_ONLY)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    offline = true
    vm.onCameraIdle(NEWARK)
    advanceUntilIdle()

    assertTrue(vm.state.value.error)
    assertEquals(listOf(ExploreMarker.Station(AIRBEAM_12, MeasurementLevel.MEDIUM)), vm.state.value.markers)
  }
  @Test
  fun starts_centred_on_the_user() = runTest {
    val vm = ExploreViewModel(FakeExploreMapRepository(), thresholds, FakeLocationProvider(HERE), FakePlaceSearch())
    subscribe(vm)

    advanceUntilIdle()

    assertEquals(HERE, vm.state.value.startCentre)
  }

  @Test
  fun remembers_where_the_camera_came_to_rest() = runTest {
    val vm = ExploreViewModel(FakeExploreMapRepository(), thresholds, FakeLocationProvider(HERE), FakePlaceSearch())
    subscribe(vm)

    vm.onCameraIdle(NYC)
    vm.onCameraIdle(NEWARK)
    advanceUntilIdle()

    assertEquals(NEWARK, vm.state.value.camera)
  }

  @Test
  fun without_a_location_the_map_keeps_its_default_start() = runTest {
    val vm = ExploreViewModel(FakeExploreMapRepository(), thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)

    advanceUntilIdle()

    assertNull(vm.state.value.startCentre)
  }

  @Test
  fun opening_the_sheet_starts_the_draft_from_the_applied_filters() = runTest {
    val vm = ExploreViewModel(FakeExploreMapRepository(), thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.applyFilters(PM_ONLY)

    vm.openFilters()
    advanceUntilIdle()

    assertEquals(PM_ONLY, vm.state.value.sheet?.draft)
  }

  @Test
  fun editing_the_draft_leaves_the_map_untouched() = runTest {
    val repo = FakeExploreMapRepository { _, filters ->
      if (filters.source == ExploreSource.Government) listOf(GOV_12) else listOf(AIRBEAM_12)
    }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    vm.openFilters()
    vm.editFilters(ExploreFilters(source = ExploreSource.Government))
    advanceUntilIdle()

    assertEquals(ExploreFilters(), vm.state.value.filters)
    assertEquals(listOf(ExploreMarker.Station(AIRBEAM_12, level = null)), vm.state.value.markers)
  }

  @Test
  fun the_sheet_counts_results_for_the_draft_in_the_current_viewport() = runTest {
    val repo = FakeExploreMapRepository { _, _ -> listOf(AIRBEAM_12, CLUSTER) }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    vm.openFilters()
    vm.editFilters(PM_ONLY)
    advanceUntilIdle()

    assertEquals(NYC to PM_ONLY, repo.calls.last())
    assertEquals(FilterSheet(PM_ONLY, count = 38), vm.state.value.sheet)
  }

  @Test
  fun a_failed_count_leaves_it_unknown_and_the_sheet_open() = runTest {
    val repo = FakeExploreMapRepository { _, filters -> if (filters == PM_ONLY) error("offline") else emptyList() }
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.onCameraIdle(NYC)
    advanceUntilIdle()

    vm.openFilters()
    vm.editFilters(PM_ONLY)
    advanceUntilIdle()

    assertEquals(FilterSheet(PM_ONLY, count = null), vm.state.value.sheet)
  }

  @Test
  fun confirming_applies_the_draft_and_closes_the_sheet() = runTest {
    val repo = FakeExploreMapRepository()
    val vm = ExploreViewModel(repo, thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.onCameraIdle(NYC)
    vm.openFilters()
    vm.editFilters(PM_ONLY)

    vm.confirmFilters()
    advanceUntilIdle()

    assertEquals(PM_ONLY, vm.state.value.filters)
    assertNull(vm.state.value.sheet)
    assertEquals(NYC to PM_ONLY, repo.calls.last())
  }

  @Test
  fun dismissing_discards_the_draft() = runTest {
    val vm = ExploreViewModel(FakeExploreMapRepository(), thresholds, NO_LOCATION, FakePlaceSearch())
    subscribe(vm)
    vm.openFilters()
    vm.editFilters(PM_ONLY)

    vm.dismissFilters()
    advanceUntilIdle()

    assertEquals(ExploreFilters(), vm.state.value.filters)
    assertNull(vm.state.value.sheet)
  }

  private companion object {
    val HERE = GeoLocation(40.78, -73.96)
    val NO_LOCATION = FakeLocationProvider(null)
    val NYC = MapViewport(GeoSquare(north = 40.95, south = 40.5, east = -73.7, west = -74.3), zoom = 10.0, GeoLocation(40.73, -74.0))
    val NEWARK = MapViewport(GeoSquare(north = 40.8, south = 40.7, east = -74.1, west = -74.2), zoom = 12.0, GeoLocation(40.75, -74.15))
    val PM_ONLY = ExploreFilters(measurementTypes = setOf(MeasurementType.ParticulateMatter))

    fun station(source: ExploreSource, value: Int?) = MapStation(
      uuid = "u-$source", source = source, title = "Station", provider = "provider",
      location = GeoLocation(40.7, -74.0),
      streams = listOfNotNull(value?.let {
        MapStream(
          1,
          MeasurementType.ParticulateMatter,
          // What the server sends per source (BE catalogue); each resolves to its family through the aliases.
          sensorName = "${source.name}-PM2.5",
          unitSymbol = "µg/m³",
          value = it,
          measuredAt = Instant.fromEpochMilliseconds(0),
        )
      }),
    )

    val AIRBEAM_12 = station(ExploreSource.AirBeam, 12)
    val GOV_12 = station(ExploreSource.Government, 12)
    val CLUSTER = MapCluster(GeoLocation(40.75, -73.98), count = 37, value = 20)
  }
}