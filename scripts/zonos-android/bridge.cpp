#include <jni.h>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <memory>

#include "ggml-cpu.h"
#include "wav.h"
#include "zac.h"
#include "zonos3.h"

namespace {
using Clock = std::chrono::steady_clock;

struct Session {
    zonos3_model backbone;
    zac_model decoder;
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

void fail(JNIEnv *env, const char *message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
}
}

extern "C" JNIEXPORT jlong JNICALL Java_com_voxnatural_lab_zonos_ZonosPilot_load(
        JNIEnv *env, jclass, jbyteArray backbone, jbyteArray decoder, jint threads) {
    auto session = std::make_unique<Session>();
    if (!zonos3_model_load(session->backbone, bytes(env, backbone).c_str(), false) ||
        !zac_load(session->decoder, bytes(env, decoder).c_str(), false)) {
        fail(env, "ZONOS or ZAC model loading failed");
        return 0;
    }
    ggml_backend_cpu_set_n_threads(session->backbone.backend, threads);
    ggml_backend_cpu_set_n_threads(session->decoder.backend, threads);
    return reinterpret_cast<jlong>(session.release());
}

extern "C" JNIEXPORT jlongArray JNICALL Java_com_voxnatural_lab_zonos_ZonosPilot_synthesize(
        JNIEnv *env, jclass, jlong handle, jbyteArray input, jbyteArray output) {
    auto &session = *reinterpret_cast<Session *>(handle);
    const auto start = Clock::now();
    zonos3_prompt prompt;
    if (!zonos3_build_prompt(session.backbone, bytes(env, input), {}, prompt)) {
        fail(env, "The ZONOS text prompt could not be constructed");
        return nullptr;
    }
    constexpr int max_frames = 400;
    zonos3_sampling sampling;
    sampling.seed = 724;
    std::vector<int32_t> generated;
    int eos_frame = -1;
    jlong first = -1;
    const int frames = zonos3_generate(session.backbone, prompt, max_frames, sampling, 1.f, generated,
            eos_frame, true, nullptr, [&](int, const int32_t *, int) {
                if (first < 0) first = elapsed(start);
                return true;
            });
    const jlong generation = elapsed(start);
    if (frames <= 0 || frames >= max_frames || first < 0 || eos_frame < 0) {
        fail(env, "ZONOS stopped without a complete utterance within the laboratory limit");
        return nullptr;
    }
    auto codes = zonos3_prefill_codes(session.backbone, prompt);
    codes.insert(codes.end(), generated.begin(), generated.end());
    std::vector<float> audio;
    if (!zac_decode(session.decoder, codes.data(), prompt.prefill_frames + frames,
            session.backbone.hp.n_codebooks, eos_frame, audio)) {
        fail(env, "ZAC decoding failed");
        return nullptr;
    }
    auto discard = std::min(audio.size(), static_cast<size_t>(prompt.prefill_frames) *
            zac_samples_per_frame(session.decoder));
    audio.erase(audio.begin(), audio.begin() + discard);
    const float gain = zac_output_gain(session.decoder, -1.0);
    if (audio.empty() || std::any_of(audio.begin(), audio.end(), [](float sample) { return !std::isfinite(sample); })) {
        fail(env, "ZAC emitted empty or non-finite PCM");
        return nullptr;
    }
    for (float &sample : audio) sample *= gain;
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

extern "C" JNIEXPORT void JNICALL Java_com_voxnatural_lab_zonos_ZonosPilot_close(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<Session *>(handle);
}

extern "C" JNIEXPORT jlong JNICALL Java_com_voxnatural_app_ZonosJni_load(
        JNIEnv *env, jobject, jbyteArray backbone, jbyteArray decoder, jint threads) {
    return Java_com_voxnatural_lab_zonos_ZonosPilot_load(env, nullptr, backbone, decoder, threads);
}

extern "C" JNIEXPORT jlongArray JNICALL Java_com_voxnatural_app_ZonosJni_synthesize(
        JNIEnv *env, jobject, jlong handle, jbyteArray input, jbyteArray output) {
    return Java_com_voxnatural_lab_zonos_ZonosPilot_synthesize(env, nullptr, handle, input, output);
}

extern "C" JNIEXPORT void JNICALL Java_com_voxnatural_app_ZonosJni_close(JNIEnv *env, jobject, jlong handle) {
    Java_com_voxnatural_lab_zonos_ZonosPilot_close(env, nullptr, handle);
}
