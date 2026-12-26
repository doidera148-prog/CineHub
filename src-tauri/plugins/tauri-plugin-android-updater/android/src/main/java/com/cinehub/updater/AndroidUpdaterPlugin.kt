package com.cinehub.updater

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

@InvokeArg
class UpdateChannelArgs {
    var channel: String? = null
}

@InvokeArg
class DownloadAndInstallArgs {
    var channel: String? = null
    var expectedTagName: String? = null
    var expectedVersionCode: Long = 0L
}

@TauriPlugin
class AndroidUpdaterPlugin(private val activity: Activity) : Plugin(activity) {
    private val updaterOperationInProgress = AtomicBoolean(false)

    @Volatile private var cachedRelease: CachedRelease? = null

    @Command
    fun configureNotifications(invoke: Invoke) {
        val channel = try {
            normalizeChannel(invoke.parseArgs(UpdateChannelArgs::class.java).channel)
        } catch (_: Exception) {
            invoke.reject("Canal de notificação inválido.")
            return
        }
        AndroidUpdateNotifications.schedule(activity.applicationContext, channel)
        invoke.resolve(
            JSObject().apply {
                put("scheduled", true)
                put("channel", channel)
                put("permissionGranted", AndroidUpdateNotifications.hasPermission(activity))
            }
        )
    }

    @Command
    fun requestNotificationPermission(invoke: Invoke) {
        if (Build.VERSION.SDK_INT < 33 || AndroidUpdateNotifications.hasPermission(activity)) {
            invoke.resolve(
                JSObject().apply {
                    put("granted", true)
                    put("requested", false)
                }
            )
            return
        }
        activity.runOnUiThread {
            try {
                activity.requestPermissions(
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    NOTIFICATION_PERMISSION_REQUEST
                )
                invoke.resolve(
                    JSObject().apply {
                        put("granted", false)
                        put("requested", true)
                    }
                )
            } catch (_: Exception) {
                invoke.reject("Não foi possível solicitar a permissão de notificações do Android.")
            }
        }
    }

    @Command
    fun getLastFailureDiagnostics(invoke: Invoke) {
        val prefs = activity.getSharedPreferences(DIAGNOSTICS_PREFS, Activity.MODE_PRIVATE)
        val phase = prefs.getString(FAILURE_PHASE_KEY, "").orEmpty()
        val errorType = prefs.getString(FAILURE_TYPE_KEY, "unknown").orEmpty()
        val duration = prefs.getLong(FAILURE_DURATION_KEY, -1L)
        invoke.resolve(
            JSObject().apply {
                put("available", phase.isNotBlank())
                put("phase", phase)
                put("errorType", errorType)
                if (duration >= 0L) put("durationMs", duration.coerceAtMost(600_000L))
            }
        )
        prefs.edit().remove(
            FAILURE_PHASE_KEY
        ).remove(FAILURE_TYPE_KEY).remove(FAILURE_DURATION_KEY).apply()
    }

    @Command
    fun getSignatureDiagnostics(invoke: Invoke) {
        val diagnostic = activity.getSharedPreferences(DIAGNOSTICS_PREFS, Activity.MODE_PRIVATE)
            .getString(DIAGNOSTICS_KEY, "")
            .orEmpty()
        invoke.resolve(
            JSObject().apply {
                put("diagnostic", diagnostic)
                put("available", diagnostic.isNotBlank())
            }
        )
    }

    @Command
    fun checkUpdate(invoke: Invoke) {
        val channel = try {
            normalizeChannel(invoke.parseArgs(UpdateChannelArgs::class.java).channel)
        } catch (error: Exception) {
            invoke.reject("Canal de atualização inválido.")
            return
        }
        runInBackground(invoke) {
            setUpdaterFailurePhase("updater_release_fetch")
            val release = fetchLatestRelease(channel).also { cacheRelease(channel, it) }
            val current = currentPackageInfo()
            JSObject().apply {
                put(
                    "updateAvailable",
                    AndroidUpdatePolicy.isUpdateAvailable(current.versionCode, release.versionCode)
                )
                put("currentVersionCode", current.versionCode)
                put("currentVersionName", current.versionName)
                put("latestVersionCode", release.versionCode)
                put("tagName", release.tagName)
                put("releaseName", release.name)
                put("releaseNotes", release.notes)
                put("canRequestInstall", canRequestPackageInstalls())
                put("assetName", release.asset?.name ?: "")
                put("apkSize", release.asset?.size ?: 0L)
            }
        }
    }

    @Command
    fun requestInstallPermission(invoke: Invoke) {
        if (canRequestPackageInstalls()) {
            invoke.resolve(
                JSObject().apply {
                    put("opened", false)
                    put("alreadyAllowed", true)
                }
            )
            return
        }
        activity.runOnUiThread {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                )
                activity.startActivity(intent)
                invoke.resolve(
                    JSObject().apply {
                        put("opened", true)
                        put("alreadyAllowed", false)
                    }
                )
            } catch (error: Exception) {
                invoke.reject(
                    "Não foi possível abrir a permissão de instalação do Android: ${error.message}"
                )
            }
        }
    }

    @Command
    fun downloadAndInstall(invoke: Invoke) {
        val args = try {
            invoke.parseArgs(DownloadAndInstallArgs::class.java)
        } catch (error: Exception) {
            invoke.reject("Argumentos inválidos para preparar a atualização.")
            return
        }
        val expectedTagName = args.expectedTagName?.takeIf { it.isNotBlank() }
        val expectedVersionCode = args.expectedVersionCode
        val channel = try {
            normalizeChannel(args.channel)
        } catch (error: Exception) {
            invoke.reject("Canal de atualização inválido.")
            return
        }
        if (expectedTagName == null || expectedVersionCode <= 0L) {
            invoke.reject("A versão solicitada para atualização é inválida.")
            return
        }

        runInBackground(invoke) {
            if (!canRequestPackageInstalls()) {
                return@runInBackground JSObject().apply { put("permissionRequired", true) }
            }

            setUpdaterFailurePhase("updater_release_fetch")
            val release = releaseForInstall(channel, expectedTagName, expectedVersionCode)
            if (release.tagName != expectedTagName || release.versionCode != expectedVersionCode) {
                throw IOException(
                    "A versão publicada mudou desde a confirmação. " +
                        "Verifique novamente antes de instalar."
                )
            }
            val current = currentPackageInfo()
            if (!AndroidUpdatePolicy.isUpdateAvailable(current.versionCode, release.versionCode)) {
                throw IOException("O CineHub já está na versão mais recente.")
            }
            val asset = release.asset ?: throw IOException(
                "Não há APK publicado para a arquitetura deste aparelho."
            )
            setUpdaterFailurePhase("updater_apk_download")
            val apk = downloadAndVerify(asset, release)
            withStagedApk(apk, { stagedApk ->
                setUpdaterFailurePhase("updater_package_install")
                startPackageInstaller(stagedApk, asset.downloadUrl)
            }) {
                Log.w(
                    TAG,
                    "Não foi possível remover o APK temporário após preparar a sessão " +
                        "do instalador."
                )
            }
            JSObject().apply {
                put("started", true)
                put("tagName", release.tagName)
                put("versionCode", release.versionCode)
            }
        }
    }

    private fun runInBackground(invoke: Invoke, action: () -> JSObject) {
        if (!updaterOperationInProgress.compareAndSet(false, true)) {
            invoke.reject(UPDATER_BUSY_MESSAGE)
            return
        }
        Thread {
            clearFailureDiagnostics()
            val startedAt = android.os.SystemClock.elapsedRealtime()
            updaterFailurePhase.set("updater_unknown")
            try {
                invoke.resolve(action())
            } catch (error: Exception) {
                val elapsed = (android.os.SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(
                    0L
                )
                saveFailureDiagnostics(
                    updaterFailurePhase.get() ?: "updater_unknown",
                    safeUpdaterErrorType(error),
                    elapsed
                )
                Log.e(TAG, "Falha no atualizador Android.", error)
                invoke.reject(error.message ?: "Não foi possível preparar a atualização.")
            } finally {
                updaterFailurePhase.remove()
                // Libera sempre, inclusive quando o frontend não consegue ler os
                // diagnósticos. A coleta de telemetria nunca pode travar o updater.
                updaterOperationInProgress.set(false)
            }
        }.start()
    }

    private fun clearFailureDiagnostics() {
        activity.getSharedPreferences(DIAGNOSTICS_PREFS, Activity.MODE_PRIVATE).edit()
            .remove(FAILURE_PHASE_KEY)
            .remove(FAILURE_TYPE_KEY)
            .remove(FAILURE_DURATION_KEY)
            .apply()
    }

    private fun setUpdaterFailurePhase(phase: String) {
        updaterFailurePhase.set(phase)
    }

    private fun saveFailureDiagnostics(phase: String, errorType: String, durationMs: Long) {
        activity.getSharedPreferences(DIAGNOSTICS_PREFS, Activity.MODE_PRIVATE).edit()
            .putString(FAILURE_PHASE_KEY, phase)
            .putString(FAILURE_TYPE_KEY, errorType)
            .putLong(FAILURE_DURATION_KEY, durationMs.coerceAtMost(600_000L))
            .apply()
    }

    private fun safeUpdaterErrorType(error: Throwable): String =
        AndroidUpdatePolicy.updaterErrorType(error)

    private data class CurrentPackage(val versionCode: Long, val versionName: String)
    private data class ReleaseAsset(
        val name: String,
        val size: Long,
        val downloadUrl: String,
        val sha256: String
    )
    private data class UpdateRelease(
        val tagName: String,
        val name: String,
        val versionCode: Long,
        val notes: String,
        val asset: ReleaseAsset?
    )
    private data class CachedRelease(
        val channel: String,
        val release: UpdateRelease,
        val cachedAtElapsedMs: Long
    )

    private fun cacheRelease(channel: String, release: UpdateRelease) {
        cachedRelease = CachedRelease(channel, release, android.os.SystemClock.elapsedRealtime())
    }

    private fun releaseForInstall(
        channel: String,
        tagName: String,
        versionCode: Long
    ): UpdateRelease {
        val cached = cachedRelease
        val ageMs = cached?.let { android.os.SystemClock.elapsedRealtime() - it.cachedAtElapsedMs }
        if (cached != null &&
            cached.channel == channel &&
            cached.release.tagName == tagName &&
            cached.release.versionCode == versionCode &&
            ageMs != null &&
            ageMs in 0..RELEASE_CACHE_TTL_MS
        ) {
            return cached.release
        }
        return fetchLatestRelease(channel).also { cacheRelease(channel, it) }
    }

    private fun currentPackageInfo(): CurrentPackage {
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return CurrentPackage(code, info.versionName.orEmpty())
    }

    private fun canRequestPackageInstalls(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            activity.packageManager.canRequestPackageInstalls()

    private fun normalizeChannel(raw: String?): String = when (
        raw?.trim()?.lowercase(Locale.ROOT)
    ) {
        null, "", "stable" -> CHANNEL_STABLE
        "beta" -> CHANNEL_BETA
        else -> throw IOException("Canal de atualização desconhecido.")
    }

    private fun fetchLatestRelease(channel: String): UpdateRelease =
        withTransientNetworkRetry("release metadata") { fetchLatestReleaseOnce(channel) }

    private fun fetchLatestReleaseOnce(channel: String): UpdateRelease {
        val json = if (channel == CHANNEL_STABLE) {
            val connection = openHttpsConnection(STABLE_RELEASE_API, "application/vnd.github+json")
            try {
                parseReleaseObject(
                    connection.inputStream.use { readBounded(it, MAX_RELEASE_JSON_BYTES) }
                )
            } finally {
                connection.disconnect()
            }
        } else {
            val connection = openHttpsConnection(BETA_RELEASES_API, "application/vnd.github+json")
            val releases = try {
                parseReleaseArray(
                    connection.inputStream.use { readBounded(it, MAX_RELEASE_JSON_BYTES) }
                )
            } finally {
                connection.disconnect()
            }
            selectLatestBetaRelease(releases)
        }

        val tagName = json.optString("tag_name", "")
        if (!AndroidUpdatePolicy.isTagForChannel(tagName, channel)) {
            throw IOException(
                "O GitHub retornou uma release que não pertence ao canal selecionado."
            )
        }
        val releaseName = json.optString("name", "").trim()
            .takeUnless { it.isEmpty() || it == "null" }
            ?: "Nova versão"
        val latestVersionCode = AndroidUpdatePolicy.versionCodeFromTag(tagName)
            ?: throw IOException("A última release do GitHub não tem um tag build válido.")
        val currentCode = currentPackageInfo().versionCode
        val available = AndroidUpdatePolicy.isUpdateAvailable(currentCode, latestVersionCode)
        val notes = json.optString("body", "").takeUnless { it == "null" }.orEmpty()
        val asset = if (available) {
            val preferredName = AndroidUpdatePolicy.apkNameForSupportedAbis(
                Build.SUPPORTED_ABIS.toList()
            )
                ?: throw IOException("A arquitetura deste aparelho não possui APK publicado.")
            val assets = json.optJSONArray("assets") ?: JSONArray()
            var match: JSONObject? = null
            for (index in 0 until assets.length()) {
                val item = assets.optJSONObject(index) ?: continue
                if (item.optString("name") == preferredName) {
                    match = item
                    break
                }
            }
            val selected = match ?: throw IOException("A última release não contém $preferredName.")
            val size = selected.optLong("size", -1L)
            if (size <= 0L || size > MAX_APK_BYTES) {
                throw IOException(
                    "O tamanho do APK publicado é inválido ou excede o limite permitido."
                )
            }
            val downloadUrl = selected.optString("browser_download_url", "")
            validateReleaseAssetUrl(downloadUrl)
            val digest = AndroidUpdatePolicy.normalizeSha256(selected.optString("digest", ""))
                ?: throw IOException(
                    "A release não publicou um SHA-256 válido para o APK. " +
                        "A instalação foi bloqueada."
                )
            ReleaseAsset(preferredName, size, downloadUrl, digest)
        } else {
            null
        }

        return UpdateRelease(tagName, releaseName, latestVersionCode, notes, asset)
    }

    private fun selectLatestBetaRelease(releases: JSONArray): JSONObject {
        var selected: JSONObject? = null
        var selectedVersionCode = -1L
        for (index in 0 until releases.length()) {
            val candidate = releases.optJSONObject(index) ?: continue
            if (!candidate.optBoolean("prerelease", false)) continue
            val tag = candidate.optString("tag_name", "")
            if (!AndroidUpdatePolicy.isTagForChannel(tag, CHANNEL_BETA)) continue
            val versionCode = AndroidUpdatePolicy.versionCodeFromTag(tag) ?: continue
            if (versionCode > selectedVersionCode) {
                selected = candidate
                selectedVersionCode = versionCode
            }
        }
        return selected ?: throw IOException(
            "Ainda não há uma versão Beta publicada para este canal."
        )
    }

    private fun validateReleaseAssetUrl(raw: String) {
        val uri = try {
            URI(raw)
        } catch (_: Exception) {
            throw IOException("O endereço do APK publicado é inválido.")
        }
        if (uri.scheme?.equals("https", ignoreCase = true) != true ||
            uri.host?.equals("github.com", ignoreCase = true) != true ||
            !uri.path.orEmpty().startsWith(RELEASE_ASSET_PATH) ||
            uri.userInfo != null
        ) {
            throw IOException("O APK não veio do endereço oficial de releases do CineHub.")
        }
    }

    private fun downloadAndVerify(asset: ReleaseAsset, release: UpdateRelease): File =
        withTransientNetworkRetry("APK download") { downloadAndVerifyOnce(asset, release) }

    private fun downloadAndVerifyOnce(asset: ReleaseAsset, release: UpdateRelease): File {
        saveSignatureDiagnostics(
            "Verificação iniciada. Versão instalada: ${currentPackageInfo().versionName}; " +
                "versão solicitada: ${release.name}; Android: ${Build.VERSION.SDK_INT}."
        )
        setUpdaterFailurePhase("updater_apk_download")
        val connection = openHttpsConnection(asset.downloadUrl, "application/octet-stream")
        val directory = File(activity.cacheDir, "app-updates")
        if (!directory.exists() && !directory.mkdirs()) {
            connection.disconnect()
            throw IOException("Não foi possível preparar o espaço temporário para a atualização.")
        }
        if (directory.usableSpace < asset.size + MIN_FREE_SPACE_BYTES) {
            connection.disconnect()
            throw IOException("Não há espaço livre suficiente para baixar o APK.")
        }

        val safeTag = release.tagName.replace(Regex("[^a-zA-Z0-9_-]"), "")
        val destination = File(directory, "cinehub-$safeTag.apk")
        val temporary = File(directory, "cinehub-$safeTag.apk.part")
        temporary.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        var lastProgressAtMs = 0L
        emitDownloadProgress(0L, asset.size, asset.name, "download")
        try {
            val responseLength = connection.contentLengthLong
            if (responseLength > 0L && responseLength != asset.size) {
                throw IOException(
                    "O tamanho informado pelo servidor não corresponde ao APK publicado."
                )
            }
            BufferedInputStream(connection.inputStream).use { input ->
                BufferedOutputStream(FileOutputStream(temporary)).use { output ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    while (true) {
                        val count = try {
                            input.read(buffer)
                        } catch (error: SocketTimeoutException) {
                            throw UpdaterNetworkTimeoutException("ReadTimeoutException", error)
                        }
                        if (count < 0) break
                        downloaded += count
                        if (downloaded > asset.size || downloaded > MAX_APK_BYTES) {
                            throw IOException("O download excedeu o tamanho anunciado para o APK.")
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastProgressAtMs >= UPDATE_PROGRESS_INTERVAL_MS) {
                            emitDownloadProgress(downloaded, asset.size, asset.name, "download")
                            lastProgressAtMs = now
                        }
                    }
                }
            }
        } catch (error: SocketTimeoutException) {
            temporary.delete()
            throw UpdaterNetworkTimeoutException("ReadTimeoutException", error)
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }

        if (downloaded != asset.size) {
            temporary.delete()
            throw IOException("O APK baixado está incompleto.")
        }
        emitDownloadProgress(downloaded, asset.size, asset.name, "verify")
        setUpdaterFailurePhase("updater_digest_verify")
        val actualDigest = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!MessageDigest.isEqual(
                actualDigest.toByteArray(Charsets.US_ASCII),
                asset.sha256.toByteArray(Charsets.US_ASCII)
            )
        ) {
            temporary.delete()
            throw IOException("O SHA-256 do APK não confere. A instalação foi bloqueada.")
        }

        val archive = activity.packageManager.getPackageArchiveInfo(
            temporary.absolutePath,
            signingInfoFlags()
        ) ?: run {
            temporary.delete()
            throw IOException("O APK baixado não é um pacote Android válido.")
        }
        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode.toLong()
        }
        if (
            archive.packageName != activity.packageName ||
            archiveVersionCode != release.versionCode
        ) {
            temporary.delete()
            throw IOException(
                "O APK não corresponde ao pacote ou à versão publicados para o CineHub."
            )
        }

        setUpdaterFailurePhase("updater_signature_verify")
        val signerCertificatesMatch = try {
            val installedPackage = activity.packageManager.getPackageInfo(
                activity.packageName,
                signingInfoFlags()
            )
            val installedSigners = signerCertificates(installedPackage)
            val downloadedSigners = signerCertificates(archive)
            val installedFingerprints = AndroidUpdatePolicy.signerCertificateFingerprints(
                installedSigners
            )
            val downloadedFingerprints = AndroidUpdatePolicy.signerCertificateFingerprints(
                downloadedSigners
            )
            val diagnosticTimestamp = java.text.SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss",
                Locale.ROOT
            ).format(java.util.Date())
            val details = buildString {
                appendLine("Diagnóstico da atualização CineHub")
                appendLine("Data: $diagnosticTimestamp")
                appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("Pacote: ${activity.packageName}")
                appendLine("Versão instalada: ${currentPackageInfo().versionName}")
                appendLine("Versão pretendida: ${release.name} (${release.tagName})")
                appendLine("APK: ${asset.name}")
                appendLine("Certificados instalados: ${installedSigners.size}")
                appendLine(
                    "SHA-256 instalado: " +
                        installedFingerprints.joinToString().ifBlank { "indisponível" }
                )
                appendLine("Certificados no APK: ${downloadedSigners.size}")
                appendLine(
                    "SHA-256 do APK: " +
                        downloadedFingerprints.joinToString().ifBlank { "indisponível" }
                )
            }
            Log.i(TAG, details)
            if (installedSigners.isEmpty() || downloadedSigners.isEmpty()) {
                saveSignatureDiagnostics(
                    details +
                        "\nResultado: metadados de assinatura indisponíveis. Instalação bloqueada."
                )
                false
            } else {
                AndroidUpdatePolicy.hasSameSignerCertificates(
                    installedSigners,
                    downloadedSigners
                ).also { matches ->
                    saveSignatureDiagnostics(
                        details + "\nResultado: " +
                            if (matches) {
                                "assinaturas correspondem."
                            } else {
                                "assinaturas divergentes. Instalação bloqueada."
                            }
                    )
                }
            }
        } catch (error: Exception) {
            saveSignatureDiagnostics(
                "Falha ao verificar a assinatura. Android API ${Build.VERSION.SDK_INT}. " +
                    "Detalhe: ${error.message ?: error.javaClass.simpleName}. Instalação bloqueada."
            )
            temporary.delete()
            throw IOException(
                "Não foi possível verificar a assinatura digital do APK. " +
                    "A instalação foi bloqueada.",
                error
            )
        }
        if (!signerCertificatesMatch) {
            temporary.delete()
            throw IOException(
                "A assinatura digital do APK não corresponde à assinatura instalada " +
                    "do CineHub. A instalação foi bloqueada."
            )
        }

        destination.delete()
        if (!temporary.renameTo(destination)) {
            temporary.delete()
            throw IOException("Não foi possível finalizar o arquivo do APK verificado.")
        }
        emitDownloadProgress(asset.size, asset.size, asset.name, "ready")
        return destination
    }

    private fun emitDownloadProgress(
        downloadedBytes: Long,
        totalBytes: Long,
        assetName: String,
        phase: String
    ) {
        if (totalBytes <= 0L) return
        val downloaded = downloadedBytes.coerceIn(0L, totalBytes)
        val percent = AndroidUpdatePolicy.downloadProgressPercent(downloaded, totalBytes) ?: return
        val payload = JSObject().apply {
            put("downloadedBytes", downloaded)
            put("totalBytes", totalBytes)
            put("percent", percent)
            put("assetName", assetName.take(120))
            put("phase", phase)
        }
        activity.runOnUiThread {
            trigger("download-progress", payload)
        }
    }

    @Suppress("DEPRECATION")
    private fun signingInfoFlags(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        // Solicita os metadados atuais e o campo legado como fallback defensivo.
        PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
    } else {
        PackageManager.GET_SIGNATURES
    }

    @Suppress("DEPRECATION")
    private fun signerCertificates(packageInfo: PackageInfo): List<ByteArray> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val currentSigners = packageInfo.signingInfo?.apkContentsSigners
                ?.map { it.toByteArray() }
                .orEmpty()
            if (currentSigners.isNotEmpty()) return currentSigners
        }

        // Alguns fornecedores/implementações de PackageManager podem omitir SigningInfo
        // em metadados de APK arquivado; use o campo legado somente como fallback.
        return packageInfo.signatures?.map { it.toByteArray() }.orEmpty()
    }

    private fun saveSignatureDiagnostics(value: String) {
        activity.getSharedPreferences(DIAGNOSTICS_PREFS, Activity.MODE_PRIVATE)
            .edit()
            .putString(DIAGNOSTICS_KEY, value.take(MAX_DIAGNOSTICS_CHARS))
            .apply()
    }

    private fun startPackageInstaller(apk: File, downloadUrl: String) {
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        )
        params.setSize(apk.length())
        params.setAppPackageName(activity.packageName)
        params.setAppLabel(APP_LABEL)

        // Informa a origem real do pacote ao Android; esses dados são metadados
        // de procedência, não uma tentativa de alterar ou ignorar a verificação.
        params.setOriginatingUid(Process.myUid())
        params.setOriginatingUri(Uri.parse(downloadUrl))
        params.setReferrerUri(Uri.parse(RELEASES_PAGE_URL))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }

        // A instalação sempre permanece sujeita à confirmação explícita do usuário.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }

        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                FileInputStream(apk).use { input ->
                    session.openWrite("cinehub-update.apk", 0, apk.length()).use { output ->
                        input.copyTo(output, DOWNLOAD_BUFFER_SIZE)
                        session.fsync(output)
                    }
                }
                val callbackIntent = Intent(
                    activity,
                    AndroidUpdateInstallReceiver::class.java
                ).apply {
                    action = INSTALL_STATUS_ACTION
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    activity,
                    sessionId,
                    callbackIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pendingIntent.intentSender)
            }
        } catch (error: Exception) {
            installer.abandonSession(sessionId)
            throw error
        }
    }

    private fun openHttpsConnection(rawUrl: String, accept: String): HttpsURLConnection {
        var target = try {
            URI(rawUrl)
        } catch (_: Exception) {
            throw IOException("O endereço de atualização é inválido.")
        }
        for (redirect in 0..MAX_REDIRECTS) {
            val host = target.host?.lowercase(Locale.ROOT)
            if (target.scheme?.equals("https", ignoreCase = true) != true ||
                host == null ||
                host !in ALLOWED_HTTPS_HOSTS ||
                target.userInfo != null
            ) {
                throw IOException(
                    "O servidor de atualização redirecionou para um domínio não permitido."
                )
            }
            val connection = target.toURL().openConnection() as? HttpsURLConnection
                ?: throw IOException("O servidor de atualização não usa HTTPS.")
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECTION_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("X-GitHub-Api-Version", GITHUB_API_VERSION)
            try {
                connection.connect()
            } catch (error: SocketTimeoutException) {
                connection.disconnect()
                throw UpdaterNetworkTimeoutException("ConnectTimeoutException", error)
            }
            val status = try {
                connection.responseCode
            } catch (error: SocketTimeoutException) {
                connection.disconnect()
                throw UpdaterNetworkTimeoutException("ResponseTimeoutException", error)
            }
            if (status in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirecionamento sem destino no servidor de atualização.")
                }
                target = target.resolve(location)
                continue
            }
            if (status !in 200..299) {
                val rateLimited = status == 429 ||
                    (
                        status == 403 &&
                            (
                                connection.getHeaderField("X-RateLimit-Remaining") == "0" ||
                                    !connection.getHeaderField("Retry-After").isNullOrBlank() ||
                                    !connection.getHeaderField("X-RateLimit-Reset").isNullOrBlank()
                                )
                        )
                val retryAfterMs = AndroidUpdatePolicy.retryAfterDelayMs(
                    connection.getHeaderField("Retry-After"),
                    connection.getHeaderField("X-RateLimit-Reset"),
                    System.currentTimeMillis() / 1_000L
                )
                connection.disconnect()
                throw UpdaterHttpException(status, rateLimited, retryAfterMs)
            }
            return connection
        }
        throw IOException("O servidor de atualização excedeu o limite de redirecionamentos.")
    }

    private fun <T> withTransientNetworkRetry(operation: String, action: () -> T): T {
        var retryNumber = 0
        while (true) {
            try {
                return action()
            } catch (error: Exception) {
                val delayMs = AndroidUpdatePolicy.retryDelayMs(error, retryNumber + 1)
                    ?: throw error
                retryNumber += 1
                Log.w(
                    TAG,
                    "Falha transitória na operação de $operation; nova tentativa $retryNumber."
                )
                try {
                    Thread.sleep(delayMs)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.io.InterruptedIOException(
                        "Operação de atualização interrompida."
                    ).apply {
                        initCause(interrupted)
                    }
                }
            }
        }
    }

    private fun parseReleaseObject(body: String): JSONObject = try {
        JSONObject(body)
    } catch (error: org.json.JSONException) {
        throw InvalidReleaseResponseException(error)
    }

    private fun parseReleaseArray(body: String): JSONArray = try {
        JSONArray(body)
    } catch (error: org.json.JSONException) {
        throw InvalidReleaseResponseException(error)
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): String {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) {
                throw IOException("A resposta de atualização excedeu o tamanho permitido.")
            }
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val NOTIFICATION_PERMISSION_REQUEST = 4103
        const val TAG = "CineHubUpdater"
        const val UPDATER_BUSY_MESSAGE = "O atualizador já está em execução."
        const val DIAGNOSTICS_PREFS = "cinehub_updater_diagnostics"
        const val DIAGNOSTICS_KEY = "last_signature_diagnostic"
        const val FAILURE_PHASE_KEY = "last_failure_phase"
        const val FAILURE_TYPE_KEY = "last_failure_type"
        const val FAILURE_DURATION_KEY = "last_failure_duration"
        val updaterFailurePhase = ThreadLocal<String>()
        const val MAX_DIAGNOSTICS_CHARS = 8_000
        const val CHANNEL_STABLE = "stable"
        const val CHANNEL_BETA = "beta"
        const val STABLE_RELEASE_API =
            "https://api.github.com/repos/doidera148-prog/CineHub/releases/latest"
        const val BETA_RELEASES_API =
            "https://api.github.com/repos/doidera148-prog/CineHub/releases?per_page=100"
        const val RELEASES_PAGE_URL = "https://github.com/doidera148-prog/CineHub/releases"
        const val APP_LABEL = "CineHub"
        const val RELEASE_ASSET_PATH = "/doidera148-prog/CineHub/releases/download/"
        const val GITHUB_API_VERSION = "2022-11-28"
        const val USER_AGENT = "CineHub-Android-Updater"
        const val CONNECTION_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 45_000
        const val RELEASE_CACHE_TTL_MS = 5 * 60 * 1_000L
        const val MAX_REDIRECTS = 5
        const val MAX_RELEASE_JSON_BYTES = 2 * 1024 * 1024
        const val MAX_APK_BYTES = 512L * 1024L * 1024L
        const val MIN_FREE_SPACE_BYTES = 16L * 1024L * 1024L
        const val DOWNLOAD_BUFFER_SIZE = 64 * 1024
        const val UPDATE_PROGRESS_INTERVAL_MS = 200L
        const val INSTALL_STATUS_ACTION = "com.cinehub.updater.INSTALL_STATUS"
        val ALLOWED_HTTPS_HOSTS = setOf(
            "api.github.com",
            "github.com",
            "release-assets.githubusercontent.com",
            "objects.githubusercontent.com"
        )
    }
}
