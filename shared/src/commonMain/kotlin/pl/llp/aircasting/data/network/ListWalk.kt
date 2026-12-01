package pl.llp.aircasting.data.network

import co.touchlab.kermit.Logger
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/** False when signed out (nothing is asked) or [block] failed (logged); otherwise [block]'s answer. */
internal suspend fun AuthSession.attempt(log: Logger, what: String, block: suspend (token: String) -> Boolean): Boolean {
  val token = state.value.tokenOrNull ?: return false
  return try {
    block(token)
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    log.w(e) { "$what failed" }
    false
  }
}

/**
 * Walks an authoritative v3 list (`GET /{mobile,fixed}_sessions`, docs/SYNC.md §3) from page 1 to page 1's
 * `total_pages`, handing each page to [store] as it arrives, so the screens fill while later pages load.
 *
 * Returns the uuids seen when the walk provably saw every session: all pages answered (a failure throws)
 * and at least page 1's `meta.total` distinct uuids. Otherwise null, and the caller must delete nothing:
 * a session uploaded mid-walk pushes the last one past `total_pages`, so fewer than `total` were seen.
 */
internal suspend fun <T> walkList(
  fetchPage: suspend (page: Int) -> Pair<PaginationMetaDto, List<T>>,
  uuidOf: (T) -> String,
  store: suspend (List<T>) -> Unit,
): Set<String>? {
  val seen = mutableSetOf<String>()
  val (first, firstItems) = fetchPage(1)
  store(firstItems)
  firstItems.mapTo(seen, uuidOf)
  for (page in 2..first.totalPages) {
    val (_, items) = fetchPage(page)
    store(items)
    items.mapTo(seen, uuidOf)
  }
  return seen.takeIf { it.size >= first.total }
}

/**
 * The [unseen] uuids the server confirms gone: [fetch] (the session's own GET) answers `404`. Offset paging
 * skips a session when another is deleted mid-walk (the rest shift up by one), so not being seen alone
 * proves nothing. Any other failure throws: nothing gets deleted on a guess.
 */
internal suspend fun confirmedGone(unseen: Collection<String>, fetch: suspend (uuid: String) -> Unit): List<String> =
  unseen.filter { uuid ->
    try {
      fetch(uuid)
      false
    } catch (e: ClientRequestException) {
      if (e.response.status == HttpStatusCode.NotFound) true else throw e
    }
  }

/**
 * `[start, end]` read through a measurements endpoint (both bounds inclusive, at most 12 h per request):
 * one [fetch] per 12 h window, newest first, all in parallel, answers concatenated.
 */
internal suspend fun <T> fetchIn12hWindows(
  start: Instant, end: Instant, fetch: suspend (start: Instant, end: Instant) -> List<T>,
): List<T> = coroutineScope {
  generateSequence(end) { it - MEASUREMENTS_WINDOW - 1.milliseconds }
    .takeWhile { it >= start }
    .map { windowEnd -> async { fetch(maxOf(start, windowEnd - MEASUREMENTS_WINDOW), windowEnd) } }
    .toList()
    .awaitAll()
    .flatten()
}

private val MEASUREMENTS_WINDOW = 12.hours
