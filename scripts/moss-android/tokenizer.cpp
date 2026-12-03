#include <jni.h>
#include <string>
#include <vector>

#include "sentencepiece_processor.h"

namespace {
std::string utf8(JNIEnv *env, jbyteArray bytes) {
    std::string value(env->GetArrayLength(bytes), '\0');
    env->GetByteArrayRegion(bytes, 0, value.size(), reinterpret_cast<jbyte *>(value.data()));
    return value;
}
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_openmoss_ttsnano_onnxruntime_MossPilot_encode(
        JNIEnv *env, jobject, jbyteArray model_path, jbyteArray text) {
    sentencepiece::SentencePieceProcessor processor;
    auto status = processor.Load(utf8(env, model_path));
    std::vector<int> tokens;
    if (status.ok()) {
        status = processor.Encode(utf8(env, text), &tokens);
    }
    if (!status.ok()) {
        env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), status.ToString().c_str());
        return nullptr;
    }
    auto result = env->NewIntArray(tokens.size());
    if (result != nullptr) {
        env->SetIntArrayRegion(result, 0, tokens.size(), tokens.data());
    }
    return result;
}
