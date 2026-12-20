package com.parivaarpay.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.parivaarpay.shared.data.DeviceSigner
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec

/**
 * Non-exportable EC P-256 device identity stored in Android Keystore (D-1).
 * The challenge is signed with SHA256withECDSA and encoded as ASN.1 DER, as
 * required by the backend verifier (docs/BACKEND.md).
 */
class KeystoreDeviceSigner : DeviceSigner {

    @Synchronized
    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    @Synchronized
    private fun privateKey(): PrivateKey {
        val keyStore = loadKeyStore()
        (keyStore.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry)?.let { return it.privateKey }
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        generator.initialize(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        generator.generateKeyPair()
        return (keyStore.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry).privateKey
    }

    @Synchronized
    override fun publicKeyBase64(): String {
        // First launch: device registration asks for the public key before any
        // signing happens, so make sure the Keystore key pair exists first.
        privateKey()
        val keyStore = loadKeyStore()
        val certificate = keyStore.getCertificate(ALIAS) as X509Certificate
        return Base64.encodeToString(certificate.publicKey.encoded, Base64.NO_WRAP)
    }

    @Synchronized
    override fun signChallengeBase64(message: String): String {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey())
        signer.update(message.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(signer.sign(), Base64.NO_WRAP)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "parivaarpay_device_key"
    }
}
