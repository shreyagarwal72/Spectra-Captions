// SPDX-License-Identifier: GPL-3.0-or-later
package app.spectra.tweaker.captions

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Verifies the installed Spectra main app matches the official release signing certificate,
 * so Spectra Captions can be signed with its own independent keystore.
 */
object SpectraCertVerifier {
    private const val OFFICIAL_SHA256 =
        "F24A9D4B56E52846D37A9AF74805D14E500BBAC59AFDBFEF12083406FD049850"

    private val SPECTRA_PACKAGES = listOf("com.spectra.tweaker", "app.spectra.tweaker")

    fun isOfficialSpectraInstalled(context: Context): Boolean {
        val pm = context.packageManager
        return SPECTRA_PACKAGES.any { pkg -> hasMatchingSignature(pm, pkg) }
    }

    private fun hasMatchingSignature(pm: PackageManager, packageName: String): Boolean = runCatching {
        val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signingInfo = info.signingInfo ?: return false
        val certs = if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners
        } else {
            signingInfo.signingCertificateHistory
        }
        val digest = MessageDigest.getInstance("SHA-256")
        certs.any { sig ->
            digest.reset()
            val hex = digest.digest(sig.toByteArray()).joinToString("") { "%02X".format(it) }
            hex.equals(OFFICIAL_SHA256, ignoreCase = true)
        }
    }.getOrDefault(false)
}
