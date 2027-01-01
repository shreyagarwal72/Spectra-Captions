// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

JNIEXPORT jint JNICALL
Java_app_spectra_tweaker_captions_TinyAsrEngine_nativeVersion(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)tinyasr_version();
}

JNIEXPORT jlong JNICALL
Java_app_spectra_tweaker_captions_TinyAsrEngine_nativeLoad(
    JNIEnv *env, jclass clazz, jstring asrPath, jstring vadPath
) {
    (void)clazz;
    const char *asr = (*env)->GetStringUTFChars(env, asrPath, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vadPath, NULL);
    char err[512];
    err[0] = '\0';
    tinyasr_models *m = tinyasr_load_file(asr, vad, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, asrPath, asr);
    (*env)->ReleaseStringUTFChars(env, vadPath, vad);
    if (!m) {
        jclass ex = (*env)->FindClass(env, "java/lang/IllegalStateException");
        if (ex) (*env)->ThrowNew(env, ex, err[0] ? err : "tinyasr_load_file failed");
        return 0;
    }
    tinyasr_set_threads(m, 2);
    return (jlong)(uintptr_t)m;
}

JNIEXPORT void JNICALL
Java_app_spectra_tweaker_captions_TinyAsrEngine_nativeFree(JNIEnv *env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    if (handle != 0) tinyasr_free((tinyasr_models *)(uintptr_t)handle);
}

JNIEXPORT jlong JNICALL
Java_app_spectra_tweaker_captions_TinyAsrEngine_nativeSessionNew(
    JNIEnv *env, jclass clazz, jlong modelHandle, jstring lang, jint beam, jboolean lowCpu
) {
    (void)clazz;
    if (modelHandle == 0) return 0;
    const char *langStr = (*env)->GetStringUTFChars(env, lang, NULL);
    char err[512];
    err[0] = '\0';
    tinyasr_session *s = tinyasr_session_new(
        (const tinyasr_models *)(uintptr_t)modelHandle,
        langStr,
        NULL,
        (uint32_t)beam,
        lowCpu ? 1 : 0,
        err,
        sizeof(err)
    );
    (*env)->ReleaseStringUTFChars(env, lang, langStr);
    if (!s) {
        jclass ex = (*env)->FindClass(env, "java/lang/IllegalStateException");
        if (ex) (*env)->ThrowNew(env, ex, err[0] ? err : "tinyasr_session_new failed");
        return 0;
    }
    return (jlong)(uintptr_t)s;
}

JNIEXPORT jstring JNICALL
Java_app_spectra_tweaker_captions_TinyAsrEngine_nativeSessionPush(
    JNIEnv *env, jclass clazz, jlong sessionHandle, jfloatArray pcm, jint len
) {
    (void)clazz;
    if (sessionHandle == 0 || !pcm || len <= 0) return NULL;
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (!samples) return NULL;
    const char *json = tinyasr_session_push((tinyasr_session *)(uintptr_t)sessionHandle, samples, (size_t)len);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    return json ? (*env)->NewStringUTF(env, json) : NULL;
}

JNIEXPORT jstring JNICALL
Java_app_spectra_tweaker_captions_TinyAsrEngine_nativeSessionFinish(
    JNIEnv *env, jclass clazz, jlong sessionHandle
) {
    (void)clazz;
    if (sessionHandle == 0) return NULL;
    const char *json = tinyasr_session_finish((tinyasr_session *)(uintptr_t)sessionHandle);
    return json ? (*env)->NewStringUTF(env, json) : NULL;
}

JNIEXPORT void JNICALL
Java_app_spectra_tweaker_captions_TinyAsrEngine_nativeSessionFree(JNIEnv *env, jclass clazz, jlong sessionHandle) {
    (void)env;
    (void)clazz;
    if (sessionHandle != 0) tinyasr_session_free((tinyasr_session *)(uintptr_t)sessionHandle);
}
