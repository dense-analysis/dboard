// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.widget.*
import org.dboard.R
import org.dboard.settings.Feedback

@android.annotation.SuppressLint("ViewConstructor")
internal class EmojiPanel(
    context: Context,
    private val colours: Colours,
    private val feedback: Feedback,
    private val recent: RecentEmoji?,
    private val type: (String) -> Unit,
    back: () -> Unit,
    delete: () -> Unit,
) : LinearLayout(context) {
    private val barHeight = dp(50)
    private val cellHeight = dp(46)
    private var groups = emptyList<EmojiGroup>()
    private var group = 0
    private var cells = emptyList<List<Emoji>>()
    private var choices: List<List<Emoji>>? = null
    private val items = object : BaseAdapter() {
        override fun getCount() = cells.size
        override fun getItem(pos: Int) = cells[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convert: View?, parent: ViewGroup): View {
            val view = convert as? TextView ?: TextView(context).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 27f)
                setTextColor(colours.ink)
                layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, cellHeight)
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
            val item = cells.getOrNull(i)?.first() ?: return@setOnItemClickListener
            buzz(feedback)
            type(item.text)
            if (choices != null) goBack()
        }
        setOnItemLongClickListener { _, _, i, _ ->
            val variants = cells.getOrNull(i) ?: return@setOnItemLongClickListener false
            if (variants.size < 2) return@setOnItemLongClickListener false
            choices = cells
            display(variants.map { listOf(it) })
            true
        }
    }
    private val empty = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextColor(colours.muted)
        setText(R.string.loading_emoji)
    }
    private val tabs = LinearLayout(context)
    private val categories = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(tabs, LayoutParams(-2, -1))
    }
    private val title = TextView(context).apply {
        setTextColor(colours.muted)
        setPadding(dp(12), 0, 0, 0)
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        isAccessibilityHeading = true
    }
    private val clear = context.textButton("Clear", colours) {
        recent?.clear()
        select(0)
    }.apply {
        setTextColor(colours.accent)
        contentDescription = "Clear recent emoji"
        visibility = GONE
    }
    private val heading = LinearLayout(context).apply {
        addView(title, LayoutParams(0, -1, 1f))
        addView(clear, dp(72), -1)
    }
    private val query = TextView(context).apply {
        setTextColor(colours.ink)
        setHintTextColor(colours.muted)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.START
        hint = "Search"
        setPadding(0, 0, dp(8), 0)
    }
    private val editorDelete = SymbolButton(context, Icon.DELETE, "Backspace", colours, click = delete)
    private val clearSearch = SymbolButton(context, Icon.CLOSE, "Clear search", colours) {
        search("")
    }.apply { visibility = GONE }
    private val searchKeys by lazy { createKeys() }
    private var searching = false
    private var searchText = ""

    init {
        orientation = VERTICAL
        setBackgroundColor(colours.board)
        val top = LinearLayout(context).apply {
            setPadding(dp(6), 0, dp(4), 0)
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(SymbolButton(context, Icon.LEFT, "Back", colours) {
            if (!goBack()) back()
        }.apply { background = context.ripple(colours, colours.key, 22) }, dp(40), dp(40))
        val bar = LinearLayout(context).apply {
            background = context.ripple(colours, colours.key, 22)
            contentDescription = "Search emoji"
            isFocusable = true
            setOnClickListener { if (!searching) search("") }
            addView(SymbolButton(context, Icon.SEARCH, "", colours, size = 20) {}.apply {
                isClickable = false
                isFocusable = false
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }, dp(36), -1)
            addView(query, LayoutParams(0, -1, 1f))
        }
        top.addView(bar, LayoutParams(0, dp(40), 1f).apply { setMargins(dp(8), 0, dp(6), 0) })
        top.addView(categories, LayoutParams(0, dp(40), 1.15f))
        top.addView(editorDelete, dp(42), dp(42))
        top.addView(clearSearch, dp(42), dp(42))
        addView(top, -1, barHeight)
        addView(heading, -1, dp(36))
        grid.emptyView = empty
        addView(FrameLayout(context).apply {
            addView(grid, -1, -1)
            addView(empty, -1, -1)
        }, LayoutParams(-1, 0, 1f))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (searching) {
            // Keyboard supplies an exact panel height. Reserve whole rows of
            // results so the keys never obscure the bottom half of an emoji.
            val available = MeasureSpec.getSize(heightMeasureSpec) - barHeight
            val rows = ((available - dp(96)) / cellHeight).coerceIn(1, 3)
            searchKeys.layoutParams.height = (available - rows * cellHeight).coerceAtLeast(0)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun load(groups: List<EmojiGroup>) {
        this.groups = groups
        tabs.removeAllViews()
        if (recent != null) addTab(SymbolButton(context, Icon.CLOCK, "Recent emoji", colours) { select(-1) })
        groups.forEachIndexed { i, category ->
            val tab = context.textButton(category.items.first().first().text, colours) { select(i) }
            tab.contentDescription = category.title
            tab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 21f)
            addTab(tab)
        }
        val first = if (recent?.cells(groups).isNullOrEmpty()) 0 else -1
        if (searching) search(searchText) else select(first)
    }

    private fun addTab(button: View) {
        tabs.addView(button, LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(3) })
    }

    private fun select(index: Int) {
        choices = null
        group = index
        val category = groups.getOrNull(index)
        val data = category?.items ?: recent?.cells(groups).orEmpty()
        title.text = category?.title ?: if (index == -1) "Recent emoji" else ""
        clear.visibility = if (index == -1 && data.isNotEmpty()) VISIBLE else GONE
        val active = index + if (recent == null) 0 else 1
        for (i in 0 until tabs.childCount) {
            val tab = tabs.getChildAt(i)
            tab.isSelected = i == active
            tab.background = context.ripple(colours, if (tab.isSelected) colours.pressed else 0, 22)
        }
        empty.setText(if (index == -1) R.string.no_recent_emoji else R.string.no_emoji)
        display(data)
    }

    private fun search(value: String) {
        choices = null
        if (!searching) {
            searching = true
            categories.visibility = GONE
            heading.visibility = GONE
            editorDelete.visibility = GONE
            clearSearch.visibility = VISIBLE
            addView(searchKeys, LayoutParams(-1, 0))
        }
        searchText = value.take(48)
        query.text = if (searchText.isEmpty()) "" else "$searchText▏"
        empty.setText(if (groups.isEmpty()) R.string.loading_emoji else R.string.no_emoji_results)
        display(if (searchText.isBlank()) groups.firstOrNull()?.items.orEmpty()
            else searchEmoji(groups, searchText))
    }

    private fun display(items: List<List<Emoji>>) {
        cells = items
        this.items.notifyDataSetChanged()
        grid.setSelection(0)
    }

    fun goBack(): Boolean {
        val original = choices
        if (original != null) {
            choices = null
            display(original)
        } else if (searching) {
            searching = false
            removeView(searchKeys)
            searchText = ""
            query.text = ""
            clearSearch.visibility = GONE
            categories.visibility = VISIBLE
            heading.visibility = VISIBLE
            editorDelete.visibility = VISIBLE
            select(group)
        } else return false
        return true
    }

    // A dedicated three-row layout leaves room for results on short screens.
    // Search never binds an EditText or sends keys to the host InputConnection.
    private fun createKeys(): View {
        val keys = LinearLayout(context).apply { orientation = VERTICAL }
        fun row(letters: String, inset: Float = 0f, controls: Boolean = false) {
            val row = LinearLayout(context)
            fun key(key: Key, action: (String) -> String) {
                val tile = Tile(context)
                tile.key = key
                tile.colours = colours
                tile.update(false, false)
                tile.setOnClickListener {
                    it.buzz(feedback)
                    search(action(searchText))
                }
                row.addView(tile, LayoutParams(0, -1, key.width))
            }
            if (inset > 0) row.addView(Space(context), LayoutParams(0, -1, inset))
            if (controls) key(Key("Space", 1.5f, Action.SPACE)) { "$it " }
            for (letter in letters) key(Key(letter.toString())) { it + letter }
            if (controls) key(Key("Delete search character", 1.5f, Action.DELETE, Icon.DELETE)) { it.dropLast(1) }
            if (inset > 0) row.addView(Space(context), LayoutParams(0, -1, inset))
            keys.addView(row, LayoutParams(-1, 0, 1f))
        }
        row("qwertyuiop")
        row("asdfghjkl", .5f)
        row("zxcvbnm", controls = true)
        return keys
    }
}
