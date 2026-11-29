@file:Suppress("UNUSED_PARAMETER", "unused")

package android.content.pm

abstract class PackageManager {
    abstract fun getPackageInfo(packageName: String, flags: Int): PackageInfo
    abstract fun getPackageArchiveInfo(archiveFilePath: String, flags: Int): PackageInfo?
    abstract fun canRequestPackageInstalls(): Boolean

    companion object {
        const val GET_SIGNATURES = 0x00000040
        const val GET_SIGNING_CERTIFICATES = 0x08000000
    }
}

open class PackageInfo {
    @JvmField var packageName: String = ""
    @JvmField var versionName: String? = null
    @JvmField var signingInfo: SigningInfo? = null
}

class SigningInfo {
    val apkContentsSigners: Array<Signature>? = null
    val signingCertificateHistory: Array<Signature>? = null
    fun hasMultipleSigners(): Boolean = false
}

class Signature {
    fun toByteArray(): ByteArray = ByteArray(0)
}
