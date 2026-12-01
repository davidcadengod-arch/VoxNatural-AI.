#include <jni.h>
#include <android/log.h>
#include <chrono>
#include <cstdlib>
#include <stdexcept>
#include <string>
#include "gguf_loader.h"
#include "qwen3_tts.h"

namespace {
std::string read_string(JNIEnv *env, jstring value) {
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) throw std::runtime_error("Cannot read the storage path");
    std::string text(chars);
    env->ReleaseStringUTFChars(value, chars);
    return text;
}
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_voxnatural_lab_qwen_QwenPilot_synthesize(JNIEnv *env, jclass, jstring directory, jstring output) {
    try {
        const std::string models = read_string(env, directory);
        const std::string wave = read_string(env, output);
        constexpr int threads = 1;
        setenv("QWEN3_TTS_CODE_PRED_DEDICATED_SCHED", "0", 1);
        setenv("QWEN3_TTS_TALKER_REPLAY_GRAPHS", "0", 1);
        if (!qwen3_tts::set_cpu_thread_count(threads, true)) {
            throw std::runtime_error("Cannot configure Qwen CPU thread count");
        }
        qwen3_tts::Qwen3TTS engine;
        engine.set_progress_callback([](int frames, int) {
            if (frames == 1 || frames % 24 == 0) __android_log_print(ANDROID_LOG_INFO, "QwenProbe", "Generated frames: %d", frames);
        });
        const auto start = std::chrono::steady_clock::now();
        if (!engine.load_models(models, "qwen-talker-1.7b-customvoice-Q8_0.gguf",
                                models + "/qwen-tokenizer-12hz-BF16.gguf")) {
            throw std::runtime_error(engine.get_error());
        }
        const auto load_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - start).count();
        __android_log_print(ANDROID_LOG_INFO, "QwenProbe", "Models loaded, starting synthesis");
        qwen3_tts::tts_streaming_params stream;
        stream.collect_audio = true;
        stream.generation.speaker = "ryan";
        stream.generation.language_id = 2054;
        stream.generation.seed = 724;
        stream.generation.n_threads = threads;
        stream.generation.max_audio_tokens = 96;
        const auto synthesis_start = std::chrono::steady_clock::now();
        jlong first_audio_ms = -1;
        const auto result = engine.synthesize_streaming("El tren se detuvo antes de llegar al pueblo.",
            [&](const qwen3_tts::tts_audio_chunk &chunk) {
                if (first_audio_ms < 0 && chunk.samples && chunk.n_samples > 0) {
                    first_audio_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                        std::chrono::steady_clock::now() - synthesis_start).count();
                    __android_log_print(ANDROID_LOG_INFO, "QwenProbe", "First decoded audio after %lld ms",
                                        static_cast<long long>(first_audio_ms));
                    const std::vector<float> first(chunk.samples, chunk.samples + chunk.n_samples);
                    qwen3_tts::save_audio_file(wave + ".first.wav", first, chunk.sample_rate);
                }
                return true;
            }, stream);
        if (!result.success) throw std::runtime_error(result.error_msg);
        if (first_audio_ms < 0) throw std::runtime_error("No decoded audio chunk was emitted");
        if (!qwen3_tts::save_audio_file(wave, result.audio, result.sample_rate)) {
            throw std::runtime_error("Cannot write the synthesized WAV");
        }
        const jlong timing[] = {load_ms, result.t_generate_ms, result.t_decode_ms, result.t_ttfa_ms,
                                static_cast<jlong>(result.audio.size()), result.sample_rate, first_audio_ms};
        auto values = env->NewLongArray(7);
        if (values) env->SetLongArrayRegion(values, 0, 7, timing);
        return values;
    } catch (const std::exception &error) {
        if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.what());
        return nullptr;
    }
}
