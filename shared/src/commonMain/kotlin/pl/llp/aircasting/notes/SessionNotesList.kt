package pl.llp.aircasting.notes

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_add_notes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.painterResource
import pl.llp.aircasting.domain.SensorThreshold
import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.domain.StationStream
import pl.llp.aircasting.domain.session.Note
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.ui.components.OutlinedIconActionButton

/** Figma "Notes list" (1246:404): newest first, each card showing [stream]'s reading at the note. */
@Composable
fun SessionNotesList(
  vm: SessionNotesViewModel,
  details: StationDetails,
  stream: StationStream,
  threshold: SensorThreshold?,
  modifier: Modifier = Modifier,
  /** Null where notes can't be added (a finished session): the empty state then says so instead of offering the button. */
  onAdd: (() -> Unit)? = null,
  onOpen: (Note) -> Unit,
) {
  val notes by remember(stream.sensorName) { vm.notesOn(stream.sensorName) }.collectAsStateWithLifecycle()
  if (notes.isEmpty()) {
    val strings = LocalStrings.current
    Column(
      modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      if (onAdd != null) {
        OutlinedIconActionButton(onClick = onAdd, res = Res.drawable.ic_add_notes, label = strings.notesAdd)
      } else {
        Text(strings.notesEmpty, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    return
  }
  LazyColumn(modifier, contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    items(notes, key = { it.note.id }) { item ->
      val photo = if (item.note.hasPhoto) rememberJpeg(item.note.id) { vm.photo(item.note.id) } else null
      NoteCard(
        item,
        stream.sensorName,
        stream.unitSymbol,
        level = item.value?.let { threshold?.levelFor(it) },
        timeZone = details.timeZone,
        modifier = Modifier.clickable { onOpen(item.note) },
        photo = photo,
      )
    }
  }
}
