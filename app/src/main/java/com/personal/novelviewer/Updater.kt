package com.personal.novelviewer

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * 앱 안 업데이트.
 * GitHub 릴리스(Oraison/novel-viewer)의 최신 버전을 확인하고, 새 버전이 있으면 APK를 내려받아 설치 화면을 엽니다.
 * 같은 전용 키로 서명된 APK만 덮어 설치되므로, 다른 사람이 만든 APK로 바뀌지는 않습니다.
 */
class Updater(private val activity: Activity, private val prefs: Prefs) {

    private data class Release(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String,
        val sha256: String?,
    )

    private val io = Executors.newSingleThreadExecutor()
    private var busy = false

    /** 지금 설치된 앱 버전 (예: "1.0.2") */
    val currentVersion: String =
        runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName }
            .getOrNull() ?: "0"

    private val isDebugBuild =
        activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** 앱을 열 때: 설정이 켜져 있으면 하루에 한 번만 조용히 확인합니다. */
    fun checkOnStart() {
        if (!prefs.autoUpdateCheck || isDebugBuild) return
        if (System.currentTimeMillis() - prefs.lastUpdateCheck < DAY_MS) return
        check(manual = false)
    }

    /** 메뉴의 '업데이트 확인': 결과를 항상 알려 줍니다. */
    fun checkNow() = check(manual = true)

    private fun check(manual: Boolean) {
        if (busy) return
        busy = true
        if (manual) toast("업데이트를 확인하는 중…")
        io.execute {
            val result = runCatching { fetchLatest() }
            activity.runOnUiThread {
                busy = false
                if (activity.isFinishing) return@runOnUiThread
                result.onSuccess { release ->
                    prefs.lastUpdateCheck = System.currentTimeMillis()
                    when {
                        release == null || !isNewer(release.version, currentVersion) ->
                            if (manual) toast("최신 버전입니다 ($currentVersion)")
                        !manual && release.version == prefs.skippedVersion -> Unit
                        else -> showUpdateDialog(release, manual)
                    }
                }.onFailure {
                    if (manual) toast("업데이트를 확인하지 못했습니다: ${it.message}")
                }
            }
        }
    }

    private fun fetchLatest(): Release? {
        val conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "novel-viewer")
        }
        try {
            if (conn.responseCode == 404) return null
            if (conn.responseCode != 200) throw IllegalStateException("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val assets = json.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.getString("name")
                if (!name.endsWith(".apk")) continue
                return Release(
                    version = json.getString("tag_name").removePrefix("v"),
                    notes = json.optString("body", ""),
                    apkUrl = a.getString("browser_download_url"),
                    apkName = name,
                    sha256 = a.optString("digest", "").removePrefix("sha256:").takeIf { it.length == 64 },
                )
            }
            return null
        } finally {
            conn.disconnect()
        }
    }

    private fun showUpdateDialog(release: Release, manual: Boolean) {
        val notes = release.notes
            .replace(Regex("""\*\*(.+?)\*\*"""), "$1") // 굵게 표시 기호 정리
            .replace("`", "")
            .trim()
        val builder = AlertDialog.Builder(activity)
            .setTitle("새 버전 ${release.version}")
            .setMessage("지금 버전: $currentVersion\n\n$notes")
            .setPositiveButton("업데이트") { _, _ -> startInstallFlow(release) }
            .setNegativeButton("나중에", null)
        if (!manual) {
            builder.setNeutralButton("이 버전 건너뛰기") { _, _ -> prefs.skippedVersion = release.version }
        }
        builder.show()
    }

    private fun startInstallFlow(release: Release) {
        // 안드로이드 8 이상은 이 앱에 '출처를 알 수 없는 앱 설치' 허용이 필요합니다.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            AlertDialog.Builder(activity)
                .setTitle("설치 허용이 필요합니다")
                .setMessage("업데이트를 설치하려면 이 앱에 '출처를 알 수 없는 앱 설치'를 허용해야 합니다.\n\n설정 화면에서 허용한 뒤 돌아와서 다시 '업데이트'를 눌러 주세요.")
                .setPositiveButton("설정 열기") { _, _ ->
                    runCatching {
                        activity.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")),
                        )
                    }
                    pendingRelease = release
                }
                .setNegativeButton("취소", null)
                .show()
            return
        }
        download(release)
    }

    private var pendingRelease: Release? = null

    /** 설치 허용 설정에서 돌아왔을 때 이어서 진행합니다(MainActivity.onResume에서 부름). */
    fun onResume() {
        val r = pendingRelease ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) return
        pendingRelease = null
        download(r)
    }

    private fun download(release: Release) {
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val label = TextView(activity).apply { text = "내려받는 중… 0%" }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad / 2)
            addView(label)
            addView(bar)
        }
        var cancelled = false
        val dialog = AlertDialog.Builder(activity)
            .setTitle("업데이트 ${release.version}")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("취소") { _, _ -> cancelled = true }
            .show()

        io.execute {
            val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() } // 예전에 받은 파일 정리
            val file = File(dir, release.apkName)
            val result = runCatching {
                val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "novel-viewer")
                }
                try {
                    if (conn.responseCode != 200) throw IllegalStateException("HTTP ${conn.responseCode}")
                    val total = conn.contentLengthLong
                    val digest = MessageDigest.getInstance("SHA-256")
                    conn.inputStream.use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(16 * 1024)
                            var done = 0L
                            var lastPct = -1
                            while (true) {
                                if (cancelled) throw InterruptedException("취소했습니다")
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val pct = (done * 100 / total).toInt()
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        activity.runOnUiThread { bar.progress = pct; label.text = "내려받는 중… $pct%" }
                                    }
                                }
                            }
                        }
                    }
                    // GitHub가 알려 준 SHA-256과 비교해서, 받는 도중 깨지거나 바뀐 파일이면 설치하지 않습니다.
                    val got = digest.digest().joinToString("") { "%02x".format(it) }
                    if (release.sha256 != null && !got.equals(release.sha256, ignoreCase = true)) {
                        throw IllegalStateException("파일 확인값이 맞지 않습니다")
                    }
                } finally {
                    conn.disconnect()
                }
            }
            activity.runOnUiThread {
                runCatching { dialog.dismiss() }
                result.onSuccess { install(file) }
                    .onFailure {
                        file.delete()
                        if (!cancelled) toast("내려받지 못했습니다: ${it.message}")
                    }
            }
        }
    }

    private fun install(file: File) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { activity.startActivity(intent) }
            .onFailure { toast("설치 화면을 열지 못했습니다: ${it.message}") }
    }

    private fun toast(msg: String) = Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()

    companion object {
        private const val LATEST_URL = "https://api.github.com/repos/Oraison/novel-viewer/releases/latest"
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** "1.0.10"과 "1.0.9"처럼 숫자로 비교합니다. */
        fun isNewer(candidate: String, current: String): Boolean {
            val a = candidate.split(".").map { it.toIntOrNull() ?: 0 }
            val b = current.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
