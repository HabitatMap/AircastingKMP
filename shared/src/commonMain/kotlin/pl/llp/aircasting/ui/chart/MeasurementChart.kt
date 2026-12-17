package pl.llp.aircasting.ui.chart

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_note
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.CartesianMeasuringContext
import com.patrykandpatrick.vico.compose.cartesian.Scroll
import com.patrykandpatrick.vico.compose.cartesian.VicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration
import com.patrykandpatrick.vico.compose.cartesian.decoration.HorizontalBox
import com.patrykandpatrick.vico.compose.cartesian.layer.CartesianLayerDimensions
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.DashedShape
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.component.LineComponent
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import kotlinx.coroutines.Dispatchers
import org.jetbrains.compose.resources.painterResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext
import pl.llp.aircasting.domain.MeasurementLevel
import pl.llp.aircasting.domain.SensorThreshold
import pl.llp.aircasting.ui.format.DateFormatter
import pl.llp.aircasting.ui.format.LocalDateFormatter
import pl.llp.aircasting.ui.theme.AqColors
import pl.llp.aircasting.ui.theme.LocalAqColors
import kotlin.math.roundToInt

/** Seconds visible at first by default: the design frame spans ~8 h (19:00–03:00). */
internal const val INITIAL_VISIBLE_SECONDS = 8 * 3_600.0

/** Fixed stations, Explore's and our own, open on the whole 24 h they keep: no zooming out to see the day. */
internal const val FIXED_INITIAL_VISIBLE_SECONDS = 24 * 3_600.0

/** Fully zoomed out: how far sideways the tooltip scrubs before the chart's drag owns the gesture. Zoomed in the chart uses the system slop (8 dp). */
private val PanSlop = 48.dp
/** The system configuration with the chart's own touch slop. */
private class ChartViewConfiguration(system: ViewConfiguration, override val touchSlop: Float) :
  ViewConfiguration by system
/**
 * A measurement line over threshold-coloured bands, opened at the newest point, pannable and
 * x-zoomable over all of [points]. Only the visible window, decimated, reaches Vico (ChartWindow.kt).
 *
 * @param points sorted by x (epoch seconds, local-as-UTC); not empty.
 * @param threshold null = no bands, as the uncoloured header.
 * @param minVisibleSeconds the furthest pinch zoom-in, in seconds visible.
 * @param initialVisibleSeconds how much the chart opens on, ending at the newest point; a shorter series fills the width.
 * @param notes note markers, in the same x/y as [points] (Figma "Timeline note indicator").
 * @param onVisibleStats the avg/min/max of the readings on screen, each time they change (windowStats).
 * @param showSeconds seconds in the axis and tooltip times: only for sessions read every second (mobile, mic).
 */
@Composable
fun MeasurementChart(
  points: List<ChartPoint>,
  threshold: SensorThreshold?,
  unit: String,
  modifier: Modifier = Modifier,
  minVisibleSeconds: Double = MIN_VISIBLE_SECONDS,
  initialVisibleSeconds: Double = INITIAL_VISIBLE_SECONDS,
  notes: List<ChartPoint> = emptyList(),
  onVisibleStats: ((WindowStats?) -> Unit)? = null,
  showSeconds: Boolean = false,
) {
  val modelProducer = remember { CartesianChartModelProducer() }
  val visibleRange = remember { VisibleRangeProbe() }

  LaunchedEffect(points) {
    // Before the first frame there is no model, so nothing is drawn and the probe can't report:
    // seed with the range the chart opens on (scrolled to the end).
    visibleRange.value.value = (points.last().x - initialVisibleSeconds)..points.last().x
    var loaded: ClosedFloatingPointRange<Double>? = null
    // conflate: while one reload computes, keep only the newest range, so a fling never queues work.
    visibleRange.value.filterNotNull().conflate().collect { visible ->
      if (loaded?.let { needsReload(it, visible, minVisibleSeconds) } == false) return@collect
      val window = windowFor(visible)
      val draw = withContext(Dispatchers.Default) { pointsToDraw(points, window) }
      modelProducer.runTransaction { lineModel { series(draw.map { it.x }, draw.map { it.y }) } }
      loaded = window
    }
  }

  // The probe reports every frame of a pan; the rounded stats change far less often, so only
  // changes reach the caller. Computed off the main thread: a zoomed-out view can span 10⁴+ points.
  val reportStats by rememberUpdatedState(onVisibleStats)
  if (onVisibleStats != null) LaunchedEffect(points) {
    visibleRange.value.filterNotNull()
      .map { windowStats(points, it) }
      .distinctUntilChanged()
      .flowOn(Dispatchers.Default)
      .collect { reportStats?.invoke(it) }
  }

  val aq = LocalAqColors.current
  val colors = MaterialTheme.colorScheme
  val typography = MaterialTheme.typography
  val y = remember(points, threshold) { yRange(points, threshold) }
  val midnightLine = remember {
    LineComponent(
      fill = Fill(MidnightLineColor),
      thickness = 1.dp,
      shape = DashedShape(dashLength = 8.dp, gapLength = 4.dp),
    )
  }
  val noteIcon = painterResource(Res.drawable.ic_note)
  val decorations = remember(threshold, points, midnightLine, aq, notes, noteIcon, colors) {
    threshold?.let { bands(it, aq) }.orEmpty() +
      MidnightLines(midnightsBetween(points.first().x, points.last().x), midnightLine) +
      NoteMarkers(notes, noteIcon, colors.surfaceContainerLowest, colors.onSurface, colors.onSurfaceVariant) +
      visibleRange
  }
  val firstX = points.first().x
  val dates = LocalDateFormatter.current
  val timeLabels = remember(dates, showSeconds) { TimeAxisLabels(dates, showSeconds) }
  val labelColor = colors.onSurfaceVariant
  val system = LocalViewConfiguration.current
  val panSlop = with(LocalDensity.current) { PanSlop.toPx() }
  val scrollState = rememberVicoScrollState(initialScroll = Scroll.Absolute.End)
  val canPan by remember(scrollState) { derivedStateOf { scrollState.maxValue >= 1f } }
  // Zoomed in, a drag pans from the system slop like any scrolling view; fully zoomed out the
  // large slop leaves room to scrub (see ScrubUntilPanController).
  val chartConfiguration = remember(system, panSlop, canPan) {
    ChartViewConfiguration(system, if (canPan) system.touchSlop else panSlop)
  }
  FollowNewestPoint(scrollState)
  val markerController = remember(panSlop, system.touchSlop, scrollState) {
    ScrubUntilPanController(panSlop, system.touchSlop, canPan = { scrollState.maxValue >= 1f })
  }
  val zoomState = rememberVicoZoomState(
    initialZoom = remember { Zoom.max(Zoom.x(initialVisibleSeconds), Zoom.Content) },
    minZoom = Zoom.Content,
    // A series shorter than minVisibleSeconds already fits at Content; Zoom.x alone would then sit
    // below minZoom, which Vico rejects (IllegalArgumentException). max() keeps maxZoom ≥ minZoom.
    maxZoom = remember { Zoom.max(Zoom.x(minVisibleSeconds), Zoom.Content) },
  )
  CompositionLocalProvider(LocalViewConfiguration provides chartConfiguration) {
    CartesianChartHost(
      chart = rememberCartesianChart(
        rememberLineCartesianLayer(
          lineProvider = LineCartesianLayer.LineProvider.series(
            LineCartesianLayer.rememberLine(
              fill = LineCartesianLayer.LineFill.single(
                // Figma: On Primary over the AQ bands (white in light, navy in dark).
                Fill(if (threshold != null) colors.onPrimary else colors.onSurface),
              ),
              stroke = LineCartesianLayer.LineStroke.Continuous(thickness = 4.dp),
              interpolator = LineCartesianLayer.Interpolator.Sharp,
            ),
          ),
          // x fixed to the whole series, though the model only holds a window: that keeps the full 24 h
          // scrollable. y fixed so it doesn't rescale as windows swap (see yRange).
          rangeProvider = remember(points, y) {
            CartesianLayerRangeProvider.fixed(
              minX = firstX,
              maxX = points.last().x,
              minY = y.start,
              maxY = y.endInclusive
            )
          },
        ),
        bottomAxis = HorizontalAxis.rememberBottom(
          line = null,
          tick = null,
          guideline = null,
          label = rememberAxisLabelComponent(style = MaterialTheme.typography.labelSmall.copy(color = labelColor)),
          valueFormatter = timeLabels,
          itemPlacer = timeLabels,
        ),
        marker = rememberDefaultCartesianMarker(
          label = rememberTextComponent(
            style = typography.labelSmall.copy(color = labelColor), // line 1 (time) and the unit
            lineCount = 2,
            padding = Insets(8.dp),
            background = remember(colors.background) {
              ShapeComponent(
                fill = Fill(colors.background),
                shape = RoundedCornerShape(8.dp),
                shadows = ElevationLight1
              )
            },
          ),
          valueFormatter = remember(unit, threshold, aq, typography, colors, dates, showSeconds) {
            MarkerFormatter(
              dates,
              showSeconds,
              unit,
              threshold,
              aq,
              valueStyle = typography.titleSmallEmphasized.toSpanStyle()
                .copy(color = colors.onBackground),
            )
          },
          labelPosition = DefaultCartesianMarker.LabelPosition.AroundPoint,
          indicator = remember(colors.primaryContainer) {
            { _: Color ->
              ShapeComponent(
                fill = Fill(colors.primaryContainer),
                shape = CircleShape
              )
            }
          },
          indicatorSize = 12.dp,
          guideline = rememberLineComponent(fill = Fill(colors.onPrimary), thickness = 1.dp),
        ),
        decorations = decorations,
        markerController = markerController,
        // One x unit = one second. The default x-step is the GCD of the loaded x deltas, which would
        // change from window to window (1-min data: 60) and make the zoom jump on every reload.
        getXStep = { _, _, _ -> 1.0 },
      ),
      modelProducer = modelProducer,
      modifier = modifier.pinchToZoom(zoomState),
      scrollState = scrollState,
      zoomState = zoomState,
      // Diff animations interpolate every point on each reload: a stall at these densities.
      animationSpec = null,
      animateIn = false,
    )
  }
}

/**
 * Keeps a live graph on its newest reading, as the legacy app does: when new points widen the
 * series while the view is at the end, scroll to the new end. Panned back into history, it stays put.
 *
 * Vico's own `AutoScrollCondition.OnModelGrowth` can't do this: our model holds only a window, so it
 * doesn't grow with the series. The fixed x-range does, which shows up as a larger `maxValue`.
 */
@Composable
private fun FollowNewestPoint(scrollState: VicoScrollState) {
  LaunchedEffect(scrollState) {
    var wasAtEnd = true
    var lastMax = 0f
    snapshotFlow { scrollState.value to scrollState.maxValue }.collect { (value, max) ->
      // Checked against the state before this change: once max grows, value no longer reads as "at end".
      if (max > lastMax && wasAtEnd) scrollState.scroll(Scroll.Absolute.End)
      else wasAtEnd = value >= max - 1f // 1 px: scroll values are Float pixels
      lastMax = max
    }
  }
}

/**
 * Reports the visible x-range on every frame. Vico has no listener for it (its `getVisibleXRange`
 * is internal), so this is that function's maths, done in a decoration where the values are public.
 * Draws nothing.
 */
private class VisibleRangeProbe : Decoration {
  val value = MutableStateFlow<ClosedFloatingPointRange<Double>?>(null)

  override fun drawOverLayers(context: CartesianDrawingContext) {
    with(context) {
      val xPerPixel = ranges.xStep / layerDimensions.xSpacing
      val start = ranges.minX + (layoutDirectionMultiplier * scroll - layerDimensions.startPadding) * xPerPixel
      value.value = start..(start + layerBounds.width * xPerPixel)
    }
  }
}

/** One background band per level, from the user's threshold. */
private fun bands(threshold: SensorThreshold, aq: AqColors): List<Decoration> = threshold.bands.map { (range, level) ->
  val y = range.first.toDouble()..range.last.toDouble()
  UnderLayers(HorizontalBox(y = { y }, box = ShapeComponent(fill = Fill(aq.forLevel(level))), labelComponent = null))
}

/** `HorizontalBox` only draws over the layers, hiding the line; this re-points it under them. */
private class UnderLayers(private val delegate: Decoration) : Decoration {
  override fun drawUnderLayers(context: CartesianDrawingContext) = delegate.drawOverLayers(context)
}

/**
 * Edge-first time labels (see [timeAxisLabels]): both the axis's item placer and its formatter,
 * because an edge label sits half a label in from the edge yet shows the edge's time, so the
 * formatter needs the placer's last layout to know what to print at that x.
 *
 * Reserves no layer padding (unlike Vico's aligned placer), so the line runs edge to edge.
 */
private class TimeAxisLabels(
  private val dates: DateFormatter,
  private val showSeconds: Boolean,
) : HorizontalAxis.ItemPlacer, CartesianValueFormatter {
  /** From the latest [getLabelValues], which Vico calls just before formatting what it returns. */
  private var shownTimes = emptyMap<Double, Double>()

  override fun getLabelValues(
    context: CartesianDrawingContext,
    visibleXRange: ClosedFloatingPointRange<Double>,
    fullXRange: ClosedFloatingPointRange<Double>,
    maxLabelWidth: Float,
  ): List<Double> {
    val labelWidth = maxLabelWidth / context.layerDimensions.xSpacing * context.ranges.xStep
    shownTimes = timeAxisLabels(visibleXRange, labelWidth)
    return shownTimes.keys.toList()
  }

  override fun format(context: CartesianMeasuringContext, value: Double, verticalAxisPosition: Axis.Position.Vertical?) =
    dates.chartTime(shownTimes[value] ?: value, showSeconds)

  /**
   * One label per hour of the day (`00:00:00`, `01:01:01` … `23:03:03`, or `12:00:00 AM` …
   * `11:03:03 PM`): every hour, both AM and PM, and every digit in the last places, so the widest
   * label whatever the font or clock.
   */
  private val measuredValues = List(24) { h -> h * 3_600.0 + (h % 10) * 61 }

  override fun getWidthMeasurementLabelValues(
    context: CartesianMeasuringContext,
    layerDimensions: CartesianLayerDimensions,
    fullXRange: ClosedFloatingPointRange<Double>,
  ) = measuredValues

  override fun getHeightMeasurementLabelValues(
    context: CartesianMeasuringContext,
    layerDimensions: CartesianLayerDimensions,
    fullXRange: ClosedFloatingPointRange<Double>,
    maxLabelWidth: Float,
  ) = measuredValues

  // No ticks, so no margin for them.
  override fun getStartLayerMargin(
    context: CartesianMeasuringContext,
    layerDimensions: CartesianLayerDimensions,
    tickThickness: Float,
    maxLabelWidth: Float,
  ) = 0f

  override fun getEndLayerMargin(
    context: CartesianMeasuringContext,
    layerDimensions: CartesianLayerDimensions,
    tickThickness: Float,
    maxLabelWidth: Float,
  ) = 0f
}

val ElevationLight1 = listOf(
  Shadow(radius = 3.dp, color = Color(0x26000000), offset = DpOffset(0.dp, 1.dp), spread = 1.dp),
  Shadow(radius = 2.dp, color = Color(0x4D000000), offset = DpOffset(0.dp, 1.dp)),
)

private class MarkerFormatter(
  private val dates: DateFormatter,
  private val showSeconds: Boolean,
  private val unit: String,
  private val threshold: SensorThreshold?,
  private val aq: AqColors,
  private val valueStyle: SpanStyle,
) : DefaultCartesianMarker.ValueFormatter {
  override fun format(context: CartesianDrawingContext, targets: List<CartesianMarker.Target>): CharSequence {
    val entry = (targets.first() as LineCartesianLayerMarkerTarget).points.first().entry
    return buildAnnotatedString {
      append(dates.chartTime(entry.x, showSeconds))
      append('\n')
      threshold?.let { withStyle(SpanStyle(color = aq.forLevel(it.levelFor(entry.y)))) { append("● ") } }
      withStyle(valueStyle) { append("${entry.y.roundToInt()}") }
      append(" $unit")
    }
  }
}

/** Dashed vertical line at each midnight, under the line (legacy GraphContainer.midnightPointLine). */
private class MidnightLines(private val xs: List<Double>, private val line: LineComponent) : Decoration {
  override fun drawUnderLayers(context: CartesianDrawingContext) {
    with(context) {
      // Same x → pixel mapping as LineCartesianLayer.getDrawX, so the line meets the data exactly.
      val drawingStart = (if (isLtr) layerBounds.left else layerBounds.right) +
        layoutDirectionMultiplier * layerDimensions.startPadding - scroll
      xs.forEach { x ->
        val px = drawingStart +
          layoutDirectionMultiplier * layerDimensions.xSpacing * ((x - ranges.minX) / ranges.xStep).toFloat()
        if (px in layerBounds.left..layerBounds.right) {
          line.drawVertical(this, px, layerBounds.top, layerBounds.bottom)
        }
      }
    }
  }
}

private val MidnightLineColor = Color(0xFF737578)

/** Figma "Timeline note indicator" (1147:351): a 24 dp disc with a 12 dp note icon, over the line. */
private class NoteMarkers(
  private val notes: List<ChartPoint>,
  private val icon: Painter,
  private val disc: Color,
  private val ink: Color,
  private val iconTint: Color,
) : Decoration {
  override fun drawOverLayers(context: CartesianDrawingContext) {
    if (notes.isEmpty()) return
    with(context) {
      // The line's own mappings (LineCartesianLayer.getDrawX/getDrawY), so a marker sits on its point.
      val drawingStart = (if (isLtr) layerBounds.left else layerBounds.right) +
        layoutDirectionMultiplier * layerDimensions.startPadding - scroll
      val yRange = ranges.getYRange(null)
      val radius = 12.dp.pixels
      val iconSize = 12.dp.pixels
      notes.forEach { note ->
        val x = drawingStart + layoutDirectionMultiplier * layerDimensions.xSpacing * ((note.x - ranges.minX) / ranges.xStep).toFloat()
        if (x !in layerBounds.left..layerBounds.right) return@forEach
        val y = layerBounds.bottom - ((note.y - yRange.minY) / yRange.length).toFloat() * layerBounds.height
        with(mutableDrawScope) {
          drawCircle(disc, radius, Offset(x, y))
          drawCircle(ink, radius, Offset(x, y), style = Stroke(1.dp.pixels))
          // MutableDrawScope's size is a plain var that Painter.draw's inset doesn't shrink, and a vector
          // painter fills `size`: without this the icon draws at whatever size was last set (the whole chart).
          // Vico's own ShapeComponent sets it the same way before drawing its shadow painters.
          size = Size(iconSize, iconSize)
          translate(x - iconSize / 2, y - iconSize / 2) {
            with(icon) { draw(size, colorFilter = ColorFilter.tint(iconTint)) }
          }
        }
      }
    }
  }
}
