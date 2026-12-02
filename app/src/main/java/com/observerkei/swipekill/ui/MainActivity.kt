package com.observerkei.swipekill.ui

import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.observerkei.swipekill.R
import com.observerkei.swipekill.config.ConfigCodec
import com.observerkei.swipekill.config.ModuleConfig
import com.observerkei.swipekill.databinding.ActivityMainBinding
import com.observerkei.swipekill.databinding.DialogAddPackageBinding
import com.observerkei.swipekill.util.ModuleStatus
import com.observerkei.swipekill.util.ThemeHelper
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: AppListViewModel by viewModels()
    private lateinit var adapter: AppListAdapter

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { exportConfig(it) }
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { importConfig(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Ensure theme is applied before inflating views
        ThemeHelper.applySaved(this)
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        setupList()
        setupSearch()
        setupWorkMode()
        setupRefresh()
        setupApplyFab()
        observeState()
        updateModuleStatus()
    }

    override fun onResume() {
        super.onResume()
        updateModuleStatus()
    }

    private fun setupList() {
        adapter = AppListAdapter(
            onItemClick = { app ->
                // Adapter refreshes only the checkbox of the clicked row
                viewModel.togglePackage(app.packageName)
            },
            isSelected = { pkg -> viewModel.isDraftSelected(pkg) }
        )
        binding.appList.layoutManager = LinearLayoutManager(this)
        binding.appList.adapter = adapter
        // Cross-fade on row change makes icons flash; rows are updated in place instead
        (binding.appList.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    private fun setupSearch() {
        binding.searchEditText.doAfterTextChanged { text ->
            viewModel.setSearchQuery(text?.toString() ?: "")
        }
    }

    private fun setupWorkMode() {
        binding.workModeToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            when (checkedId) {
                R.id.btnWhitelist -> viewModel.setWorkMode(ModuleConfig.WorkMode.WHITELIST)
                R.id.btnBlacklist -> viewModel.setWorkMode(ModuleConfig.WorkMode.BLACKLIST)
            }
        }
        syncWorkModeToggle(viewModel.currentConfig().workMode)
    }

    private fun syncWorkModeToggle(mode: ModuleConfig.WorkMode) {
        val id = if (mode == ModuleConfig.WorkMode.WHITELIST) R.id.btnWhitelist else R.id.btnBlacklist
        if (binding.workModeToggle.checkedButtonId != id) {
            binding.workModeToggle.check(id)
        }
    }

    private fun setupRefresh() {
        binding.swipeRefresh.setOnRefreshListener {
            viewModel.refresh()
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            viewModel.filteredApps.collectLatest { list ->
                adapter.submitList(list)
            }
        }
        lifecycleScope.launch {
            viewModel.isLoading.collectLatest { loading ->
                binding.swipeRefresh.isRefreshing = loading
            }
        }
        lifecycleScope.launch {
            // Pull-to-refresh replaces the config with the hook-side one
            viewModel.config.collectLatest { cfg ->
                syncWorkModeToggle(cfg.workMode)
            }
        }
        lifecycleScope.launch {
            viewModel.selectionRefresh.collectLatest {
                adapter.refreshSelection()
            }
        }
    }


    private fun setupApplyFab() {
        binding.fabApply.setOnClickListener {
            val ok = viewModel.applyConfigToHook()
            if (ok) {
                Toast.makeText(this, R.string.apply_config_success, Toast.LENGTH_SHORT).show()
                binding.fabApply.hide()
            } else {
                Toast.makeText(this, R.string.apply_config_failed, Toast.LENGTH_SHORT).show()
                binding.fabApply.show()
            }
        }
        lifecycleScope.launch {
            viewModel.needsApply.collectLatest { needs ->
                if (needs) binding.fabApply.show() else binding.fabApply.hide()
            }
        }
    }

    private fun updateModuleStatus() {
        // Kill uses AMS in system_server — Root is NOT required.
        // Only LSPosed activation matters for module function.
        val xposed = ModuleStatus.isXposedActive()
        if (xposed) {
            binding.statusText.text = getString(R.string.module_status_enabled)
            binding.statusText.setTextColor(getColor(R.color.status_enabled))
        } else {
            binding.statusText.text = getString(R.string.module_status_lsposed_disabled)
            binding.statusText.setTextColor(getColor(R.color.status_disabled))
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        updateThemeIcon(menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        updateThemeIcon(menu)
        menu.findItem(R.id.action_logging)?.isChecked = viewModel.currentConfig().loggingEnabled
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_theme -> {
                val next = ThemeHelper.cycle(this)
                updateThemeIcon(binding.toolbar.menu)
                val message = when (next) {
                    ThemeHelper.Mode.DAY -> getString(R.string.theme_day)
                    ThemeHelper.Mode.NIGHT -> getString(R.string.theme_night)
                    ThemeHelper.Mode.SYSTEM -> getString(R.string.theme_system)
                }
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                // Activity will recreate automatically when night mode changes
                true
            }
            R.id.action_add_package -> {
                showAddPackageDialog()
                true
            }
            R.id.action_export -> {
                exportLauncher.launch("swipe-kill-config.json")
                true
            }
            R.id.action_import -> {
                importLauncher.launch(arrayOf("application/json", "text/*"))
                true
            }
            R.id.action_logging -> {
                val enable = !item.isChecked
                item.isChecked = enable
                viewModel.setLoggingEnabled(enable)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun updateThemeIcon(menu: Menu?) {
        val item = menu?.findItem(R.id.action_theme) ?: return
        val iconRes = when (ThemeHelper.getMode(this)) {
            ThemeHelper.Mode.DAY -> R.drawable.ic_theme_day
            ThemeHelper.Mode.NIGHT -> R.drawable.ic_theme_night
            ThemeHelper.Mode.SYSTEM -> R.drawable.ic_theme_system
        }
        item.setIcon(iconRes)
    }

    private fun showAddPackageDialog() {
        val dialogBinding = DialogAddPackageBinding.inflate(layoutInflater)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.add_package_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.add) { _, _ ->
                val pkg = dialogBinding.packageInput.text?.toString()?.trim() ?: ""
                if (viewModel.addManualPackage(pkg)) {
                    Toast.makeText(this, R.string.package_added, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.invalid_package, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun exportConfig(uri: Uri) {
        try {
            val json = ConfigCodec.encodeJson(viewModel.currentConfig())
            contentResolver.openOutputStream(uri)?.use { os ->
                os.write(json.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Exported", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importConfig(uri: Uri) {
        try {
            val json = contentResolver.openInputStream(uri)?.use { ins ->
                BufferedReader(InputStreamReader(ins)).readText()
            } ?: return
            val result = ConfigCodec.decodeJson(json)
            result.onSuccess { config ->
                viewModel.importConfig(config)
                Toast.makeText(this, "Imported", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(this, "Invalid config: ${it.message}", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
