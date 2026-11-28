package com.hyperglass.ime

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

sealed class UpdateState {
    data class Available(val info: UpdateInfo) : UpdateState()
    object UpToDate : UpdateState()
    object Error : UpdateState()
}

data class UpdateInfo(val version: String, val notes: String, val url: String)

object UpdateChecker {
    private const val RELEASES_URL = "https://api.github.com/repos/cleberleonheart-maker/hyperglass-Keyboard-/releases/latest"
    private val mainHandler = Handler(Looper.getMainLooper())

    fun check(currentVersion: String, onResult: (UpdateState) -> Unit) {
        Thread {
            val state = runCatching { fetch(currentVersion) }.getOrDefault(UpdateState.Error)
            mainHandler.post { onResult(state) }
        }.start()
    }

    private fun fetch(currentVersion: String): UpdateState {
        val connection = URL(RELEASES_URL).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                UpdateState.Error
            } else {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name").removePrefix("v")
                if (tag.isBlank() || !isNewer(tag, currentVersion)) {
                    UpdateState.UpToDate
                } else {
                    UpdateState.Available(
                        UpdateInfo(
                            version = tag,
                            notes = json.optString("body").ifBlank { "Sem notas de versão." },
                            url = json.optString("html_url")
                        )
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun isNewer(latest: String, current: String): Boolean {
        val latestParts = parts(latest)
        val currentParts = parts(current)
        for (index in 0 until maxOf(latestParts.size, currentParts.size)) {
            val left = latestParts.getOrElse(index) { 0 }
            val right = currentParts.getOrElse(index) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    private fun parts(version: String): List<Int> =
        version.removePrefix("v").split('.', '-', '+').mapNotNull { it.toIntOrNull() }
}
