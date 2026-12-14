package pl.llp.aircasting.alerts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.llp.aircasting.domain.DataSource

/** A stream the sheet offers an alert on. [unit]: the threshold is typed in the stream's own unit. */
data class AlertStream(val sensorName: String, val unit: String)

/** One direction's field. [threshold] is the field's text, so a half-typed number survives; blank = no alert. */
data class AlertBound(val threshold: String = "", val frequency: AlertFrequency = AlertFrequency.Hourly) {
  /** Null while blank or not a number. Accepts a comma: the keypad of many locales has no dot. */
  val setting: AlertSetting? get() = threshold.replace(',', '.').toDoubleOrNull()?.let { AlertSetting(it, frequency) }
  val blank: Boolean get() = threshold.isBlank()
  val invalid: Boolean get() = !blank && setting == null
}

/** One stream's card: a switch, and when on a [below] and an [above] value, each optional. */
data class AlertRow(
  val sensorName: String,
  val unit: String,
  val on: Boolean = false,
  val below: AlertBound = AlertBound(),
  val above: AlertBound = AlertBound(),
) {
  /** Both set and below isn't under above: the server refuses it (`too_large`). */
  val crossed: Boolean get() {
    val low = below.setting ?: return false
    val high = above.setting ?: return false
    return low.threshold >= high.threshold
  }

  /** On needs at least one value, every typed value a number, and below under above. */
  val invalid: Boolean get() = on && (below.invalid || above.invalid || (below.blank && above.blank) || crossed)

  /** What this row asks the server for; null = no alerts on the stream. */
  val alerts: StreamAlerts? get() =
    if (on && !invalid) StreamAlerts(sensorName, above = above.setting, below = below.setting) else null

  fun bound(direction: AlertDirection) = if (direction == AlertDirection.Below) below else above

  fun withBound(direction: AlertDirection, change: (AlertBound) -> AlertBound) =
    if (direction == AlertDirection.Below) copy(below = change(below)) else copy(above = change(above))
}

enum class AlertsError { LoadFailed, SaveFailed }

/**
 * The open form for station [uuid]; [source] picks the server's endpoint. [current]: what the server has, so an
 * unchanged save sends nothing.
 */
data class AlertsForm(
  val uuid: String,
  val source: DataSource,
  val rows: List<AlertRow>,
  val current: List<StreamAlerts> = emptyList(),
  val loading: Boolean = true,
  val saving: Boolean = false,
  val error: AlertsError? = null,
) {
  /** Not before the server's alerts are known: a save replaces the whole set and would wipe them. */
  val canSave: Boolean get() = !loading && !saving && error != AlertsError.LoadFailed && rows.none { it.invalid }

  /**
   * The full set to PUT. The server deletes whatever is left out, so alerts on streams this screen doesn't
   * show (a stream missing from the details) are sent back as they are.
   */
  val wanted: List<StreamAlerts> get() {
    val shown = rows.map { it.sensorName }.toSet()
    return current.filter { it.sensorName !in shown } + rows.mapNotNull { it.alerts }
  }
}

/**
 * "Set notification thresholds": per stream, email me when it goes above or drops below a value (legacy
 * `CreateThresholdAlertBottomSheetViewModel`, which had above only). The server checks and emails; this
 * only edits the alerts.
 */
class ThresholdAlertsViewModel(private val alerts: ThresholdAlerts) : ViewModel() {
  private val _form = MutableStateFlow<AlertsForm?>(null)

  /** Null = closed. */
  val form: StateFlow<AlertsForm?> = _form.asStateFlow()

  /** No-op while [uuid] is already open: the screen calls it again after a rotation, edits must survive. */
  fun open(uuid: String, source: DataSource, streams: List<AlertStream>) {
    if (_form.value?.uuid == uuid) return
    _form.value = AlertsForm(uuid, source, streams.map { AlertRow(it.sensorName, it.unit) })
    load(uuid, source)
  }

  fun close() {
    _form.value = null
  }

  /** After LoadFailed. */
  fun retry() {
    val form = _form.value ?: return
    _form.update { it?.copy(loading = true, error = null) }
    load(form.uuid, form.source)
  }

  fun toggle(sensorName: String, on: Boolean) = edit(sensorName) { it.copy(on = on) }

  fun editThreshold(sensorName: String, direction: AlertDirection, text: String) =
    edit(sensorName) { row -> row.withBound(direction) { it.copy(threshold = text) } }

  fun setFrequency(sensorName: String, direction: AlertDirection, frequency: AlertFrequency) =
    edit(sensorName) { row -> row.withBound(direction) { it.copy(frequency = frequency) } }

  fun save() {
    val form = _form.value?.takeIf { it.canSave } ?: return
    val wanted = form.wanted
    // Order-insensitive: the server sorts by sensor name, the form keeps the details' order.
    if (wanted.toSet() == form.current.toSet()) return close()
    _form.update { it?.copy(saving = true, error = null) }
    viewModelScope.launch {
      // One all-or-nothing request: on failure nothing changed, so the edits stay for another try.
      if (alerts.replace(form.uuid, form.source, wanted) != null) {
        _form.update { current -> if (current?.uuid == form.uuid) null else current }
      } else {
        updateIfStill(form.uuid) { it.copy(saving = false, error = AlertsError.SaveFailed) }
      }
    }
  }

  private fun load(uuid: String, source: DataSource) {
    viewModelScope.launch {
      val loaded = alerts.forStation(uuid, source)
      updateIfStill(uuid) { form ->
        loaded?.let(form::withServer) ?: form.copy(loading = false, error = AlertsError.LoadFailed)
      }
    }
  }

  private fun edit(sensorName: String, change: (AlertRow) -> AlertRow) = _form.update { form ->
    form?.copy(
      rows = form.rows.map { if (it.sensorName == sensorName) change(it) else it },
      error = form.error.takeIf { it == AlertsError.LoadFailed },
    )
  }

/** Only the sheet this request belongs to: it may have been closed, or reopened on another session. */
  private fun updateIfStill(uuid: String, change: (AlertsForm) -> AlertsForm) =
    _form.update { form -> form?.takeIf { it.uuid == uuid }?.let(change) ?: form }
}

/** Rows set from the server's [alerts]: a stream with one is on with its values, the rest off. */
private fun AlertsForm.withServer(alerts: List<StreamAlerts>) = copy(
  current = alerts,
  loading = false,
  error = null,
  rows = rows.map { row ->
    alerts.find { it.sensorName == row.sensorName }
      ?.let { row.copy(on = true, below = it.below.asBound(), above = it.above.asBound()) }
      ?: AlertRow(row.sensorName, row.unit)
  },
)

private fun AlertSetting?.asBound(): AlertBound = this?.let { AlertBound(it.threshold.asField(), it.frequency) } ?: AlertBound()

/** 35.0 → "35", 35.5 → "35.5". */
private fun Double.asField(): String = if (this % 1.0 == 0.0) toLong().toString() else toString()
