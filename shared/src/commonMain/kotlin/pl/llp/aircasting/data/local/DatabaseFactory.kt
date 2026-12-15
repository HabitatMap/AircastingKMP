package pl.llp.aircasting.data.local

import app.cash.sqldelight.EnumColumnAdapter
import pl.llp.aircasting.data.local.db.AppDatabase
import pl.llp.aircasting.data.local.db.Fixed_upload_queue
import pl.llp.aircasting.data.local.db.Measurement_streams
import pl.llp.aircasting.data.local.db.Measurements
import pl.llp.aircasting.data.local.db.Notes
import pl.llp.aircasting.data.local.db.Pending_uploads
import pl.llp.aircasting.data.local.db.Sessions


fun createDatabase(driverFactory: DatabaseDriverFactory) = AppDatabase(
  driver = driverFactory.createDriver(),
  sessionsAdapter = Sessions.Adapter(
    typeAdapter = EnumColumnAdapter(),
    statusAdapter = EnumColumnAdapter(),
    tagsAdapter = stringListAdapter,
    start_timeAdapter = instantAdapter,
    end_timeAdapter = instantAdapter,
    last_reported_atAdapter = instantAdapter,
  ),
  measurement_streamsAdapter = Measurement_streams.Adapter(
    synced_untilAdapter = instantAdapter,
  ),
  measurementsAdapter = Measurements.Adapter(
    timeAdapter = instantAdapter,
  ),
  pending_uploadsAdapter = Pending_uploads.Adapter(
    timeAdapter = instantAdapter,
  ),
  notesAdapter = Notes.Adapter(
    timeAdapter = instantAdapter,
  ),
  fixed_upload_queueAdapter = Fixed_upload_queue.Adapter(
    timeAdapter = instantAdapter,
  ),
)