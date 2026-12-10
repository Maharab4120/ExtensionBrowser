package com.extbrowser

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.mozilla.geckoview.*

class MainActivity : AppCompatActivity() {

    private data class Tab(
        val session: GeckoSession,
        var title: String = "New tab",
        var url: String = "about:blank"
    )

    private lateinit var geckoView: GeckoView
    private lateinit var runtime: GeckoRuntime
    private lateinit var urlBar: EditText
    private lateinit var progress: ProgressBar
    private lateinit var homePanel: View
    private lateinit var shortcutsGrid: GridView
    private lateinit var tabCountView: TextView

    private val tabs = mutableListOf<Tab>()
    private var currentTabIndex = 0
    private var canGoBackNow = false
    private val shortcuts = mutableListOf<Shortcut>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        geckoView = findViewById(R.id.gecko_view)
        urlBar = findViewById(R.id.url_bar)
        progress = findViewById(R.id.progress)
        homePanel = findViewById(R.id.home_panel)
        shortcutsGrid = findViewById(R.id.shortcuts_grid)
        tabCountView = findViewById(R.id.tab_count)

        runtime = GeckoRuntime.getDefault(this)

        findViewById<ImageButton>(R.id.btn_back).setOnClickListener {
            when {
                homePanel.visibility == View.VISIBLE -> showHome(false)
                canGoBackNow -> currentSession().goBack()
                tabs.size > 1 -> closeTab(currentTabIndex)
                else -> finish()
            }
        }
        findViewById<ImageButton>(R.id.btn_forward).setOnClickListener { currentSession().goForward() }
        findViewById<ImageButton>(R.id.btn_reload).setOnClickListener { currentSession().reload() }
        findViewById<ImageButton>(R.id.btn_home).setOnClickListener { showHome(true) }
        findViewById<ImageButton>(R.id.btn_go).setOnClickListener { go() }
        findViewById<ImageButton>(R.id.btn_menu).setOnClickListener { showMenu() }
        findViewById<View>(R.id.btn_tabs).setOnClickListener { showTabsDialog() }
        tabCountView.setOnClickListener { showTabsDialog() }

        urlBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_SEARCH) {
                go(); true
            } else false
        }

        setupShortcuts()

        val start = intent?.dataString?.takeIf { it.startsWith("http") }
        if (start != null) {
            createTab(start)
        } else {
            createTab(null)
            showHome(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = intent.dataString
        if (!url.isNullOrBlank() && url.startsWith("http")) {
            createTab(url)
        }
    }

    private fun currentSession(): GeckoSession = tabs[currentTabIndex].session
    private fun currentTab(): Tab = tabs[currentTabIndex]

    private fun createTab(url: String?, switchTo: Boolean = true): Tab {
        val settings = GeckoSessionSettings.Builder()
            .useTrackingProtection(true)
            .build()
        val s = GeckoSession(settings)
        attachDelegates(s)
        s.open(runtime)

        val tab = Tab(session = s, url = url ?: "about:blank")
        tabs.add(tab)

        if (switchTo) {
            currentTabIndex = tabs.lastIndex
            geckoView.setSession(s)
            showHome(url == null)
            if (url != null) {
                urlBar.setText(url)
                s.loadUri(url)
            } else {
                urlBar.setText("")
            }
        } else if (url != null) {
            s.loadUri(url)
        }
        updateTabCount()
        return tab
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        currentTabIndex = index
        val tab = tabs[index]
        geckoView.setSession(tab.session)
        canGoBackNow = false // will be updated by navigation events; safe default
        val url = tab.url
        if (url.isBlank() || url == "about:blank") {
            showHome(true)
        } else {
            showHome(false)
            urlBar.setText(url)
        }
        // ask session to refresh canGoBack state by reloading metadata via no-op; not available.
        // We'll track canGoBack via delegate callbacks as user navigates.
        updateTabCount()
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        if (tabs.size == 1) {
            // keep one tab, just go home
            tabs[0].url = "about:blank"
            tabs[0].title = "New tab"
            showHome(true)
            urlBar.setText("")
            try { tabs[0].session.loadUri("about:blank") } catch (_: Throwable) {}
            updateTabCount()
            return
        }
        val closing = tabs.removeAt(index)
        try { closing.session.close() } catch (_: Throwable) {}
        if (currentTabIndex >= tabs.size) currentTabIndex = tabs.lastIndex
        if (currentTabIndex < 0) currentTabIndex = 0
        switchToTab(currentTabIndex)
    }

    private fun updateTabCount() {
        tabCountView.text = tabs.size.toString()
    }

    private fun showTabsDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_tabs, null)
        val list = view.findViewById<ListView>(R.id.tabs_list)
        val title = view.findViewById<TextView>(R.id.tabs_title)
        val newTabBtn = view.findViewById<TextView>(R.id.btn_new_tab)
        title.text = "Tabs (${tabs.size})"

        val dialog = AlertDialog.Builder(this)
            .setView(view)
            .create()

        fun render() {
            title.text = "Tabs (${tabs.size})"
            list.adapter = object : BaseAdapter() {
                override fun getCount() = tabs.size
                override fun getItem(position: Int) = tabs[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = convertView ?: LayoutInflater.from(this@MainActivity).inflate(R.layout.item_tab, parent, false)
                    val tab = tabs[position]
                    val t = v.findViewById<TextView>(R.id.tab_title)
                    val u = v.findViewById<TextView>(R.id.tab_url)
                    val info = v.findViewById<View>(R.id.tab_info)
                    val close = v.findViewById<ImageButton>(R.id.btn_close_tab)

                    val isCurrent = position == currentTabIndex
                    t.text = (if (isCurrent) "● " else "") + tab.title.ifBlank { "New tab" }
                    t.setTextColor(if (isCurrent) 0xFF7CC7A5.toInt() else 0xFFF2F4F7.toInt())
                    val url = tab.url.takeIf { it.isNotBlank() && it != "about:blank" } ?: "Home"
                    u.text = url
                    u.setTextColor(0xFFA7B0BD.toInt())

                    info.setOnClickListener {
                        switchToTab(position)
                        dialog.dismiss()
                    }
                    close.setOnClickListener {
                        val wasCurrent = position == currentTabIndex
                        closeTab(position)
                        if (tabs.isEmpty()) {
                            dialog.dismiss()
                        } else if (wasCurrent || tabs.size == 1) {
                            dialog.dismiss()
                        } else {
                            render()
                        }
                    }
                    return v
                }
            }
        }

        newTabBtn.setOnClickListener {
            createTab(null)
            dialog.dismiss()
        }

        render()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF1C2026.toInt()))
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setGravity(android.view.Gravity.BOTTOM)
        dialog.show()
    }

    private fun attachDelegates(s: GeckoSession) {
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                val tab = tabs.find { it.session == session } ?: return
                val u = url ?: return
                tab.url = u
                if (session == currentSessionSafe()) {
                    runOnUiThread {
                        if (u != "about:blank") {
                            urlBar.setText(u)
                            showHome(false)
                        }
                    }
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                if (session == currentSessionSafe()) canGoBackNow = canGoBack
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny>? {
                val uri = request.uri ?: return null
                val ok = uri.startsWith("http://") || uri.startsWith("https://") ||
                    uri.startsWith("about:") || uri.startsWith("moz-extension:") ||
                    uri.startsWith("data:") || uri.startsWith("blob:")
                if (ok) return null
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) } catch (_: Exception) {}
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val tab = createTab(uri)
                return GeckoResult.fromValue(tab.session)
            }
        }

        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                val tab = tabs.find { it.session == session }
                if (tab != null) tab.url = url
                if (session == currentSessionSafe()) runOnUiThread {
                    progress.visibility = View.VISIBLE
                    progress.progress = 5
                    if (url != "about:blank") {
                        urlBar.setText(url)
                        showHome(false)
                    }
                }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                if (session == currentSessionSafe()) runOnUiThread {
                    progress.visibility = View.GONE
                    progress.progress = 0
                }
            }

            override fun onProgressChange(session: GeckoSession, pageProgress: Int) {
                if (session == currentSessionSafe()) runOnUiThread {
                    progress.progress = pageProgress
                    progress.visibility = if (pageProgress in 1..99) View.VISIBLE else View.GONE
                }
            }
        }

        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                val tab = tabs.find { it.session == session } ?: return
                if (!title.isNullOrBlank()) tab.title = title
            }
        }

        s.promptDelegate = object : GeckoSession.PromptDelegate {
            override fun onAlertPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.AlertPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                runOnUiThread {
                    AlertDialog.Builder(this@MainActivity)
                        .setMessage(prompt.message)
                        .setPositiveButton(android.R.string.ok) { _, _ -> r.complete(prompt.dismiss()) }
                        .setOnCancelListener { r.complete(prompt.dismiss()) }
                        .show()
                }
                return r
            }

            override fun onTextPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.TextPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val input = EditText(this@MainActivity).apply { setText(prompt.defaultValue ?: "") }
                runOnUiThread {
                    AlertDialog.Builder(this@MainActivity)
                        .setMessage(prompt.message)
                        .setView(input)
                        .setPositiveButton(android.R.string.ok) { _, _ -> r.complete(prompt.confirm(input.text.toString())) }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> r.complete(prompt.dismiss()) }
                        .setOnCancelListener { r.complete(prompt.dismiss()) }
                        .show()
                }
                return r
            }

            override fun onButtonPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.ButtonPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                runOnUiThread {
                    AlertDialog.Builder(this@MainActivity)
                        .setMessage(prompt.message)
                        .setPositiveButton(android.R.string.ok) { _, _ -> r.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE)) }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> r.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }
                        .setOnCancelListener { r.complete(prompt.dismiss()) }
                        .show()
                }
                return r
            }
        }
    }

    private fun currentSessionSafe(): GeckoSession? = tabs.getOrNull(currentTabIndex)?.session

    private fun setupShortcuts() {
        shortcuts.clear()
        shortcuts.addAll(ShortcutStore.load(this))
        refreshShortcuts()
        shortcutsGrid.setOnItemClickListener { _, _, position, _ ->
            val item = adapterItems()[position]
            if (item == null) promptAddShortcut() else load(item.url)
        }
        shortcutsGrid.setOnItemLongClickListener { _, _, position, _ ->
            val item = adapterItems()[position] ?: return@setOnItemLongClickListener true
            AlertDialog.Builder(this)
                .setTitle(item.name)
                .setItems(arrayOf("Open", "Edit", "Remove")) { _, which ->
                    when (which) {
                        0 -> load(item.url)
                        1 -> promptEditShortcut(item)
                        2 -> { ShortcutStore.remove(this, item.url); setupShortcuts() }
                    }
                }.show()
            true
        }
    }

    private fun adapterItems(): List<Shortcut?> = shortcuts.toList() + listOf(null)

    private fun refreshShortcuts() {
        val items = adapterItems()
        shortcutsGrid.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = convertView ?: LayoutInflater.from(this@MainActivity).inflate(R.layout.item_shortcut, parent, false)
                val item = items[position]
                val icon = v.findViewById<TextView>(R.id.shortcut_icon)
                val name = v.findViewById<TextView>(R.id.shortcut_name)
                if (item == null) {
                    icon.text = "+"
                    name.text = "Add shortcut"
                } else {
                    icon.text = item.name.firstOrNull()?.uppercase() ?: "?"
                    name.text = item.name
                }
                return v
            }
        }
    }

    private fun promptAddShortcut(prefillName: String = "", prefillUrl: String = "") {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val nameInput = EditText(this).apply { hint = "Name (e.g. YouTube)"; setText(prefillName) }
        val urlInput = EditText(this).apply { hint = "URL (e.g. https://m.youtube.com)"; setText(prefillUrl) }
        container.addView(nameInput)
        container.addView(urlInput)
        AlertDialog.Builder(this)
            .setTitle("Add shortcut")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val name = nameInput.text.toString().trim()
                var url = urlInput.text.toString().trim()
                if (name.isEmpty() || url.isEmpty()) {
                    Toast.makeText(this, "Name and URL required", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
                ShortcutStore.add(this, Shortcut(name, url))
                setupShortcuts()
                Toast.makeText(this, "Shortcut saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptEditShortcut(item: Shortcut) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val nameInput = EditText(this).apply { hint = "Name"; setText(item.name) }
        val urlInput = EditText(this).apply { hint = "URL"; setText(item.url) }
        container.addView(nameInput)
        container.addView(urlInput)
        AlertDialog.Builder(this)
            .setTitle("Edit shortcut")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val name = nameInput.text.toString().trim()
                var url = urlInput.text.toString().trim()
                if (name.isEmpty() || url.isEmpty()) return@setPositiveButton
                if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
                ShortcutStore.remove(this, item.url)
                ShortcutStore.add(this, Shortcut(name, url))
                setupShortcuts()
            }
            .setNeutralButton("Remove") { _, _ ->
                ShortcutStore.remove(this, item.url)
                setupShortcuts()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showHome(show: Boolean) {
        homePanel.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            urlBar.setText("")
            setupShortcuts()
        }
    }

    private fun showMenu() {
        val items = arrayOf(
            "New tab",
            "Add shortcut",
            "Extensions (install .xpi)",
            "Desktop site",
            "Mobile site"
        )
        AlertDialog.Builder(this).setItems(items) { _, which ->
            when (which) {
                0 -> createTab(null)
                1 -> promptAddShortcut(prefillUrl = currentUrlOrEmpty())
                2 -> startActivity(Intent(this, ExtensionsActivity::class.java))
                3 -> { currentSession().settings.userAgentMode = GeckoSessionSettings.USER_AGENT_MODE_DESKTOP; currentSession().reload(); showHome(false) }
                4 -> { currentSession().settings.userAgentMode = GeckoSessionSettings.USER_AGENT_MODE_MOBILE; currentSession().reload(); showHome(false) }
            }
        }.show()
    }

    private fun currentUrlOrEmpty(): String {
        val t = urlBar.text.toString().trim()
        return if (t.startsWith("http://") || t.startsWith("https://")) t else ""
    }

    private fun go() {
        val t = urlBar.text.toString().trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") || t.startsWith("about:") -> t
            t.contains(" ") -> SEARCH + Uri.encode(t)
            t.contains(".") -> "https://$t"
            else -> SEARCH + Uri.encode(t)
        }
        load(url)
    }

    private fun load(url: String) {
        showHome(false)
        urlBar.setText(url)
        currentSession().loadUri(url)
        currentTab().url = url
    }

    override fun onBackPressed() {
        when {
            homePanel.visibility == View.VISIBLE && (currentTab().url == "about:blank" || currentTab().url.isBlank()) -> {
                if (tabs.size > 1) closeTab(currentTabIndex) else super.onBackPressed()
            }
            homePanel.visibility == View.VISIBLE -> showHome(false)
            canGoBackNow -> currentSession().goBack()
            tabs.size > 1 -> closeTab(currentTabIndex)
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            for (t in tabs) {
                try { t.session.close() } catch (_: Throwable) {}
            }
            tabs.clear()
        }
        super.onDestroy()
    }

    companion object {
        private const val SEARCH = "https://duckduckgo.com/?q="
    }
}
