package com.terminal.plugin

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.terminal.plugin.app.AppContent

/**
 * This app's own screen, and the activity whose intent filter makes the app discoverable as a
 * CodeAssist plugin. The code that matters runs inside the IDE, not here. Plain Android views: Compose
 * is only provided inside the IDE.
 */
class PluginInfoActivity : Activity() {

    private val tabNames = listOf("Guide", "Links", "Licences")
    private var selected = 0
    private val tabViews = ArrayList<TextView>()
    private lateinit var page: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = savedInstanceState?.getInt(KEY_TAB) ?: 0

        val bar = column().apply { setBackgroundColor(DARK) }
        bar.addView(text("CodeAssist Terminal", 19f, Color.WHITE).apply { setPadding(dp(16), dp(14), dp(16), dp(10)) })
        val tabs = LinearLayout(this)
        tabNames.forEachIndexed { index, name ->
            val tab = text(name, 14f, Color.WHITE).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener { show(index) }
            }
            tabViews.add(tab)
            tabs.addView(tab, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        bar.addView(tabs)

        page = column().apply { setPadding(dp(16), dp(8), dp(16), dp(24)) }
        scroll = ScrollView(this).apply {
            setBackgroundColor(PAGE)
            addView(page, MATCH_PARENT, WRAP_CONTENT)
        }

        val root = column().apply {
            setBackgroundColor(DARK)
            // Keeps the content clear of the system bars on edge-to-edge devices.
            fitsSystemWindows = true
        }
        root.addView(bar, MATCH_PARENT, WRAP_CONTENT)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        show(selected)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, selected)
    }

    private fun show(index: Int) {
        selected = index
        tabViews.forEachIndexed { i, tab ->
            tab.alpha = if (i == index) 1f else 0.55f
            tab.typeface = if (i == index) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        page.removeAllViews()
        scroll.scrollTo(0, 0)
        when (index) {
            0 -> guide()
            1 -> links()
            else -> licences()
        }
    }

    private fun guide() {
        title()
        card().apply {
            addView(heading("Get started"))
            AppContent.startSteps.forEachIndexed { i, step -> addView(body("${i + 1}. $step")) }
        }
        card().apply {
            addView(heading("Connect ADB (wireless debugging)"))
            addView(body(AppContent.ADB_INTRO))
        }
        AppContent.adbSteps.forEachIndexed { i, step ->
            card().apply {
                addView(heading("${i + 1}. ${step.title}"))
                addView(body(step.text))
                addView(picture(step.image))
            }
        }
        card().addView(body(AppContent.ADB_AFTER))
    }

    private fun links() {
        title()
        card().apply {
            addView(heading("Links"))
            AppContent.projectLinks.forEach { addView(link(it)) }
        }
    }

    private fun licences() {
        AppContent.notices.forEach { notice ->
            card().apply {
                addView(heading(notice.name))
                addView(body(notice.text).apply { setTextIsSelectable(true) })
            }
        }
        card().apply {
            val full = body("").apply {
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                visibility = View.GONE
            }
            val toggle = heading("Show the Apache License 2.0 text")
            toggle.setOnClickListener {
                val opening = full.visibility != View.VISIBLE
                if (opening && full.text.length == 0) {
                    full.text = resources.openRawResource(R.raw.apache_license).bufferedReader().use { it.readText() }
                }
                full.visibility = if (opening) View.VISIBLE else View.GONE
                toggle.text = if (opening) "Hide the licence text" else "Show the Apache License 2.0 text"
            }
            addView(toggle)
            addView(full)
        }
    }

    private fun title() {
        page.addView(centered("CAT", 44f, TEXT, bold = true).apply { setPadding(0, dp(20), 0, 0) })
        page.addView(centered("CodeAssist Terminal", 18f, TEXT, bold = true))
        page.addView(
            centered("A terminal for CodeAssist's bottom panel.", 14f, MUTED, bold = false)
                .apply { setPadding(0, dp(8), 0, dp(12)) }
        )
    }

    /** The screenshot named [name] in res/drawable-nodpi, or a box that says which file is missing. */
    private fun picture(name: String): View {
        val id = drawableId(name)
        val params = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        if (id == 0) {
            return centered("Picture: $name", 13f, MUTED, bold = false).apply {
                minHeight = dp(120)
                gravity = Gravity.CENTER
                background = rounded(PAGE).apply { setStroke(dp(1), MUTED, dp(6).toFloat(), dp(4).toFloat()) }
                layoutParams = params
            }
        }
        return ImageView(this).apply {
            setImageResource(id)
            adjustViewBounds = true
            contentDescription = name
            layoutParams = params
        }
    }

    /** A title with the GitHub logo (res/drawable-nodpi/github_logo) under it; the whole row opens the link. */
    private fun link(link: AppContent.Link): View = column().apply {
        setPadding(0, dp(10), 0, dp(10))
        isClickable = true
        isFocusable = true
        setOnClickListener { open(link.url) }
        addView(body(link.title))
        val logo = drawableId("github_logo")
        if (logo == 0) {
            addView(text("GitHub ↗", 20f, TEXT).apply { typeface = Typeface.DEFAULT_BOLD })
        } else {
            addView(
                ImageView(context).apply {
                    setImageResource(logo)
                    adjustViewBounds = true
                    scaleType = ImageView.ScaleType.FIT_START
                    contentDescription = "Open on GitHub"
                },
                LinearLayout.LayoutParams(WRAP_CONTENT, dp(30)),
            )
        }
    }

    // Looked up by name so that pictures can be added later without changing the code.
    private fun drawableId(name: String): Int = resources.getIdentifier(name, "drawable", packageName)

    private fun open(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show()
        }
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    /** Adds a new white card to the page and returns it. */
    private fun card(): LinearLayout {
        val card = column().apply {
            setPadding(dp(16), dp(12), dp(16), dp(14))
            background = rounded(Color.WHITE)
            elevation = dp(2).toFloat()
        }
        val params = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) }
        page.addView(card, params)
        return card
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }

    private fun heading(value: String) = text(value, 16f, TEXT).apply {
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun body(value: String) = text(value, 14f, MUTED).apply { setPadding(0, dp(3), 0, dp(3)) }

    private fun centered(value: String, size: Float, color: Int, bold: Boolean) = text(value, size, color).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        if (bold) typeface = Typeface.DEFAULT_BOLD
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    private fun text(value: String, size: Float, color: Int) = TextView(this).apply {
        this.text = value
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val KEY_TAB = "tab"
        val DARK = Color.rgb(0x1A, 0x1D, 0x20)
        val PAGE = Color.rgb(0xF0, 0xF0, 0xF2)
        val TEXT = Color.rgb(0x16, 0x18, 0x1C)
        val MUTED = Color.rgb(0x5C, 0x63, 0x6B)
    }
}
