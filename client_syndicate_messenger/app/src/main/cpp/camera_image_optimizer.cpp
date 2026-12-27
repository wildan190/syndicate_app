#include <android/bitmap.h>
#include <jni.h>
#include <algorithm>
#include <cstdint>

extern "C" JNIEXPORT jboolean JNICALL
Java_com_jetamp_syndicate_1app_data_CameraImageOptimizer_scaleArgb8888(
        JNIEnv *env,
        jobject /* this */,
        jobject source_bitmap,
        jobject destination_bitmap) {
    AndroidBitmapInfo source_info{};
    AndroidBitmapInfo destination_info{};
    if (AndroidBitmap_getInfo(env, source_bitmap, &source_info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        AndroidBitmap_getInfo(env, destination_bitmap, &destination_info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        source_info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        destination_info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        source_info.width == 0 || source_info.height == 0 ||
        destination_info.width == 0 || destination_info.height == 0) {
        return JNI_FALSE;
    }

    void *source_pixels = nullptr;
    void *destination_pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, source_bitmap, &source_pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return JNI_FALSE;
    }
    if (AndroidBitmap_lockPixels(env, destination_bitmap, &destination_pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, source_bitmap);
        return JNI_FALSE;
    }

    const auto *source = static_cast<const uint8_t *>(source_pixels);
    auto *destination = static_cast<uint8_t *>(destination_pixels);
    const float x_ratio = static_cast<float>(source_info.width) /
                          static_cast<float>(destination_info.width);
    const float y_ratio = static_cast<float>(source_info.height) /
                          static_cast<float>(destination_info.height);

    for (uint32_t y = 0; y < destination_info.height; ++y) {
        const float source_y = (static_cast<float>(y) + 0.5f) * y_ratio - 0.5f;
        const uint32_t y0 = static_cast<uint32_t>(std::max(0.0f, source_y));
        const uint32_t y1 = std::min(y0 + 1, source_info.height - 1);
        const float fy = std::clamp(source_y - static_cast<float>(y0), 0.0f, 1.0f);
        auto *destination_row = destination + y * destination_info.stride;
        const auto *source_row0 = source + y0 * source_info.stride;
        const auto *source_row1 = source + y1 * source_info.stride;

        for (uint32_t x = 0; x < destination_info.width; ++x) {
            const float source_x = (static_cast<float>(x) + 0.5f) * x_ratio - 0.5f;
            const uint32_t x0 = static_cast<uint32_t>(std::max(0.0f, source_x));
            const uint32_t x1 = std::min(x0 + 1, source_info.width - 1);
            const float fx = std::clamp(source_x - static_cast<float>(x0), 0.0f, 1.0f);
            const uint8_t *p00 = source_row0 + x0 * 4;
            const uint8_t *p10 = source_row0 + x1 * 4;
            const uint8_t *p01 = source_row1 + x0 * 4;
            const uint8_t *p11 = source_row1 + x1 * 4;
            uint8_t *out = destination_row + x * 4;

            for (int channel = 0; channel < 4; ++channel) {
                const float top = p00[channel] + (p10[channel] - p00[channel]) * fx;
                const float bottom = p01[channel] + (p11[channel] - p01[channel]) * fx;
                out[channel] = static_cast<uint8_t>(std::clamp(top + (bottom - top) * fy, 0.0f, 255.0f));
            }
        }
    }

    AndroidBitmap_unlockPixels(env, destination_bitmap);
    AndroidBitmap_unlockPixels(env, source_bitmap);
    return JNI_TRUE;
}
