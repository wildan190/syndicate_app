#include <android/bitmap.h>
#include <jni.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <vector>

namespace {
constexpr std::size_t kChannels = 4U;
constexpr std::size_t kLutSize = 256U;

const std::array<float, kLutSize>& tone_lut() {
    static const std::array<float, kLutSize> lut = [] {
        std::array<float, kLutSize> values{};
        for (std::size_t i = 0; i < values.size(); ++i) {
            const float x = static_cast<float>(i) / 255.0F;
            // A restrained S curve with gentle shadow lift and a normalized
            // filmic shoulder. Endpoints remain stable to avoid color clipping.
            const float s_curve = x + 0.10F * x * (1.0F - x) * (2.0F * x - 1.0F);
            const float lifted = s_curve + 0.020F * std::pow(1.0F - x, 4.0F);
            const float shoulder = 1.0F - std::exp(-1.65F * lifted);
            const float white = 1.0F - std::exp(-1.65F * 1.020F);
            values[i] = std::clamp(shoulder / white, 0.0F, 1.0F);
        }
        values.front() = 0.020F;
        values.back() = 1.0F;
        return values;
    }();
    return lut;
}

inline float luminance(float r, float g, float b) {
    return 0.2126F * r + 0.7152F * g + 0.0722F * b;
}

inline std::uint8_t to_byte(float value) {
    return static_cast<std::uint8_t>(std::clamp(value * 255.0F + 0.5F, 0.0F, 255.0F));
}

bool valid_info(const AndroidBitmapInfo& info) {
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width == 0U || info.height == 0U) return false;
    constexpr auto max_size = std::numeric_limits<std::size_t>::max();
    const auto width = static_cast<std::size_t>(info.width);
    const auto height = static_cast<std::size_t>(info.height);
    if (width > max_size / kChannels) return false;
    const std::size_t row_bytes = width * kChannels;
    if (static_cast<std::size_t>(info.stride) < row_bytes) return false;
    if (height > max_size / static_cast<std::size_t>(info.stride)) return false;
    return true;
}
}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_jetamp_syndicate_1app_data_CameraImageOptimizer_enhanceAppleColorNative(
        JNIEnv* env, jobject /* thiz */, jobject source_bitmap, jobject destination_bitmap) {
    if (env == nullptr || source_bitmap == nullptr || destination_bitmap == nullptr) return JNI_FALSE;

    AndroidBitmapInfo source_info{};
    AndroidBitmapInfo destination_info{};
    if (AndroidBitmap_getInfo(env, source_bitmap, &source_info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        AndroidBitmap_getInfo(env, destination_bitmap, &destination_info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        !valid_info(source_info) || !valid_info(destination_info) ||
        source_info.width != destination_info.width || source_info.height != destination_info.height) {
        return JNI_FALSE;
    }

    const bool same_bitmap = env->IsSameObject(source_bitmap, destination_bitmap) == JNI_TRUE;
    void* source_pixels = nullptr;
    void* destination_pixels = nullptr;
    const int source_lock = AndroidBitmap_lockPixels(env, source_bitmap, &source_pixels);
    if (source_lock != ANDROID_BITMAP_RESULT_SUCCESS) {
        return JNI_FALSE;
    }
    if (source_pixels == nullptr) {
        AndroidBitmap_unlockPixels(env, source_bitmap);
        return JNI_FALSE;
    }

    if (same_bitmap) {
        destination_pixels = source_pixels;
    } else {
        const int destination_lock = AndroidBitmap_lockPixels(env, destination_bitmap, &destination_pixels);
        if (destination_lock != ANDROID_BITMAP_RESULT_SUCCESS) {
            AndroidBitmap_unlockPixels(env, source_bitmap);
            return JNI_FALSE;
        }
        if (destination_pixels == nullptr) {
            AndroidBitmap_unlockPixels(env, destination_bitmap);
            AndroidBitmap_unlockPixels(env, source_bitmap);
            return JNI_FALSE;
        }
    }

    const auto* source = static_cast<const std::uint8_t*>(source_pixels);
    auto* destination = static_cast<std::uint8_t*>(destination_pixels);
    std::vector<std::uint8_t> in_place_copy;
    if (same_bitmap) {
        const std::size_t bytes = static_cast<std::size_t>(source_info.stride) *
                                  static_cast<std::size_t>(source_info.height);
        try {
            in_place_copy.assign(source, source + bytes);
        } catch (...) {
            AndroidBitmap_unlockPixels(env, source_bitmap);
            return JNI_FALSE;
        }
        source = in_place_copy.data();
    }

    const auto& curve = tone_lut();
    const std::size_t width = static_cast<std::size_t>(source_info.width);
    const std::size_t height = static_cast<std::size_t>(source_info.height);
    const std::size_t source_stride = static_cast<std::size_t>(source_info.stride);
    const std::size_t destination_stride = static_cast<std::size_t>(destination_info.stride);

    for (std::size_t y = 0; y < height; ++y) {
        auto* destination_row = destination + y * destination_stride;
        for (std::size_t x = 0; x < width; ++x) {
            const std::size_t x0 = x == 0U ? 0U : x - 1U;
            const std::size_t x1 = std::min(x + 1U, width - 1U);
            const std::size_t y0 = y == 0U ? 0U : y - 1U;
            const std::size_t y1 = std::min(y + 1U, height - 1U);
            const auto* center = source + y * source_stride + x * kChannels;
            const auto* left = source + y * source_stride + x0 * kChannels;
            const auto* right = source + y * source_stride + x1 * kChannels;
            const auto* top = source + y0 * source_stride + x * kChannels;
            const auto* bottom = source + y1 * source_stride + x * kChannels;
            const auto* top_left = source + y0 * source_stride + x0 * kChannels;
            const auto* top_right = source + y0 * source_stride + x1 * kChannels;
            const auto* bottom_left = source + y1 * source_stride + x0 * kChannels;
            const auto* bottom_right = source + y1 * source_stride + x1 * kChannels;

            const float r = center[0] / 255.0F;
            const float g = center[1] / 255.0F;
            const float b = center[2] / 255.0F;

            // Subtle warm matrix, with a restrained red channel and small
            // green/blue separation to keep foliage and skies lively.
            const float matrix_r = 0.990F * r + 0.018F * g - 0.008F * b + 0.003F;
            const float matrix_g = 0.006F * r + 1.008F * g + 0.006F * b;
            const float matrix_b = -0.006F * r + 0.008F * g + 1.018F * b;

            const auto lut_at = [&curve](float value) {
                const float position = std::clamp(value, 0.0F, 1.0F) * 255.0F;
                const auto low = static_cast<std::size_t>(position);
                const auto high = std::min(low + 1U, static_cast<std::size_t>(255U));
                const float fraction = position - static_cast<float>(low);
                return curve[low] + (curve[high] - curve[low]) * fraction;
            };
            float out_r = lut_at(matrix_r);
            float out_g = lut_at(matrix_g);
            float out_b = lut_at(matrix_b);

            const float center_y = luminance(r, g, b);
            const auto pixel_y = [](const std::uint8_t* pixel) {
                return luminance(pixel[0] / 255.0F, pixel[1] / 255.0F, pixel[2] / 255.0F);
            };
            const float blur_y = (4.0F * center_y + 2.0F * (pixel_y(left) + pixel_y(right) + pixel_y(top) + pixel_y(bottom)) +
                                  pixel_y(top_left) + pixel_y(top_right) + pixel_y(bottom_left) + pixel_y(bottom_right)) / 16.0F;
            const float detail = center_y - blur_y;
            const float shadow_gate = std::clamp((center_y - 0.055F) / 0.18F, 0.0F, 1.0F);
            const float edge_gate = std::clamp((std::abs(detail) - 0.010F) / 0.060F, 0.0F, 1.0F);
            const float sharpen = std::clamp(detail * 0.22F * shadow_gate * edge_gate, -0.035F, 0.035F);
            out_r = std::clamp(out_r + sharpen, 0.0F, 1.0F);
            out_g = std::clamp(out_g + sharpen, 0.0F, 1.0F);
            out_b = std::clamp(out_b + sharpen, 0.0F, 1.0F);

            auto* out = destination_row + x * kChannels;
            out[0] = to_byte(out_r);
            out[1] = to_byte(out_g);
            out[2] = to_byte(out_b);
            out[3] = center[3];
        }
    }

    if (!same_bitmap) AndroidBitmap_unlockPixels(env, destination_bitmap);
    AndroidBitmap_unlockPixels(env, source_bitmap);
    return JNI_TRUE;
}
