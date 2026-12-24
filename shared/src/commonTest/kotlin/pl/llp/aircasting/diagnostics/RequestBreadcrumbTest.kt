package pl.llp.aircasting.diagnostics

import io.sentry.kotlin.multiplatform.protocol.Breadcrumb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RequestBreadcrumbTest {

  @Test
  fun `a request Sentry recorded by itself is dropped`() {
    val request = Breadcrumb.http("https://aircasting.org/api/sessions/export_by_uuid.json", "GET", 200)
    request.setData("http.query", "email=someone@example.com")

    assertNull(withoutRequests(request))
  }

  @Test
  fun `our own log lines and screen changes are kept`() {
    val logLine = Breadcrumb(message = "W/Upload: upload failed (IOException)")
    val screen = Breadcrumb.navigation(from = "Explore", to = "Active")

    assertEquals(logLine, withoutRequests(logLine))
    assertEquals(screen, withoutRequests(screen))
  }
}
