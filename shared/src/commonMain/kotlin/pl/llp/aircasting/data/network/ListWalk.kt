package pl.llp.aircasting.data.network

import co.touchlab.kermit.Logger
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import pl.llp.aircasting.data.local.db.AppDatabase
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/**
 * The signed-in account a sync runs for: its [token], and [write], the only way the sync stores what the
 * server answered. A sign out (or another sign in) while a request is in flight would otherwise let the
 * answer land after `AccountDataWiper` emptied the DB, under the next account.
 */
internal class SignedIn(
  val token: String,
  private val auth: AuthSession,
  private val db: AppDatabase,
  private val ioDispatcher: CoroutineDispatcher,
) {
  /**
   * Runs [block] in a transaction, unless [token] is no longer the signed-in one: then nothing is written.
   * Checked inside the transaction: the wipe's own transaction runs either before (this sees the new
   * state) or after (it deletes what this wrote).
   */
  suspend fun write(block: AppDatabase.() -> Unit) = withContext(ioDispatcher) {
    db.transaction {
      if (auth.state.value.tokenOrNull == token) db.block() else log.i { "account changed: answer dropped" }
    }
  }

  private companion object {
    val log = Logger.withTag("SignedIn")
  }
}

/** False when signed out (nothing is asked) or [block] failed (logged); otherwise [block]'s answer. */
internal suspend fun AuthSession.attempt(
  db: AppDatabase,
  ioDispatcher: CoroutineDispatcher,
  log: Logger,
  what: String,
  block: suspend SignedIn.() -> Boolean,
): Boolean {
  val token = state.value.tokenOrNull ?: return false
  return try {
    SignedIn(token, this, db, ioDispatcher).block()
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
