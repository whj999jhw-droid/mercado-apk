#include <jni.h>
#include <string>
#include <vector>
#include <android/log.h>

static const char* kTag = "esimlpa-native";

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_oneplus_esimlpa_MainActivity_nativeBuildInfo(JNIEnv* env, jclass) {
    const char* info = "NDK arm64-v8a module loaded (CMake 3.22.1)";
    __android_log_print(ANDROID_LOG_INFO, kTag, "%s", info);
    return env->NewStringUTF(info);
}

// Parses BER-TLV tag 0x48 (EID) from an APDU response and returns 32 digits.
extern "C" JNIEXPORT jstring JNICALL
Java_com_example_oneplus_esimlpa_MainActivity_nativeParseEid(JNIEnv* env, jclass, jbyteArray response) {
    if (response == nullptr) {
        return env->NewStringUTF("");
    }

    const jsize len = env->GetArrayLength(response);
    std::vector<unsigned char> data(static_cast<size_t>(len));
    env->GetByteArrayRegion(response, 0, len, reinterpret_cast<jbyte*>(data.data()));

    static const char hex[] = "0123456789ABCDEF";
    for (size_t i = 0; i + 1 < data.size(); ++i) {
        if (data[i] != 0x48) {
            continue;
        }

        size_t value_offset = i + 2;
        int value_len = data[i + 1];
        if (value_len == 0x81 && value_offset < data.size()) {
            value_len = data[value_offset];
            ++value_offset;
        }

        if (value_len <= 0 || value_offset + static_cast<size_t>(value_len) > data.size()) {
            continue;
        }

        std::string eid;
        eid.reserve(static_cast<size_t>(value_len) * 2);
        for (int j = 0; j < value_len; ++j) {
            const unsigned char b = data[value_offset + static_cast<size_t>(j)];
            eid.push_back(hex[(b >> 4) & 0x0F]);
            eid.push_back(hex[b & 0x0F]);
        }
        return env->NewStringUTF(eid.c_str());
    }

    return env->NewStringUTF("");
}
