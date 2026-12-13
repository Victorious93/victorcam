package com.victorious.cam.xposed

import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Refuses apps that embed an identity-verification (KYC / liveness / ID-document) SDK,
 * or a bank-account-linking SDK, even when the host app's package name looks harmless.
 *
 * [HookDenylist] only looks at the package name, so a dating or marketplace app that ships
 * Onfido or Jumio under its own package would otherwise pass. This scans the app's dex
 * files for the SDK's type descriptors (for example "Lcom/onfido/"), which every APK that
 * bundles the SDK contains.
 *
 * The scan is fail-closed: if the APK can't be read, the app is refused.
 * The list is not exhaustive; it covers common vendors and errs toward refusing.
 */
object KycSdkDetector {

    data class Signature(val vendor: String, val packagePrefix: String) {
        /** Dex type descriptor prefix, e.g. "com.onfido" -> "Lcom/onfido/". */
        val descriptor: ByteArray =
            ("L" + packagePrefix.trim('.').replace('.', '/') + "/").toByteArray(Charsets.US_ASCII)
    }

    val SIGNATURES: List<Signature> = listOf(
        Signature("Onfido", "com.onfido"),
        Signature("Jumio", "com.jumio"),
        Signature("Veriff", "com.veriff"),
        Signature("Veriff", "mobi.lab.veriff"),
        Signature("Persona", "com.withpersona"),
        Signature("Sumsub", "com.sumsub"),
        Signature("Socure", "com.socure"),
        Signature("Incode", "com.incode"),
        Signature("FaceTec", "com.facetec"),
        Signature("iProov", "com.iproov"),
        Signature("Mitek", "com.miteksystems"),
        Signature("IDnow", "de.idnow"),
        Signature("Regula", "com.regula.documentreader"),
        Signature("Regula", "com.regula.facesdk"),
        Signature("AU10TIX", "com.au10tix"),
        Signature("Shufti Pro", "com.shuftipro"),
        Signature("Trulioo", "com.trulioo"),
        Signature("MetaMap", "com.getmati"),
        Signature("MetaMap", "com.metamap"),
        Signature("Yoti", "com.yoti"),
        Signature("Microblink BlinkID", "com.microblink.blinkid"),
        Signature("Daon", "com.daon"),
        Signature("Innovatrics DOT", "com.innovatrics.dot"),
        Signature("Stripe Identity", "com.stripe.android.identity"),
        Signature("Plaid Link", "com.plaid.link"),
        Signature("Alloy", "co.alloy"),
        Signature("Entrust", "com.entrust.identity")
    )

    sealed class Result {
        object Clean : Result()
        data class Found(val vendor: String, val packagePrefix: String) : Result()
        data class Unreadable(val reason: String) : Result()

        val refused: Boolean get() = this !is Clean

        fun describe(): String = when (this) {
            Clean -> "no identity-verification SDK found"
            is Found -> "embeds ${vendor} SDK (${packagePrefix}) - identity-verification apps cannot be hooked"
            is Unreadable -> "could not inspect app (${reason}) - refused (fail-closed)"
        }
    }

    /** Returns the first signature whose descriptor occurs in [dex], or null. */
    fun findInDex(dex: ByteArray, signatures: List<Signature> = SIGNATURES): Signature? {
        val size = dex.size
        val marker = 'L'.code.toByte()
        var i = 0
        while (i < size) {
            if (dex[i] == marker) {
                for (sig in signatures) {
                    val d = sig.descriptor
                    if (i + d.size <= size && regionMatches(dex, i, d)) return sig
                }
            }
            i++
        }
        return null
    }

    private fun regionMatches(hay: ByteArray, at: Int, needle: ByteArray): Boolean {
        for (k in needle.indices) if (hay[at + k] != needle[k]) return false
        return true
    }

    /** Scans every top-level classes*.dex in each APK path (base + splits). Fail-closed. */
    fun scanApks(apkPaths: List<String>): Result {
        val paths = apkPaths.filter { it.isNotBlank() }
        if (paths.isEmpty()) return Result.Unreadable("no APK path")
        for (path in paths) {
            val file = File(path)
            if (!file.canRead()) return Result.Unreadable("cannot read ${file.name}")
            try {
                ZipFile(file).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        if (e.isDirectory || !isDexName(e.name)) continue
                        val bytes = zip.getInputStream(e).use { readAll(it) }
                        findInDex(bytes)?.let { return Result.Found(it.vendor, it.packagePrefix) }
                    }
                }
            } catch (t: Throwable) {
                return Result.Unreadable("${file.name}: ${t.javaClass.simpleName}")
            }
        }
        return Result.Clean
    }

    internal fun isDexName(name: String): Boolean =
        !name.contains('/') && name.startsWith("classes") && name.endsWith(".dex")

    private fun readAll(input: InputStream): ByteArray = input.readBytes()
}
