package com.kingkharnivore.skillz.ui.screen.decks

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.kingkharnivore.skillz.R
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.QueuedFlow
import com.kingkharnivore.skillz.ui.screen.flow.queueModeLabel
import com.kingkharnivore.skillz.model.state.flow.Deck
import com.kingkharnivore.skillz.model.state.flow.matchingDecks

@Composable
internal fun flowCount(size: Int) = pluralStringResource(R.plurals.deck_flow_count, size, size)

internal fun LazyListScope.deckLibrary(
    decks: List<Deck>?, query: String, onQuery: (String) -> Unit,
    editor: (@Composable () -> Unit)?, onNew: () -> Unit, onEdit: (Deck) -> Unit
) {
    item(key = "decks-header") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.decks_title), style = MaterialTheme.typography.titleLarge)
                if (decks != null) Text(pluralStringResource(R.plurals.deck_library_count, decks.size, decks.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (editor == null) Button(onClick = onNew) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.deck_new))
            }
        }
    }
    item(key = "deck-search") { DeckSearchField(query, onQuery) }
    if (editor != null) item(key = "deck-editor") { editor() }
    val matches = decks?.matchingDecks(query)
    when {
        matches == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        matches.isEmpty() && decks.isNullOrEmpty() -> {
            if (editor == null) item { TextButton(onClick = onNew) { Text(stringResource(R.string.deck_empty)) } }
        }
        matches.isEmpty() -> item { Text(stringResource(R.string.deck_no_matches)) }
        else -> items(matches, key = { "deck:${it.id}" }) { deck ->
            var expanded by rememberSaveable { mutableStateOf(false) }
            val state = stringResource(if (expanded) R.string.a11y_expanded else R.string.a11y_collapsed)
            OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable { expanded = !expanded }
                        .semantics { stateDescription = state }.heightIn(min = 56.dp).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(deck.name, style = MaterialTheme.typography.titleMedium)
                            Text(flowCount(deck.flows.size), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                    }
                    EditDeckButton(deck, enabled = editor == null, onEdit = onEdit)
                }
                if (expanded) Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    deck.flows.forEach { entry -> DeckFlowRow(entry) }
                }
            }
        }
    }
}

@Composable
internal fun DeckSearchField(query: String, onQuery: (String) -> Unit) {
    OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.deck_search)) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton(onClick = { onQuery("") }) { Icon(Icons.Outlined.Close, stringResource(R.string.badges_clear_search)) }
        }))
}

@Composable
internal fun EditDeckButton(deck: Deck, enabled: Boolean = true, onEdit: (Deck) -> Unit) {
    IconButton(onClick = { onEdit(deck) }, enabled = enabled) {
        Icon(Icons.Outlined.Edit, stringResource(R.string.deck_edit_named, deck.name))
    }
}

@Composable
internal fun DeckFlowRow(entry: QueuedFlow, modifier: Modifier = Modifier, editable: Boolean = true,
    onEdit: (() -> Unit)? = null, onRemove: (() -> Unit)? = null, canRemove: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val accent = when (entry.mode) {
        FlowMode.FLOW -> colors.primary
        FlowMode.SOFT -> colors.secondary
        FlowMode.POWER -> colors.tertiary
    }
    Surface(modifier.fillMaxWidth(), color = colors.surface, shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accent)) {
        val action = if (onEdit == null) Modifier else Modifier.clickable(enabled = editable, onClick = onEdit)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onEdit != null) Icon(Icons.Outlined.DragIndicator, null, Modifier.size(20.dp))
            Column(Modifier.weight(1f).then(action).heightIn(min = 40.dp), verticalArrangement = Arrangement.Center) {
                Text(entry.title, style = MaterialTheme.typography.titleSmall)
                Text("${entry.journey} · ${stringResource(queueModeLabel(entry.mode))}",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (onRemove != null) IconButton(onClick = onRemove, enabled = canRemove) {
                Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.deck_remove_flow, entry.title))
            }
        }
    }
}
