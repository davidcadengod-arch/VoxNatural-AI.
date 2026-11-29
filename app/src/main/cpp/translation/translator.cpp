#include "llama.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <iostream>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

#ifdef __ANDROID__
#include <jni.h>
#endif

class Translator {
public:
    std::atomic_bool cancelled{false};
    explicit Translator(const std::string & path) {
        static std::once_flag once;
        std::call_once(once, [] { llama_backend_init(); });
        auto model_params = llama_model_default_params();
        model_params.n_gpu_layers = 0;
        model.reset(llama_model_load_from_file(path.c_str(), model_params));
        if (!model) throw std::runtime_error("No se pudo cargar el modelo GGUF");

        auto params = llama_context_default_params();
        params.n_ctx = 2048;
        params.n_batch = 256;
        params.n_ubatch = 128;
        params.n_threads = 2;
        params.n_threads_batch = 2;
        params.abort_callback = [](void * ctx) { return static_cast<Translator *>(ctx)->cancelled.load(); };
        params.abort_callback_data = this;
        context.reset(llama_init_from_model(model.get(), params));
        if (!context) throw std::runtime_error("Memoria insuficiente para el traductor");
    }

    std::string translate(const std::string & system, const std::string & text) {
        const auto * vocab = llama_model_get_vocab(model.get());
        std::vector<llama_token> prompt;
        auto append = [&](const std::string & input, bool special) {
            if (input.empty()) return;
            int32_t size = llama_tokenize(vocab, input.data(), input.size(), nullptr, 0, false, special);
            if (size >= 0) throw std::runtime_error("No se pudo preparar el texto");
            const size_t prior = prompt.size();
            prompt.resize(prior - size);
            if (llama_tokenize(vocab, input.data(), input.size(), prompt.data() + prior, -size,
                               false, special) != -size) throw std::runtime_error("Tokenizacion incompleta");
        };
        append("<|im_start|>system\n", true);
        append(system, false);
        append("<|im_end|>\n<|im_start|>user\n", true);
        append(text, false);
        append("<|im_end|>\n<|im_start|>assistant\n", true);

        constexpr int max_output = 768;
        if (prompt.size() + max_output > llama_n_ctx(context.get()))
            throw std::runtime_error("El segmento supera el contexto del modelo");
        llama_memory_clear(llama_get_memory(context.get()), true);
        auto decode = [&](llama_token * tokens, int count) {
            if (cancelled || llama_decode(context.get(), llama_batch_get_one(tokens, count)) != 0)
                throw std::runtime_error("Traduccion interrumpida o error de inferencia");
        };
        for (size_t i = 0; i < prompt.size(); i += 256) {
            decode(prompt.data() + i, static_cast<int>(std::min<size_t>(256, prompt.size() - i)));
        }

        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler{
            llama_sampler_init_greedy(), llama_sampler_free};
        std::string output;
        for (int i = 0; i < max_output; ++i) {
            if (cancelled) throw std::runtime_error("Traduccion interrumpida");
            auto token = llama_sampler_sample(sampler.get(), context.get(), -1);
            if (llama_vocab_is_eog(vocab, token)) return output;
            char piece[256];
            const int size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
            if (size < 0) throw std::runtime_error("Salida del traductor no valida");
            output.append(piece, size);
            decode(&token, 1);
        }
        throw std::runtime_error("La salida supero el limite del segmento");
    }

private:
    std::unique_ptr<llama_model, decltype(&llama_model_free)> model{nullptr, llama_model_free};
    std::unique_ptr<llama_context, decltype(&llama_free)> context{nullptr, llama_free};
};

#ifdef __ANDROID__

static std::string bytes(JNIEnv * env, jbyteArray array) {
    std::string value(env->GetArrayLength(array), '\0');
    env->GetByteArrayRegion(array, 0, value.size(), reinterpret_cast<jbyte *>(value.data()));
    return value;
}
static void fail(JNIEnv * env, const std::exception & error) {
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type) env->ThrowNew(type, error.what());
}
extern "C" JNIEXPORT jlong JNICALL
Java_com_voxnatural_app_LocalTranslator_nativeOpen(JNIEnv * env, jobject, jbyteArray filename) {
    try { return reinterpret_cast<jlong>(new Translator(bytes(env, filename))); }
    catch (const std::exception & error) { fail(env, error); return 0; }
}
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_voxnatural_app_LocalTranslator_nativeTranslate(JNIEnv * env, jobject, jlong handle,
                                                        jbyteArray system, jbyteArray source) {
    try {
        const std::string text = reinterpret_cast<Translator *>(handle)->translate(bytes(env, system), bytes(env, source));
        auto result = env->NewByteArray(text.size());
        if (result) env->SetByteArrayRegion(result, 0, text.size(), reinterpret_cast<const jbyte *>(text.data()));
        return result;
    } catch (const std::exception & error) { fail(env, error); return nullptr; }
}
extern "C" JNIEXPORT void JNICALL
Java_com_voxnatural_app_LocalTranslator_nativeCancel(JNIEnv *, jobject, jlong handle) {
    reinterpret_cast<Translator *>(handle)->cancelled = true;
}
extern "C" JNIEXPORT void JNICALL
Java_com_voxnatural_app_LocalTranslator_nativeClose(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Translator *>(handle);
}

#else
int main(int argc, char ** argv) {
    if (argc != 3) return 2;
    try {
        Translator engine(argv[1]);
        const std::string system = std::string("Translate the source from ") + argv[2] +
            " to Latin American Spanish. Preserve names, quantities and meaning. Output only the Spanish translation.";
        std::string line;
        while (std::getline(std::cin, line)) {
            const auto start = std::chrono::steady_clock::now();
            std::cout << engine.translate(system, line) << '\n';
            std::cerr << "translation_ms=" << std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - start).count() << '\n';
        }
    } catch (const std::exception & error) { std::cerr << error.what() << '\n'; return 1; }
}
#endif
