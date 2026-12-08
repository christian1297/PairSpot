// SPAKE2 + AES-128-GCM for ADB wireless pairing, client role only.
// Derived from AOSP packages/modules/adb pairing_auth/pairing_auth.cpp and aes_128_gcm.cpp,
// Copyright (C) The Android Open Source Project, licensed under the Apache License 2.0
// (see THIRD_PARTY_NOTICES.md). Changed for PairSpot Starter (SPEC 2.8.8): client role only, JNI glue.

#include <jni.h>
#include <openssl/aead.h>
#include <openssl/curve25519.h>
#include <openssl/digest.h>
#include <openssl/hkdf.h>
#include <openssl/mem.h>

#include <cstdint>
#include <cstring>
#include <vector>

namespace {

// sizeof() includes the terminating NUL, exactly as in AOSP.
const uint8_t kClientName[] = "adb pair client";
const uint8_t kServerName[] = "adb pair server";
const uint8_t kHkdfInfo[] = "adb pairing_auth aes-128-gcm key";
constexpr size_t kHkdfKeyLength = 16;

struct PairingCtx {
    SPAKE2_CTX* spake2 = nullptr;
    std::vector<uint8_t> ourMsg;
    EVP_AEAD_CTX aead;
    bool cipherReady = false;
    uint64_t encSequence = 0;
    uint64_t decSequence = 0;
};

PairingCtx* fromHandle(jlong handle) { return reinterpret_cast<PairingCtx*>(handle); }

std::vector<uint8_t> toVector(JNIEnv* env, jbyteArray array) {
    jsize len = env->GetArrayLength(array);
    std::vector<uint8_t> out(static_cast<size_t>(len));
    env->GetByteArrayRegion(array, 0, len, reinterpret_cast<jbyte*>(out.data()));
    return out;
}

jbyteArray toJava(JNIEnv* env, const uint8_t* data, size_t len) {
    jbyteArray out = env->NewByteArray(static_cast<jsize>(len));
    if (out == nullptr) return nullptr;  // OutOfMemoryError is pending in Java
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte*>(data));
    return out;
}

void nonceFor(uint64_t sequence, uint8_t* nonce, size_t nonceLen) {
    memset(nonce, 0, nonceLen);
    memcpy(nonce, &sequence, sizeof(sequence));  // little-endian on arm64, as in AOSP
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_christian1297_pairspot_starter_adb_PairingNative_create(JNIEnv* env, jobject,
                                                                       jbyteArray password) {
    auto* ctx = new PairingCtx();
    EVP_AEAD_CTX_zero(&ctx->aead);
    ctx->spake2 = SPAKE2_CTX_new(spake2_role_alice, kClientName, sizeof(kClientName), kServerName,
                                 sizeof(kServerName));
    if (ctx->spake2 == nullptr) {
        delete ctx;
        return 0;
    }
    std::vector<uint8_t> pw = toVector(env, password);
    uint8_t msg[SPAKE2_MAX_MSG_SIZE];
    size_t msgLen = 0;
    int ok = SPAKE2_generate_msg(ctx->spake2, msg, &msgLen, sizeof(msg), pw.data(), pw.size());
    OPENSSL_cleanse(pw.data(), pw.size());
    if (!ok) {
        SPAKE2_CTX_free(ctx->spake2);
        delete ctx;
        return 0;
    }
    ctx->ourMsg.assign(msg, msg + msgLen);
    return reinterpret_cast<jlong>(ctx);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_christian1297_pairspot_starter_adb_PairingNative_ourMessage(JNIEnv* env, jobject,
                                                                           jlong handle) {
    PairingCtx* ctx = fromHandle(handle);
    return toJava(env, ctx->ourMsg.data(), ctx->ourMsg.size());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_christian1297_pairspot_starter_adb_PairingNative_initCipher(JNIEnv* env, jobject,
                                                                           jlong handle,
                                                                           jbyteArray theirMsg) {
    PairingCtx* ctx = fromHandle(handle);
    if (ctx->cipherReady) return JNI_FALSE;
    std::vector<uint8_t> their = toVector(env, theirMsg);
    uint8_t keyMaterial[SPAKE2_MAX_KEY_SIZE];
    size_t keyMaterialLen = 0;
    if (!SPAKE2_process_msg(ctx->spake2, keyMaterial, &keyMaterialLen, sizeof(keyMaterial),
                            their.data(), their.size())) {
        return JNI_FALSE;
    }
    uint8_t key[kHkdfKeyLength];
    bool ok = HKDF(key, sizeof(key), EVP_sha256(), keyMaterial, keyMaterialLen, nullptr, 0,
                   kHkdfInfo, sizeof(kHkdfInfo) - 1) == 1 &&
              EVP_AEAD_CTX_init(&ctx->aead, EVP_aead_aes_128_gcm(), key, sizeof(key),
                                EVP_AEAD_DEFAULT_TAG_LENGTH, nullptr) == 1;
    OPENSSL_cleanse(keyMaterial, sizeof(keyMaterial));
    OPENSSL_cleanse(key, sizeof(key));
    ctx->cipherReady = ok;
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_christian1297_pairspot_starter_adb_PairingNative_encrypt(JNIEnv* env, jobject,
                                                                        jlong handle,
                                                                        jbyteArray plain) {
    PairingCtx* ctx = fromHandle(handle);
    if (!ctx->cipherReady) return nullptr;
    std::vector<uint8_t> in = toVector(env, plain);
    const EVP_AEAD* aead = EVP_AEAD_CTX_aead(&ctx->aead);
    std::vector<uint8_t> out(in.size() + EVP_AEAD_max_overhead(aead));
    std::vector<uint8_t> nonce(EVP_AEAD_nonce_length(aead));
    nonceFor(ctx->encSequence, nonce.data(), nonce.size());
    size_t written = 0;
    if (!EVP_AEAD_CTX_seal(&ctx->aead, out.data(), &written, out.size(), nonce.data(),
                           nonce.size(), in.data(), in.size(), nullptr, 0)) {
        return nullptr;
    }
    ctx->encSequence++;
    return toJava(env, out.data(), written);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_christian1297_pairspot_starter_adb_PairingNative_decrypt(JNIEnv* env, jobject,
                                                                        jlong handle,
                                                                        jbyteArray sealed) {
    PairingCtx* ctx = fromHandle(handle);
    if (!ctx->cipherReady) return nullptr;
    std::vector<uint8_t> in = toVector(env, sealed);
    const EVP_AEAD* aead = EVP_AEAD_CTX_aead(&ctx->aead);
    std::vector<uint8_t> out(in.size());
    std::vector<uint8_t> nonce(EVP_AEAD_nonce_length(aead));
    nonceFor(ctx->decSequence, nonce.data(), nonce.size());
    size_t written = 0;
    if (!EVP_AEAD_CTX_open(&ctx->aead, out.data(), &written, out.size(), nonce.data(),
                           nonce.size(), in.data(), in.size(), nullptr, 0)) {
        return nullptr;
    }
    ctx->decSequence++;
    return toJava(env, out.data(), written);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_christian1297_pairspot_starter_adb_PairingNative_destroy(JNIEnv*, jobject,
                                                                        jlong handle) {
    PairingCtx* ctx = fromHandle(handle);
    if (ctx == nullptr) return;
    if (ctx->cipherReady) EVP_AEAD_CTX_cleanup(&ctx->aead);
    if (ctx->spake2 != nullptr) SPAKE2_CTX_free(ctx->spake2);
    delete ctx;
}
