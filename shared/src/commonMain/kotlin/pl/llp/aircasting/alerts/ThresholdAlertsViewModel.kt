package pl.llp.aircasting.alerts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A stream the sheet offers an alert on. [unit]: the threshold is typed in the stream's own unit. */
data class AlertStream(val sensorName: String, val unit: String)

/** One stream's row. [threshold] is the field's text, so a half-typed number survives. */
data class AlertRow(
  val sensorName: String,
  val unit: String,
  val on: Boolean = false,
  val threshold: String = "",
  val frequency: AlertFrequency = AlertFrequency.Hourly,
) {
  /** Null while [on] has no number typed yet. Accepts a comma: the keypad of many locales has no dot. */
  val setting: AlertSetting? get() = threshold.replace(',', '.').toDoubleOrNull()?.let { AlertSetting(it, frequency) }
  val invalid: Boolean get() = on && setting == null
}

enum class AlertsError { LoadFailed, SaveFailed }

/** The open sheet for session [uuid]. [current]: what the server has, the base a save diffs against. */
data class AlertsForm(
  val uuid: String,
  val rows: List<AlertRow>,
  val current: List<ThresholdAlert> = emptyList(),
  val loading: Boolean = true,
  val saving: Boolean = false,
  val error: AlertsError? = null,
) {
  /** Not before the server's alerts are known: a save would recreate ones that already exist. */
  val canSave: Boolean get() = !loading && !saving && error != AlertsError.LoadFailed && rows.none { it.invalid }
}

/**
 * "Set notification": per stream, email me when it goes above a value (legacy
 * `CreateThresholdAlertBottomSheetViewModel`). The server checks and emails; this only edits the alerts.
 */
class ThresholdAlertsViewModel(private val alerts: ThresholdAlerts) : ViewModel() {
  private val _form = MutableStateFlow<AlertsForm?>(null)

  /** Null = closed. */
  val form: StateFlow<AlertsForm?> = _form.asStateFlow()

  /** No-op while [uuid] is already open: the screen calls it again after a rotation, edits must survive. */
  fun open(uuid: String, streams: List<AlertStream>) {
    if (_form.value?.uuid == uuid) return
    _form.value = AlertsForm(uuid, streams.map { AlertRow(it.sensorName, it.unit) })
    load(uuid)
  }

  fun close() {
    _form.value = null
  }

  /** After LoadFailed. */
  fun retry() {
    val uuid = _form.value?.uuid ?: return
    _form.update { it?.copy(loading = true, error = null) }
    load(uuid)
  }

  fun toggle(sensorName: String, on: Boolean) = edit(sensorName) { it.copy(on = on) }

  fun editThreshold(sensorName: String, text: String) = edit(sensorName) { it.copy(threshold = text) }

  fun setFrequency(sensorName: String, frequency: AlertFrequency) = edit(sensorName) { it.copy(frequency = frequency) }

  fun save() {
    val form = _form.value?.takeIf { it.canSave } ?: return
    val changes = alertChanges(form.current, form.rows.associate { it.sensorName to if (it.on) it.setting else null })
    if (changes.isEmpty()) return close()
    _form.update { it?.copy(saving = true, error = null) }
    viewModelScope.launch {
      if (alerts.apply(form.uuid, changes)) {
        _form.update { current -> if (current?.uuid == form.uuid) null else current }
      } else {
        // Part may have gone through: show what the server has now, not the edits.
        val now = alerts.forSession(form.uuid)
        updateIfStill(form.uuid) {
          val loaded = now?.let(it::withServer) ?: it
          loaded.copy(saving = false, error = AlertsError.SaveFailed)
        }
      }
    }
  }

  private fun load(uuid: String) {
    viewModelScope.launch {
      val loaded = alerts.forSession(uuid)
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

/** Rows set from the server's [alerts]: a stream with one is on with its value, the rest off. */
private fun AlertsForm.withServer(alerts: List<ThresholdAlert>) = copy(
  current = alerts,
  loading = false,
  error = null,
  rows = rows.map { row ->
    alerts.find { it.sensorName == row.sensorName }
      ?.let { row.copy(on = true, threshold = it.threshold.asField(), frequency = it.frequency) }
      ?: AlertRow(row.sensorName, row.unit)
  },
)

/** 35.0 → "35", 35.5 → "35.5". */
private fun Double.asField(): String = if (this % 1.0 == 0.0) toLong().toString() else toString()
