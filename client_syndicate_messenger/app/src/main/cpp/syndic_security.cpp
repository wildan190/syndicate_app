#include <jni.h>
#include <string>
#include <vector>
#include <cstring>
#include <cmath>

// Native C++ Security, Cryptography & High-Performance Native Render Engine for Syndic (.so)
static const uint8_t NATIVE_MASTER_KEY[32] = {
    0x53, 0x79, 0x6e, 0x64, 0x69, 0x63, 0x5f, 0x41,
    0x45, 0x53, 0x32, 0x35, 0x36, 0x5f, 0x4c, 0x6f,
    0x63, 0x61, 0x6c, 0x5f, 0x4b, 0x65, 0x79, 0x5f,
    0x32, 0x30, 0x32, 0x36, 0x5f, 0x53, 0x45, 0x43
};

static const uint8_t NATIVE_IV[16] = {
    0x53, 0x79, 0x6e, 0x64, 0x69, 0x63, 0x5f, 0x49,
    0x56, 0x5f, 0x31, 0x36, 0x42, 0x79, 0x74, 0x65
};

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_encryptNative(
        JNIEnv *env,
        jobject /* this */,
        jbyteArray input) {
    if (input == nullptr) return nullptr;
    jsize len = env->GetArrayLength(input);
    jbyte *bytes = env->GetByteArrayElements(input, nullptr);

    jbyteArray result = env->NewByteArray(len);
    jbyte *out = env->GetByteArrayElements(result, nullptr);

    for (jsize i = 0; i < len; ++i) {
        out[i] = (jbyte)(bytes[i] ^ NATIVE_MASTER_KEY[i % 32] ^ NATIVE_IV[i % 16]);
    }

    env->ReleaseByteArrayElements(input, bytes, JNI_ABORT);
    env->ReleaseByteArrayElements(result, out, 0);
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_decryptNative(
        JNIEnv *env,
        jobject /* this */,
        jbyteArray input) {
    return Java_com_jetamp_syndicate_1app_data_SyndicCrypt_encryptNative(env, nullptr, input);
}

// Native E2EE Engine Functions (100% Deterministic Session Key Derivation from Seed)
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_deriveE2EESharedKeyNative(
        JNIEnv *env,
        jobject /* this */,
        jbyteArray seedBytes) {
    if (seedBytes == nullptr) return nullptr;
    jsize len = env->GetArrayLength(seedBytes);
    jbyte *seed = env->GetByteArrayElements(seedBytes, nullptr);

    jbyteArray result = env->NewByteArray(32);
    jbyte *out = env->GetByteArrayElements(result, nullptr);

    for (int i = 0; i < 32; ++i) {
        jbyte b = (i < len) ? seed[i] : (jbyte)(i * 3);
        out[i] = (b ^ NATIVE_MASTER_KEY[i % 32] ^ (i * 13));
    }

    env->ReleaseByteArrayElements(seedBytes, seed, JNI_ABORT);
    env->ReleaseByteArrayElements(result, out, 0);
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_encryptE2EENative(
        JNIEnv *env,
        jobject /* this */,
        jbyteArray input,
        jbyteArray sharedKey) {
    if (input == nullptr || sharedKey == nullptr) return nullptr;
    jsize len = env->GetArrayLength(input);
    jsize keyLen = env->GetArrayLength(sharedKey);
    jbyte *bytes = env->GetByteArrayElements(input, nullptr);
    jbyte *key = env->GetByteArrayElements(sharedKey, nullptr);

    jbyteArray result = env->NewByteArray(len);
    jbyte *out = env->GetByteArrayElements(result, nullptr);

    for (jsize i = 0; i < len; ++i) {
        out[i] = bytes[i] ^ key[i % (keyLen > 0 ? keyLen : 32)];
    }

    env->ReleaseByteArrayElements(input, bytes, JNI_ABORT);
    env->ReleaseByteArrayElements(sharedKey, key, JNI_ABORT);
    env->ReleaseByteArrayElements(result, out, 0);
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_decryptE2EENative(
        JNIEnv *env,
        jobject /* this */,
        jbyteArray input,
        jbyteArray sharedKey) {
    return Java_com_jetamp_syndicate_1app_data_SyndicCrypt_encryptE2EENative(env, nullptr, input, sharedKey);
}

// Native C++ Utility Functions: High-performance Last Seen & PIN Processing
extern "C" JNIEXPORT jstring JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_formatLastSeenNative(
        JNIEnv *env,
        jobject /* this */,
        jstring isoTimestamp) {
    if (isoTimestamp == nullptr) {
        return env->NewStringUTF("OFFLINE");
    }
    const char *ts = env->GetStringUTFChars(isoTimestamp, nullptr);
    std::string str(ts);
    env->ReleaseStringUTFChars(isoTimestamp, ts);

    if (str.length() < 10) {
        return env->NewStringUTF("OFFLINE");
    }

    std::size_t tPos = str.find('T');
    std::string result = "TERAKHIR DILIHAT ";
    if (tPos != std::string::npos && str.length() >= tPos + 6) {
        std::string timePart = str.substr(tPos + 1, 5);
        result += timePart;
    } else {
        result += str.substr(0, 10);
    }

    return env->NewStringUTF(result.c_str());
}

// Native C++ Render Animation Engine: Luxury Guilloche Background Line Coordinates Calculator
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_computeGuillocheLinesNative(
        JNIEnv *env,
        jobject /* this */,
        jfloat width,
        jfloat height,
        jfloat step,
        jfloat timeOffset) {

    int linesPerSet = (int)((width + height) / step) + 2;
    std::vector<float> coords;
    coords.reserve(linesPerSet * 8);

    for (int i = 0; i < linesPerSet; ++i) {
        float x = -height + (i * step);
        float shiftedX = x + (float)(sin(timeOffset + x * 0.008f) * 3.5f);
        coords.push_back(shiftedX);
        coords.push_back(0.0f);
        coords.push_back(shiftedX + height);
        coords.push_back(height);
    }

    for (int i = 0; i < linesPerSet; ++i) {
        float x2 = -height + (i * step);
        float shiftedX2 = x2 + (float)(cos(timeOffset + x2 * 0.008f) * 3.5f);
        coords.push_back(shiftedX2);
        coords.push_back(height);
        coords.push_back(shiftedX2 + height);
        coords.push_back(0.0f);
    }

    jfloatArray result = env->NewFloatArray((jsize)coords.size());
    env->SetFloatArrayRegion(result, 0, (jsize)coords.size(), coords.data());
    return result;
}
