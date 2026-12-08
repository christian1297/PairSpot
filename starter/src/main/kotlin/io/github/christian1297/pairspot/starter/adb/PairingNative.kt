package io.github.christian1297.pairspot.starter.adb

/** JNI wrapper around BoringSSL SPAKE2 + AES-128-GCM (see pairing_jni.cpp). Client role only. */
object PairingNative {
    init {
        System.loadLibrary("pairspotstarter")
    }

    external fun create(password: ByteArray): Long
    external fun ourMessage(handle: Long): ByteArray
    external fun initCipher(handle: Long, theirMessage: ByteArray): Boolean
    external fun encrypt(handle: Long, plain: ByteArray): ByteArray?
    external fun decrypt(handle: Long, sealed: ByteArray): ByteArray?
    external fun destroy(handle: Long)
}
