package com.ksan.exitinterview.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.ksan.exitinterview.engine.Update
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A reason the update cannot go on that the player should read as it is. */
class UpdateException(message: String) : Exception(message)

/**
 * Downloads the APK of a newer release, makes sure it is the very file GitHub holds, this app, the version of the release and
 * signed with the same key, then opens the system's install screen (the player confirms there; the app never installs by
 * itself). The same way as the owner's other Android apps (MediaShelf Pocket, CableCheck). Only runs when the player asks.
 */
class Updater(private val ctx: Context) {
    /** The installed version (versionName), e.g. "0.2.0". */
    val version: String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    private val dir = File(ctx.cacheDir, "updates")

    /** Asks GitHub for the latest release. Null when there is none yet or it has no APK. Throws IOException when it cannot ask. */
    fun latest(): Update.Release? {
        val c = open(Update.LATEST_API, "application/vnd.github+json")
        try {
            if (c.responseCode == 404) return null
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            val text = c.inputStream.bufferedReader().use { it.readText() }
            return try {
                Update.parseLatest(text)
            } catch (e: Exception) {
                throw IOException("unreadable reply", e)
            }
        } finally {
            c.disconnect()
        }
    }

    /** Downloads the APK of [r] and checks it; [progress] gets 0..100 now and then. Returns the checked file. */
    fun download(r: Update.Release, progress: (Int) -> Unit): File {
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() } // never keep an older APK
        val file = File(dir, "ExitInterview-${r.version}.apk")
        val part = File(dir, file.name + ".part")
        try {
            val c = open(r.apkUrl, "application/octet-stream")
            try {
                if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                val total = c.contentLengthLong.takeIf { it > 0 } ?: r.size
                var got = 0L
                c.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var shown = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            got += n
                            if (total > 0) {
                                val p = (got * 100 / total).toInt().coerceIn(0, 100)
                                if (p != shown) {
                                    shown = p
                                    progress(p)
                                }
                            }
                        }
                    }
                }
                if (total > 0 && got != total) throw IOException("cut off ($got of $total bytes)")
            } finally {
                c.disconnect()
            }
            if (!part.renameTo(file)) throw IOException("cannot keep the file")
            check(file, r)
            return file
        } catch (e: Exception) {
            part.delete()
            file.delete()
            throw e
        }
    }

    /** Whether Android lets this app open the install screen (「この提供元のアプリを許可」). */
    fun canInstall(): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** Opens the system setting that lets this app install updates. */
    fun openInstallPermission() {
        val forThisApp = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
        try {
            ctx.startActivity(forThisApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Opens the system's install screen for the checked APK. */
    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", apk)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    /** Removes APKs left by an earlier update (once the new version runs, they are of no use). */
    fun clean() {
        dir.listFiles()?.forEach { it.delete() }
    }

    // ---------------------------------------------------------------- inside

    private fun open(url: String, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "ExitInterview-Android-Updater")
        }

    private fun check(file: File, r: Update.Release) {
        val want = r.sha256
        if (want != null && Update.sha256(file) != want) throw UpdateException("取得したファイルが Release のものと違いました。もう一度お試しください")
        val info = archiveInfo(file) ?: throw UpdateException("取得したファイルが APK ではありませんでした")
        if (info.packageName != ctx.packageName) throw UpdateException("Release の APK が別のアプリのものでした")
        if (Update.normalize(info.versionName ?: "") != r.version) throw UpdateException("APK の版が Release の版と違いました")
        if (!Update.isNewer(r.version, version)) throw UpdateException("入っている版より新しくありませんでした")
        val have = signers(installedInfo(), withEarlier = false)
        val got = signers(info, withEarlier = true)
        // The system refuses an APK signed with another key anyway; this only gives a clearer message before its screen.
        // When either side cannot be read (Android 8, or a phone that does not tell), leave it to the system.
        if (!have.isNullOrEmpty() && !got.isNullOrEmpty() && !got.containsAll(have)) {
            throw UpdateException("署名が違うため上書きできません。いまの Exit Interview を消してから、Release の APK を入れてください")
        }
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(file: File): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
        return ctx.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
    }

    @Suppress("DEPRECATION")
    private fun installedInfo(): PackageInfo? = try {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
        ctx.packageManager.getPackageInfo(ctx.packageName, flags)
    } catch (e: Exception) {
        null
    }

    /**
     * SHA-256 of the signing certificates; [withEarlier] adds the earlier certificates of a rotated key (a new APK may carry
     * them, so that it can still replace an app signed with the old key). Null below Android 9.
     */
    private fun signers(info: PackageInfo?, withEarlier: Boolean): Set<String>? {
        if (info == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val s = info.signingInfo ?: return null
        val now = s.apkContentsSigners.orEmpty().toList()
        val before = if (!withEarlier || s.hasMultipleSigners()) emptyList() else s.signingCertificateHistory.orEmpty().toList()
        return (now + before).mapTo(LinkedHashSet()) { Update.sha256(it.toByteArray()) }
    }
}
