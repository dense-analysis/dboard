// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.content.Context
import android.view.*
import android.widget.*
import android.util.TypedValue

@android.annotation.SuppressLint("ViewConstructor") // Constructed in code with required event handlers.
class EmojiPanel(
    context: Context,
    private val colours: Colours,
    private val type: (String) -> Unit,
    back: () -> Unit,
    delete: () -> Unit,
) : LinearLayout(context) {
    private val tabs = LinearLayout(context)
    private var cells = emptyList<List<Emoji>>()
    private var choices: List<List<Emoji>>? = null
    private val items = object : BaseAdapter() {
        override fun getCount() = cells.size
        override fun getItem(pos: Int) = cells[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convert: View?, parent: ViewGroup): View {
            val view = convert as? TextView ?: TextView(context).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 26f)
                setTextColor(colours.ink)
                layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, dp(46))
            }
            val item = getItem(pos).first()
            view.text = item.text
            view.contentDescription = item.name
            return view
        }
    }
    private val grid = GridView(context).apply {
        columnWidth = dp(42)
        numColumns = GridView.AUTO_FIT
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        adapter = items
        setOnItemClickListener { _, _, i, _ ->
            type(cells[i].first().text)
            returnToGroup()
        }
        setOnItemLongClickListener { _, _, i, _ ->
            if (cells[i].size < 2) return@setOnItemLongClickListener false
            choices = cells
            display(cells[i].map { listOf(it) })
            true
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(colours.board)
        val top = LinearLayout(context)
        top.addView(context.textButton("ABC", colours) { if (!returnToGroup()) back() }, dp(52), -1)
        top.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs, LayoutParams(-2, -1))
        }, LayoutParams(0, -1, 1f))
        top.addView(SymbolButton(context, Icon.DELETE, "Backspace", colours, click = delete), dp(46), -1)
        addView(top, -1, dp(46))
        addView(grid, -1, 0)
        grid.layoutParams = LayoutParams(-1, 0, 1f)
    }

    fun load(groups: List<EmojiGroup>) {
        tabs.removeAllViews()
        for (group in groups) {
            val tab = context.textButton(group.items.first().first().text, colours) {
                choices = null
                display(group.items)
            }
            tab.contentDescription = group.title
            tab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 21f)
            tabs.addView(tab, dp(44), -1)
        }
        display(groups.firstOrNull()?.items.orEmpty())
    }

    private fun display(items: List<List<Emoji>>) {
        cells = items
        this.items.notifyDataSetChanged()
        grid.setSelection(0)
    }

    private fun returnToGroup(): Boolean {
        val original = choices ?: return false
        choices = null
        display(original)
        return true
    }
}
