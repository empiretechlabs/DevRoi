package com.ng.empiretechlabs.devroi

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * DevRoi self-update from GitHub releases (same model as Wrappli):
 * daily check of the latest release; download/install only when the user asks.
 */
object SelfUpdate {
    private const val LATEST = "https://api.github.com/repos/empiretechlabs/DevRoi/releases/latest"
    private const val ASSET = "devroi.apk"
    private const val CHANNEL = "app-update"
    private const val NOTIFICATION = 2
    private const val JOB = 1
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val MAX_APK = 100L * 1024 * 1024

    private val STORES = listOf(
        "dev.imranr.obtainium", "org.fdroid.", "com.looker.droidify", "com.machiav3lli.fdroid",
        "com.aurora.", "app.accrescent.client", "com.android.vending",
        "com.samsung.android.vending", "com.sec.android.app.samsungapps",
    )

    class Release(val version: String, val notes: String, val url: String, val sha256: String?)

    class State(
        val available: Release? = null,
        val checking: Boolean = false,
        val percent: Int? = null,
        val checked: Boolean = false,
        val error: String? = null,
    ) {
        val busy get() = checking || percent != null
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("selfUpdate", Context.MODE_PRIVATE)

    fun installedVersion(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()

    @Synchronized
    fun enabled(ctx: Context): Boolean {
        val p = prefs(ctx)
        if (!p.contains("enabled")) p.edit().putBoolean("enabled", !isStore(installer(ctx))).apply()
        return p.getBoolean("enabled", true)
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("enabled", on).apply()
        schedule(ctx)
        if (on) check(ctx)
        else ctx.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
    }

    fun isStore(installer: String?) =
        installer != null && STORES.any { installer == it || installer.startsWith(it.trimEnd('.') + ".") }

    private fun installer(ctx: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getInstallerPackageName(ctx.packageName)
        }
    }.getOrNull()

    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val jobs = app.getSystemService(JobScheduler::class.java)
        if (!enabled(app)) {
            jobs.cancel(JOB)
            return
        }
        makeChannel(app)
        if (jobs.getPendingJob(JOB) != null) return
        jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(app, SelfUpdateJob::class.java))
                .setPeriodic(DAY_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build(),
        )
    }

    fun load(ctx: Context) {
        val found = prefs(ctx).getString("latest", null)
            ?.let { runCatching { read(JSONObject(it)) }.getOrNull() }
            ?.takeIf { newer(it.version, installedVersion(ctx)) }
        if (found == null) ctx.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
        if (!_state.value.busy) {
            _state.value = State(
                available = found,
                checked = _state.value.checked,
                error = _state.value.error,
            )
        }
    }

    fun check(ctx: Context) {
        val app = ctx.applicationContext
        if (_state.value.busy) return
        _state.value = State(available = _state.value.available, checking = true)
        thread(name = "update-check") {
            val error = runCatching { ask(app) }.exceptionOrNull()
            _state.value = State(
                checked = error == null,
                error = error?.let {
                    app.getString(R.string.upd_failed, it.localizedMessage ?: it.javaClass.simpleName)
                },
            )
            load(app)
        }
    }

    internal fun daily(ctx: Context): Boolean {
        if (!enabled(ctx)) return true
        val r = runCatching { ask(ctx) }
            .onFailure { Log.i("DevRoi", "update check: $it") }
            .getOrElse { return false }
        load(ctx)
        if (r != null && newer(r.version, installedVersion(ctx)) && prefs(ctx).getString("told", null) != r.version) {
            tell(ctx, r)
            prefs(ctx).edit().putString("told", r.version).apply()
        }
        return true
    }

    private fun ask(ctx: Context): Release? {
        val json = JSONObject(open(LATEST).use { c -> c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8) })
        val assets = json.getJSONArray("assets").let { a -> (0 until a.length()).map(a::getJSONObject) }
        val apk = assets.firstOrNull { it.getString("name") == ASSET }
            ?: assets.firstOrNull { it.getString("name").endsWith(".apk") }
            ?: return null
        val found = JSONObject()
            .put("version", json.getString("tag_name").removePrefix("v"))
            .put("notes", json.optString("body").replace("\r", "").trim().take(5000))
            .put("url", apk.getString("browser_download_url"))
            .put("sha256", apk.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 })
        val r = read(found)
        check(r.url.startsWith("https://github.com/empiretechlabs/DevRoi/")) { "unexpected address" }
        prefs(ctx).edit().putString("latest", found.toString()).apply()
        return r
    }

    private fun read(o: JSONObject) = Release(
        o.getString("version"),
        o.optString("notes"),
        o.getString("url"),
        o.optString("sha256").takeIf { it.isNotEmpty() },
    )

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val r = _state.value.available ?: return
        if (_state.value.busy) return
        _state.value = State(available = r, percent = 0)
        thread(name = "update-download") {
            val file = File(app.cacheDir, "devroi-update.apk")
            val error = runCatching {
                download(r, file) { _state.value = State(available = r, percent = it) }
                val got = app.packageManager.getPackageArchiveInfo(file.path, 0)
                check(
                    got != null &&
                        got.packageName == app.packageName &&
                        got.longVersionCode > app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode,
                ) { app.getString(R.string.upd_bad_file) }
                Installer.install(app, file, app.packageName)
            }.exceptionOrNull()
            file.delete()
            _state.value = State(
                available = r,
                error = error?.let { it.localizedMessage ?: it.javaClass.simpleName },
            )
        }
    }

    fun failed(message: String) {
        _state.value = State(available = _state.value.available, error = message)
    }

    private fun download(r: Release, file: File, progress: (Int) -> Unit) = open(r.url).use { c ->
        val total = c.contentLengthLong
        val sha = MessageDigest.getInstance("SHA-256")
        var done = 0L
        var shown = 0
        c.inputStream.use { input ->
            file.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    sha.update(buf, 0, n)
                    done += n
                    check(done <= MAX_APK) { "too large" }
                    val p = if (total > 0) (done * 100 / total).toInt() else 0
                    if (p != shown) {
                        shown = p
                        progress(p)
                    }
                }
            }
        }
        val got = sha.digest().joinToString("") { "%02x".format(it) }
        check(r.sha256 == null || r.sha256.equals(got, true)) { "damaged download" }
    }

    private class Connection(val c: HttpURLConnection) : AutoCloseable {
        val inputStream get() = c.inputStream
        val contentLengthLong get() = c.contentLengthLong
        override fun close() = c.disconnect()
    }

    private fun open(url: String): Connection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", "DevRoi")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        val code = c.responseCode
        if (code != 200) {
            c.disconnect()
            error("GitHub: $code")
        }
        return Connection(c)
    }

    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) =
            v.substringBefore('-').split('.').map { p -> p.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    private fun makeChannel(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.upd_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )

    private fun tell(ctx: Context, r: Release) {
        makeChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java)
                .setAction(MainActivity.ACTION_UPDATES)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        ctx.getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION,
            Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_update)
                .setContentTitle(ctx.getString(R.string.upd_available, r.version))
                .setContentText(ctx.getString(R.string.upd_notif_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun mayNotify(ctx: Context): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        return nm.areNotificationsEnabled() &&
            nm.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun openNotificationSettings(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val i = Intent(
            if (nm.areNotificationsEnabled()) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
            else Settings.ACTION_APP_NOTIFICATION_SETTINGS,
        )
            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

class SelfUpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "update-daily") {
            jobFinished(params, !SelfUpdate.daily(applicationContext))
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelfUpdateScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = onBack)
    val s by SelfUpdate.state.collectAsState()
    var on by remember { mutableStateOf(SelfUpdate.enabled(ctx)) }
    var notify by remember { mutableStateOf(SelfUpdate.mayNotify(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notify = SelfUpdate.mayNotify(ctx)
        if (!it || !notify) SelfUpdate.openNotificationSettings(ctx)
    }
    LaunchedEffect(Unit) { SelfUpdate.load(ctx) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.upd_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val r = s.available
            if (r != null) {
                Text(stringResource(R.string.upd_available, r.version), style = MaterialTheme.typography.titleLarge)
                if (s.percent == null) {
                    Button(onClick = { SelfUpdate.install(ctx) }, enabled = !s.busy) {
                        Text(stringResource(R.string.upd_install))
                    }
                }
            }
            Text(
                stringResource(R.string.upd_installed, remember { SelfUpdate.installedVersion(ctx) }),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (r == null && s.checked) {
                Text(stringResource(R.string.upd_latest), style = MaterialTheme.typography.bodyMedium)
            }
            s.percent?.let { p ->
                Text(stringResource(R.string.upd_downloading, p), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth())
            }
            s.error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            if (r == null) {
                OutlinedButton(onClick = { SelfUpdate.check(ctx) }, enabled = !s.busy) {
                    Text(stringResource(if (s.checking) R.string.upd_checking else R.string.upd_check))
                }
            }
            if (r != null && r.notes.isNotEmpty()) {
                Text(stringResource(R.string.upd_whats_new), style = MaterialTheme.typography.titleSmall)
                Text(r.notes, style = MaterialTheme.typography.bodyMedium)
            }
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(stringResource(R.string.upd_switch), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.upd_switch_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = on,
                    onCheckedChange = {
                        on = it
                        SelfUpdate.setEnabled(ctx, it)
                        notify = SelfUpdate.mayNotify(ctx)
                    },
                )
            }
            if (on && !notify) {
                Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.upd_blocked),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            SelfUpdate.openNotificationSettings(ctx)
                        }
                    }) { Text(stringResource(R.string.upd_allow)) }
                }
            }
        }
    }
}
