package com.ksan.exitinterview.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.ksan.exitinterview.engine.Update
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A reason the update cannot go on that the player should read as it is. */
class UpdateException(message: String) : Exception(message)

/** GitHub answered, but not with what was asked for (see [Update.failedNote]). */
class HttpStatusException(val status: Int) : IOException("HTTP $status")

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

    /**
     * Asks GitHub for the latest release. Null when there is none yet or it has no APK. Throws [HttpStatusException] when
     * GitHub answers with an error, and another IOException when no usable answer comes.
     */
    fun latest(): Update.Release? {
        val c = open(Update.LATEST_API, "application/vnd.github+json")
        try {
            if (c.responseCode == 404) return null
            if (c.responseCode !in 200..299) throw HttpStatusException(c.responseCode)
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

    /**
     * Downloads the APK of [r] and checks it; [progress] gets 0..100 now and then. Stops with an IOException once [keepGoing]
     * says no (the screen that asked for it has gone). Returns the checked file.
     */
    fun download(r: Update.Release, keepGoing: () -> Boolean, progress: (Int) -> Unit): File {
        if (r.sha256 == null) {
            throw UpdateException("Release の APK の SHA-256 が分からないため、更新できません。KsanHub か Release の APK で入れ替えてください")
        }
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() } // never keep an older APK
        // Each download writes a file of its own and checks it before giving it the name the install screen gets, so that a
        // download still running for a screen that has gone cannot spoil this one (nor this one that).
        val part = File.createTempFile("download-", ".apk", dir)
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
                            if (!keepGoing()) throw IOException("stopped")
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
            check(part, r)
            val file = File(dir, "ExitInterview-${r.version}.apk")
            if (!part.renameTo(file)) throw IOException("cannot keep the file")
            return file
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    /** Whether Android already lets this app open the install screen (「この提供元のアプリを許可」). */
    fun canInstall(): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /**
     * Opens the system's install screen for the checked APK. When Android does not let this app install yet, that screen
     * offers 「設定」 itself and goes on once the player allows it. It copies the APK first, so it goes on even on Android 11,
     * which closes this app when the permission changes (an app that opened the setting itself would lose its place there).
     */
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
        val want = r.sha256 ?: throw UpdateException("Release の APK の SHA-256 が分からないため、更新できません")
        if (Update.sha256(file) != want) throw UpdateException("取得したファイルが Release のものと違いました。もう一度お試しください")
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
        // Android 9 and 10 read an archive's certificates only when GET_SIGNATURES is asked for too (11 and later read them
        // for GET_SIGNING_CERTIFICATES alone), so ask for both: signingInfo is filled either way.
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            0
        }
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
