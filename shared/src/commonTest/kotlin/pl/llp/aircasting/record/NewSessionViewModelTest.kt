package pl.llp.aircasting.record

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.BluetoothRadio
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.recording.PhoneLocation
import pl.llp.aircasting.recording.Placement
import pl.llp.aircasting.recording.WifiCredentials
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewSessionViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private val location = TrackingPhoneLocation()
  private val radio = FakeRadio()
  private val park = GeoLocation(latitude = 50.05, longitude = 19.93)
  private val ab3 =
    DiscoveredAirBeam(DeviceId("id-ab3"), "AirBeam3:246f28c47698", AirBeamDevice.AirBeam3)

  /** As legacy `startNewSessionWizard`: the GPS gets the whole wizard to find a fix before Start. */
  @Test
  fun `opening the wizard starts the gps`() {
    NewSessionViewModel(location, radio)

    assertTrue(location.tracking)
  }

  @Test
  fun `the wizard opens on the method step with an empty form`() {
    val state = NewSessionViewModel(location, radio).state.value

    assertEquals(NewSessionStep.Method, state.step)
    assertNull(state.form.method)
    assertFalse(state.canContinue, "Next must be dead until a method is picked")
  }

  @Test
  fun `next walks method to details to confirm`() {
    val vm = NewSessionViewModel(location, radio)

    vm.select(RecordingMethod.PhoneMicrophone)
    vm.next()
    assertEquals(NewSessionStep.Details, vm.state.value.step)

    vm.rename("Morning commute")
    vm.next()
    assertEquals(NewSessionStep.Confirm, vm.state.value.step)
  }

  @Test
  fun `next is a no-op while the current step is incomplete`() {
    val vm = NewSessionViewModel(location, radio)

    vm.next()
    assertEquals(NewSessionStep.Method, vm.state.value.step)

    vm.select(RecordingMethod.PhoneMicrophone)
    vm.next()
    vm.rename("   ")
    vm.next()
    assertEquals(NewSessionStep.Details, vm.state.value.step)
  }

  @Test
  fun `back returns to the previous step and keeps what was typed`() {
    val vm = NewSessionViewModel(location, radio)
    vm.select(RecordingMethod.PhoneMicrophone)
    vm.next()
    vm.rename("Morning commute")

    vm.back()

    assertEquals(NewSessionStep.Method, vm.state.value.step)
    assertEquals("Morning commute", vm.state.value.form.name)
  }

  @Test
  fun `the sampling interval defaults to one second and is replaceable`() {
    val vm = NewSessionViewModel(location, radio)
    assertEquals(SamplingInterval.OneSecond, vm.state.value.form.interval)

    vm.setInterval(SamplingInterval.FiveMinutes)

    assertEquals(SamplingInterval.FiveMinutes, vm.state.value.form.interval)
  }

  @Test
  fun `progress fills as the wizard advances`() {
    assertEquals(1f / 8, NewSessionStep.Method.progress)
    assertEquals(1f, NewSessionStep.Confirm.progress)
    assertTrue(NewSessionStep.entries.all { it.progress in 0f..1f })
  }

  @Test
  fun `an AirBeam method asks to power it on before the device step`() {
    val vm = NewSessionViewModel(location, radio)

    vm.select(RecordingMethod.AirBeamMobile)
    vm.next()
    assertEquals(NewSessionStep.PowerOn, vm.state.value.step)
    assertTrue(vm.state.value.canContinue)

    vm.next()
    assertEquals(NewSessionStep.Device, vm.state.value.step)

    vm.back()
    assertEquals(NewSessionStep.PowerOn, vm.state.value.step)
  }

  @Test
  fun `bluetooth off routes an AirBeam method to the bluetooth step and turning it on moves on`() {
    radio.isOff.value = true
    val vm = NewSessionViewModel(location, radio)

    vm.select(RecordingMethod.AirBeamFixed)
    vm.next()
    assertEquals(NewSessionStep.Bluetooth, vm.state.value.step)
    assertFalse(vm.state.value.canContinue)

    radio.isOff.value = false
    assertEquals(NewSessionStep.PowerOn, vm.state.value.step)

    vm.back()
    assertEquals(NewSessionStep.Method, vm.state.value.step)
  }

  @Test
  fun `bluetooth turned off before a device is picked goes back to the bluetooth step`() {
    val vm = NewSessionViewModel(location, radio)
    vm.select(RecordingMethod.AirBeamMobile)
    vm.next()
    vm.next()
    assertEquals(NewSessionStep.Device, vm.state.value.step)

    radio.isOff.value = true

    assertEquals(NewSessionStep.Bluetooth, vm.state.value.step)
  }

  /** On iOS, observing the radio is what raises the Bluetooth permission prompt. */
  @Test
  fun `the phone microphone never watches the bluetooth radio`() {
    val vm = NewSessionViewModel(location, radio)

    vm.select(RecordingMethod.PhoneMicrophone)
    assertEquals(0, radio.isOff.subscriptionCount.value)

    vm.select(RecordingMethod.AirBeamMobile)
    assertEquals(1, radio.isOff.subscriptionCount.value)
  }

  @Test
  fun `next is dead on the device step until a device is picked`() {
    val vm = NewSessionViewModel(location, radio)
    vm.select(RecordingMethod.AirBeamMobile)
    vm.next()
    vm.next()

    assertFalse(vm.state.value.canContinue)
    vm.next()
    assertEquals(NewSessionStep.Device, vm.state.value.step)

    vm.selectDevice(ab3)
    vm.next()
    assertEquals(NewSessionStep.Connect, vm.state.value.step)
    assertEquals(ab3, vm.state.value.form.device)
  }

  @Test
  fun `connect sits between the picker and details and back from details skips it`() {
    val vm = NewSessionViewModel(location, radio)
    vm.select(RecordingMethod.AirBeamMobile)
    vm.next()
    vm.next()
    vm.selectDevice(ab3)
    vm.next()
    assertEquals(NewSessionStep.Connect, vm.state.value.step)

    vm.next()
    assertEquals(NewSessionStep.Details, vm.state.value.step)

    vm.back()
    assertEquals(NewSessionStep.Device, vm.state.value.step)
  }

  /** A failed connection's "Try again" is a back step: the user re-picks the AirBeam. */
  @Test
  fun `back from connect returns to the picker`() {
    val vm = NewSessionViewModel(location, radio)
    vm.select(RecordingMethod.AirBeamFixed)
    vm.next()
    vm.next()
    vm.selectDevice(ab3)
    vm.next()

    vm.back()

    assertEquals(NewSessionStep.Device, vm.state.value.step)
  }

  @Test
  fun `bluetooth turned off while connecting goes back to the bluetooth step`() {
    val vm = NewSessionViewModel(location, radio)
    vm.select(RecordingMethod.AirBeamMobile)
    vm.next()
    vm.next()
    vm.selectDevice(ab3)
    vm.next()

    radio.isOff.value = true

    assertEquals(NewSessionStep.Bluetooth, vm.state.value.step)
  }

  @Test
  fun `the phone microphone skips the device step in both directions`() {
    val vm = NewSessionViewModel(location, radio)
    vm.select(RecordingMethod.PhoneMicrophone)

    vm.next()
    assertEquals(NewSessionStep.Details, vm.state.value.step)

    vm.back()
    assertEquals(NewSessionStep.Method, vm.state.value.step)
  }

  @Test
  fun `a fixed session starts indoor and skips the location step`() {
    val vm = fixedAtDetails()
    assertEquals(Placement.Indoor, vm.state.value.form.placement)

    vm.fillDetails()
    vm.next()

    assertEquals(NewSessionStep.Confirm, vm.state.value.step)
  }

  @Test
  fun `fixed details need the wifi name and password before next`() {
    val vm = fixedAtDetails()
    vm.rename("Rooftop")
    vm.next()
    assertEquals(NewSessionStep.Details, vm.state.value.step)

    vm.editWifiName("HomeNet")
    vm.next()
    assertEquals(NewSessionStep.Details, vm.state.value.step)

    vm.editWifiPassword("secret")
    vm.next()
    assertEquals(NewSessionStep.Confirm, vm.state.value.step)
  }

  @Test
  fun `switching back to indoor drops the location step`() {
    val vm = fixedAtDetails()
    vm.fillDetails()
    vm.setIndoor(false)
    vm.next()
    vm.back()

    vm.setIndoor(true)
    vm.next()

    assertEquals(NewSessionStep.Confirm, vm.state.value.step)
  }

  @Test
  fun `a mobile session never asks for wifi or a location`() {
    val vm = NewSessionViewModel(location, radio)
    vm.select(RecordingMethod.AirBeamMobile)
    vm.next()
    vm.next()
    vm.selectDevice(ab3)
    vm.next()
    vm.next()
    vm.setIndoor(false)

    vm.rename("Morning commute")
    vm.next()

    assertEquals(NewSessionStep.Confirm, vm.state.value.step)
  }

  @Test
  fun `the wifi password stays out of the form's toString`() {
    val vm = fixedAtDetails()
    vm.editWifiPassword("hunter2")

    assertFalse("hunter2" in vm.state.value.form.toString())
  }

  @Test
  fun `a space or comma turns the typed word into a chip`() {
    val vm = NewSessionViewModel(location, radio)

    vm.editTagDraft("school ")
    vm.editTagDraft("traffic,")

    assertEquals(listOf("school", "traffic"), vm.state.value.form.committedTags)
    assertEquals("", vm.state.value.form.tagDraft)
  }

  /** tag_list is space-separated: a tag holding a space would come back from the backend as two. */
  @Test
  fun `a pasted list becomes chips except the word still being typed`() {
    val vm = NewSessionViewModel(location, radio)

    vm.editTagDraft(" school , traffic,, bus")

    assertEquals(listOf("school", "traffic"), vm.state.value.form.committedTags)
    assertEquals("bus", vm.state.value.form.tagDraft)
  }

  @Test
  fun `a half-typed tag still counts so Next never silently drops it`() {
    val vm = NewSessionViewModel(location, radio)
    vm.editTagDraft("school ")

    vm.editTagDraft("traf")

    assertEquals(listOf("school", "traf"), vm.state.value.form.tags)
  }

  @Test
  fun `the add chip turns the typed word into a chip`() {
    val vm = NewSessionViewModel(location, radio)
    vm.editTagDraft("rooftop")

    vm.commitTagDraft()

    assertEquals(listOf("rooftop"), vm.state.value.form.committedTags)
    assertEquals("", vm.state.value.form.tagDraft)
  }

  @Test
  fun `a tag is never added twice`() {
    val vm = NewSessionViewModel(location, radio)

    vm.editTagDraft("school school ")
    vm.addTag("school")

    assertEquals(listOf("school"), vm.state.value.form.tags)
  }

  @Test
  fun `picking a matching tag replaces the half-typed word`() {
    val vm = NewSessionViewModel(location, radio)
    vm.editTagDraft("traf")

    vm.addTag("traffic")

    assertEquals(listOf("traffic"), vm.state.value.form.tags)
    assertEquals("", vm.state.value.form.tagDraft)
  }

  @Test
  fun `removing a chip drops that tag`() {
    val vm = NewSessionViewModel(location, radio)
    vm.editTagDraft("school traffic ")

    vm.removeTag("school")

    assertEquals(listOf("traffic"), vm.state.value.form.tags)
  }

  @Test
  fun `matching tags start with the typed word ignore case and skip ones already in`() {
    val state = NewSessionState(
      form = NewSessionForm(committedTags = listOf("school"), tagDraft = "sc"),
      recentTags = listOf("school", "Scooter", "traffic", "sc"),
    )

    assertEquals(listOf("Scooter"), state.matchingTags)
  }

  /** Legacy ChooseLocationViewMvcImpl: the map opens where the phone is. */
  @Test
  fun `choosing outdoor drops the pin where the phone is`() {
    location.fix = rooftop
    val vm = fixedAtDetails()

    vm.setIndoor(false)

    assertEquals(Placement.Outdoor(rooftop), vm.state.value.form.placement)
  }

  /** …or on New York without a fix. */
  @Test
  fun `without a fix the pin starts in new york`() {
    val vm = fixedAtDetails()

    vm.setIndoor(false)

    assertEquals(Placement.Outdoor(GeoLocation(40.7128, -74.0060)), vm.state.value.form.placement)
  }

  @Test
  fun `a pin moved on the map survives switching back and forth`() {
    location.fix = rooftop
    val vm = fixedAtDetails()
    vm.fillDetails()
    vm.setIndoor(false)
    vm.next()
    vm.placePin(park)

    vm.back()
    vm.setIndoor(true)
    vm.setIndoor(false)
    vm.next()
    assertEquals(Placement.Outdoor(park), vm.state.value.form.placement)

    vm.next()
    assertEquals(NewSessionStep.Confirm, vm.state.value.step)
  }

  private val miniV2 =
    DiscoveredAirBeam(DeviceId("id-mini"), "AirBeamMini-1234", AirBeamDevice.Mini.V2)

  /** Walks to the Details step of a fixed session on [device]. */
  private fun fixedDetailsOn(device: DiscoveredAirBeam) = NewSessionViewModel(location, radio).apply {
    select(RecordingMethod.AirBeamFixed)
    next()
    next()
    selectDevice(device)
    next()
    next()
    rename("Balcony")
  }

  @Test
  fun `a fixed session uploads over wifi by default`() {
    assertFalse(fixedDetailsOn(ab3).state.value.form.cellular)
  }

  @Test
  fun `only ab2 and ab3 offer cellular`() {
    assertTrue(fixedDetailsOn(ab3).state.value.form.offersCellular)
    assertFalse(fixedDetailsOn(miniV2).state.value.form.offersCellular)
  }

  @Test
  fun `cellular needs no wifi credentials to continue`() {
    val vm = fixedDetailsOn(ab3)
    assertFalse(vm.state.value.canContinue, "Wi-Fi without credentials must block Next")

    vm.setCellular(true)

    assertTrue(vm.state.value.canContinue)
  }

  @Test
  fun `a mini cannot be switched to cellular`() {
    val vm = fixedDetailsOn(miniV2)
    vm.setCellular(true)
    assertFalse(vm.state.value.form.cellular)
  }

  /** Back to the device step, picking a Mini: a leftover cellular choice would fail at Start. */
  @Test
  fun `switching to a mini falls back to wifi`() {
    val vm = fixedDetailsOn(ab3)
    vm.setCellular(true)

    vm.selectDevice(miniV2)

    assertFalse(vm.state.value.form.cellular)
  }

  /** Once the backend has the session, only how the AirBeam gets online may change. */
  @Test
  fun `locked to wifi only the wifi can change`() {
    val vm = fixedAtDetails()
    vm.fillDetails()
    vm.editTagDraft("home ")
    vm.lockToWifi()

    vm.rename("Other")
    vm.editTagDraft("x ")
    vm.removeTag("home")
    vm.setIndoor(false)
    vm.editWifiName("Office")
    vm.editWifiPassword("right")

    val form = vm.state.value.form
    assertEquals("Rooftop", form.name)
    assertEquals(listOf("home"), form.tags)
    assertEquals(Placement.Indoor, form.placement)
    assertEquals(WifiCredentials("Office", "right"), form.wifi)
  }

  /** The pin, device and method are what the backend got, so the steps that pick them are gone. */
  @Test
  fun `locked to wifi the wizard walks only details and confirm`() {
    val vm = fixedAtDetails()
    vm.fillDetails()
    vm.setIndoor(false)
    vm.next() // Location
    vm.next() // Confirm
    vm.lockToWifi()

    vm.back()
    assertEquals(NewSessionStep.Details, vm.state.value.step) // the pin step is skipped
    vm.next()
    assertEquals(NewSessionStep.Confirm, vm.state.value.step)
    assertEquals(NewSessionStep.Details, vm.state.value.form.steps(vm.state.value.bluetoothOff).first()) // so Back on Details leaves
  }

  private val rooftop = GeoLocation(latitude = 50.06, longitude = 19.94)

  private fun fixedAtDetails() = NewSessionViewModel(location, radio).apply {
    select(RecordingMethod.AirBeamFixed)
    next()
    next()
    selectDevice(ab3)
    next()
    next()
  }

  private fun NewSessionViewModel.fillDetails() {
    rename("Rooftop")
    editWifiName("HomeNet")
    editWifiPassword("secret")
  }

  @Test
  fun `starting with the phone microphone opens on its details step`() {
    val vm = NewSessionViewModel(location, radio)

    vm.startWith(RecordingMethod.PhoneMicrophone)

    assertEquals(NewSessionStep.Details, vm.state.value.step)
    assertEquals(RecordingMethod.PhoneMicrophone, vm.state.value.form.method)
  }

  @Test
  fun `starting with an AirBeam method opens on power on`() {
    val vm = NewSessionViewModel(location, radio)

    vm.startWith(RecordingMethod.AirBeamFixed)

    assertEquals(NewSessionStep.PowerOn, vm.state.value.step)
  }

  @Test
  fun `starting with an AirBeam method while Bluetooth is off opens on the Bluetooth step`() {
    radio.isOff.value = true
    val vm = NewSessionViewModel(location, radio)

    vm.startWith(RecordingMethod.AirBeamMobile)

    assertEquals(NewSessionStep.Bluetooth, vm.state.value.step)
  }

  /** The route calls it again when its screen is re-created: it must not skip a step the user is on. */
  @Test
  fun `starting with a method a second time changes nothing`() {
    val vm = NewSessionViewModel(location, radio)
    vm.startWith(RecordingMethod.PhoneMicrophone)
    vm.rename("Walk")
    vm.next()

    vm.startWith(RecordingMethod.AirBeamFixed)

    assertEquals(NewSessionStep.Confirm, vm.state.value.step)
    assertEquals(RecordingMethod.PhoneMicrophone, vm.state.value.form.method)
  }
}

private class FakeRadio : BluetoothRadio {
  override val isOff = MutableStateFlow(false)

  override fun requestEnable() = Unit
}

private class TrackingPhoneLocation : PhoneLocation {
  var tracking = false
    private set
  var fix: GeoLocation? = null

  override fun latest(): GeoLocation? = fix

  override suspend fun awaitFix() = awaitCancellation()

  override suspend fun track() {
    tracking = true
    try {
      awaitCancellation()
    } finally {
      tracking = false
    }
  }
}
