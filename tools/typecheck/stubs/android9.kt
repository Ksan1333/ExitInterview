@file:Suppress("UNUSED_PARAMETER", "unused")

package android.net

abstract class Uri {
    companion object {
        fun parse(uriString: String): Uri = throw IllegalStateException()
    }
}
