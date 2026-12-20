// File: app/src/main/java/com/localime/app/MainActivity.kt
package com.localime.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.localime.app.data.ImeDatabaseHelper
import com.localime.app.databinding.ActivityMainBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var dbHelper: ImeDatabaseHelper
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        dbHelper = ImeDatabaseHelper.getInstance(this)

        applySystemBarInsets()
        bindActions()
        updateImeStatus()
        refreshDictStats()
    }

    override fun onResume() {
        super.onResume()
        updateImeStatus()
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }

    private fun applySystemBarInsets() {
        val baseLeft = binding.contentContainer.paddingLeft
        val baseTop = binding.contentContainer.paddingTop
        val baseRight = binding.contentContainer.paddingRight
        val baseBottom = binding.contentContainer.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val bottomBars = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(sysBars.left, sysBars.top, sysBars.right, 0)
            binding.contentContainer.setPadding(
                baseLeft,
                baseTop,
                baseRight,
                baseBottom + bottomBars.bottom
            )
            insets
        }
    }

    private fun bindActions() {
        binding.btnEnableIme.setOnClickListener {
            openInputMethodSettings()
        }

        binding.btnSwitchIme.setOnClickListener {
            showInputMethodPicker()
        }

        binding.btnClearTest.setOnClickListener {
            binding.etTestInput.text?.clear()
        }

        binding.btnImportDict.setOnClickListener {
            openDictionaryPicker()
        }

        binding.btnCleanDict.setOnClickListener {
            runAntiPoisoningCleanup()
        }
    }

    private fun openInputMethodSettings() {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.error_open_settings, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showInputMethodPicker() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (imm != null) {
            imm.showInputMethodPicker()
        } else {
            Toast.makeText(this, R.string.error_open_picker, Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun openDictionaryPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQ_CODE_IMPORT_DICT)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.dict_picker_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Using AppCompatActivity result callback to stay strictly within dependency whitelist")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CODE_IMPORT_DICT && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            importDictionary(uri)
        }
    }

    private fun importDictionary(uri: Uri) {
        setDictButtonsEnabled(false)
        binding.tvDictMessage.setText(R.string.dict_busy)

        uiScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    dbHelper.importDictionaryFromUri(this@MainActivity, uri)
                }
            }
            setDictButtonsEnabled(true)
            result.onSuccess { report ->
                binding.tvDictMessage.text = getString(
                    R.string.dict_import_success,
                    report.sourceLabel,
                    report.acceptedLexicon,
                    report.acceptedBigrams,
                    report.acceptedOpenCc,
                    report.blockedCount
                )
                refreshDictStats()
            }.onFailure { err ->
                binding.tvDictMessage.text = getString(
                    R.string.dict_import_failed,
                    err.message ?: "未知错误"
                )
            }
        }
    }

    private fun runAntiPoisoningCleanup() {
        setDictButtonsEnabled(false)
        binding.tvDictMessage.setText(R.string.dict_busy)

        uiScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    dbHelper.sanitizeAndCleanDatabase()
                }
            }
            setDictButtonsEnabled(true)
            result.onSuccess { report ->
                binding.tvDictMessage.text = getString(
                    R.string.dict_clean_success,
                    report.totalRemoved,
                    report.clampedFreqCount
                )
                refreshDictStats()
            }.onFailure { err ->
                binding.tvDictMessage.text = getString(
                    R.string.dict_clean_failed,
                    err.message ?: "未知错误"
                )
            }
        }
    }

    private fun refreshDictStats() {
        uiScope.launch {
            val stats = withContext(Dispatchers.IO) {
                dbHelper.getStats()
            }
            binding.tvDictStats.text = getString(
                R.string.dict_stats_format,
                stats.lexiconCount,
                stats.bigramCount,
                stats.userDictCount,
                stats.openCcCount
            )
        }
    }

    private fun setDictButtonsEnabled(enabled: Boolean) {
        binding.btnImportDict.isEnabled = enabled
        binding.btnCleanDict.isEnabled = enabled
    }

    private fun updateImeStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val targetComponent = ComponentName(this, LocalImeService::class.java)
        val targetIdShort = targetComponent.flattenToShortString()
        val targetIdFull = targetComponent.flattenToString()

        val isEnabled = imm?.enabledInputMethodList.orEmpty().any { info ->
            info.packageName == packageName &&
                (info.id == targetIdShort || info.id == targetIdFull || info.serviceName == LocalImeService::class.java.name)
        }

        val currentDefaultIme = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ).orEmpty()
        val isDefault = currentDefaultIme == targetIdShort || currentDefaultIme == targetIdFull

        if (isEnabled) {
            binding.tvEnabledStatus.setText(R.string.status_enabled_yes)
            binding.tvEnabledStatus.setTextColor(ContextCompat.getColor(this, R.color.status_ok_text))
            binding.tvEnabledStatus.setBackgroundResource(R.drawable.bg_badge_ok)
        } else {
            binding.tvEnabledStatus.setText(R.string.status_enabled_no)
            binding.tvEnabledStatus.setTextColor(ContextCompat.getColor(this, R.color.status_warn_text))
            binding.tvEnabledStatus.setBackgroundResource(R.drawable.bg_badge_warn)
        }

        if (isDefault) {
            binding.tvDefaultStatus.setText(R.string.status_active_yes)
            binding.tvDefaultStatus.setTextColor(ContextCompat.getColor(this, R.color.status_ok_text))
            binding.tvDefaultStatus.setBackgroundResource(R.drawable.bg_badge_ok)
        } else {
            binding.tvDefaultStatus.setText(R.string.status_active_no)
            binding.tvDefaultStatus.setTextColor(ContextCompat.getColor(this, R.color.status_warn_text))
            binding.tvDefaultStatus.setBackgroundResource(R.drawable.bg_badge_warn)
        }
    }

    companion object {
        private const val REQ_CODE_IMPORT_DICT = 1001
    }
}
