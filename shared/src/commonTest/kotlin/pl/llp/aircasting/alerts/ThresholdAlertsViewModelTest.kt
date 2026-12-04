package pl.llp.aircasting.alerts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The server's alerts in memory; [loadFails] / [applyFails] simulate errors. Records every apply. */
class FakeThresholdAlerts : ThresholdAlerts {
  var alerts = listOf<ThresholdAlert>()
  var loadFails = false
  var applyFails = false
  val applied = mutableListOf<List<AlertChange>>()

  override suspend fun forSession(uuid: String) = if (loadFails) null else alerts

  override suspend fun apply(uuid: String, changes: List<AlertChange>): Boolean {
    applied += changes
    return !applyFails
  }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ThresholdAlertsViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private val server = FakeThresholdAlerts()
  private val vm = ThresholdAlertsViewModel(server)

  @Test
  fun `opens loading with every stream off`() {
    vm.open(UUID, Streams)

    val form = vm.form.value!!
    assertTrue(form.loading)
    assertEquals(listOf(AlertRow(PM1, "µg/m³"), AlertRow(PM25, "µg/m³")), form.rows)
  }

  @Test
  fun `rows show the alerts the server has`() = runTest {
    server.alerts = listOf(ThresholdAlert(7, PM25, 35.5, AlertFrequency.Daily))

    vm.open(UUID, Streams)
    advanceUntilIdle()

    val form = vm.form.value!!
    assertFalse(form.loading)
    assertEquals(
      listOf(AlertRow(PM1, "µg/m³"), AlertRow(PM25, "µg/m³", on = true, threshold = "35.5", frequency = AlertFrequency.Daily)),
      form.rows,
    )
  }

  @Test
  fun `a whole number threshold shows without decimals`() = runTest {
    server.alerts = listOf(ThresholdAlert(7, PM25, 35.0, AlertFrequency.Hourly))

    vm.open(UUID, Streams)
    advanceUntilIdle()

    assertEquals("35", vm.form.value!!.rows[1].threshold)
  }

  @Test
  fun `a failed load says so and retry loads again`() = runTest {
    server.loadFails = true
    vm.open(UUID, Streams)
    advanceUntilIdle()
    assertEquals(AlertsError.LoadFailed, vm.form.value!!.error)
    assertFalse(vm.form.value!!.canSave)

    server.loadFails = false
    vm.retry()
    advanceUntilIdle()

    assertNull(vm.form.value!!.error)
    assertTrue(vm.form.value!!.canSave)
  }

  @Test
  fun `an alert turned on without a number cannot be saved`() = runTest {
    vm.open(UUID, Streams)
    advanceUntilIdle()

    vm.toggle(PM25, on = true)
    assertFalse(vm.form.value!!.canSave)

    vm.editThreshold(PM25, "40")
    assertTrue(vm.form.value!!.canSave)
  }

  @Test
  fun `a comma works as the decimal separator`() = runTest {
    vm.open(UUID, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)
    vm.editThreshold(PM25, "12,5")

    vm.save()
    advanceUntilIdle()

    assertEquals(listOf(listOf<AlertChange>(AlertChange.Create(PM25, AlertSetting(12.5, AlertFrequency.Hourly)))), server.applied)
  }

  @Test
  fun `save sends the edits and closes`() = runTest {
    server.alerts = listOf(ThresholdAlert(7, PM25, 35.0, AlertFrequency.Hourly))
    vm.open(UUID, Streams)
    advanceUntilIdle()

    vm.editThreshold(PM25, "50")
    vm.setFrequency(PM25, AlertFrequency.Daily)
    vm.save()
    advanceUntilIdle()

    assertEquals(
      listOf(listOf(AlertChange.Delete(7), AlertChange.Create(PM25, AlertSetting(50.0, AlertFrequency.Daily)))),
      server.applied,
    )
    assertNull(vm.form.value)
  }

  @Test
  fun `save with nothing changed closes without a request`() = runTest {
    vm.open(UUID, Streams)
    advanceUntilIdle()

    vm.save()
    advanceUntilIdle()

    assertTrue(server.applied.isEmpty())
    assertNull(vm.form.value)
  }

  @Test
  fun `a failed save stays open and shows what the server has now`() = runTest {
    vm.open(UUID, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)
    vm.editThreshold(PM25, "40")
    server.applyFails = true
    // Say the server kept part of it.
    server.alerts = listOf(ThresholdAlert(9, PM25, 40.0, AlertFrequency.Hourly))

    vm.save()
    advanceUntilIdle()

    val form = vm.form.value!!
    assertEquals(AlertsError.SaveFailed, form.error)
    assertFalse(form.saving)
    assertEquals(AlertRow(PM25, "µg/m³", on = true, threshold = "40"), form.rows[1])
  }

  @Test
  fun `opening the session already open keeps the edits`() = runTest {
    vm.open(UUID, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)

    vm.open(UUID, Streams)
    advanceUntilIdle()

    assertTrue(vm.form.value!!.rows[1].on)
  }

  @Test
  fun `a load that lands after close is dropped`() = runTest {
    vm.open(UUID, Streams)
    vm.close()
    advanceUntilIdle()

    assertNull(vm.form.value)
  }

  private companion object {
    const val UUID = "uuid-1"
    const val PM1 = "AirBeam3-PM1"
    const val PM25 = "AirBeam3-PM2.5"
    val Streams = listOf(AlertStream(PM1, "µg/m³"), AlertStream(PM25, "µg/m³"))
  }
}
