// Derived from AOSP packages/modules/adb, Copyright (C) The Android Open Source Project,
// licensed under the Apache License 2.0 (see THIRD_PARTY_NOTICES.md). Changed for PairSpot Starter:
// rewritten in Kotlin, client side only, reduced to what the Starter needs.

package io.github.christian1297.pairspot.starter.adb

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import javax.security.auth.x500.X500Principal

/** AndroidKeyStore keys of the Starter (SPEC 2.8.5). */
object AdbKeys {
    /** Long-lived ADB key: usable only for 15 s after biometrics/PIN. */
    const val ADB_KEY = "adb-key"
    /** Throwaway key for the TLS layer of the pairing connection, deleted after pairing. */
    const val PAIR_TLS_KEY = "pair-tls-throwaway"

    private const val PROVIDER = "AndroidKeyStore"
    const val AUTH_SECONDS = 15

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    fun exists(alias: String): Boolean = keyStore().containsAlias(alias)

    fun delete(alias: String) {
        val ks = keyStore()
        if (ks.containsAlias(alias)) ks.deleteEntry(alias)
    }

    /** Creates an RSA-2048 key (e = 65537, the only format adb accepts). */
    fun generate(alias: String, authBound: Boolean, strongBox: Boolean) {
        delete(alias)
        val builder =
            KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT,
                )
                .setAlgorithmParameterSpec(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
                .setDigests(
                    KeyProperties.DIGEST_NONE,
                    KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384,
                    KeyProperties.DIGEST_SHA512,
                )
                .setSignaturePaddings(
                    KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                    KeyProperties.SIGNATURE_PADDING_RSA_PSS,
                )
                // Raw RSA in case the TLS stack needs it for RSA-PSS (PoC-21).
                .setEncryptionPaddings(
                    KeyProperties.ENCRYPTION_PADDING_NONE,
                    KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1,
                )
                .setRandomizedEncryptionRequired(false)
                .setCertificateSubject(X500Principal("CN=PairSpot Starter"))
                .setIsStrongBoxBacked(strongBox)
        if (authBound) {
            builder
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(
                    AUTH_SECONDS,
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                )
                .setUnlockedDeviceRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
        }
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, PROVIDER).run {
            initialize(builder.build())
            generateKeyPair()
        }
    }

    fun privateKey(alias: String): PrivateKey = keyStore().getKey(alias, null) as PrivateKey

    /**
     * Android invalidated the key (new screen lock or fingerprint, SPEC 2.8.6). Checked without a
     * prompt: initSign throws KeyPermanentlyInvalidatedException for an invalidated key; for a valid
     * one it succeeds or only reports that authentication is missing. Nothing is signed.
     */
    fun isInvalidated(alias: String): Boolean = try {
        Signature.getInstance("SHA256withRSA").initSign(privateKey(alias))
        false
    } catch (e: Exception) {
        // Some devices wrap it (e.g. in UnrecoverableKeyException) instead of throwing it directly.
        generateSequence<Throwable>(e) { it.cause }.take(5).any { it is KeyPermanentlyInvalidatedException }
    }

    fun certificate(alias: String): X509Certificate = keyStore().getCertificate(alias) as X509Certificate

    /**
     * ADB public key string: base64 of the 524-byte android_pubkey struct + " user@host"
     * (AOSP libcrypto_utils/android_pubkey.cpp, adb crypto/rsa_2048_key.cpp).
     */
    fun adbPublicKey(alias: String): String {
        val pub = certificate(alias).publicKey as RSAPublicKey
        val n = pub.modulus
        val words = 64 // 2048 / 32
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = r32.subtract(n.mod(r32).modInverse(r32)).toLong().toInt()
        val rr = BigInteger.ONE.shiftLeft(4096).mod(n)
        val buf = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(words)
        buf.putInt(n0inv)
        buf.put(littleEndian(n, 256))
        buf.put(littleEndian(rr, 256))
        buf.putInt(pub.publicExponent.toInt())
        val b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP)
        return "$b64 pairspot-starter@phone"
    }

    private fun littleEndian(value: BigInteger, size: Int): ByteArray {
        val big = value.toByteArray() // big-endian, maybe with a leading 0
        val out = ByteArray(size)
        for (i in 0 until size) {
            val src = big.size - 1 - i
            out[i] = if (src >= 0) big[src] else 0
        }
        return out
    }
}
