package pl.llp.aircasting.alerts

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_check
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import pl.llp.aircasting.domain.MeasurementLevel
import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.domain.Thresholds
import pl.llp.aircasting.explore.tag
import pl.llp.aircasting.explore.timeRange
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.settings.SettingsScaffold
import pl.llp.aircasting.ui.components.DotSeparatedRow
import pl.llp.aircasting.ui.components.LoadingSpinner
import pl.llp.aircasting.ui.components.OutlinedActionButton
import pl.llp.aircasting.ui.components.TintedTag
import pl.llp.aircasting.ui.deviceDisplayName
import pl.llp.aircasting.ui.format.LocalDateFormatter
import pl.llp.aircasting.ui.format.forDates
import pl.llp.aircasting.ui.theme.LocalAqBadgeColors
import pl.llp.aircasting.ui.theme.LocalBrandColors

/**
 * Figma "Alert threshold" (2218:2643: 771:6877 all off, 795:6543 one on). Per stream: a switch, and when on
 * a NOTIFY BELOW and a NOTIFY ABOVE value, each with how often to email; either may be left blank. The
 * 24 h / 1 h chips are the email frequency, the only window the server has.
 *
 * [details] fills the station card and each stream's NOW badge; [thresholds] colours the badge.
 */
@Composable
fun ThresholdAlertsScreen(
  details: StationDetails?,
  thresholds: Thresholds?,
  form: AlertsForm?,
  onBack: () -> Unit,
  onToggle: (sensorName: String, on: Boolean) -> Unit,
  onThreshold: (sensorName: String, AlertDirection, text: String) -> Unit,
  onFrequency: (sensorName: String, AlertDirection, AlertFrequency) -> Unit,
  onSave: () -> Unit,
  onRetry: () -> Unit,
) {
  val strings = LocalStrings.current
  SettingsScaffold(title = strings.alertsTitle, onBack = onBack) { padding ->
    Column(Modifier.fillMaxSize().padding(padding)) {
      Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
      ) {
        details?.let { StationCard(it) }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
          Text(
            strings.alertsIntro,
            Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          when {
            form == null || form.loading -> LoadingSpinner(Modifier.align(Alignment.CenterHorizontally))
            form.error == AlertsError.LoadFailed -> Column(
              Modifier.fillMaxWidth(),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Text(strings.alertsLoadFailed, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
              TextButton(onClick = onRetry) { Text(strings.errorRetry) }
            }
            else -> {
              form.rows.forEach { row ->
                val stream = details?.streams?.find { it.sensorName == row.sensorName }
                val level = stream?.value?.let { thresholds?.forSensor(row.sensorName)?.levelFor(it.toDouble()) }
                AlertCard(
                  row,
                  now = stream?.value,
                  level = level,
                  enabled = !form.saving,
                  onToggle = { onToggle(row.sensorName, it) },
                  onThreshold = { direction, text -> onThreshold(row.sensorName, direction, text) },
                  onFrequency = { direction, frequency -> onFrequency(row.sensorName, direction, frequency) },
                )
              }
              if (form.error == AlertsError.SaveFailed) {
                Text(strings.alertsSaveFailed, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
              }
            }
          }
        }
      }
      // Footer: outside the scroll, so Save stays put however tall the cards get.
      OutlinedActionButton(
        strings.save,
        onClick = onSave,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        enabled = form?.canSave == true,
      )
    }
  }
}

/** Figma "Product card" (795:6467): which station these alerts are for. */
@Composable
private fun StationCard(details: StationDetails) {
  val strings = LocalStrings.current
  Column(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceContainerLowest)
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    TintedTag(details.tag(strings))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          details.title,
          style = MaterialTheme.typography.titleLargeEmphasized,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        // The design's "Location name" slot; own sessions put their time range there, as on details.
        details.timeRange(LocalDateFormatter.current)?.let {
          Text(it, style = MaterialTheme.typography.bodyLarge.forDates(), color = MaterialTheme.colorScheme.onSurface)
        }
      }
      DotSeparatedRow(
        listOfNotNull(
          if (details.isIndoor) strings.placementIndoor else strings.stationOutdoor,
          details.deviceModel?.let(::deviceDisplayName) ?: details.provider,
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
    }
  }
}

/** Figma "Notification card" (803:1072 and siblings). Off: title + switch only. */
@Composable
private fun AlertCard(
  row: AlertRow,
  now: Int?,
  level: MeasurementLevel?,
  enabled: Boolean,
  onToggle: (Boolean) -> Unit,
  onThreshold: (AlertDirection, String) -> Unit,
  onFrequency: (AlertDirection, AlertFrequency) -> Unit,
) {
  val strings = LocalStrings.current
  val label = alertStreamLabel(row.sensorName, strings)
  Column(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(MaterialTheme.colorScheme.surfaceContainerLowest)
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(24.dp),
  ) {
    Row(Modifier.height(32.dp), verticalAlignment = Alignment.CenterVertically) {
      Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLargeEmphasized, color = MaterialTheme.colorScheme.onSurface)
        if (row.on && now != null) NowBadge(strings.alertsNow(now.toString(), row.unit), level)
      }
      Switch(
        checked = row.on,
        onCheckedChange = onToggle,
        enabled = enabled,
        // Figma Switch (8:3086): dark handle on the cyan track, unlike the settings switches' white one.
        colors = SwitchDefaults.colors(
          checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
          checkedThumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
          checkedBorderColor = Color.Transparent,
          uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainer,
          uncheckedThumbColor = MaterialTheme.colorScheme.outlineVariant,
          uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.semantics { contentDescription = label },
      )
    }
    if (!row.on) return@Column
    // Below first, as in Figma.
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
      listOf(AlertDirection.Below to strings.alertsNotifyBelow, AlertDirection.Above to strings.alertsNotifyAbove)
        .forEach { (direction, title) ->
          BoundRow(
            row.bound(direction),
            title,
            row.unit,
            fieldLabel = "$label $title",
            isError = row.bound(direction).invalid || row.crossed,
            enabled = enabled,
            onThreshold = { onThreshold(direction, it) },
            onFrequency = { onFrequency(direction, it) },
          )
        }
      when {
        row.crossed -> Text(strings.alertsCrossed, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        row.alerts != null -> Text(
          strings.alertsSummary(
            label,
            below = row.below.threshold.trim().takeIf { row.below.setting != null },
            above = row.above.threshold.trim().takeIf { row.above.setting != null },
            unit = row.unit,
          ),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

/** One NOTIFY BELOW / ABOVE block: its title, the value in the stream's unit, and the 24 h | 1 h chips. */
@Composable
private fun BoundRow(
  bound: AlertBound,
  title: String,
  unit: String,
  fieldLabel: String,
  isError: Boolean,
  enabled: Boolean,
  onThreshold: (String) -> Unit,
  onFrequency: (AlertFrequency) -> Unit,
) {
  val strings = LocalStrings.current
  Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ValueField(bound.threshold, onThreshold, label = fieldLabel, isError = isError, enabled = enabled)
        Text(unit, style = MaterialTheme.typography.bodyLargeEmphasized, color = MaterialTheme.colorScheme.onSurface)
      }
      // 24 h first, as in Figma.
      Row(Modifier.weight(1f).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(AlertFrequency.Daily to strings.alertsDaily, AlertFrequency.Hourly to strings.alertsHourly).forEach { (frequency, text) ->
          FrequencyChip(text, selected = bound.frequency == frequency, enabled = enabled, onClick = { onFrequency(frequency) }, Modifier.weight(1f))
        }
      }
    }
  }
}

/** Figma "StatusBadge" with the stream's NOW value, tinted by its level; grey without a threshold. */
@Composable
private fun NowBadge(text: String, level: MeasurementLevel?) {
  val badge = LocalAqBadgeColors.current
  val container = level?.let(badge.container::forLevel) ?: MaterialTheme.colorScheme.surfaceContainer
  val content = level?.let(badge.content::forLevel) ?: MaterialTheme.colorScheme.onSurfaceVariant
  Box(Modifier.clip(RoundedCornerShape(100.dp)).background(container).padding(horizontal = 8.dp, vertical = 2.dp)) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = content)
  }
}

/** Figma "Text field" (859:5874): 77×56 outlined, value centred. Red border on a value the row can't save. */
@Composable
private fun ValueField(value: String, onValueChange: (String) -> Unit, label: String, isError: Boolean, enabled: Boolean) {
  val colors = MaterialTheme.colorScheme
  val focus = LocalFocusManager.current
  val shape = RoundedCornerShape(4.dp)
  BasicTextField(
    value = value,
    onValueChange = onValueChange,
    enabled = enabled,
    modifier = Modifier
      .size(width = 77.dp, height = 56.dp)
      .border(1.dp, if (isError) colors.error else colors.outline, shape)
      .semantics { contentDescription = label },
    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurfaceVariant, textAlign = TextAlign.Center),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    singleLine = true,
    cursorBrush = SolidColor(LocalBrandColors.current.accent),
    decorationBox = { inner ->
      Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { inner() }
    },
  )
}

/** Figma "Button" (859:5884 selected, 859:5889 not): 44 dp, 10 dp corners, a check when selected. */
@Composable
private fun FrequencyChip(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
  val colors = MaterialTheme.colorScheme
  val shape = RoundedCornerShape(10.dp)
  Row(
    modifier
      .height(44.dp)
      .clip(shape)
      .background(if (selected) LocalBrandColors.current.tint.copy(alpha = 0.08f) else colors.surfaceContainerLowest)
      .border(BorderStroke(1.5.dp, if (selected) colors.primary else colors.outlineVariant), shape)
      .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (selected) Icon(painterResource(Res.drawable.ic_check), contentDescription = null, Modifier.size(24.dp), tint = colors.onPrimaryContainer)
    Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) colors.onPrimaryContainer else colors.onSurface)
  }
}
