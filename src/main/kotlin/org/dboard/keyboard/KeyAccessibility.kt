// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import org.dboard.R

/** Expose hold-and-slide actions through Android's accessibility action menu. */
internal class KeyAccessibility(private val grid: KeyGrid) : View.AccessibilityDelegate() {
    private val ids = intArrayOf(
        R.id.variant_0, R.id.variant_1, R.id.variant_2, R.id.variant_3, R.id.variant_4,
        R.id.variant_5, R.id.variant_6, R.id.variant_7, R.id.variant_8, R.id.variant_9,
    )

    private data class Command(val id: Int, val label: String, val activate: () -> Unit)

    private fun commands(tile: Tile): List<Command> {
        if (!tile.isEnabled) return emptyList()
        val actions = grid.actions
        val movable = grid.policy.canMove
        return when {
            movable && tile.key.action == Action.SPACE -> listOf(
                Command(R.id.move_left, "Move cursor left") { actions.move(-1, false) },
                Command(R.id.move_right, "Move cursor right") { actions.move(1, false) },
                Command(R.id.select_left, "Extend selection left") { actions.move(-1, true) },
                Command(R.id.select_right, "Extend selection right") { actions.move(1, true) },
            )
            movable && tile.key.action == Action.DELETE ->
                listOf(Command(R.id.delete_word, "Delete previous word") { actions.delete(1) })
            tile.key.action == Action.SHIFT -> listOf(Command(R.id.lock_shift,
                if (tile.locked) "Turn off caps lock" else "Turn on caps lock", actions::caps))
            else -> tile.variants().mapIndexed { i, text ->
                Command(ids[i], "Type $text") { actions.alternate(text) }
            }
        }
    }

    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        val tile = host as Tile
        for (item in commands(tile)) info.addAction(AccessibilityAction(item.id, item.label))
        if (tile.key.label == ",") info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, "Settings"))
    }

    override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
        val item = commands(host as Tile).firstOrNull { it.id == action }
            ?: return super.performAccessibilityAction(host, action, args)
        item.activate()
        return true
    }
}
