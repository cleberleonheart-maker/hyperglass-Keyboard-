package com.hyperglass.ime

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, GlassSettingsFragment())
                .commit()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return if (item.itemId == android.R.id.home) {
            finish()
            true
        } else {
            super.onOptionsItemSelected(item)
        }
    }

    class GlassSettingsFragment : PreferenceFragmentCompat() {

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)

            findPreference<Preference>("enable_ime")?.onPreferenceClickListener =
                Preference.OnPreferenceClickListener {
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    true
                }

            findPreference<Preference>("check_updates")?.apply {
                summary = getString(R.string.check_updates_summary, BuildConfig.VERSION_NAME)
                onPreferenceClickListener = Preference.OnPreferenceClickListener {
                    checkUpdates(this)
                    true
                }
            }
        }

        private fun checkUpdates(preference: Preference) {
            preference.isEnabled = false
            preference.summary = getString(R.string.check_updates_checking)
            UpdateChecker.check(BuildConfig.VERSION_NAME) { state ->
                preference.isEnabled = true
                preference.summary = getString(R.string.check_updates_summary, BuildConfig.VERSION_NAME)
                val context = context ?: return@check
                when (state) {
                    is UpdateState.Available -> AlertDialog.Builder(context)
                        .setTitle(getString(R.string.update_available_title, state.info.version))
                        .setMessage(state.info.notes)
                        .setPositiveButton(R.string.update_download) { _, _ ->
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.info.url)))
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    UpdateState.UpToDate -> Toast.makeText(context, R.string.update_none, Toast.LENGTH_SHORT).show()
                    UpdateState.Error -> Toast.makeText(context, R.string.update_error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
