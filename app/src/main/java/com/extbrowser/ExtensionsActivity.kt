package com.extbrowser

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import java.io.File
import java.io.FileOutputStream

class ExtensionsActivity : AppCompatActivity() {

    private lateinit var runtime: GeckoRuntime
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private lateinit var adapter: ExtAdapter
    private val items = mutableListOf<InstalledExtension>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_extensions)
        runtime = App.of(this).runtime

        findViewById<ImageButton>(R.id.btn_back).setOnClickListener { finish() }
        listView = findViewById(R.id.ext_list)
        emptyView = findViewById(R.id.empty)

        adapter = ExtAdapter()
        listView.adapter = adapter

        findViewById<Button>(R.id.btn_add_url).setOnClickListener { promptInstallUrl() }
        findViewById<Button>(R.id.btn_add_file).setOnClickListener { pickFile() }
        findViewById<Button>(R.id.btn_add_recommended).setOnClickListener { showRecommended() }

        refresh()
    }

    override fun onResume() {
        super.onResume()
        syncFromRuntime()
    }

    private fun refresh() {
        items.clear()
        items.addAll(ExtensionStore.list(this))
        adapter.notifyDataSetChanged()
        emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun syncFromRuntime() {
        // Pull installed extensions from Gecko so list reflects reality.
        try {
            runtime.webExtensionController.list().accept({ list ->
                if (list == null) return@accept
                runOnUiThread {
                    for (ext in list) {
                        val meta = ext.metaData
                        ExtensionStore.upsert(
                            this,
                            InstalledExtension(
                                id = ext.id ?: "",
                                name = meta?.name ?: meta?.description ?: ext.id ?: "Extension",
                                location = ExtensionStore.list(this).find { it.id == ext.id }?.location ?: "",
                                enabled = meta?.enabled != false,
                                version = meta?.version ?: ""
                            )
                        )
                    }
                    refresh()
                }
            }, { /* ignore */ })
        } catch (_: Throwable) {
            refresh()
        }
    }

    private fun promptInstallUrl() {
        val input = EditText(this).apply {
            hint = "https://addons.mozilla.org/.../latest.xpi"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.install_from_url)
            .setView(input)
            .setPositiveButton("Install") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty()) installFromLocation(url)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showRecommended() {
        try {
            val names = arrayOf(
                "uBlock Origin (ad blocker)",
                "Video DownloadHelper (video downloader)",
                "Dark Reader (dark mode)",
                "Privacy Badger (tracker blocker)",
                "Decentraleyes",
                "Bitwarden Password Manager"
            )
            val urls = arrayOf(
                "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi",
                "https://addons.mozilla.org/firefox/downloads/latest/video-downloadhelper/latest.xpi",
                "https://addons.mozilla.org/firefox/downloads/latest/darkreader/latest.xpi",
                "https://addons.mozilla.org/firefox/downloads/latest/privacy-badger17/latest.xpi",
                "https://addons.mozilla.org/firefox/downloads/latest/decentraleyes/latest.xpi",
                "https://addons.mozilla.org/firefox/downloads/latest/bitwarden-password-manager/latest.xpi"
            )
            AlertDialog.Builder(this)
                .setTitle(R.string.recommended)
                .setItems(names) { _, which ->
                    try { installFromLocation(urls[which]) }
                    catch (e: Throwable) { onInstallError(e) }
                }
                .setNegativeButton("Cancel", null)
                .show()
        } catch (e: Throwable) {
            android.util.Log.e("ExtBrowser", "showRecommended failed", e)
            toast("Could not open list: ${e.message}")
        }
    }

    private fun pickFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/x-xpinstall", "application/zip", "application/octet-stream"))
        }
        startActivityForResult(intent, REQ_PICK_XPI)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_XPI && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            installFromPickedUri(uri)
        }
    }

    private fun installFromPickedUri(uri: android.net.Uri) {
        try {
            val dir = File(cacheDir, "extensions").apply { mkdirs() }
            val outFile = File(dir, "addon-${System.currentTimeMillis()}.xpi")
            contentResolver.openInputStream(uri).use { input ->
                FileOutputStream(outFile).use { output ->
                    if (input == null) throw IllegalArgumentException("Cannot open file")
                    input.copyTo(output)
                }
            }
            installFromLocation("file://${outFile.absolutePath}", display = uri.lastPathSegment ?: "local .xpi")
        } catch (e: Exception) {
            onInstallError(e)
        }
    }

    private fun installFromLocation(location: String, display: String = location) {
        toast(getString(R.string.installing))
        android.util.Log.i("ExtBrowser", "Installing extension from: $location")
        try {
            runtime.webExtensionController.install(location).accept(
                { ext ->
                    android.util.Log.i("ExtBrowser", "Install success: ${ext?.id}")
                    runOnUiThread { onInstalled(ext, location) }
                },
                { err ->
                    android.util.Log.e("ExtBrowser", "Install failed", err)
                    runOnUiThread { onInstallError(err) }
                }
            )
        } catch (e: Throwable) {
            android.util.Log.e("ExtBrowser", "Install threw", e)
            onInstallError(e)
        }
    }

    private fun onInstalled(ext: WebExtension?, location: String) {
        runOnUiThread {
            if (ext == null) {
                toast(getString(R.string.install_failed, "unknown"))
                return@runOnUiThread
            }
            val meta = ext.metaData
            val rec = InstalledExtension(
                id = ext.id ?: location,
                name = meta?.name ?: meta?.description ?: ext.id ?: "Extension",
                location = location,
                enabled = meta?.enabled != false,
                version = meta?.version ?: ""
            )
            ExtensionStore.upsert(this, rec)
            toast(getString(R.string.install_ok))
            refresh()
        }
    }

    private fun onInstallError(err: Throwable?) {
        runOnUiThread {
            val msg = err?.message ?: err?.javaClass?.simpleName ?: "unknown error"
            Toast.makeText(this, getString(R.string.install_failed, msg), Toast.LENGTH_LONG).show()
        }
    }

    private fun uninstall(item: InstalledExtension) {
        runtime.webExtensionController.list().accept({ list ->
            val ext = list?.firstOrNull { it.id == item.id }
            if (ext != null) {
                runtime.webExtensionController.uninstall(ext).accept({
                    runOnUiThread {
                        ExtensionStore.remove(this, item.id)
                        refresh()
                    }
                }, { err ->
                    runOnUiThread {
                        ExtensionStore.remove(this, item.id)
                        refresh()
                        if (err != null) toast("Removed local record (${err.message})")
                    }
                })
            } else {
                runOnUiThread {
                    ExtensionStore.remove(this, item.id)
                    refresh()
                }
            }
        }, { err ->
            runOnUiThread {
                ExtensionStore.remove(this, item.id)
                refresh()
                toast("Removed local record (${err?.message ?: ""})")
            }
        })
    }

    private fun setEnabled(item: InstalledExtension, enabled: Boolean) {
        runtime.webExtensionController.list().accept({ list ->
            val ext = list?.firstOrNull { it.id == item.id }
            if (ext == null) {
                runOnUiThread {
                    ExtensionStore.setEnabled(this, item.id, enabled)
                    refresh()
                }
                return@accept
            }
            val action = if (enabled) {
                runtime.webExtensionController.enable(ext, 0)
            } else {
                runtime.webExtensionController.disable(ext, 0)
            }
            action.accept({
                runOnUiThread {
                    ExtensionStore.setEnabled(this, item.id, enabled)
                    refresh()
                }
            }, { err ->
                runOnUiThread { toast("Failed: ${err?.message}") }
            })
        }, { err -> runOnUiThread { toast("Failed: ${err?.message}") } })
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private inner class ExtAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: LayoutInflater.from(this@ExtensionsActivity)
                .inflate(R.layout.item_extension, parent, false)
            val item = items[position]
            v.findViewById<TextView>(R.id.ext_name).text = item.name
            v.findViewById<TextView>(R.id.ext_detail).text =
                "${if (item.enabled) getString(R.string.enabled) else getString(R.string.disabled)}  ${item.version}  ${item.id}".trim()
            val toggle = v.findViewById<Button>(R.id.btn_toggle)
            toggle.text = if (item.enabled) getString(R.string.disable) else getString(R.string.enable)
            toggle.setOnClickListener { setEnabled(item, !item.enabled) }
            v.findViewById<Button>(R.id.btn_remove).setOnClickListener {
                AlertDialog.Builder(this@ExtensionsActivity)
                    .setMessage("Remove ${item.name}?")
                    .setPositiveButton(R.string.remove) { _, _ -> uninstall(item) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            return v
        }
    }

    companion object {
        private const val REQ_PICK_XPI = 1001
    }
}
