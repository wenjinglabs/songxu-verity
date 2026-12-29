#include <jni.h>
#include "llama.h"
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace {
using Model = std::unique_ptr<llama_model, decltype(&llama_model_free)>;
using Context = std::unique_ptr<llama_context, decltype(&llama_free)>;
using Sampler = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>;
std::mutex lock;
Model weights(nullptr, llama_model_free);
std::once_flag backend;

std::string bytes(JNIEnv *env, jbyteArray input) {
    std::string data(env->GetArrayLength(input), 0);
    env->GetByteArrayRegion(input, 0, data.size(), reinterpret_cast<jbyte *>(data.data()));
    return data;
}

std::string generate(const std::string &file, const std::string &input) {
    std::call_once(backend, [] {
        llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
        llama_backend_init();
    });
    if (!weights) {
        auto options = llama_model_default_params();
        options.n_gpu_layers = 0;
        options.use_mmap = true;
        weights.reset(llama_model_load_from_file(file.c_str(), options));
    }
    if (!weights) return {};
    auto *vocab = llama_model_get_vocab(weights.get());
    std::vector<llama_token> tokens(640);
    const int size = llama_tokenize(vocab, input.data(), input.size(), tokens.data(), tokens.size(), false, true);
    if (size <= 0) return {};
    auto config = llama_context_default_params();
    config.n_ctx = 768;
    config.n_batch = 128;
    config.n_ubatch = 128;
    config.n_threads = config.n_threads_batch = 2;
    Context context(llama_init_from_model(weights.get(), config), llama_free);
    if (!context) return {};
    for (int i = 0; i < size; i += 128) {
        if (llama_decode(context.get(), llama_batch_get_one(tokens.data()+i, std::min(128, size-i)))) return {};
    }
    Sampler sampler(llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_penalties(48, 1.12f, 0.f, 0.f));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(20));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(0.85f, 1));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(0.60f));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    std::string answer;
    for (int i = 0; i < 64; ++i) {
        auto next = llama_sampler_sample(sampler.get(), context.get(), -1);
        if (llama_vocab_is_eog(vocab, next)) break;
        char piece[512];
        int n = llama_token_to_piece(vocab, next, piece, sizeof(piece), 0, false);
        if (n < 0) break;
        answer.append(piece, n);
        if (answer.size() > 5 && answer.find('\n') != std::string::npos) break;
        if (llama_decode(context.get(), llama_batch_get_one(&next, 1))) return {};
    }
    return answer;
}
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_tungsten_fcl_activity_PocketModel_reply(JNIEnv *env, jclass, jbyteArray file, jbyteArray input) {
    try {
        std::lock_guard<std::mutex> guard(lock);
        auto answer = generate(bytes(env, file), bytes(env, input));
        auto result = env->NewByteArray(answer.size());
        if (result) env->SetByteArrayRegion(result, 0, answer.size(), reinterpret_cast<const jbyte *>(answer.data()));
        return result;
    } catch (...) { return nullptr; }
}

extern "C" JNIEXPORT void JNICALL
Java_com_tungsten_fcl_activity_PocketModel_release(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> guard(lock);
    weights.reset();
}
