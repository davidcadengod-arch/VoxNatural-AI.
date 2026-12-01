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
        qwen3_tts::tts_params params;
        params.speaker = "ryan";
        params.language_id = 2054;
        params.seed = 724;
        params.n_threads = threads;
        params.max_audio_tokens = 192;
        const auto result = engine.synthesize("El tren se detuvo antes de llegar al pueblo. Afuera, la neblina cubría los árboles más bajos.", params);
        if (!result.success) throw std::runtime_error(result.error_msg);
        if (!qwen3_tts::save_audio_file(wave, result.audio, result.sample_rate)) {
            throw std::runtime_error("Cannot write the synthesized WAV");
        }
        const jlong timing[] = {load_ms, result.t_generate_ms, result.t_decode_ms, result.t_ttfa_ms,
                                static_cast<jlong>(result.audio.size()), result.sample_rate};
        auto values = env->NewLongArray(6);
        if (values) env->SetLongArrayRegion(values, 0, 6, timing);
        return values;
    } catch (const std::exception &error) {
        if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.what());
        return nullptr;
    }
}
