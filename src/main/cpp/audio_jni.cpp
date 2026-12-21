// SPDX-License-Identifier: GPL-3.0-only
#include <jni.h>
#include <atomic>
#include <memory>
#include <string>
#include <vector>
#include "webrtc/common_audio/vad/include/webrtc_vad.h"
#include "whisper.h"

namespace {
struct Whisper {
    whisper_context* context = nullptr;
    std::atomic<bool> cancelled{false};
    ~Whisper() { if (context) whisper_free(context); }
};

bool cancelled(void* opaque) {
    return static_cast<Whisper*>(opaque)->cancelled.load(std::memory_order_relaxed);
}

void quiet(ggml_log_level, const char*, void*) {}
}

extern "C" {

JNIEXPORT jlong JNICALL Java_org_dboard_voice_AudioNative_createVad(JNIEnv*, jobject) {
    auto* vad = WebRtcVad_Create();
    if (!vad) return 0;
    if (WebRtcVad_Init(vad) || WebRtcVad_set_mode(vad, 2)) {
        WebRtcVad_Free(vad);
        return 0;
    }
    return reinterpret_cast<jlong>(vad);
}

JNIEXPORT jint JNICALL Java_org_dboard_voice_AudioNative_detect(
    JNIEnv* env, jobject, jlong handle, jshortArray samples) {
    if (!handle || env->GetArrayLength(samples) != 320) return -1;
    jshort frame[320];
    env->GetShortArrayRegion(samples, 0, 320, frame);
    return WebRtcVad_Process(reinterpret_cast<VadInst*>(handle), 16000, frame, 320);
}

JNIEXPORT void JNICALL Java_org_dboard_voice_AudioNative_freeVad(JNIEnv*, jobject, jlong handle) {
    if (handle) WebRtcVad_Free(reinterpret_cast<VadInst*>(handle));
}

JNIEXPORT jlong JNICALL Java_org_dboard_voice_AudioNative_loadWhisper(
    JNIEnv* env, jobject, jstring path) {
    const char* name = env->GetStringUTFChars(path, nullptr);
    if (!name) return 0;
    whisper_log_set(quiet, nullptr);
    ggml_log_set(quiet, nullptr);
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    auto state = std::unique_ptr<Whisper>(new (std::nothrow) Whisper);
    try {
        if (state) state->context = whisper_init_from_file_with_params(name, params);
    } catch (...) {
        env->ReleaseStringUTFChars(path, name);
        return 0;
    }
    env->ReleaseStringUTFChars(path, name);
    return state && state->context ? reinterpret_cast<jlong>(state.release()) : 0;
}

JNIEXPORT void JNICALL Java_org_dboard_voice_AudioNative_cancelWhisper(
    JNIEnv*, jobject, jlong handle, jboolean flag) {
    if (handle) reinterpret_cast<Whisper*>(handle)->cancelled.store(flag);
}

JNIEXPORT jbyteArray JNICALL Java_org_dboard_voice_AudioNative_transcribe(
    JNIEnv* env, jobject, jlong handle, jfloatArray samples, jint threads, jbyteArray prompt, jint frames) {
    auto* state = reinterpret_cast<Whisper*>(handle);
    const auto n = env->GetArrayLength(samples);
    if (!state || n <= 0 || n > 30 * 16000 || threads < 1 || threads > 8) return nullptr;
    if (frames != 0 && (frames < (n + 319) / 320 || frames > whisper_n_audio_ctx(state->context))) return nullptr;
    try {
        std::vector<float> pcm(n);
        env->GetFloatArrayRegion(samples, 0, n, pcm.data());
        std::string context(env->GetArrayLength(prompt), '\0');
        env->GetByteArrayRegion(prompt, 0, context.size(), reinterpret_cast<jbyte*>(context.data()));
        auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        params.n_threads = threads;
        params.audio_ctx = frames;
        params.print_progress = params.print_realtime = params.print_timestamps = false;
        params.print_special = false;
        params.no_context = true;
        params.no_timestamps = true;
        params.language = "en";
        params.initial_prompt = context.empty() ? nullptr : context.c_str();
        params.abort_callback = cancelled;
        params.abort_callback_user_data = state;
        if (whisper_full(state->context, params, pcm.data(), n) != 0 || cancelled(state)) return nullptr;

        std::string text;
        const int count = whisper_full_n_segments(state->context);
        for (int i = 0; i < count; ++i) text += whisper_full_get_segment_text(state->context, i);
        auto result = env->NewByteArray(text.size());
        if (result) env->SetByteArrayRegion(result, 0, text.size(), reinterpret_cast<const jbyte*>(text.data()));
        return result;
    } catch (const std::exception&) {
        return nullptr;
    }
}

JNIEXPORT void JNICALL Java_org_dboard_voice_AudioNative_freeWhisper(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Whisper*>(handle);
}
}
