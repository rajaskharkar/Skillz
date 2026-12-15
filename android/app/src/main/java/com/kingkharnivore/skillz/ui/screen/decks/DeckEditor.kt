package com.kingkharnivore.skillz.ui.screen.decks

import android.database.SQLException
import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kingkharnivore.skillz.R
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.*
import com.kingkharnivore.skillz.ui.screen.flow.QueueFlowFields
import com.kingkharnivore.skillz.ui.screen.flow.ReorderableFlowList
import com.kingkharnivore.skillz.viewmodel.DeckViewModel
import kotlinx.coroutines.launch

private fun blankEntry() = QueuedFlow(title = "", journey = "", mode = FlowMode.FLOW)

@Composable
internal fun DeckEditor(original: Deck, model: DeckViewModel, onClose: () -> Unit,
    onDeleted: () -> Unit = onClose, onSaved: (Deck) -> Unit,
    inDialog: Boolean = false, scope: kotlinx.coroutines.CoroutineScope = rememberCoroutineScope()) {
    var deck by rememberSaveable(original.id) { mutableStateOf(original) }
    var entry by rememberSaveable(original.id) { mutableStateOf<QueuedFlow?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    fun close() {
        if (saving) return
        val draft = entry
        if (draft != null) {
            val previous = deck.flows.find { it.id == draft.id } ?: draft.copy(title = "", journey = "",
                mode = FlowMode.FLOW, activityId = null, activityKind = null)
            if (previous == draft) entry = null else discard = true
        } else if (deck != original) discard = true else onClose()
    }

    fun writeDeck(deleting: Boolean) {
        if (saving) return
        saving = true
        error = null
        scope.launch {
            try {
                val result = deck.copy(name = deck.name.trim())
                val written = if (deleting) model.delete(original) else model.save(original, result)
                if (!written) error = R.string.deck_edit_conflict
                else if (deleting) onDeleted() else onSaved(result)
            } catch (_: SQLException) {
                error = if (deleting) R.string.deck_delete_failed else R.string.deck_save_failed
            } finally {
                saving = false
            }
        }
    }

    BackHandler(enabled = !inDialog && !confirmDelete && !discard) { close() }
    DeckEditorSurface(inDialog, ::close) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val current = entry
            val existing = current != null && deck.flows.any { it.id == current.id }
            Text(stringResource(if (original.flows.isEmpty()) R.string.deck_new else R.string.deck_edit),
                style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(deck.name, { deck = deck.copy(name = it) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.deck_name)) }, enabled = !saving, singleLine = true)
            Text(flowCount(deck.flows.size), style = MaterialTheme.typography.labelLarge)
            if (deck.flows.isNotEmpty()) {
                ReorderableFlowList(deck.flows, !saving, onMove = { id, index ->
                    deck = deck.copy(flows = FlowQueue(deck.flows).move(id, index).items)
                }) { flow, modifier, _ ->
                    DeckFlowRow(flow, modifier, editable = !saving && current == null,
                        onEdit = { entry = flow }, onRemove = {
                            deck = deck.copy(flows = deck.flows.filterNot { it.id == flow.id })
                            if (entry?.id == flow.id) entry = null
                        }, canRemove = !saving)
                }
            }
            if (current == null) {
                OutlinedButton(onClick = { entry = blankEntry() }, enabled = !saving) {
                    Text(stringResource(R.string.flow_queue_add))
                }
            } else {
                HorizontalDivider()
                Text(stringResource(if (existing) R.string.flow_card_edit_flow else R.string.flow_queue_add),
                    style = MaterialTheme.typography.titleSmall)
                DeckEntryFields(current, model, onChange = { entry = it })
                fun commit(another: Boolean) {
                    val saved = current.copy(title = current.title.trim(), journey = current.journey.trim())
                    deck = deck.copy(flows = if (existing) deck.flows.map { if (it.id == saved.id) saved else it }
                        else deck.flows + saved)
                    entry = if (another) blankEntry() else null
                }
                val valid = current.title.isNotBlank() && current.journey.isNotBlank()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!existing) OutlinedButton(onClick = { commit(true) }, enabled = valid) {
                        Text(stringResource(R.string.deck_add_another))
                    }
                    Button(onClick = { commit(false) }, enabled = valid) {
                        Text(stringResource(if (existing) R.string.common_save else R.string.deck_add_entry))
                    }
                }
                TextButton(onClick = ::close) { Text(stringResource(R.string.common_back)) }
            }
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            if (current == null) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    if (original.flows.isNotEmpty()) {
                        TextButton(onClick = { confirmDelete = true }, enabled = !saving) {
                            Text(stringResource(R.string.deck_delete), color = MaterialTheme.colorScheme.error)
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    TextButton(onClick = ::close, enabled = !saving) { Text(stringResource(R.string.common_cancel)) }
                    Button(onClick = { writeDeck(false) },
                        enabled = !saving && deck.name.isNotBlank() && deck.flows.isNotEmpty()) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.deck_confirm_delete, original.name)) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; writeDeck(true) }) {
            Text(stringResource(R.string.common_delete))
        } }, dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.common_cancel)) } })
    if (discard) AlertDialog(onDismissRequest = { discard = false },
        title = { Text(stringResource(if (entry == null) R.string.deck_discard else R.string.deck_discard_entry)) },
        confirmButton = { TextButton(onClick = {
            discard = false
            if (entry == null) onClose() else entry = null
        }) { Text(stringResource(R.string.arc_details_discard)) } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text(stringResource(R.string.arc_details_keep_editing)) } })
}

@Composable
private fun DeckEditorSurface(inDialog: Boolean, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (inDialog) {
        Dialog(onDismissRequest = onClose) {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.verticalScroll(rememberScrollState()), content = content)
            }
        }
    } else OutlinedCard(Modifier.fillMaxWidth(), content = content)
}

@Composable
private fun DeckEntryFields(entry: QueuedFlow, model: DeckViewModel, onChange: (QueuedFlow) -> Unit) {
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val draft = remember(entry) { entry.applyTo(FlowUiState()) }
    val suggestions = remember(catalog, draft) {
        catalog?.let { (plans, tags, ideas) -> activityTitleSuggestions(plans, tags, draft, ideas) }.orEmpty()
    }
    val focus = remember { FocusRequester() }
    fun update(state: FlowUiState) {
        // Keep in-progress spaces until the user commits the entry.
        onChange(state.toQueuedFlow(entry.id).copy(title = state.title, journey = state.tagName))
    }
    QueueFlowFields(draft, catalog?.tags.orEmpty(), suggestions, true,
        onTitle = { update(draft.withEditedTitle(it)) }, onJourney = { update(draft.withEditedTagName(it)) },
        onMode = { onChange(entry.copy(mode = it)) }, onActivity = { update(draft.withActivityTitle(it)) }, titleFocus = focus)
    LaunchedEffect(entry.id) { focus.requestFocus() }
}
