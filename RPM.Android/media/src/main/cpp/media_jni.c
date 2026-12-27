// The native functions of com.rpm.player.media.MediaModule. Each one calls the C interface in
// native/rpm_media.h. Paths and text cross as UTF-8 byte arrays (MediaModule.kt says why), and open
// decoders, fingerprints and tags cross as jlong handles that MediaModule closes.
//
// MediaModule runs one call at a time, because the C module keeps its last error in one global buffer.
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "rpm_media.h"

#define FUNCTION(name) JNIEXPORT JNICALL Java_com_rpm_player_media_MediaModule_##name
#define DECODER(handle) ((RmDecoder *)(intptr_t)(handle))
#define FINGERPRINT(handle) ((RmFingerprint *)(intptr_t)(handle))
#define TAGS(handle) ((RmTags *)(intptr_t)(handle))

// A NUL-terminated copy of a Java byte array, which the caller frees. NULL, with the error set, when there
// is no memory for it.
static char *path_of(JNIEnv *env, jbyteArray bytes) {
    jsize size = (*env)->GetArrayLength(env, bytes);
    char *path = malloc((size_t)size + 1);
    if (!path) {
        rpm_set_error("Out of memory");
        return NULL;
    }
    (*env)->GetByteArrayRegion(env, bytes, 0, size, (jbyte *)path);
    path[size] = 0;
    return path;
}

// A Java byte array with a copy of size bytes. NULL, with an OutOfMemoryError pending, when there is no
// memory for it.
static jbyteArray bytes_of(JNIEnv *env, const void *data, jsize size) {
    jbyteArray bytes = (*env)->NewByteArray(env, size);
    if (bytes) (*env)->SetByteArrayRegion(env, bytes, 0, size, (const jbyte *)data);
    return bytes;
}

// The bytes of text without its NUL. NULL text gives an empty array, so Kotlin never sees null here.
static jbyteArray text_of(JNIEnv *env, const char *text) {
    return bytes_of(env, text ? text : "", text ? (jsize)strlen(text) : 0);
}

jint FUNCTION(nativeCanonical)(JNIEnv *env, jobject self, jbyteArray input, jbyteArray output,
                               jboolean force_mp4) {
    char *in = path_of(env, input);
    char *out = path_of(env, output);
    int code = in && out ? rpm_canonical(in, out, force_mp4 ? 1 : 0) : -1;
    free(in);
    free(out);
    return code;
}

jbyteArray FUNCTION(nativeLastError)(JNIEnv *env, jobject self) {
    return text_of(env, rpm_last_error());
}

// Fingerprints

jlong FUNCTION(nativeFingerprint)(JNIEnv *env, jobject self, jbyteArray path) {
    char *file = path_of(env, path);
    RmFingerprint *made = file ? rm_fingerprint(file) : NULL;
    free(file);
    return (jlong)(intptr_t)made;
}

jbyteArray FUNCTION(nativeFingerprintText)(JNIEnv *env, jobject self, jlong fingerprint) {
    return text_of(env, rm_fingerprint_text(FINGERPRINT(fingerprint)));
}

jintArray FUNCTION(nativeFingerprintRaw)(JNIEnv *env, jobject self, jlong fingerprint) {
    jsize frames = rm_fingerprint_frames(FINGERPRINT(fingerprint));
    jintArray raw = (*env)->NewIntArray(env, frames);
    if (raw) (*env)->SetIntArrayRegion(env, raw, 0, frames, (const jint *)rm_fingerprint_raw(FINGERPRINT(fingerprint)));
    return raw;
}

jdouble FUNCTION(nativeFingerprintSeconds)(JNIEnv *env, jobject self, jlong fingerprint) {
    return rm_fingerprint_seconds(FINGERPRINT(fingerprint));
}

void FUNCTION(nativeFingerprintClose)(JNIEnv *env, jobject self, jlong fingerprint) {
    rm_fingerprint_close(FINGERPRINT(fingerprint));
}

// Decoding and renditions

jlong FUNCTION(nativeOpen)(JNIEnv *env, jobject self, jbyteArray path, jint sample_rate) {
    char *file = path_of(env, path);
    RmDecoder *decoder = file ? rm_open_path(file, sample_rate) : NULL;
    free(file);
    return (jlong)(intptr_t)decoder;
}

// Decodes to the end and returns the number of stereo frames, or the negative error code.
jlong FUNCTION(nativeCountFrames)(JNIEnv *env, jobject self, jlong decoder) {
    enum { FRAMES = 4096 };
    float samples[FRAMES * 2];
    jlong total = 0;
    for (;;) {
        int got = rm_read_pcm(DECODER(decoder), samples, FRAMES);
        if (got < 0) return got;
        if (got == 0) return total;
        total += got;
    }
}

jint FUNCTION(nativeEncode)(JNIEnv *env, jobject self, jlong decoder, jbyteArray output, jint kilobits,
                            jdouble seconds) {
    char *out = path_of(env, output);
    int code = out ? rm_encode(DECODER(decoder), out, kilobits, seconds) : -1;
    free(out);
    return code;
}

void FUNCTION(nativeClose)(JNIEnv *env, jobject self, jlong decoder) {
    rm_close(DECODER(decoder));
}

// Loudness

// Writes the loudness in LUFS, the true peak, and 1 or 0 for whether there is signal into measured[0..2].
jint FUNCTION(nativeLoudness)(JNIEnv *env, jobject self, jbyteArray path, jdoubleArray measured) {
    char *file = path_of(env, path);
    RmLoudness result = {0};
    int code = file ? rm_loudness(file, &result) : -1;
    free(file);
    if (code >= 0) {
        jdouble values[3] = {result.lufs, result.true_peak, result.has_signal ? 1.0 : 0.0};
        (*env)->SetDoubleArrayRegion(env, measured, 0, 3, values);
    }
    return code;
}

// Tags

jlong FUNCTION(nativeTags)(JNIEnv *env, jobject self, jbyteArray path) {
    char *file = path_of(env, path);
    RmTags *tags = file ? rm_tags(file) : NULL;
    free(file);
    return (jlong)(intptr_t)tags;
}

jint FUNCTION(nativeTagsCount)(JNIEnv *env, jobject self, jlong tags) {
    return rm_tags_count(TAGS(tags));
}

jbyteArray FUNCTION(nativeTagsKey)(JNIEnv *env, jobject self, jlong tags, jint index) {
    return text_of(env, rm_tags_key(TAGS(tags), index));
}

jbyteArray FUNCTION(nativeTagsValue)(JNIEnv *env, jobject self, jlong tags, jint index) {
    return text_of(env, rm_tags_value(TAGS(tags), index));
}

jdouble FUNCTION(nativeTagsDuration)(JNIEnv *env, jobject self, jlong tags) {
    return rm_tags_duration(TAGS(tags));
}

// The picture's bytes, or null when the file has none.
jbyteArray FUNCTION(nativeTagsCodec)(JNIEnv *env, jobject self, jlong tags) {
    return text_of(env, rm_tags_codec(TAGS(tags)));
}

jint FUNCTION(nativeTagsChannels)(JNIEnv *env, jobject self, jlong tags) {
    return rm_tags_channels(TAGS(tags));
}

jint FUNCTION(nativeTagsSampleRate)(JNIEnv *env, jobject self, jlong tags) {
    return rm_tags_sample_rate(TAGS(tags));
}

jint FUNCTION(nativeTagsBitsPerSample)(JNIEnv *env, jobject self, jlong tags) {
    return rm_tags_bits_per_sample(TAGS(tags));
}

jlong FUNCTION(nativeTagsBitRate)(JNIEnv *env, jobject self, jlong tags) {
    return rm_tags_bit_rate(TAGS(tags));
}

jbyteArray FUNCTION(nativeTagsPicture)(JNIEnv *env, jobject self, jlong tags) {
    const unsigned char *picture = rm_tags_picture(TAGS(tags));
    return picture ? bytes_of(env, picture, rm_tags_picture_size(TAGS(tags))) : NULL;
}

// The picture's MIME type, or null when the file has no picture.
jbyteArray FUNCTION(nativeTagsPictureMime)(JNIEnv *env, jobject self, jlong tags) {
    const char *mime = rm_tags_picture_mime(TAGS(tags));
    return mime ? text_of(env, mime) : NULL;
}

void FUNCTION(nativeTagsClose)(JNIEnv *env, jobject self, jlong tags) {
    rm_tags_close(TAGS(tags));
}
