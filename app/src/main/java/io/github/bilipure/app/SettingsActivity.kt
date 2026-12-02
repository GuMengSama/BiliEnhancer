package io.github.bilipure.app

import android.app.Activity
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.bilipure.R
import io.github.bilipure.core.Category
import io.github.bilipure.core.Contract
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.DiagnosticsCodec
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features

/** Switches generated from [Features.all], grouped by category, backed by the framework's remote preferences. */
class SettingsActivity : Activity() {
    private class Row(val feature: Feature, val toggle: Switch)

    private lateinit var status: TextView
    private lateinit var hint: TextView
    private val rows = ArrayList<Row>()
    private val onChannelChanged = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        applyInsets(findViewById(R.id.root))
        status = findViewById(R.id.framework_status)
        hint = findViewById(R.id.framework_hint)
        buildRows(findViewById(R.id.features))
        showDiagnostics(findViewById(R.id.diagnostics))
        ConfigChannel.addListener(onChannelChanged)
        render()
    }

    override fun onStart() {
        super.onStart()
        ConfigChannel.start(this)
        render()
    }

    override fun onDestroy() {
        ConfigChannel.removeListener(onChannelChanged)
        super.onDestroy()
    }

    private fun buildRows(container: ViewGroup) {
        val inflater = LayoutInflater.from(this)
        for (category in Category.entries) {
            val features = Features.all.filter { it.category == category }
            if (features.isEmpty()) continue
            val header = inflater.inflate(R.layout.item_section, container, false) as TextView
            header.setText(categoryTitle(category))
            container.addView(header)
            for (feature in features) {
                val row = inflater.inflate(R.layout.item_feature, container, false)
                row.findViewById<TextView>(R.id.title).text = feature.title
                row.findViewById<TextView>(R.id.summary).text = feature.summary
                val toggle = row.findViewById<Switch>(R.id.toggle)
                row.setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
                toggle.setOnCheckedChangeListener { _, checked -> save(feature, checked) }
                rows.add(Row(feature, toggle))
                container.addView(row)
            }
        }
    }

    /** Header text, and every switch shows the stored value, or is disabled when there is no framework. */
    private fun render() {
        val info = ConfigChannel.frameworkInfo()
        val prefs = if (info == null) null else ConfigChannel.prefs()
        if (info != null && prefs != null) {
            status.text = getString(R.string.framework_connected, info.name, info.version, info.api)
            hint.setText(R.string.framework_connected_hint)
        } else {
            status.setText(R.string.framework_disconnected)
            hint.setText(R.string.framework_disconnected_hint)
        }
        for (row in rows) {
            row.toggle.setOnCheckedChangeListener(null)
            row.toggle.isEnabled = prefs != null
            row.toggle.isChecked = prefs?.getBoolean(row.feature.key, row.feature.defaultOn) ?: row.feature.defaultOn
            row.toggle.setOnCheckedChangeListener { _, checked -> save(row.feature, checked) }
        }
    }

    private fun save(feature: Feature, checked: Boolean) {
        try {
            val prefs = checkNotNull(ConfigChannel.prefs()) { getString(R.string.framework_disconnected) }
            prefs.edit().putBoolean(feature.key, checked).apply()
        } catch (t: Throwable) {
            Toast.makeText(this, getString(R.string.save_failed, t.message ?: t.javaClass.simpleName), Toast.LENGTH_LONG).show()
            render()
        }
    }

    private fun showDiagnostics(container: ViewGroup) {
        // The activity is exported, so the extra comes from anyone. It is only ever shown as plain text.
        val lines: List<String?>? = try {
            if (intent?.hasExtra(Contract.EXTRA_DIAGNOSTICS) == true) intent.getStringArrayListExtra(Contract.EXTRA_DIAGNOSTICS) else return
        } catch (_: Throwable) {
            null
        }
        container.visibility = View.VISIBLE
        container.addView(sectionHeader(container, R.string.diag_title))
        val diagnostics = DiagnosticsCodec.decode(lines)
        if (diagnostics == null) {
            container.addView(line(container, getString(R.string.diag_invalid)))
            return
        }
        fillDiagnostics(container, diagnostics)
    }

    private fun fillDiagnostics(container: ViewGroup, d: Diagnostics) {
        container.addView(line(container, getString(R.string.diag_process, d.process)))
        container.addView(line(container, getString(R.string.diag_config, d.config)))
        container.addView(sectionHeader(container, R.string.diag_adapters))
        for (a in d.adapters) {
            container.addView(line(container, getString(R.string.diag_line, adapterName(a.id), DiagnosticsText.adapter(this, a))))
        }
        container.addView(sectionHeader(container, R.string.diag_features))
        for (f in d.features) {
            val title = Features.byKey(f.key)?.title ?: f.key
            container.addView(line(container, getString(R.string.diag_line, title, DiagnosticsText.feature(this, f.status))))
        }
    }

    private fun sectionHeader(parent: ViewGroup, title: Int) =
        (LayoutInflater.from(this).inflate(R.layout.item_section, parent, false) as TextView).also { it.setText(title) }

    private fun line(parent: ViewGroup, text: String) =
        (LayoutInflater.from(this).inflate(R.layout.item_line, parent, false) as TextView).also { it.text = text }

    private fun adapterName(id: String) = when (id) {
        "moss" -> getString(R.string.adapter_moss)
        "rest" -> getString(R.string.adapter_rest)
        "kotlinx" -> getString(R.string.adapter_kotlinx)
        "method" -> getString(R.string.adapter_method)
        else -> id
    }

    private fun categoryTitle(category: Category) = when (category) {
        Category.AD -> R.string.category_ad
        Category.BLOAT -> R.string.category_bloat
        Category.POPUP -> R.string.category_popup
        Category.MISC -> R.string.category_misc
    }

    /** Targeting API 35+ draws edge to edge, so the root pads itself by the system bars. */
    private fun applyInsets(root: View) {
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = Rect()
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                bars.set(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                bars.set(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }
}
