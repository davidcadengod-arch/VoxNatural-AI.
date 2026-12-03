#include <jni.h>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <memory>

#include "ggml-cpu.h"
#include "wav.h"
#include "zac.h"
#include "zonos3.h"
#include "zonos3-steer.h"

namespace {
using Clock = std::chrono::steady_clock;

struct Session {
    zonos3_model backbone;
    zac_model decoder;
    zonos3_steer_bundle steering;
    ~Session() {
        zac_free(decoder);
        zonos3_model_free(backbone);
    }
};

jlong elapsed(Clock::time_point start) {
    return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - start).count();
}

std::string bytes(JNIEnv *env, jbyteArray input) {
    std::string result(env->GetArrayLength(input), '\0');
    env->GetByteArrayRegion(input, 0, result.size(), reinterpret_cast<jbyte *>(result.data()));
    return result;
}

void fail(JNIEnv *env, const char *message, bool recoverable = false) {
    env->ThrowNew(env->FindClass(recoverable ? "com/voxnatural/app/ZonosInvalidAudio" :
            "java/lang/IllegalStateException"), message);
}

jlong load_session(JNIEnv *env, jbyteArray backbone, jbyteArray decoder, jbyteArray steering, jint threads) {
    auto session = std::make_unique<Session>();
    if (!zonos3_model_load(session->backbone, bytes(env, backbone).c_str(), false) ||
        !zac_load(session->decoder, bytes(env, decoder).c_str(), false)) {
        fail(env, "ZONOS or ZAC model loading failed");
        return 0;
    }
    ggml_backend_cpu_set_n_threads(session->backbone.backend, threads);
    ggml_backend_cpu_set_n_threads(session->decoder.backend, threads);
    std::string error;
    if (steering != nullptr && !zonos3_steer_load(session->steering, bytes(env, steering).c_str(), session->backbone, error)) {
        fail(env, error.c_str());
        return 0;
    }
    return reinterpret_cast<jlong>(session.release());
}

jlongArray generate_sample(JNIEnv *env, jlong handle, jbyteArray input, jbyteArray output, jbyteArray direction,
        jint seed, bool recoverable_errors) {
    auto &session = *reinterpret_cast<Session *>(handle);
    const auto start = Clock::now();
    const auto text = bytes(env, input);
    zonos3_prompt prompt;
    if (!zonos3_build_prompt(session.backbone, text, {}, prompt)) {
        fail(env, "The ZONOS text prompt could not be constructed", recoverable_errors);
        return nullptr;
    }
    constexpr int max_frames = 400;
    zonos3_sampling sampling;
    sampling.seed = seed;
    std::vector<int32_t> generated;
    int eos_frame = -1;
    jlong first = -1;
    zonos3_steering steering;
    std::string error;
    if (direction != nullptr && !zonos3_steer_resolve(session.steering, {{bytes(env, direction), 2.0}}, {},
            text.size(), 1.0, nullptr, steering, error)) {
        fail(env, error.c_str());
        return nullptr;
    }
    const int frames = zonos3_generate(session.backbone, prompt, max_frames, sampling, 1.f, generated,
            eos_frame, true, nullptr, [&](int, const int32_t *, int) {
                if (first < 0) first = elapsed(start);
                return true;
            }, direction != nullptr ? &steering : nullptr);
    const jlong generation = elapsed(start);
    if (frames <= 0 || frames >= max_frames || first < 0 || eos_frame < 0) {
        fail(env, "ZONOS stopped without a complete utterance within the laboratory limit", recoverable_errors);
        return nullptr;
    }
    auto codes = zonos3_prefill_codes(session.backbone, prompt);
    codes.insert(codes.end(), generated.begin(), generated.end());
    std::vector<float> audio;
    if (!zac_decode(session.decoder, codes.data(), prompt.prefill_frames + frames,
            session.backbone.hp.n_codebooks, eos_frame, audio)) {
        fail(env, "ZAC decoding failed", recoverable_errors);
        return nullptr;
    }
    auto discard = std::min(audio.size(), static_cast<size_t>(prompt.prefill_frames) *
            zac_samples_per_frame(session.decoder));
    audio.erase(audio.begin(), audio.begin() + discard);
    const float gain = zac_output_gain(session.decoder, -1.0);
    if (audio.empty() || std::any_of(audio.begin(), audio.end(), [](float sample) { return !std::isfinite(sample); })) {
        fail(env, "ZAC emitted empty or non-finite PCM", recoverable_errors);
        return nullptr;
    }
    float peak = 0.f;
    for (float &sample : audio) {
        sample *= gain;
        peak = std::max(peak, std::abs(sample));
    }
    if (peak < 2.f / 32767.f) {
        fail(env, "ZONOS emitted silent PCM", recoverable_errors);
        return nullptr;
    }
    if (!wav_pcm16_write(bytes(env, output).c_str(), audio, session.decoder.sample_rate)) {
        fail(env, "The WAV could not be written");
        return nullptr;
    }
    const jlong values[] = {first, generation, elapsed(start) - generation, frames,
            static_cast<jlong>(audio.size()) * 1000 / session.decoder.sample_rate};
    auto result = env->NewLongArray(5);
    if (result != nullptr) env->SetLongArrayRegion(result, 0, 5, values);
    return result;
}
}

extern "C" JNIEXPORT jlong JNICALL Java_com_voxnatural_lab_zonos_ZonosPilot_load(
        JNIEnv *env, jclass, jbyteArray backbone, jbyteArray decoder, jint threads) {
    return load_session(env, backbone, decoder, nullptr, threads);
}

extern "C" JNIEXPORT jlongArray JNICALL Java_com_voxnatural_lab_zonos_ZonosPilot_synthesize(
        JNIEnv *env, jclass, jlong handle, jbyteArray input, jbyteArray output) {
    return generate_sample(env, handle, input, output, nullptr, 724, false);
}

extern "C" JNIEXPORT void JNICALL Java_com_voxnatural_lab_zonos_ZonosPilot_close(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<Session *>(handle);
}

extern "C" JNIEXPORT jlong JNICALL Java_com_voxnatural_app_ZonosJni_load(
        JNIEnv *env, jobject, jbyteArray backbone, jbyteArray decoder, jbyteArray steering, jint threads) {
    return load_session(env, backbone, decoder, steering, threads);
}

extern "C" JNIEXPORT jlongArray JNICALL Java_com_voxnatural_app_ZonosJni_synthesize(
        JNIEnv *env, jobject, jlong handle, jbyteArray input, jbyteArray output, jbyteArray direction, jint seed) {
    return generate_sample(env, handle, input, output, direction, seed, true);
}

extern "C" JNIEXPORT void JNICALL Java_com_voxnatural_app_ZonosJni_close(JNIEnv *env, jobject, jlong handle) {
    Java_com_voxnatural_lab_zonos_ZonosPilot_close(env, nullptr, handle);
}
