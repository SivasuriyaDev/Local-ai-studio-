#include <jni.h>
#include <string>
#include <vector>
#include <fstream>
#include <cstdint>
#include <algorithm>
#include <android/log.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "DEVX_LLAMA", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "DEVX_LLAMA", __VA_ARGS__)

#ifndef DEVX_LLAMA_SUBMODULE_MISSING
#include "llama.h"
static llama_model* g_model = nullptr;
static llama_context* g_ctx = nullptr;
static int32_t g_n_batch = 512;
static bool g_backend_initialized = false;
#endif

static bool verifyGgufMagic(const std::string& path) {
    std::ifstream f(path, std::ios::binary);
    if (!f.is_open()) return false;
    char magic[4] = {0};
    f.read(magic, 4);
    return f.gcount() == 4 && magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F';
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeIsEngineCompiled(JNIEnv*, jobject) {
#ifndef DEVX_LLAMA_SUBMODULE_MISSING
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeLoadModel(
    JNIEnv* env, jobject, jstring modelPath, jint nCtx, jint nThreads
) {
    const char* rawPath = env->GetStringUTFChars(modelPath, nullptr);
    if (!rawPath) return JNI_FALSE;
    std::string path(rawPath);
    env->ReleaseStringUTFChars(modelPath, rawPath);

    if (!verifyGgufMagic(path)) {
        LOGE("Rejected invalid GGUF file: %s", path.c_str());
        return JNI_FALSE;
    }

#ifndef DEVX_LLAMA_SUBMODULE_MISSING
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    if (!g_backend_initialized) {
        llama_backend_init();
        g_backend_initialized = true;
    }

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    mparams.use_mmap = true;

    LOGI("Loading GGUF model: %s", path.c_str());
    g_model = llama_model_load_from_file(path.c_str(), mparams);
    if (!g_model) {
        LOGE("llama_model_load_from_file failed for %s", path.c_str());
        return JNI_FALSE;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(std::max<int>(512, std::min<int>(nCtx, 4096)));
    cparams.n_batch = 512;
    cparams.n_threads = std::max<int>(1, std::min<int>(nThreads, 8));
    cparams.n_threads_batch = cparams.n_threads;
    g_n_batch = static_cast<int32_t>(cparams.n_batch);

    g_ctx = llama_init_from_model(g_model, cparams);
    if (!g_ctx) {
        LOGE("llama_init_from_model failed");
        llama_model_free(g_model);
        g_model = nullptr;
        return JNI_FALSE;
    }
    LOGI("GGUF model loaded cleanly (n_ctx=%u, threads=%d)", cparams.n_ctx, cparams.n_threads);
    return JNI_TRUE;
#else
    LOGE("llama.cpp not compiled into this binary.");
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeGenerate(
    JNIEnv* env, jobject, jstring promptJstr, jint maxTokens, jfloat temperature
) {
#ifndef DEVX_LLAMA_SUBMODULE_MISSING
    if (!g_model || !g_ctx) {
        return env->NewStringUTF("");
    }
    const char* rawPrompt = env->GetStringUTFChars(promptJstr, nullptr);
    if (!rawPrompt) return env->NewStringUTF("");
    std::string prompt(rawPrompt);
    env->ReleaseStringUTFChars(promptJstr, rawPrompt);

    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    if (!vocab) {
        return env->NewStringUTF("");
    }

    // Clear KV cache for deterministic multi-turn prompt evaluation
    llama_kv_cache_clear(g_ctx);

    const int32_t promptLen = static_cast<int32_t>(prompt.size());
    int32_t nTokens = -llama_tokenize(vocab, prompt.c_str(), promptLen, nullptr, 0, true, true);
    if (nTokens <= 0) {
        return env->NewStringUTF("");
    }

    std::vector<llama_token> tokens(static_cast<size_t>(nTokens));
    if (llama_tokenize(vocab, prompt.c_str(), promptLen, tokens.data(), nTokens, true, true) < 0) {
        LOGE("llama_tokenize failed");
        return env->NewStringUTF("");
    }

    // Evaluate prompt tokens in n_batch-sized slices so long prompts never overflow
    for (int32_t offset = 0; offset < nTokens; offset += g_n_batch) {
        int32_t chunk = std::min<int32_t>(g_n_batch, nTokens - offset);
        llama_batch batch = llama_batch_get_one(tokens.data() + offset, chunk);
        if (llama_decode(g_ctx, batch) != 0) {
            LOGE("llama_decode failed during prompt eval at offset %d", offset);
            return env->NewStringUTF("");
        }
    }

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    if (temperature <= 0.05f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(42));
    }

    std::string output;
    const int32_t limit = std::max<int32_t>(16, std::min<int32_t>(maxTokens, 1536));
    char pieceBuf[256];

    for (int32_t i = 0; i < limit; ++i) {
        llama_token nextId = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, nextId)) {
            break;
        }

        int32_t n = llama_token_to_piece(vocab, nextId, pieceBuf, sizeof(pieceBuf), 0, true);
        if (n > 0) {
            int32_t safeLen = std::min<int32_t>(n, static_cast<int32_t>(sizeof(pieceBuf)));
            output.append(pieceBuf, static_cast<size_t>(safeLen));
        }

        // Stop cleanly if chat template end marker appears
        if (output.size() >= 10 &&
            (output.rfind("<|im_end|>") != std::string::npos ||
             output.rfind("<|eot_id|>") != std::string::npos)) {
            break;
        }

        llama_batch stepBatch = llama_batch_get_one(&nextId, 1);
        if (llama_decode(g_ctx, stepBatch) != 0) {
            LOGE("llama_decode stopped at token %d", i);
            break;
        }
    }

    llama_sampler_free(smpl);

    // Strip any trailing chat-template markers
    const std::vector<std::string> markers = {"<|im_end|>", "<|eot_id|>"};
    for (const auto& m : markers) {
        size_t pos = output.find(m);
        if (pos != std::string::npos) {
            output.erase(pos);
        }
    }

    return env->NewStringUTF(output.c_str());
#else
    return env->NewStringUTF("");
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeUnloadModel(JNIEnv*, jobject) {
#ifndef DEVX_LLAMA_SUBMODULE_MISSING
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
#endif
}
