#include <jni.h>
#include <string>
#include <vector>
#include <fstream>
#include <cstdint>
#include <ctime>
#include <atomic>
#include <algorithm>
#include <android/log.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "DEVX_LLAMA", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "DEVX_LLAMA", __VA_ARGS__)

static std::string g_last_error;
static std::atomic<bool> g_stop_requested{false};

#ifndef DEVX_LLAMA_SUBMODULE_MISSING
#include "llama.h"
static llama_model* g_model = nullptr;
static llama_context* g_ctx = nullptr;
static int32_t g_n_batch = 256;
static int32_t g_n_ctx = 2048;
static bool g_backend_initialized = false;
#endif

static bool verifyGgufMagic(const std::string& path) {
    std::ifstream f(path, std::ios::binary);
    if (!f.is_open()) return false;
    char magic[4] = {0};
    f.read(magic, 4);
    return f.gcount() == 4 && magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F';
}

static jbyteArray toJavaBytes(JNIEnv* env, const char* data, size_t len) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (arr != nullptr && len > 0) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte*>(data));
    }
    return arr;
}

static std::string fromJavaBytes(JNIEnv* env, jbyteArray bytes) {
    if (bytes == nullptr) return "";
    jsize len = env->GetArrayLength(bytes);
    if (len <= 0) return "";
    std::string out(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte*>(&out[0]));
    return out;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeIsEngineCompiled(JNIEnv*, jobject) {
#ifndef DEVX_LLAMA_SUBMODULE_MISSING
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeGetLastErrorBytes(JNIEnv* env, jobject) {
    return toJavaBytes(env, g_last_error.data(), g_last_error.size());
}

extern "C" JNIEXPORT void JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeRequestStop(JNIEnv*, jobject) {
    g_stop_requested.store(true);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeLoadModel(
    JNIEnv* env, jobject, jstring modelPath, jint nCtx, jint nThreads
) {
    g_last_error.clear();
    g_stop_requested.store(false);

    const char* rawPath = env->GetStringUTFChars(modelPath, nullptr);
    if (!rawPath) {
        g_last_error = "Invalid model path string.";
        return JNI_FALSE;
    }
    std::string path(rawPath);
    env->ReleaseStringUTFChars(modelPath, rawPath);

    if (!verifyGgufMagic(path)) {
        g_last_error = "File is not a valid GGUF binary (missing GGUF magic header).";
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
        g_last_error = "llama_model_load_from_file failed. The GGUF file may be corrupted or unsupported by this llama.cpp build.";
        LOGE("%s", g_last_error.c_str());
        return JNI_FALSE;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(std::max<int>(512, std::min<int>(nCtx, 4096)));
    cparams.n_batch = 256;
    cparams.n_ubatch = 256;
    cparams.n_threads = std::max<int>(1, std::min<int>(nThreads, 8));
    cparams.n_threads_batch = cparams.n_threads;
    g_n_ctx = static_cast<int32_t>(cparams.n_ctx);
    g_n_batch = static_cast<int32_t>(cparams.n_batch);

    g_ctx = llama_init_from_model(g_model, cparams);
    if (!g_ctx) {
        g_last_error = "llama_init_from_model failed (not enough free RAM for requested context length).";
        LOGE("%s", g_last_error.c_str());
        llama_model_free(g_model);
        g_model = nullptr;
        return JNI_FALSE;
    }
    LOGI("GGUF model loaded cleanly (n_ctx=%d, n_batch=%d, threads=%d)", g_n_ctx, g_n_batch, cparams.n_threads);
    return JNI_TRUE;
#else
    g_last_error = "Native llama.cpp library was not compiled into this APK.";
    LOGE("%s", g_last_error.c_str());
    return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeGenerateStream(
    JNIEnv* env,
    jobject,
    jbyteArray promptBytes,
    jint maxTokens,
    jfloat temperature,
    jobject callbackObj
) {
    g_last_error.clear();
    g_stop_requested.store(false);

#ifndef DEVX_LLAMA_SUBMODULE_MISSING
    if (!g_model || !g_ctx) {
        g_last_error = "No GGUF model is loaded in native memory.";
        return toJavaBytes(env, "", 0);
    }

    std::string prompt = fromJavaBytes(env, promptBytes);
    if (prompt.empty()) {
        g_last_error = "Empty prompt received.";
        return toJavaBytes(env, "", 0);
    }

    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    if (!vocab) {
        g_last_error = "Model vocabulary could not be read.";
        return toJavaBytes(env, "", 0);
    }

    jmethodID onTokenMethod = nullptr;
    if (callbackObj != nullptr) {
        jclass cbClass = env->GetObjectClass(callbackObj);
        if (cbClass != nullptr) {
            onTokenMethod = env->GetMethodID(cbClass, "onToken", "([B)V");
            env->DeleteLocalRef(cbClass);
        }
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            onTokenMethod = nullptr;
        }
    }

    // Clear KV cache cleanly for deterministic multi-turn prompt evaluation
    llama_kv_cache_clear(g_ctx);

    const int32_t promptLen = static_cast<int32_t>(prompt.size());
    int32_t nTokens = -llama_tokenize(vocab, prompt.c_str(), promptLen, nullptr, 0, true, true);
    if (nTokens <= 0) {
        // Retry without special-token parsing in case tokenizer rejects markup
        nTokens = -llama_tokenize(vocab, prompt.c_str(), promptLen, nullptr, 0, true, false);
    }
    if (nTokens <= 0) {
        g_last_error = "llama_tokenize returned 0 tokens for prompt.";
        LOGE("%s", g_last_error.c_str());
        return toJavaBytes(env, "", 0);
    }

    std::vector<llama_token> tokens(static_cast<size_t>(nTokens));
    int32_t actual = llama_tokenize(vocab, prompt.c_str(), promptLen, tokens.data(), nTokens, true, true);
    if (actual < 0) {
        actual = llama_tokenize(vocab, prompt.c_str(), promptLen, tokens.data(), nTokens, true, false);
    }
    if (actual <= 0) {
        g_last_error = "llama_tokenize failed while filling token buffer.";
        LOGE("%s", g_last_error.c_str());
        return toJavaBytes(env, "", 0);
    }
    tokens.resize(static_cast<size_t>(actual));
    nTokens = actual;

    // Protect against context overflow: always leave room for generated tokens
    const int32_t maxPromptTokens = std::max<int32_t>(128, g_n_ctx - 96);
    if (nTokens > maxPromptTokens) {
        LOGI("Trimming prompt from %d to %d tokens to fit n_ctx=%d", nTokens, maxPromptTokens, g_n_ctx);
        const int32_t keepHead = std::min<int32_t>(96, maxPromptTokens / 4);
        const int32_t keepTail = maxPromptTokens - keepHead;
        std::vector<llama_token> trimmed;
        trimmed.reserve(static_cast<size_t>(maxPromptTokens));
        trimmed.insert(trimmed.end(), tokens.begin(), tokens.begin() + keepHead);
        trimmed.insert(trimmed.end(), tokens.end() - keepTail, tokens.end());
        tokens.swap(trimmed);
        nTokens = static_cast<int32_t>(tokens.size());
    }

    // Evaluate prompt tokens in n_batch-sized slices
    for (int32_t offset = 0; offset < nTokens; offset += g_n_batch) {
        if (g_stop_requested.load()) {
            g_last_error = "Generation cancelled during prompt processing.";
            return toJavaBytes(env, "", 0);
        }
        int32_t chunk = std::min<int32_t>(g_n_batch, nTokens - offset);
        llama_batch batch = llama_batch_get_one(tokens.data() + offset, chunk);
        int32_t rc = llama_decode(g_ctx, batch);
        if (rc != 0) {
            g_last_error = "llama_decode failed during prompt eval (rc=" + std::to_string(rc) +
                ", offset=" + std::to_string(offset) + ", tokens=" + std::to_string(nTokens) +
                ", n_ctx=" + std::to_string(g_n_ctx) + ")";
            LOGE("%s", g_last_error.c_str());
            return toJavaBytes(env, "", 0);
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
        uint32_t seed = static_cast<uint32_t>(std::time(nullptr)) ^ 0x9E3779B9u;
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(seed));
    }

    std::string output;
    const int32_t remainingCtx = std::max<int32_t>(32, g_n_ctx - nTokens - 8);
    const int32_t limit = std::min<int32_t>(remainingCtx, std::max<int32_t>(16, std::min<int32_t>(maxTokens, 2048)));
    char pieceBuf[512];

    const std::vector<std::string> stopMarkers = {
        "<|im_end|>",
        "<|eot_id|>",
        "<end_of_turn>",
        "<|end|>",
        "<|endoftext|>",
        "</s>"
    };

    for (int32_t i = 0; i < limit; ++i) {
        if (g_stop_requested.load()) {
            break;
        }

        llama_token nextId = llama_sampler_sample(smpl, g_ctx, -1);
        llama_sampler_accept(smpl, nextId);

        if (llama_vocab_is_eog(vocab, nextId)) {
            if (output.empty()) {
                g_last_error = "Model immediately emitted end-of-generation token (check model chat template or increase temperature).";
            }
            break;
        }

        int32_t n = llama_token_to_piece(vocab, nextId, pieceBuf, static_cast<int32_t>(sizeof(pieceBuf)), 0, false);
        if (n < 0) {
            // Token piece larger than stack buffer; skip safely
            n = 0;
        }
        if (n > 0) {
            int32_t safeLen = std::min<int32_t>(n, static_cast<int32_t>(sizeof(pieceBuf)));
            output.append(pieceBuf, static_cast<size_t>(safeLen));

            // Check stop markers BEFORE forwarding trailing stop text
            bool hitStop = false;
            for (const auto& marker : stopMarkers) {
                if (output.size() >= marker.size() &&
                    output.compare(output.size() - marker.size(), marker.size(), marker) == 0) {
                    output.erase(output.size() - marker.size());
                    hitStop = true;
                    break;
                }
            }
            if (hitStop) {
                break;
            }

            if (callbackObj != nullptr && onTokenMethod != nullptr) {
                jbyteArray chunkArr = toJavaBytes(env, pieceBuf, static_cast<size_t>(safeLen));
                if (chunkArr != nullptr) {
                    env->CallVoidMethod(callbackObj, onTokenMethod, chunkArr);
                    env->DeleteLocalRef(chunkArr);
                    if (env->ExceptionCheck()) {
                        env->ExceptionClear();
                    }
                }
            }
        }

        llama_batch stepBatch = llama_batch_get_one(&nextId, 1);
        int32_t rc = llama_decode(g_ctx, stepBatch);
        if (rc != 0) {
            LOGE("llama_decode stopped at token %d (rc=%d)", i, rc);
            if (output.empty()) {
                g_last_error = "llama_decode failed during token generation (rc=" + std::to_string(rc) + ").";
            }
            break;
        }
    }

    llama_sampler_free(smpl);

    for (const auto& m : stopMarkers) {
        size_t pos = output.find(m);
        if (pos != std::string::npos) {
            output.erase(pos);
        }
    }

    LOGI("Generated %zu UTF-8 bytes cleanly", output.size());
    return toJavaBytes(env, output.data(), output.size());
#else
    g_last_error = "Native llama.cpp engine is not compiled in this build.";
    return toJavaBytes(env, "", 0);
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_devx_ai_engine_LlamaBridge_nativeUnloadModel(JNIEnv*, jobject) {
    g_stop_requested.store(true);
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
