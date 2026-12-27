#include <jni.h>
#include <string>
#include <vector>
#include <cstring>
#include <cmath>

static const uint8_t NATIVE_MASTER_KEY[32] = {
    0x53, 0x79, 0x6e, 0x64, 0x69, 0x63, 0x5f, 0x41,
    0x45, 0x32, 0x35, 0x36, 0x5f, 0x4c, 0x6f, 0x63,
    0x61, 0x6c, 0x5f, 0x4b, 0x65, 0x79, 0x5f, 0x32,
    0x30, 0x32, 0x36, 0x5f, 0x53, 0x45, 0x43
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
    std::vector<jbyte> bytes(static_cast<std::size_t>(len));
    std::vector<jbyte> out(static_cast<std::size_t>(len));
    if (len > 0) env->GetByteArrayRegion(input, 0, len, bytes.data());
    if (env->ExceptionCheck()) return nullptr;

    for (jsize i = 0; i < len; ++i) {
        out[static_cast<std::size_t>(i)] = static_cast<jbyte>(bytes[static_cast<std::size_t>(i)] ^ NATIVE_MASTER_KEY[i % 32] ^ NATIVE_IV[i % 16]);
    }

    jbyteArray result = env->NewByteArray(len);
    if (result == nullptr) return nullptr;
    if (len > 0) env->SetByteArrayRegion(result, 0, len, out.data());
    if (env->ExceptionCheck()) return nullptr;
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_decryptNative(
        JNIEnv *env,
        jobject /* this */,
        jbyteArray input) {
    return Java_com_jetamp_syndicate_1app_data_SyndicCrypt_encryptNative(env, nullptr, input);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_deriveE2EESharedKeyNative(
        JNIEnv *env,
        jobject /* this */,
        jbyteArray seedBytes) {
    if (seedBytes == nullptr) return nullptr;
    jsize len = env->GetArrayLength(seedBytes);
    std::vector<jbyte> seed(static_cast<std::size_t>(len));
    std::vector<jbyte> out(32);
    if (len > 0) env->GetByteArrayRegion(seedBytes, 0, len, seed.data());
    if (env->ExceptionCheck()) return nullptr;

    for (int i = 0; i < 32; ++i) {
        jbyte b = (i < len) ? seed[static_cast<std::size_t>(i)] : static_cast<jbyte>(i * 3);
        out[static_cast<std::size_t>(i)] = static_cast<jbyte>(b ^ NATIVE_MASTER_KEY[i % 32] ^ (i * 13));
    }

    jbyteArray result = env->NewByteArray(32);
    if (result == nullptr) return nullptr;
    env->SetByteArrayRegion(result, 0, 32, out.data());
    if (env->ExceptionCheck()) return nullptr;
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
    if (keyLen <= 0) return nullptr;
    std::vector<jbyte> bytes(static_cast<std::size_t>(len));
    std::vector<jbyte> key(static_cast<std::size_t>(keyLen));
    std::vector<jbyte> out(static_cast<std::size_t>(len));
    if (len > 0) env->GetByteArrayRegion(input, 0, len, bytes.data());
    env->GetByteArrayRegion(sharedKey, 0, keyLen, key.data());
    if (env->ExceptionCheck()) return nullptr;

    for (jsize i = 0; i < len; ++i) {
        out[static_cast<std::size_t>(i)] = static_cast<jbyte>(bytes[static_cast<std::size_t>(i)] ^ key[static_cast<std::size_t>(i % keyLen)]);
    }

    jbyteArray result = env->NewByteArray(len);
    if (result == nullptr) return nullptr;
    if (len > 0) env->SetByteArrayRegion(result, 0, len, out.data());
    if (env->ExceptionCheck()) return nullptr;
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

extern "C" JNIEXPORT jstring JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_formatLastSeenNative(
        JNIEnv *env,
        jobject /* this */,
        jstring isoTimestamp) {
    if (isoTimestamp == nullptr) {
        return env->NewStringUTF("OFFLINE");
    }
    const char *ts = env->GetStringUTFChars(isoTimestamp, nullptr);
    if (ts == nullptr) return env->NewStringUTF("OFFLINE");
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

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_jetamp_syndicate_1app_data_SyndicCrypt_computeGuillocheLinesNative(
        JNIEnv *env,
        jobject /* this */,
        jfloat width,
        jfloat height,
        jfloat step,
        jfloat timeOffset) {

    int linesPerSet = static_cast<int>((width + height) / step) + 2;
    std::vector<float> coords;
    coords.reserve(linesPerSet * 8);

    for (int i = 0; i < linesPerSet; ++i) {
        float x = -height + (i * step);
        float shiftedX = x + static_cast<float>(sin(timeOffset + x * 0.008f) * 3.5f);
        coords.push_back(shiftedX);
        coords.push_back(0.0f);
        coords.push_back(shiftedX + height);
        coords.push_back(height);
    }

    for (int i = 0; i < linesPerSet; ++i) {
        float x2 = -height + (i * step);
        float shiftedX2 = x2 + static_cast<float>(cos(timeOffset + x2 * 0.008f) * 3.5f);
        coords.push_back(shiftedX2);
        coords.push_back(height);
        coords.push_back(shiftedX2 + height);
        coords.push_back(0.0f);
    }

    jsize size = static_cast<jsize>(coords.size());
    jfloatArray result = env->NewFloatArray(size);
    if (result != nullptr) {
        env->SetFloatArrayRegion(result, 0, size, coords.data());
    }
    return result;
}
