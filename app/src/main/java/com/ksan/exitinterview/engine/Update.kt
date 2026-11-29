package com.ksan.exitinterview.engine

import java.io.File
import java.security.MessageDigest

/**
 * The app looking for a newer version of itself. Only when the player presses 「更新を確認」 in the settings: never when the
 * app starts and never on a timer (the owner's wish for all of their apps). It reads the latest Release of this public
 * repository without a token, the same Release whose APK KsanHub installs.
 *
 * Pure Kotlin, so that tools/enginecheck can test it. Downloading, checking the APK and opening the install screen are in
 * app/Updater.kt.
 */
object Update {
    const val REPO = "Ksan1333/ExitInterview"
    const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"

    /**
     * A release that has an APK. [size] is -1 when GitHub does not say. [sha256] is the digest GitHub keeps for the file
     * (lower-case hex), or null when it gives none (then the app does not update from it: nothing would tell a broken or
     * swapped download).
     */
    class Release(val version: String, val apkName: String, val apkUrl: String, val size: Long, val sha256: String?)

    /**
     * The release in the JSON of GitHub's releases/latest, or null when it is a draft or a pre-release, has no APK, or its
     * tag is not a version. Throws when the text is not JSON.
     */
    fun parseLatest(json: String): Release? {
        val o = Json.parse(json).asMap()
        if (o["draft"] == true || o["prerelease"] == true) return null
        val version = normalize(o["tag_name"].asStr() ?: return null) ?: return null
        val apk = o["assets"].asList().map { it.asMap() }
            .firstOrNull { (it["name"].asStr() ?: "").endsWith(".apk", ignoreCase = true) } ?: return null
        val url = apk["browser_download_url"].asStr()?.takeIf { it.startsWith("https://") } ?: return null
        val digest = apk["digest"].asStr()?.lowercase()?.removePrefix("sha256:")?.takeIf { HEX64.matches(it) }
        return Release(version, apk["name"].asStr() ?: "", url, (apk["size"] as? Number)?.toLong() ?: -1L, digest)
    }

    /** Whether [candidate] is a later version than [current] (0.2.0 is later than 0.1.10; a leading v is fine). Unreadable ones never are. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parts(candidate) ?: return false
        val b = parts(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /**
     * What the settings say when asking GitHub failed. [status] is the HTTP status GitHub answered with, or null when no
     * usable answer came (no connection, or a page that is not GitHub's, such as a Wi-Fi sign-in page).
     */
    fun failedNote(status: Int?): String = when (status) {
        null -> "確認できませんでした。インターネットにつながっているか確かめてください"
        // without a token GitHub answers 60 questions an hour from one address (a phone network may share one)
        403, 429 -> "GitHub への問い合わせが多すぎました。1 時間ほどたってから、もう一度試してください"
        else -> "GitHub から正しい答えが来ませんでした（HTTP $status）。しばらくしてから、もう一度試してください"
    }

    /** "v0.2.0" → "0.2.0". Null when the text does not start with a version. */
    fun normalize(version: String): String? = parts(version)?.joinToString(".")

    /** SHA-256 of a file, in lower-case hex (to compare with [Release.sha256]). */
    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    /** SHA-256 of some bytes, in lower-case hex (signing certificates are compared by this). */
    fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private val HEX64 = Regex("[0-9a-f]{64}")

    private fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun parts(version: String): List<Int>? {
        val v = version.trim().removePrefix("v").removePrefix("V")
        val m = Regex("^\\d+(?:\\.\\d+){0,3}").find(v)?.value ?: return null
        return m.split('.').map { it.toIntOrNull() ?: return null }
    }
}
