package com.kingkharnivore.skillz.ui.screen.decks

import android.database.SQLException
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kingkharnivore.skillz.R
import com.kingkharnivore.skillz.model.state.flow.Deck
import com.kingkharnivore.skillz.viewmodel.DeckViewModel
import com.kingkharnivore.skillz.model.state.flow.matchingDecks

@Composable
internal fun DeckSuggestionRow(deck: Deck, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(deck.name) },
        supportingContent = { Text(stringResource(R.string.deck_suggestion, flowCount(deck.flows.size))) },
        leadingContent = { Icon(Icons.Outlined.Layers, null) }, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
internal fun DeckImportDialog(
    decks: List<Deck>?, initialId: String?, model: DeckViewModel, onClose: () -> Unit,
    onImport: suspend (Deck, Boolean) -> Boolean
) {
    var selectedId by rememberSaveable { mutableStateOf(initialId) }
    var editing by rememberSaveable { mutableStateOf<Deck?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var top by rememberSaveable(selectedId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var error by remember(selectedId) { mutableStateOf<Int?>(null) }
    val selected = decks?.find { it.id == selectedId }
    fun back() {
        if (!checking) {
            if (selectedId != null && initialId == null) selectedId = null else onClose()
        }
    }

    val original = editing
    if (original != null) {
        DeckEditor(original, model, onClose = { editing = null }, onDeleted = { editing = null; selectedId = null },
            onSaved = { selectedId = it.id; editing = null }, inDialog = true)
        return
    }
    Dialog(onDismissRequest = ::back) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(selected?.name ?: stringResource(R.string.deck_add), Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge)
                    if (selected != null) EditDeckButton(selected, enabled = !checking) { editing = it }
                }
                if (selected == null) {
                    DeckSearchField(query) { query = it }
                    val matches = remember(decks, query) { decks.orEmpty().matchingDecks(query) }
                    when {
                        decks == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        decks.isEmpty() -> Text(stringResource(R.string.deck_empty_import))
                        matches.isEmpty() -> Text(stringResource(R.string.deck_no_matches))
                        else -> LazyColumn(Modifier.weight(1f, fill = false)) {
                            items(matches, key = { it.id }) { deck -> DeckSuggestionRow(deck) { selectedId = deck.id } }
                        }
                    }
                } else {
                    Text(flowCount(selected.flows.size), style = MaterialTheme.typography.labelLarge)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(selected.flows, key = { it.id }) { DeckFlowRow(it) }
                    }
                    var positionMenu by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { positionMenu = true }, enabled = !checking) {
                            Text(stringResource(if (top) R.string.flow_queue_top else R.string.flow_queue_bottom))
                            Icon(Icons.Outlined.ArrowDropDown, null)
                        }
                        DropdownMenu(positionMenu, onDismissRequest = { positionMenu = false }) {
                            listOf(false, true).forEach { atTop ->
                                DropdownMenuItem(text = {
                                    Text(stringResource(if (atTop) R.string.flow_queue_top else R.string.flow_queue_bottom))
                                }, onClick = { top = atTop; positionMenu = false })
                            }
                        }
                    }
                    error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                    Button(onClick = {
                        if (checking) return@Button
                        checking = true
                        scope.launch {
                            try {
                                error = when {
                                    !model.isCurrent(selected) -> R.string.deck_preview_changed
                                    !onImport(selected, top) -> R.string.deck_import_failed
                                    else -> null
                                }
                            } catch (_: SQLException) {
                                error = R.string.deck_import_failed
                            } finally {
                                checking = false
                            }
                        }
                    }, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
                        Text(pluralStringResource(R.plurals.deck_import_count, selected.flows.size, selected.flows.size))
                    }
                }
                TextButton(onClick = ::back, enabled = !checking) {
                    Text(stringResource(if (selectedId != null && initialId == null) R.string.common_back else R.string.common_cancel))
                }
            }
        }
    }
}
