package pl.llp.aircasting.battery

import com.russhwolf.settings.MapSettings
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.record.NewSessionForm
import pl.llp.aircasting.record.RecordingMethod
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Legacy `NewSessionController.handleBatteryServicePermissionsAndStartRecording`. */
class BatteryNotificationPromptTest {

  private val storage = MapSettings()
  private val prompt = BatteryNotificationPrompt(storage)
  private val mini = NewSessionForm(
    method = RecordingMethod.AirBeamMobile,
    device = DiscoveredAirBeam(DeviceId("mini"), "AirBeamMini-1", AirBeamDevice.Mini.V2),
  )

  @Test
  fun `asks before a mobile session on a mini when notifications are off`() {
    assertTrue(prompt.shouldAsk(mini, notificationsAllowed = false))
  }

  @Test
  fun `does not ask when notifications are already allowed`() {
    assertFalse(prompt.shouldAsk(mini, notificationsAllowed = true))
  }

  @Test
  fun `does not ask for a fixed session`() {
    assertFalse(prompt.shouldAsk(mini.copy(method = RecordingMethod.AirBeamFixed), notificationsAllowed = false))
  }

  @Test
  fun `does not ask for an airbeam3`() {
    val ab3 = mini.copy(device = DiscoveredAirBeam(DeviceId("ab3"), "AirBeam3-1", AirBeamDevice.AirBeam3))
    assertFalse(prompt.shouldAsk(ab3, notificationsAllowed = false))
  }

  @Test
  fun `never asks again once dismissed and remembers it across launches`() {
    prompt.dismiss()

    assertFalse(BatteryNotificationPrompt(storage).shouldAsk(mini, notificationsAllowed = false))
  }
}
