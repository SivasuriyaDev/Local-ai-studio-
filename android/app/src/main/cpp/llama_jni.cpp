#include <jni.h>
#include <string>
#include <fstream>
#include <cstdint>
#include <android/log.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "DEVX_LLAMA", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "DEVX_LLAMA", __VA_ARGS__)

#ifndef DEVX_LLAMA_SUBMODULE_MISSING
#include "llama.h"
static llama_model* g_model = nullptr;
static llama_context* g_ctx = nullptr;
#endif

static bool verifyGgufMagic(const std::string& path) {
    std::ifstream f(path, std::ios::binary);
    if (!f.is_open()) return false;
    char magic[4] = {0};
    f.read(magic, 4);
    return f.gcount() == 4 && magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F';
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeLoadModel(
    JNIEnv* env, jobject, jstring modelPath, jint nCtx, jint nThreads
) {
    const char* rawPath = env->GetStringUTFChars(modelPath, nullptr);
    std::string path(rawPath);
    env->ReleaseStringUTFChars(modelPath, rawPath);

    if (!verifyGgufMagic(path)) {
        LOGE("Rejected invalid GGUF file: %s", path.c_str());
        return JNI_FALSE;
    }

#ifndef DEVX_LLAMA_SUBMODULE_MISSING
    llama_backend_init();
    llama_model_params mparams = llama_model_default_params();
    mparams.use_mmap = true;
    g_model = llama_load_model_from_file(path.c_str(), mparams);
    if (!g_model) return JNI_FALSE;

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = nCtx;
    cparams.n_threads = nThreads;
    g_ctx = llama_new_context_with_model(g_model, cparams);
    return g_ctx != nullptr ? JNI_TRUE : JNI_FALSE;
#else
    LOGE("llama.cpp submodule missing; run git submodule update --init before compiling APK.");
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeUnloadModel(JNIEnv*, jobject) {
#ifndef DEVX_LLAMA_SUBMODULE_MISSING
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_free_model(g_model); g_model = nullptr; }
    llama_backend_free();
#endif
}
