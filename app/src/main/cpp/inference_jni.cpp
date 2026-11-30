#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <mutex>
#include <algorithm>
#include <cctype>
#include "llama.h"
#include "ggml-backend.h"

#define LOG_TAG "HexagonPlayground"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::mutex g_mutex;
static llama_model * g_model = nullptr;
static llama_context * g_ctx = nullptr;
static llama_sampler * g_sampler = nullptr;
static std::string g_status = "CPU fallback available; HTP runtime not yet verified";
static std::string g_backend = "CPU";

static std::string jstr(JNIEnv *env, jstring value) {
    const char *p = env->GetStringUTFChars(value, nullptr);
    std::string out = p ? p : "";
    if (p) env->ReleaseStringUTFChars(value, p);
    return out;
}

static void unload_model() {
    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}

static ggml_backend_dev_t find_htp_device() {
    for (size_t r = 0; r < ggml_backend_reg_count(); ++r) {
        ggml_backend_reg_t reg = ggml_backend_reg_get(r);
        for (size_t d = 0; d < ggml_backend_reg_dev_count(reg); ++d) {
            ggml_backend_dev_t dev = ggml_backend_reg_dev_get(reg, d);
            const char *name = ggml_backend_dev_name(dev);
            const char *desc = ggml_backend_dev_description(dev);
            std::string both = std::string(name ? name : "") + " " + (desc ? desc : "");
            std::transform(both.begin(), both.end(), both.begin(),
                [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
            if (both.find("htp") != std::string::npos || both.find("hexagon") != std::string::npos) return dev;
        }
    }
    return nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_hexagon_playground_NativeEngine_diagnostics(JNIEnv *env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    ggml_backend_dev_t htp = find_htp_device();
    std::string s = "CPU available";
    s += htp ? " · HTP device detected (not proof of execution)" : " · HTP device not exposed by runtime";
    s += " · Active: " + g_backend + " · " + g_status;
    return env->NewStringUTF(s.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_hexagon_playground_NativeEngine_load(JNIEnv *env, jobject, jstring path, jstring backend) {
    std::lock_guard<std::mutex> lock(g_mutex);
    unload_model();
    llama_backend_init();
    ggml_backend_load_all();

    const std::string model_path = jstr(env, path);
    const std::string requested = jstr(env, backend);
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 99;

    ggml_backend_dev_t htp = find_htp_device();
    ggml_backend_dev_t selected[2] = { htp, nullptr };
    bool request_htp = (requested == "HTP" || requested == "AUTO") && htp != nullptr;
    if (request_htp) {
        mp.devices = selected;
        g_backend = "HTP requested";
    } else {
        mp.n_gpu_layers = 0;
        mp.devices = nullptr;
        g_backend = "CPU";
    }

    g_model = llama_model_load_from_file(model_path.c_str(), mp);
    if (!g_model && request_htp) {
        LOGE("HTP model initialization failed; retrying CPU");
        mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.devices = nullptr;
        g_model = llama_model_load_from_file(model_path.c_str(), mp);
        g_backend = "CPU fallback";
        g_status = "HTP initialization failed; CPU fallback loaded";
    }
    if (!g_model) {
        g_status = "Model load failed";
        return env->NewStringUTF("ERROR: model load failed");
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = 2048;
    cp.n_batch = 256;
    cp.n_threads = 4;
    g_ctx = llama_init_from_model(g_model, cp);
    if (!g_ctx) {
        unload_model();
        g_status = "Context initialization failed";
        return env->NewStringUTF("ERROR: context initialization failed");
    }

    llama_sampler_chain_params sp = llama_sampler_chain_default_params();
    g_sampler = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(g_sampler, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    g_status = request_htp ? "HTP selected; inspect runtime logs and offload report" : "CPU inference initialized";
    return env->NewStringUTF(g_status.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_hexagon_playground_NativeEngine_generate(JNIEnv *env, jobject, jstring prompt) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_ctx || !g_sampler) return env->NewStringUTF("Load a GGUF model first.");

    const std::string text = jstr(env, prompt);
    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> tokens(text.size() + 16);
    int n = llama_tokenize(vocab, text.c_str(), static_cast<int>(text.size()),
                           tokens.data(), static_cast<int>(tokens.size()), true, true);
    if (n < 0) {
        tokens.resize(static_cast<size_t>(-n));
        n = llama_tokenize(vocab, text.c_str(), static_cast<int>(text.size()),
                           tokens.data(), static_cast<int>(tokens.size()), true, true);
    }
    if (n <= 0) return env->NewStringUTF("Tokenization failed.");
    tokens.resize(static_cast<size_t>(n));

    llama_memory_clear(llama_get_memory(g_ctx), true);
    llama_batch batch = llama_batch_init(static_cast<int>(tokens.size()), 0, 1);
    for (int i = 0; i < n; ++i) {
        batch.token[i] = tokens[static_cast<size_t>(i)];
        batch.pos[i] = i;
        batch.n_seq_id[i] = 1;
        batch.seq_id[i][0] = 0;
        batch.logits[i] = (i == n - 1);
    }
    batch.n_tokens = n;
    if (llama_decode(g_ctx, batch) != 0) {
        llama_batch_free(batch);
        return env->NewStringUTF("Prompt evaluation failed.");
    }

    std::string output;
    const int max_new_tokens = 160;
    for (int i = 0; i < max_new_tokens; ++i) {
        llama_token token = llama_sampler_sample(g_sampler, g_ctx, -1);
        llama_sampler_accept(g_sampler, token);
        if (token == llama_vocab_eos(vocab)) break;
        char piece[256];
        int len = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
        if (len > 0) output.append(piece, static_cast<size_t>(len));

        llama_batch next = llama_batch_init(1, 0, 1);
        next.token[0] = token;
        next.pos[0] = n + i;
        next.n_seq_id[0] = 1;
        next.seq_id[0][0] = 0;
        next.logits[0] = true;
        next.n_tokens = 1;
        if (llama_decode(g_ctx, next) != 0) {
            llama_batch_free(next);
            break;
        }
        llama_batch_free(next);
    }
    llama_batch_free(batch);
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_hexagon_playground_NativeEngine_isLoaded(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_model && g_ctx;
}
