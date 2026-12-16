package pl.llp.aircasting.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import kotlin.time.Clock
import org.koin.compose.koinInject
import pl.llp.aircasting.domain.DataSource
import pl.llp.aircasting.domain.MeasurementLevel
import pl.llp.aircasting.domain.SensorThreshold
import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.domain.StationStream
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.i18n.Strings
import pl.llp.aircasting.map.FullScreenButton
import pl.llp.aircasting.settings.SettingsScaffold
import pl.llp.aircasting.ui.ageLabel
import pl.llp.aircasting.ui.chart.WindowStats
import pl.llp.aircasting.ui.components.DotSeparatedRow
import pl.llp.aircasting.ui.components.ErrorState
import pl.llp.aircasting.ui.components.LevelBadge
import pl.llp.aircasting.ui.components.LevelDot
import pl.llp.aircasting.ui.components.LoadingSpinner
import pl.llp.aircasting.ui.components.StreamChip
import pl.llp.aircasting.ui.components.TintedTag
import pl.llp.aircasting.ui.components.aircastingSegmentedButtonColors
import pl.llp.aircasting.ui.deviceDisplayName
import pl.llp.aircasting.ui.format.LocalDateFormatter
import pl.llp.aircasting.ui.format.forDates
import pl.llp.aircasting.ui.streamChipLabel

/** Figma "Single station view" (693:1565), header + stats; graph/map/slider come later. */
@Composable
fun StationDetailsScreen(
  state: StationDetailsState,
  onBack: () -> Unit,
  onRetry: () -> Unit,
  onSelectStream: (streamId: Long) -> Unit,
  onThresholdChange: (SensorThreshold) -> Unit,
  /** [onVisibleStats]: own sessions' graphs report what's on screen there for the AVG. · MIN. · MAX. stats. */
  graph: @Composable (
    details: StationDetails, stream: StationStream, threshold: SensorThreshold?,
    onVisibleStats: (WindowStats?) -> Unit, modifier: Modifier,
  ) -> Unit,
  /**
   * [fullScreen]: a fixed station's map pans and zooms only there; a mobile track's does both.
   * [onVisibleStats]: an own mobile session's track reports the readings in view, as the graph does.
   */
  map: @Composable (
    details: StationDetails, stream: StationStream, threshold: SensorThreshold?, fullScreen: Boolean,
    onVisibleStats: (WindowStats?) -> Unit, modifier: Modifier,
  ) -> Unit,
  /** App-bar icons, e.g. add note on an own active session. */
  actions: @Composable RowScope.() -> Unit = {},
  /** The Notes tab; null (Explore, fixed sessions) = no such tab. */
  notes: (@Composable (details: StationDetails, stream: StationStream, threshold: SensorThreshold?, modifier: Modifier) -> Unit)? = null,
) {
  val strings = LocalStrings.current
  var tab by rememberSaveable { mutableStateOf(DetailsTab.Graph) }
  var fullScreen by rememberSaveable { mutableStateOf(false) }
  val content = state as? StationDetailsState.Content
  val stream = content?.selected
  if (fullScreen && content != null && stream != null) {
    FullScreenMap(content, stream, map, onExit = { fullScreen = false }, onThresholdChange)
    return
  }
  // Explore's app-bar actions (export, share, favourite) stay hidden until they work; the alert bell is the route's.
  SettingsScaffold(title = "", onBack = onBack, actions = actions) { padding ->
    Box(
      Modifier.fillMaxSize()
        .padding(padding)
    ) {
      when (state) {
        StationDetailsState.Loading -> LoadingSpinner(Modifier.align(Alignment.Center))
        StationDetailsState.Error -> ErrorState(onRetry, Modifier.align(Alignment.Center))
        // Fits the screen: the graph/map takes what's left. Below MinContentHeight (small phone,
        // landscape) the column stops shrinking and scrolls instead, so the graph stays usable.
        // A fixed height is what lets weight() work inside verticalScroll.
        is StationDetailsState.Content -> BoxWithConstraints {
          // Figma order: Graph | Notes | Map. A tab that went away (no map) falls back to the graph.
          val tabs = listOfNotNull(
            DetailsTab.Graph,
            DetailsTab.Notes.takeIf { notes != null },
            DetailsTab.Map.takeIf { state.details.hasMap },
          )
          val shown = tab.takeIf { it in tabs } ?: DetailsTab.Graph
          // A mobile track pans inline: the column's scroll would steal its vertical drags (Android).
          val mapTakesDrags = shown == DetailsTab.Map && state.details.type == SessionType.MOBILE
          Column(
            Modifier.verticalScroll(rememberScrollState(), enabled = !mapTakesDrags)
              .height(max(maxHeight, MinContentHeight))
              .padding(horizontal = ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            val details = state.details
            val selected = state.selected
            // What the graph or the track map has in view, per stream (a new chip opens a fresh
            // chart and map). Whichever tab is shown reports it; the Notes tab (and a fixed station's
            // one-dot map) keep the last seen.
            var window by remember(state.selectedStreamId) { mutableStateOf<WindowStats?>(null) }
            Row(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              TintedTag(details.tag(strings))
              // First stat's level (NOW, or AVG. once finished); hidden without a local threshold.
              selected?.let { state.levelOf(details.stats(it, strings, window).first().value) }
                ?.let { LevelBadge(it) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                details.title,
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              // Own sessions: their time range in the design's "Location name" slot (1138:28732).
              // Explore stations' location name needs reverse geocoding — later slice.
              details.timeRange(LocalDateFormatter.current)?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge.forDates(), color = MaterialTheme.colorScheme.onSurface)
              }
              val clock = koinInject<Clock>()
              // One reading per loaded state, like NearbyStations: the label doesn't tick while open.
              val now = remember(state) { clock.now() }
              DotSeparatedRow(
                listOfNotNull(
                  if (details.isIndoor) strings.placementIndoor else strings.stationOutdoor,
                  details.deviceModel?.let(::deviceDisplayName) ?: details.provider,
                  // A finished session's range already says when; "4 d ago" would only repeat it.
                  selected?.measuredAt?.takeIf { details.endTime == null }?.let { ageLabel(it, now, strings) },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
            Row(
              Modifier.horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              details.streams.forEach { stream ->
                StreamChip(
                  streamChipLabel(stream.sensorName),
                  selected = stream.id == state.selectedStreamId,
                  onClick = { onSelectStream(stream.id) },
                )
              }
            }
            selected?.let { stream ->
              Row(Modifier.fillMaxWidth()) {
                details.stats(stream, strings, window).forEach {
                  Stat(
                    it.label, it.value, stream.unitSymbol, state.levelOf(it.value),
                    hasLevels = state.threshold != null,
                    Modifier.weight(1f),
                  )
                }
              }
              // Picker hugs the graph/map it switches: 8 dp, not the column's 16.
              Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tabs.size > 1) {
                  SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    tabs.forEachIndexed { index, each ->
                      SegmentedButton(
                        selected = shown == each,
                        onClick = { tab = each },
                        shape = SegmentedButtonDefaults.itemShape(index, count = tabs.size),
                      colors = aircastingSegmentedButtonColors(),
                      ) { Text(each.label(strings)) }
                    }
                  }
                }
                if (shown == DetailsTab.Notes && notes != null) {
                  notes(details, stream, state.threshold, Modifier.weight(1f))
                } else if (shown == DetailsTab.Map) {
                  // Figma 599:12567: edge to edge (412 × 408 there; here it takes the free height).
                  Box(
                    Modifier.weight(1f)
                      .bleed(ScreenPadding)
                  ) {
                    map(details, stream, state.threshold, false, { window = it }, Modifier.fillMaxSize())
                    FullScreenButton(
                      false,
                      onClick = { fullScreen = true },
                      Modifier.align(Alignment.TopEnd)
                        .padding(4.dp)
                    )
                  }
                } else {
                  // Figma draws the graph edge to edge, through the screen padding.
                  graph(
                    details,
                    stream,
                    state.threshold,
                    { window = it },
                    Modifier.weight(1f)
                      .bleed(ScreenPadding)
                  )
                }
              }
              // Figma's Notes tab (1245:15635) drops the slider: it colours nothing there but the dots.
              if (shown != DetailsTab.Notes) ThresholdControls(state, stream, onThresholdChange)
            }
          }
        }
      }
    }
  }
}

private val ScreenPadding = 24.dp

private enum class DetailsTab { Graph, Notes, Map }

private fun DetailsTab.label(strings: Strings) = when (this) {
  DetailsTab.Graph -> strings.detailsGraph
  DetailsTab.Notes -> strings.notesTitle
  DetailsTab.Map -> strings.detailsMap
}

/** Below this the details column scrolls rather than squeezing the graph/map further. */
private val MinContentHeight = 640.dp

/** Widens the child by [padding] on each side, undoing the parent's horizontal padding. */
private fun Modifier.bleed(padding: Dp): Modifier = layout { measurable, constraints ->
  val extra = padding.roundToPx() * 2
  val width = constraints.maxWidth + extra
  val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
  layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

internal fun StationDetails.tag(strings: Strings): String = when (source) {
  DataSource.Government -> strings.govMonitor
  DataSource.PhoneMic -> strings.activeTagPhoneMic
  DataSource.AirBeam -> when (type) {
    SessionType.FIXED -> strings.exploreSourceAirBeam.uppercase() // "AIRBEAM FIXED"
    SessionType.MOBILE -> strings.activeTagAirBeamMobile
  }
}

/**
 * [value] null (no reading) → a dash. The caller sets the width (equal columns), so no value, however
 * many digits, can move the other stats. [hasLevels] keeps the dot's slot when [level] is null, so the
 * number doesn't shift either.
 */
@Composable
private fun Stat(
  label: String, value: Int?, unit: String, level: MeasurementLevel?, hasLevels: Boolean, modifier: Modifier = Modifier,
) {
  val unitStyle = MaterialTheme.typography.labelMedium
  Column(modifier) {
    Text(
      label,
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      if (hasLevels) Box(Modifier.size(10.dp)) { level?.let { LevelDot(it) } }
      Row(horizontalArrangement = Arrangement.spacedBy(ValueUnitGap)) {
        Text(
          value?.toString() ?: "–",
          Modifier.alignByBaseline(),
          style = MaterialTheme.typography.headlineSmallEmphasized,
          color = MaterialTheme.colorScheme.onBackground,
          maxLines = 1,
          softWrap = false,
        )
        // Three digits and "µg/m³" don't fit a quarter of a phone: the unit shrinks instead of wrapping.
        Text(
          unit,
          Modifier.alignByBaseline(),
          style = unitStyle,
          color = MaterialTheme.colorScheme.outline,
          autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = unitStyle.fontSize),
          maxLines = 1,
          softWrap = false,
        )
      }
    }
  }
}

private val ValueUnitGap = 6.dp

/** Outdoor fixed stations need a position; mobile sessions draw their own track. */
private val StationDetails.hasMap: Boolean
  get() = !isIndoor && (type == SessionType.MOBILE || location != null)

/** Slider + Thresholds sheet. Shared by the details column and the full-screen map. */
@Composable
private fun ThresholdControls(
  state: StationDetailsState.Content, stream: StationStream, onChange: (SensorThreshold) -> Unit,
  modifier: Modifier = Modifier,
) {
  // No threshold for this sensor → nothing to edit (and the chart/map are uncoloured).
  val threshold = state.threshold ?: return
  // Screen-local UI state; saveable, so rotation keeps the sheet open.
  var editing by rememberSaveable { mutableStateOf(false) }
  ThresholdSlider(
    threshold,
    stream.unitSymbol,
    onChange = onChange,
    onEdit = { editing = true },
    modifier = modifier
  )
  if (editing) ThresholdsSheet(
    threshold,
    default = state.defaultThreshold,
    onDismiss = { editing = false },
    onSave = onChange
  )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FullScreenMap(
  state: StationDetailsState.Content,
  stream: StationStream,
  map: @Composable (StationDetails, StationStream, SensorThreshold?, Boolean, (WindowStats?) -> Unit, Modifier) -> Unit,
  onExit: () -> Unit,
  onThresholdChange: (SensorThreshold) -> Unit,
) {
  BackHandler(onBack = onExit)
  Column(
    Modifier.fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .systemBarsPadding()
  ) {
    Box(
      Modifier.weight(1f)
        .fillMaxWidth()
    ) {
      // No header stats on the full-screen map: nothing to report to.
      map(state.details, stream, state.threshold, true, {}, Modifier.fillMaxSize())
      FullScreenButton(
        true,
        onClick = onExit,
        Modifier.align(Alignment.TopEnd)
          .padding(4.dp)
      )
    }
    ThresholdControls(
      state,
      stream,
      onThresholdChange,
      Modifier.padding(horizontal = ScreenPadding, vertical = 16.dp)
    )
  }
}