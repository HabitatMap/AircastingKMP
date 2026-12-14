package pl.llp.aircasting.alerts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import pl.llp.aircasting.alerts.AlertDirection.Above
import pl.llp.aircasting.alerts.AlertDirection.Below
import pl.llp.aircasting.domain.DataSource
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The server's alerts in memory; [loadFails] / [replaceFails] simulate errors. Records every replace. */
class FakeThresholdAlerts : ThresholdAlerts {
  var alerts = listOf<StreamAlerts>()
  var loadFails = false
  var replaceFails = false
  val replaced = mutableListOf<List<StreamAlerts>>()
  val sources = mutableListOf<DataSource>()

  override suspend fun forStation(uuid: String, source: DataSource) = if (loadFails) null else alerts.also { sources += source }

  override suspend fun replace(uuid: String, source: DataSource, alerts: List<StreamAlerts>): List<StreamAlerts>? {
    sources += source
    replaced += alerts
    return if (replaceFails) null else alerts.also { this.alerts = it }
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
    vm.open(UUID, DataSource.AirBeam, Streams)

    val form = vm.form.value!!
    assertTrue(form.loading)
    assertEquals(listOf(AlertRow(PM1, "µg/m³"), AlertRow(PM25, "µg/m³")), form.rows)
  }

  @Test
  fun `rows show both directions the server has`() = runTest {
    server.alerts = listOf(StreamAlerts(PM25, above = AlertSetting(35.5, AlertFrequency.Daily), below = AlertSetting(5.0, AlertFrequency.Hourly)))

    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()

    val form = vm.form.value!!
    assertFalse(form.loading)
    assertEquals(
      listOf(
        AlertRow(PM1, "µg/m³"),
        AlertRow(PM25, "µg/m³", on = true, below = AlertBound("5"), above = AlertBound("35.5", AlertFrequency.Daily)),
      ),
      form.rows,
    )
  }

  @Test
  fun `a failed load says so and retry loads again`() = runTest {
    server.loadFails = true
    vm.open(UUID, DataSource.AirBeam, Streams)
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
  fun `a stream turned on needs at least one value`() = runTest {
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()

    vm.toggle(PM25, on = true)
    assertFalse(vm.form.value!!.canSave)

    vm.editThreshold(PM25, Below, "4")
    assertTrue(vm.form.value!!.canSave)
  }

  @Test
  fun `a value that is not a number cannot be saved`() = runTest {
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)
    vm.editThreshold(PM25, Above, "40")

    vm.editThreshold(PM25, Below, "-")

    assertFalse(vm.form.value!!.canSave)
  }

  @Test
  fun `below must be lower than above as the server requires`() = runTest {
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)
    vm.editThreshold(PM25, Above, "40")

    vm.editThreshold(PM25, Below, "40")
    assertTrue(vm.form.value!!.rows[1].crossed)
    assertFalse(vm.form.value!!.canSave)

    vm.editThreshold(PM25, Below, "39")
    assertTrue(vm.form.value!!.canSave)
  }

  @Test
  fun `a comma works as the decimal separator`() = runTest {
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)
    vm.editThreshold(PM25, Above, "12,5")

    vm.save()
    advanceUntilIdle()

    assertEquals(listOf(listOf(StreamAlerts(PM25, above = AlertSetting(12.5, AlertFrequency.Hourly), below = null))), server.replaced)
  }

  @Test
  fun `save sends the whole set and closes`() = runTest {
    server.alerts = listOf(StreamAlerts(PM25, above = AlertSetting(35.0, AlertFrequency.Hourly), below = null))
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()

    vm.editThreshold(PM25, Above, "50")
    vm.setFrequency(PM25, Above, AlertFrequency.Daily)
    vm.editThreshold(PM25, Below, "5")
    vm.toggle(PM1, on = true)
    vm.editThreshold(PM1, Above, "20")
    vm.save()
    advanceUntilIdle()

    assertEquals(
      listOf(
        listOf(
          StreamAlerts(PM1, above = AlertSetting(20.0, AlertFrequency.Hourly), below = null),
          StreamAlerts(PM25, above = AlertSetting(50.0, AlertFrequency.Daily), below = AlertSetting(5.0, AlertFrequency.Hourly)),
        )
      ),
      server.replaced,
    )
    assertNull(vm.form.value)
  }

  @Test
  fun `turning a stream off and clearing a value drop those alerts`() = runTest {
    server.alerts = listOf(
      StreamAlerts(PM1, above = AlertSetting(20.0, AlertFrequency.Hourly), below = null),
      StreamAlerts(PM25, above = AlertSetting(35.0, AlertFrequency.Hourly), below = AlertSetting(5.0, AlertFrequency.Hourly)),
    )
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()

    vm.toggle(PM1, on = false)
    vm.editThreshold(PM25, Below, "")
    vm.save()
    advanceUntilIdle()

    assertEquals(listOf(listOf(StreamAlerts(PM25, above = AlertSetting(35.0, AlertFrequency.Hourly), below = null))), server.replaced)
  }

  @Test
  fun `save keeps alerts on streams the screen does not show`() = runTest {
    val hidden = StreamAlerts("AirBeam3-RH", above = AlertSetting(80.0, AlertFrequency.Daily), below = null)
    server.alerts = listOf(hidden)
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()

    vm.toggle(PM25, on = true)
    vm.editThreshold(PM25, Above, "40")
    vm.save()
    advanceUntilIdle()

    assertEquals(listOf(hidden, StreamAlerts(PM25, above = AlertSetting(40.0, AlertFrequency.Hourly), below = null)), server.replaced.single())
  }

  @Test
  fun `save with nothing changed closes without a request`() = runTest {
    server.alerts = listOf(StreamAlerts(PM25, above = AlertSetting(35.0, AlertFrequency.Hourly), below = null))
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()

    vm.save()
    advanceUntilIdle()

    assertTrue(server.replaced.isEmpty())
    assertNull(vm.form.value)
  }

  @Test
  fun `a failed save stays open and keeps the edits`() = runTest {
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)
    vm.editThreshold(PM25, Above, "40")
    server.replaceFails = true

    vm.save()
    advanceUntilIdle()

    val form = vm.form.value!!
    assertEquals(AlertsError.SaveFailed, form.error)
    assertFalse(form.saving)
    assertEquals(AlertRow(PM25, "µg/m³", on = true, above = AlertBound("40")), form.rows[1])
  }

  @Test
  fun `opening the session already open keeps the edits`() = runTest {
    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)

    vm.open(UUID, DataSource.AirBeam, Streams)
    advanceUntilIdle()

    assertTrue(vm.form.value!!.rows[1].on)
  }

  @Test
  fun `a government station loads and saves as one`() = runTest {
    vm.open(UUID, DataSource.Government, Streams)
    advanceUntilIdle()
    vm.toggle(PM25, on = true)
    vm.editThreshold(PM25, Above, "40")

    vm.save()
    advanceUntilIdle()

    assertEquals(listOf(DataSource.Government, DataSource.Government), server.sources)
  }

  @Test
  fun `a load that lands after close is dropped`() = runTest {
    vm.open(UUID, DataSource.AirBeam, Streams)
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
