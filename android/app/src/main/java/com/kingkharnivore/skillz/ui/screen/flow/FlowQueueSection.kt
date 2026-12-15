package com.kingkharnivore.skillz.ui.screen.flow

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.kingkharnivore.skillz.model.state.flow.ActivityTitleSuggestion
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kingkharnivore.skillz.R
import com.kingkharnivore.skillz.data.model.entity.TagEntity
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.FlowUiState
import com.kingkharnivore.skillz.model.state.flow.QueuedFlow
import com.kingkharnivore.skillz.viewmodel.FlowViewModel

@Composable
internal fun FlowQueueSection(
    viewModel: FlowViewModel, items: List<QueuedFlow>, current: FlowUiState, tags: List<TagEntity>,
    enabled: Boolean, onAddDeck: () -> Unit, onBegin: (String) -> Unit
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var beginId by rememberSaveable { mutableStateOf<String?>(null) }

    RitualCard(rotation = 0f, corner = 26.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.deck_queue_count, pluralStringResource(R.plurals.deck_flow_count, items.size, items.size)), Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (adding) {
                IconButton(onClick = { adding = false }) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.common_cancel))
                }
            }
        }
        if (!adding) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QueueAddButton(enabled, Modifier.weight(1f)) { viewModel.resetQueueDraft(); adding = true }
                OutlinedButton(onClick = onAddDeck, enabled = enabled, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.deck_add))
                }
            }
        }
        if (adding) {
            QueueEditor(viewModel, tags, enabled, onAdded = { adding = false })
        }
        if (items.isEmpty() && !adding) {
            Text(stringResource(R.string.flow_queue_empty), Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (items.isNotEmpty()) {
            FlowQueueRows(items, enabled, canBegin = canContinueArc(current.title, current.tagName, !enabled),
                onMove = viewModel::moveQueued, onDelete = viewModel::removeQueued,
                onBegin = { beginId = it.id })
        }
    }

    items.firstOrNull { it.id == beginId }?.let { item ->
        QueueBeginConfirmation(item,
            onCancel = { beginId = null }, onConfirm = { beginId = null; onBegin(item.id) })
    }
}

@Composable
private fun QueueBeginConfirmation(item: QueuedFlow, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onCancel, containerColor = MaterialTheme.colorScheme.surface, title = { Text(stringResource(R.string.flow_queue_begin_question)) },
        text = { Text("${item.title}\n${item.journey} · ${stringResource(queueModeLabel(item.mode))}") },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.flow_queue_begin)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) } })
}

internal fun queueModeLabel(mode: FlowMode) = when (mode) {
    FlowMode.FLOW -> R.string.flow_card_type_flow
    FlowMode.SOFT -> R.string.flow_screen_soft_short
    FlowMode.POWER -> R.string.power_title
}

@Composable
private fun QueueAddButton(enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
    ) {
        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(stringResource(R.string.flow_queue_add))
    }
}

@Composable
private fun QueueEditor(viewModel: FlowViewModel, tags: List<TagEntity>, enabled: Boolean, onAdded: () -> Unit) {
    val draft by viewModel.queueDraft.collectAsStateWithLifecycle()
    val suggestions by viewModel.queueSuggestions.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    var addAtTop by rememberSaveable { mutableStateOf(false) }
    var choosingPosition by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        QueueFlowFields(draft, tags, suggestions, enabled, viewModel::editQueueTitle, viewModel::editQueueJourney,
            viewModel::setQueueMode, viewModel::selectQueueActivity)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Box {
                TextButton(enabled = enabled, onClick = { choosingPosition = true }) {
                    Text(stringResource(if (addAtTop) R.string.flow_queue_top else R.string.flow_queue_bottom))
                    Icon(Icons.Outlined.ArrowDropDown, null)
                }
                DropdownMenu(expanded = choosingPosition, onDismissRequest = { choosingPosition = false }) {
                    listOf(true, false).forEach { top ->
                        DropdownMenuItem(
                            text = { Text(stringResource(if (top) R.string.flow_queue_top else R.string.flow_queue_bottom)) },
                            onClick = { addAtTop = top; choosingPosition = false }
                        )
                    }
                }
            }
            QueueAddButton(enabled && draft.title.isNotBlank() && draft.tagName.isNotBlank()) {
                viewModel.addToQueue(addAtTop)
                focus.clearFocus()
                onAdded()
            }
        }
        HorizontalDivider()
    }
}

@Composable
internal fun QueueFlowFields(
    draft: FlowUiState, tags: List<TagEntity>, suggestions: List<ActivityTitleSuggestion>, enabled: Boolean,
    onTitle: (String) -> Unit, onJourney: (String) -> Unit, onMode: (FlowMode) -> Unit,
    onActivity: (ActivityTitleSuggestion) -> Unit, titleFocus: FocusRequester = remember { FocusRequester() }
) {
    val focus = LocalFocusManager.current
    var titleFocused by remember { mutableStateOf(false) }
    var journeyFocused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = draft.title, onValueChange = { onTitle(it.take(60)) },
            modifier = Modifier.fillMaxWidth().focusRequester(titleFocus).onFocusChanged { titleFocused = it.isFocused },
            label = { Text(stringResource(R.string.paths_title_label)) },
            singleLine = true, enabled = enabled, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next)
        )
        if (titleFocused && suggestions.isNotEmpty()) {
            ActivitySuggestionList(suggestions) {
                onActivity(it)
                focus.clearFocus()
            }
        }

        OutlinedTextField(
            value = draft.tagName, onValueChange = onJourney,
            modifier = Modifier.fillMaxWidth().onFocusChanged { journeyFocused = it.isFocused },
            label = { Text(stringResource(R.string.paths_journey_label)) },
            singleLine = true, enabled = enabled, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)
        )
        if (journeyFocused) {
            val matches = remember(tags, draft.tagName) {
                tags.filter { it.name.contains(draft.tagName.trim(), ignoreCase = true) }
            }
            if (matches.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(matches, key = { it.id }) { tag ->
                    SuggestionChip(onClick = { onJourney(tag.name); focus.clearFocus() },
                        label = { Text(tag.name) })
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(FlowMode.SOFT, FlowMode.FLOW, FlowMode.POWER).forEach { mode ->
                FilterChip(selected = draft.mode == mode, onClick = { onMode(mode) },
                    enabled = enabled,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    label = { Text(stringResource(queueModeLabel(mode))) })
            }
        }
    }
}

@Composable
internal fun FlowQueueRows(
    entries: List<QueuedFlow>, enabled: Boolean, canBegin: Boolean, onMove: (String, Int) -> Unit,
    onDelete: (String) -> Unit, onBegin: (QueuedFlow) -> Unit
) {
    ReorderableFlowList(entries, enabled, onMove) { item, modifier, held ->
        val colors = MaterialTheme.colorScheme
        val accent = when (item.mode) {
            FlowMode.FLOW -> colors.primary
            FlowMode.SOFT -> colors.secondary
            FlowMode.POWER -> colors.tertiary
        }
        Surface(modifier, shape = RoundedCornerShape(16.dp), color = colors.background,
            shadowElevation = if (held) 6.dp else 0.dp,
            border = if (item.mode == FlowMode.FLOW) null else BorderStroke(1.dp, accent)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.DragIndicator, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${item.journey} · ${stringResource(queueModeLabel(item.mode))}",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onBegin(item) }, enabled = canBegin) {
                    Icon(Icons.Filled.PlayArrow, stringResource(R.string.flow_queue_begin_item, item.title),
                        tint = if (canBegin) accent else colors.outline)
                }
                IconButton(onClick = { onDelete(item.id) }, enabled = enabled) {
                    Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.flow_queue_delete_item, item.title),
                        Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
internal fun ReorderableFlowList(
    entries: List<QueuedFlow>, enabled: Boolean, onMove: (String, Int) -> Unit,
    content: @Composable (QueuedFlow, Modifier, Boolean) -> Unit
) {
    val list = rememberLazyListState()
    var order by remember(entries) { mutableStateOf(entries) }
    var dragging by remember(entries) { mutableStateOf<String?>(null) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    var grip by remember { mutableFloatStateOf(0f) }

    fun reorderAtPointer(id: String) {
        val visible = list.layoutInfo.visibleItemsInfo
        val held = visible.firstOrNull { it.key == id } ?: return
        val center = pointerY - grip + held.size / 2f
        val target = visible.lastOrNull {
            it.index > held.index && center >= it.offset + it.size / 2f
        } ?: visible.firstOrNull {
            it.index < held.index && center <= it.offset + it.size / 2f
        }
        if (target != null && order.getOrNull(held.index)?.id == id) {
            order = order.toMutableList().apply { add(target.index, removeAt(held.index)) }
        }
    }

    // Keep traversing long queues when the finger rests at either edge.
    LaunchedEffect(dragging) {
        val id = dragging ?: return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val layout = list.layoutInfo
            val held = layout.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val edge = held.size * .6f
            val scroll = when {
                pointerY < edge -> (pointerY - edge).coerceAtLeast(-edge)
                pointerY > layout.viewportEndOffset - edge -> (pointerY - layout.viewportEndOffset + edge).coerceAtMost(edge)
                else -> 0f
            }
            if (scroll != 0f && list.scrollBy(scroll * .18f) != 0f) reorderAtPointer(id)
        }
    }

    val moveUp = stringResource(R.string.flow_queue_up)
    val moveDown = stringResource(R.string.flow_queue_down)
    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().heightIn(max = 376.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(order, key = { _, item -> item.id }) { index, item ->
            val held = dragging == item.id
            val modifier = if (held) Modifier.zIndex(1f).graphicsLayer {
                val offset = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == item.id }?.offset
                translationY = offset?.let { pointerY - grip - it } ?: 0f
            } else Modifier.animateItem()
            val drag = Modifier.pointerInput(enabled, item.id, entries) {
                if (!enabled) return@pointerInput
                detectDragGesturesAfterLongPress(
                    onDragStart = { position ->
                        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == item.id }
                        if (row != null) {
                            grip = position.y
                            pointerY = row.offset + grip
                            dragging = item.id
                        }
                    },
                    onDrag = { change, distance ->
                        change.consume()
                        pointerY += distance.y
                        reorderAtPointer(item.id)
                    },
                    onDragEnd = {
                        onMove(item.id, order.indexOfFirst { it.id == item.id })
                        dragging = null
                    },
                    onDragCancel = { dragging = null; order = entries }
                )
            }
            content(item, drag.then(modifier).fillMaxWidth().semantics {
                customActions = buildList {
                    if (enabled && index > 0) add(CustomAccessibilityAction(moveUp) { onMove(item.id, index - 1); true })
                    if (enabled && index < order.lastIndex) add(CustomAccessibilityAction(moveDown) { onMove(item.id, index + 1); true })
                }
            }, held)
        }
    }
}
