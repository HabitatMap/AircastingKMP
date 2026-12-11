package pl.llp.aircasting.battery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Legacy `BatteryLevelService`: redraw outside a band around the last shown level; alert once at 15 or less. */
class BatteryNoticePolicyTest {

  private val policy = BatteryNoticePolicy()

  @Test
  fun `the first level is always shown`() {
    assertEquals(BatteryNotice(percent = 80, isLow = false, alert = false), policy.next(80))
  }

  @Test
  fun `a level within 3 below or 2 above the shown one is not redrawn`() {
    policy.next(80)

    assertNull(policy.next(77))
    assertNull(policy.next(82))
  }

  @Test
  fun `a level outside the band is redrawn and becomes the new reference`() {
    policy.next(80)

    assertEquals(76, policy.next(76)?.percent)
    assertEquals(79, policy.next(79)?.percent)
    assertNull(policy.next(81))
  }

  @Test
  fun `15 percent is low and alerts`() {
    policy.next(30)

    assertEquals(BatteryNotice(percent = 15, isLow = true, alert = true), policy.next(15))
  }

  @Test
  fun `16 percent is not low`() {
    assertEquals(BatteryNotice(percent = 16, isLow = false, alert = false), policy.next(16))
  }

  @Test
  fun `a later low level stays low but does not alert again`() {
    policy.next(15)

    assertEquals(BatteryNotice(percent = 11, isLow = true, alert = false), policy.next(11))
  }

  @Test
  fun `charging to 20 or less does not rearm the alert`() {
    policy.next(15)
    policy.next(20)

    assertEquals(BatteryNotice(percent = 14, isLow = true, alert = false), policy.next(14))
  }

  @Test
  fun `charging above 20 rearms the alert`() {
    policy.next(15)
    policy.next(21)

    assertEquals(BatteryNotice(percent = 15, isLow = true, alert = true), policy.next(15))
  }
}
