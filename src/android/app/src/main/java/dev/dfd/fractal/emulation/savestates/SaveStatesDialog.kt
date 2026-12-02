package dev.dfd.fractal.emulation.savestates

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.dfd.fractal.common.ui.localization.tr
import dev.dfd.fractal.common.ui.theme.FractalTheme
import dev.dfd.fractal.common.ui.theme.fractalSurface
import dev.dfd.fractal.emulation.inputoverlay.ui.DialogTextButton
import dev.dfd.fractal.emulation.inputoverlay.ui.OverlayDialog
import dev.dfd.fractal.emulation.inputoverlay.ui.OverlayToggleRow
import dev.dfd.fractal.emulation.menu.SurfaceRef
import dev.dfd.fractal.nativeinterface.NativeSaveStates
import kotlinx.coroutines.launch
import java.util.Date

private sealed interface PendingConfirmation {
    data class Overwrite(val slot: Int) : PendingConfirmation
    data class Delete(val slot: Int) : PendingConfirmation
}

/**
 * The running game's save state slots: save to a slot, load one, delete one, and undo the last load.
 * [onMessage] shows the outcome over the game; [onLoaded] runs after a state was loaded, so the game
 * can be shown again. [quickButtons] says whether the on-screen controls have quick save and load
 * buttons (null: no on-screen controls to put them on), [onQuickButtonsChange] adds or removes them.
 */
@Composable
fun SaveStatesDialog(
    surface: SurfaceRef,
    quickButtons: Boolean?,
    onQuickButtonsChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    onLoaded: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var slots by remember { mutableStateOf<List<SaveStateSlot>?>(null) }
    var hasUndo by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    // the outcome of the last operation, shown in the dialog: the snackbar it also goes to is behind the dialog
    var lastMessage by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var confirmation by remember { mutableStateOf<PendingConfirmation?>(null) }

    LaunchedEffect(refresh) {
        slots = SaveStateActions.readSlots()
        hasUndo = NativeSaveStates.hasUndoState()
    }

    fun run(reloadsGame: Boolean, operation: suspend () -> SaveStateOutcome) {
        if (isBusy) return
        isBusy = true
        scope.launch {
            val message = operation().message
            isBusy = false
            lastMessage = message
            onMessage(message)
            if (reloadsGame) onLoaded() else refresh++
        }
    }

    fun save(slot: Int) = run(reloadsGame = false) { SaveStateActions.save(slot, surface.view) }

    OverlayDialog(
        title = tr("Save states"),
        onDismiss = onDismiss,
        actions = {
            if (hasUndo) {
                DialogTextButton(tr("Undo last load"), { run(reloadsGame = true) { SaveStateActions.undoLoad() } }, enabled = !isBusy)
            }
            DialogTextButton(tr("Close"), onDismiss)
        },
    ) {
        Text(
            tr("A state is the whole game at one moment. It loads only into this game, in this emulator, with the same graphic packs."),
            style = MaterialTheme.typography.bodySmall,
            color = FractalTheme.colors.textSecondary,
        )
        if (quickButtons != null) {
            OverlayToggleRow(
                title = tr("Save and Load buttons on screen"),
                description = tr("Quick slot buttons on the on-screen controls. Move them in the on-screen controls editor; a load can be undone here."),
                checked = quickButtons,
                onCheckedChange = onQuickButtonsChange,
            )
        }
        val status = if (isBusy) tr("Working…") else lastMessage
        if (status != null) {
            Text(status, style = MaterialTheme.typography.bodyMedium, color = FractalTheme.colors.accent)
        }
        val current = slots
        if (current == null) {
            Text(tr("Reading the slots…"), style = MaterialTheme.typography.bodySmall, color = FractalTheme.colors.textSecondary)
        } else {
            for (slot in current) {
                SaveStateSlotRow(
                    slot = slot,
                    enabled = !isBusy,
                    onSave = { if (slot.isEmpty) save(slot.slot) else confirmation = PendingConfirmation.Overwrite(slot.slot) },
                    onLoad = { run(reloadsGame = true) { SaveStateActions.load(slot.slot) } },
                    onDelete = { confirmation = PendingConfirmation.Delete(slot.slot) },
                )
            }
        }
    }

    when (val pending = confirmation) {
        null -> {}
        is PendingConfirmation.Overwrite -> OverlayDialog(
            title = tr("Replace the state?"),
            onDismiss = { confirmation = null },
            actions = {
                DialogTextButton(tr("Cancel"), { confirmation = null })
                DialogTextButton(tr("Replace"), {
                    confirmation = null
                    save(pending.slot)
                }, destructive = true)
            },
        ) {
            Text(tr("The state in {0} will be replaced by the game as it is now.", saveStateSlotName(pending.slot)), color = FractalTheme.colors.text)
        }

        is PendingConfirmation.Delete -> OverlayDialog(
            title = tr("Delete the state?"),
            onDismiss = { confirmation = null },
            actions = {
                DialogTextButton(tr("Cancel"), { confirmation = null })
                DialogTextButton(tr("Delete"), {
                    confirmation = null
                    run(reloadsGame = false) { SaveStateActions.delete(pending.slot) }
                }, destructive = true)
            },
        ) {
            Text(tr("The state in {0} will be deleted. This cannot be undone.", saveStateSlotName(pending.slot)), color = FractalTheme.colors.text)
        }
    }
}

@Composable
private fun SaveStateSlotRow(
    slot: SaveStateSlot,
    enabled: Boolean,
    onSave: () -> Unit,
    onLoad: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val shape = FractalTheme.shapes.card
    val description = when (val timestamp = slot.timestamp) {
        null -> tr("Empty")
        0L -> tr("Unreadable")
        else -> {
            val date = Date(timestamp * 1000)
            DateFormat.getMediumDateFormat(context).format(date) + " " + DateFormat.getTimeFormat(context).format(date)
        }
    }
    val buttons: @Composable () -> Unit = {
        if (!slot.isEmpty) DialogTextButton(tr("Delete"), onDelete, enabled = enabled, destructive = true)
        if (!slot.isEmpty) DialogTextButton(tr("Load"), onLoad, enabled = enabled && slot.canLoad)
        DialogTextButton(tr("Save here"), onSave, enabled = enabled)
    }
    // wide dialogs (landscape) keep each slot on one line, so more slots fit on the screen
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .fractalSurface(shape, FractalTheme.surface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        val wide = maxWidth >= 520.dp
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .width(96.dp)
                        .height(54.dp)
                        .clip(FractalTheme.shapes.button)
                        .background(Color.Black),
                ) {
                    slot.thumbnail?.let {
                        Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(54.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(saveStateSlotName(slot.slot), style = MaterialTheme.typography.titleSmall, color = FractalTheme.colors.text)
                    Text(description, style = MaterialTheme.typography.bodySmall, color = FractalTheme.colors.textSecondary)
                    slot.incompatibility?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFF6B6B))
                    }
                }
                if (wide) buttons()
            }
            if (!wide) {
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) { buttons() }
            }
        }
    }
}
