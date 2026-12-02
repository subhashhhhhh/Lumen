// Copyright 2026 Subhash Gottumukkala. Licensed under the Apache License 2.0.
//
// RAW photos for Lumen's editor (RawDecoder.kt). Uses LibRaw (libraw.so, LGPL 2.1) through its C
// interface only. A photo is opened, developed to 16-bit linear light in sRGB primaries (the
// camera's white balance, no gamma, no automatic brightening), and copied into an RGBA_F16
// bitmap, scaled so the brightest 1% sits above 1.0 rather than being clipped: the editor's
// Highlights slider can still bring it back.

#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

#include <libraw/libraw.h>

#define TAG "LumenRaw"

namespace {

struct Raw {
    libraw_data_t *data = nullptr;
    libraw_processed_image_t *image = nullptr;
};

// IEEE half from float, rounding to nearest; values here are 0 to a few hundred.
uint16_t toHalf(float value) {
    uint32_t bits;
    std::memcpy(&bits, &value, sizeof bits);
    uint32_t sign = (bits >> 16) & 0x8000u;
    int32_t exponent = static_cast<int32_t>((bits >> 23) & 0xFF) - 127 + 15;
    uint32_t mantissa = bits & 0x7FFFFFu;
    if (exponent <= 0) {
        if (exponent < -10) return static_cast<uint16_t>(sign);
        mantissa |= 0x800000u;
        uint32_t shift = static_cast<uint32_t>(14 - exponent);
        uint32_t half = mantissa >> shift;
        if ((mantissa >> (shift - 1)) & 1u) half++;
        return static_cast<uint16_t>(sign | half);
    }
    if (exponent >= 31) return static_cast<uint16_t>(sign | 0x7BFFu);  // largest finite
    uint32_t half = sign | (static_cast<uint32_t>(exponent) << 10) | (mantissa >> 13);
    if (mantissa & 0x1000u) half++;
    return static_cast<uint16_t>(half);
}

void release(Raw *raw) {
    if (raw == nullptr) return;
    if (raw->image) libraw_dcraw_clear_mem(raw->image);
    if (raw->data) libraw_close(raw->data);
    delete raw;
}

}  // namespace

extern "C" {

// Opens [path] (a /proc/self/fd/N path works) and reads its sizes: {width, height} of the stored
// picture. Returns a handle, or 0 if LibRaw can't read the file.
JNIEXPORT jlong JNICALL
Java_com_subhashh_lumen_data_edit_RawDecoder_nativeOpen(JNIEnv *env, jclass, jstring path, jintArray size) {
    auto *raw = new Raw();
    raw->data = libraw_init(0);
    if (raw->data == nullptr) {
        delete raw;
        return 0;
    }
    const char *chars = env->GetStringUTFChars(path, nullptr);
    int error = libraw_open_file(raw->data, chars);
    env->ReleaseStringUTFChars(path, chars);
    if (error != LIBRAW_SUCCESS) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "open: %s", libraw_strerror(error));
        release(raw);
        return 0;
    }
    jint dims[2] = {raw->data->sizes.width, raw->data->sizes.height};
    env->SetIntArrayRegion(size, 0, 2, dims);
    return reinterpret_cast<jlong>(raw);
}

// Develops the opened photo, at half size if [half] (much faster and lighter, for previews and
// short memory). Fills [size] with the developed picture's {width, height}, upright. False on error.
JNIEXPORT jboolean JNICALL
Java_com_subhashh_lumen_data_edit_RawDecoder_nativeDevelop(JNIEnv *env, jclass, jlong handle, jboolean half, jintArray size) {
    auto *raw = reinterpret_cast<Raw *>(handle);
    libraw_output_params_t &params = raw->data->params;
    params.output_bps = 16;
    params.gamm[0] = 1.0;  // linear
    params.gamm[1] = 1.0;
    params.no_auto_bright = 1;
    params.use_camera_wb = 1;
    params.use_auto_wb = 0;
    params.output_color = 1;  // sRGB primaries
    params.half_size = half ? 1 : 0;
    params.highlight = 0;  // clip at the sensor's white; the editor recovers what's below it
    int error = libraw_unpack(raw->data);
    if (error == LIBRAW_SUCCESS) error = libraw_dcraw_process(raw->data);
    if (error == LIBRAW_SUCCESS) raw->image = libraw_dcraw_make_mem_image(raw->data, &error);
    if (error != LIBRAW_SUCCESS || raw->image == nullptr) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "develop: %s", libraw_strerror(error));
        return JNI_FALSE;
    }
    if (raw->image->type != LIBRAW_IMAGE_BITMAP || raw->image->colors != 3 || raw->image->bits != 16) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "develop: unexpected image (%d colours, %d bits)", raw->image->colors, raw->image->bits);
        return JNI_FALSE;
    }
    // The developed picture is a copy of its own: LibRaw's raw data and working image can go
    // now, before the app makes its bitmap, so the two never sit in memory together.
    libraw_recycle(raw->data);
    jint dims[2] = {raw->image->width, raw->image->height};
    env->SetIntArrayRegion(size, 0, 2, dims);
    return JNI_TRUE;
}

// Copies the developed picture into [bitmap] (RGBA_F16, its size), linear, opaque, brightened so
// its 99th-percentile luminance is 1.0. False on error.
JNIEXPORT jboolean JNICALL
Java_com_subhashh_lumen_data_edit_RawDecoder_nativeCopy(JNIEnv *env, jclass, jlong handle, jobject bitmap) {
    auto *raw = reinterpret_cast<Raw *>(handle);
    const libraw_processed_image_t *image = raw->image;
    if (image == nullptr) return JNI_FALSE;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_F16 || info.width != image->width || info.height != image->height) {
        return JNI_FALSE;
    }
    const auto *source = reinterpret_cast<const uint16_t *>(image->data);
    const size_t count = static_cast<size_t>(image->width) * image->height;

    // Brightening, like LibRaw's own automatic one, but kept above 1.0 instead of clipped.
    std::vector<uint32_t> histogram(4096, 0);
    for (size_t i = 0; i < count; i += 4) {
        const uint16_t *p = source + i * 3;
        uint32_t luminance = (2126u * p[0] + 7152u * p[1] + 722u * p[2]) / 10000u;
        histogram[luminance >> 4]++;
    }
    size_t sampled = (count + 3) / 4, seen = 0;
    int bin = 4095;
    for (; bin > 0; bin--) {
        seen += histogram[bin];
        if (seen >= sampled / 100) break;
    }
    float top = std::max(1.0f, (bin + 1) * 16.0f);
    float scale = std::min(8.0f, 65535.0f / top) / 65535.0f;

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return JNI_FALSE;
    const uint16_t one = toHalf(1.0f);
    for (uint32_t y = 0; y < info.height; y++) {
        auto *row = reinterpret_cast<uint16_t *>(static_cast<uint8_t *>(pixels) + y * info.stride);
        const uint16_t *in = source + static_cast<size_t>(y) * image->width * 3;
        for (uint32_t x = 0; x < info.width; x++) {
            row[x * 4 + 0] = toHalf(in[x * 3 + 0] * scale);
            row[x * 4 + 1] = toHalf(in[x * 3 + 1] * scale);
            row[x * 4 + 2] = toHalf(in[x * 3 + 2] * scale);
            row[x * 4 + 3] = one;
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_subhashh_lumen_data_edit_RawDecoder_nativeClose(JNIEnv *, jclass, jlong handle) {
    release(reinterpret_cast<Raw *>(handle));
}

}  // extern "C"
