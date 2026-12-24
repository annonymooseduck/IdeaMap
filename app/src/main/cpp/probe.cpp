#include <jni.h>
#include <unistd.h>
#include "llama.h"
#include "ggml-backend.h"
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <limits>
#include <memory>
#include <mutex>
#include <sstream>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace {
using Clock = std::chrono::steady_clock;
std::mutex run_mutex;
std::once_flag init_flag;

struct Offload {
    std::atomic<int> loaded{-1};
    std::atomic<int> total{-1};
    std::mutex error_mutex;
    char error[384] = {};
};

void capture_log(ggml_log_level level, const char * text, void * data) {
    if (!text || !data) return;
    auto * stats = static_cast<Offload *>(data);
    if (level == GGML_LOG_LEVEL_ERROR) {
        std::lock_guard<std::mutex> lock(stats->error_mutex);
        if (!stats->error[0]) std::snprintf(stats->error, sizeof(stats->error), "%s", text);
    }
    const char * marker = std::strstr(text, "offloaded ");
    int loaded, total;
    if (marker && std::sscanf(marker, "offloaded %d/%d layers to GPU", &loaded, &total) == 2) {
        stats->loaded = loaded;
        stats->total = total;
    }
}

struct LogScope {
    Offload stats;
    LogScope() { llama_log_set(capture_log, &stats); }
    ~LogScope() { llama_log_set(nullptr, nullptr); }
};

long elapsed_ms(Clock::time_point start) {
    return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - start).count();
}

std::string ascii(std::string text) {
    for (char & c : text) if ((c != '\n' && static_cast<unsigned char>(c) < 32) || static_cast<unsigned char>(c) > 126) c = '?';
    return text;
}


std::string json_string(const std::string & value) {
    constexpr char hex[] = "0123456789abcdef";
    std::string result = "\"";
    for (const unsigned char byte : value) {
        if (byte == '"' || byte == '\\') {
            result += '\\';
            result += static_cast<char>(byte);
        } else if (byte < 32) {
            result += "\\u00";
            result += hex[byte >> 4];
            result += hex[byte & 15];
        } else {
            result += static_cast<char>(byte);
        }
    }
    return result + '"';
}

struct WorkloadResult {
    std::string output;
    long context_ms = 0;
    long elapsed_ms = 0;
    long first_token_ms = -1;
    long last_token_ms = -1;
    long prompt_ms = 0;
    long decode_ms = 0;
    int input_tokens = 0;
    int output_tokens = 0;
    bool ended = false;
};

llama_token sample_constrained(llama_sampler * grammar, llama_context * ctx, int vocab_size,
        std::vector<llama_token_data> & candidates) {
    const float * logits = llama_get_logits_ith(ctx, -1);
    if (!logits) throw std::runtime_error("Missing GGUF output logits.");
    auto allowed_best = [&](llama_token_data * data, size_t size) {
        llama_token_data_array view{data, size, -1, false};
        try {
            llama_sampler_apply(grammar, &view);
        } catch (const std::exception &) {
            throw std::runtime_error("Could not apply the GGUF output grammar.");
        }
        llama_token_data best{LLAMA_TOKEN_NULL, -std::numeric_limits<float>::infinity(), 0.0f};
        for (size_t i = 0; i < view.size; ++i) {
            const auto & item = view.data[i];
            if (std::isfinite(item.logit) &&
                    (item.logit > best.logit || (item.logit == best.logit && item.id < best.id))) {
                best = item;
            }
        }
        return best.id;
    };

    llama_token_data best{LLAMA_TOKEN_NULL, -std::numeric_limits<float>::infinity(), 0.0f};
    for (llama_token id = 0; id < vocab_size; ++id) {
        if (std::isfinite(logits[id]) && logits[id] > best.logit) best = {id, logits[id], 0.0f};
    }
    if (best.id == LLAMA_TOKEN_NULL) throw std::runtime_error("No finite GGUF output logits.");

    auto token = allowed_best(&best, 1);
    if (token == LLAMA_TOKEN_NULL) {
        // Test a small subset first. Every token outside it has a lower greedy rank.
        auto reset_candidates = [&] {
            candidates.clear();
            for (llama_token id = 0; id < vocab_size; ++id) {
                if (std::isfinite(logits[id])) candidates.push_back({id, logits[id], 0.0f});
            }
        };
        reset_candidates();
        constexpr size_t shortlist = 32;
        if (candidates.size() > shortlist) {
            std::nth_element(candidates.begin(), candidates.begin() + shortlist, candidates.end(),
                [](const llama_token_data & a, const llama_token_data & b) {
                    return a.logit != b.logit ? a.logit > b.logit : a.id < b.id;
                });
            token = allowed_best(candidates.data(), shortlist);
            if (token == LLAMA_TOKEN_NULL) reset_candidates();
        }
        if (token == LLAMA_TOKEN_NULL) token = allowed_best(candidates.data(), candidates.size());
    }
    if (token == LLAMA_TOKEN_NULL) throw std::runtime_error("No GGUF token satisfies the output grammar.");
    try {
        llama_sampler_accept(grammar, token);
    } catch (const std::exception &) {
        // Some native grammar errors include the generated piece. Keep it private.
        throw std::runtime_error("Could not advance the GGUF output grammar.");
    }
    return token;
}

// JNI calls are synchronous. Check on the owning thread between native operations.
struct StopSignal {
    JNIEnv * env;
    jobject supplier;
    jmethodID get;

    StopSignal(JNIEnv * env, jobject supplier) : env(env), supplier(supplier), get(nullptr) {
        if (!supplier) throw std::runtime_error("Missing GGUF cancellation callback.");
        jclass type = env->GetObjectClass(supplier);
        if (!type) throw std::runtime_error("Could not find the GGUF cancellation callback.");
        get = env->GetMethodID(type, "getAsBoolean", "()Z");
        env->DeleteLocalRef(type);
        if (!get) throw std::runtime_error("Could not initialize the GGUF cancellation callback.");
    }

    bool requested() const {
        if (env->ExceptionCheck()) return true;
        const bool cancelled = env->CallBooleanMethod(supplier, get);
        return cancelled || env->ExceptionCheck();
    }
};

void check_stop(const StopSignal * stop) {
    if (stop && stop->requested()) throw std::runtime_error("GGUF operation stopped or timed out.");
}

WorkloadResult run_workload(llama_model * model, const std::string & prompt, const std::string & grammar_text,
        int max_tokens, int context_size, const StopSignal * stop = nullptr, bool offload_ops = true) {
    check_stop(stop);
    const auto workload_start = Clock::now();
    const auto * vocab = llama_model_get_vocab(model);
    const int count = -llama_tokenize(vocab, prompt.data(), prompt.size(), nullptr, 0, false, true);
    if (count <= 0 || count > context_size - max_tokens) {
        throw std::runtime_error("Workload input and output allowance must fit the " +
            std::to_string(context_size) + "-token context.");
    }
    std::vector<llama_token> tokens(count);
    if (llama_tokenize(vocab, prompt.data(), prompt.size(), tokens.data(), count, false, true) != count) {
        throw std::runtime_error("Could not tokenize the workload prompt.");
    }

    WorkloadResult result;
    result.input_tokens = count;
    llama_context_params params = llama_context_default_params();
    params.n_ctx = context_size;
    params.op_offload = offload_ops;
    params.n_batch = context_size == 2048 ? 512 : context_size;
    params.n_ubatch = context_size == 2048 ? 64 : 128;
    params.n_threads = 4;
    params.n_threads_batch = 4;
    auto start = Clock::now();
    std::unique_ptr<llama_context, decltype(&llama_free)> ctx(llama_init_from_model(model, params), llama_free);
    check_stop(stop);
    if (!ctx) throw std::runtime_error("Could not initialize the workload context.");
    const bool constrained = !grammar_text.empty();
    std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
        constrained ? llama_sampler_init_grammar(vocab, grammar_text.c_str(), "root") : llama_sampler_init_greedy(),
        llama_sampler_free);
    if (!sampler) throw std::runtime_error(constrained ? "Invalid GGUF output grammar." :
        "Could not initialize the workload sampler.");
    result.context_ms = elapsed_ms(start);

    start = Clock::now();
    // Keep one sequence. llama_decode assigns positions from the existing KV state.
    const int batch_size = static_cast<int>(llama_n_batch(ctx.get()));
    for (int offset = 0; offset < count; offset += batch_size) {
        check_stop(stop);
        const int size = std::min(count - offset, batch_size);
        if (llama_decode(ctx.get(), llama_batch_get_one(tokens.data() + offset, size)) != 0) {
            throw std::runtime_error("Workload prompt evaluation failed.");
        }
    }
    llama_synchronize(ctx.get());
    result.prompt_ms = elapsed_ms(start);

    std::vector<char> piece(256);
    std::vector<llama_token_data> candidates;
    const int vocab_size = llama_vocab_n_tokens(vocab);
    start = Clock::now();
    while (result.output_tokens < max_tokens) {
        check_stop(stop);
        auto token = constrained ? sample_constrained(sampler.get(), ctx.get(), vocab_size, candidates) :
            llama_sampler_sample(sampler.get(), ctx.get(), -1);
        if (llama_vocab_is_eog(vocab, token)) {
            result.ended = true;
            break;
        }
        auto len = llama_token_to_piece(vocab, token, piece.data(), piece.size(), 0, true);
        if (len < 0) {
            piece.resize(-len);
            len = llama_token_to_piece(vocab, token, piece.data(), piece.size(), 0, true);
        }
        if (len < 0) throw std::runtime_error("Could not decode a workload token to text.");
        result.output.append(piece.data(), len);
        ++result.output_tokens;
        result.last_token_ms = elapsed_ms(workload_start);
        if (result.output_tokens == 1) result.first_token_ms = result.last_token_ms;
        if (result.output_tokens < max_tokens &&
                llama_decode(ctx.get(), llama_batch_get_one(&token, 1)) != 0) {
            throw std::runtime_error("Workload token generation failed.");
        }
    }
    llama_synchronize(ctx.get());
    check_stop(stop);
    if (constrained && !result.ended) {
        throw std::runtime_error("GGUF reached the token limit before finishing the structured output.");
    }
    result.decode_ms = elapsed_ms(start);
    result.elapsed_ms = elapsed_ms(workload_start);
    return result;
}

struct Workload {
    std::string prompt;
    std::string grammar;
};

std::string workload_results(llama_model * model, const std::vector<Workload> & workloads,
        int max_tokens, int context_tokens, const std::string & device, const Offload & stats, long load_ms) {
    std::ostringstream out;
    out << "{\"device\":" << json_string(device)
        << ",\"layers\":" << json_string(std::to_string(stats.loaded.load()) + "/" + std::to_string(stats.total.load()))
        << ",\"loadMs\":" << load_ms << ",\"contextTokens\":" << context_tokens << ",\"results\":[";
    for (size_t index = 0; index < workloads.size(); ++index) {
        if (index > 0) out << ',';
        try {
            const auto & workload = workloads[index];
            const auto result = run_workload(model, workload.prompt, workload.grammar, max_tokens, context_tokens);
            out << "{\"output\":" << json_string(result.output)
                << ",\"contextMs\":" << result.context_ms
                << ",\"elapsedMs\":" << result.elapsed_ms
                << ",\"firstTokenMs\":" << (result.first_token_ms < 0 ? "null" : std::to_string(result.first_token_ms))
                << ",\"lastTokenMs\":" << (result.last_token_ms < 0 ? "null" : std::to_string(result.last_token_ms))
                << ",\"promptMs\":" << result.prompt_ms
                << ",\"decodeMs\":" << result.decode_ms
                << ",\"inputTokens\":" << result.input_tokens
                << ",\"outputTokens\":" << result.output_tokens
                << ",\"endReason\":" << (result.ended ? "\"eog\"" : "\"maxTokens\"") << '}';
        } catch (const std::runtime_error & error) {
            throw std::runtime_error("Workload " + std::to_string(index + 1) + ": " + error.what());
        }
    }
    out << "]}";
    return out.str();
}

std::vector<std::string> read_strings(JNIEnv * env, jobjectArray array, bool allow_empty) {
    if (!array) throw std::runtime_error("Missing workload argument array.");
    const jsize count = env->GetArrayLength(array);
    if (count < 1 || count > 32) throw std::runtime_error("Use between 1 and 32 workload arguments.");
    jclass string_cls = env->FindClass("java/lang/String");
    if (!string_cls) throw std::runtime_error("Could not locate the Java String class.");
    jmethodID get_bytes = env->GetMethodID(string_cls, "getBytes", "(Ljava/lang/String;)[B");
    if (!get_bytes) throw std::runtime_error("Could not locate the Java UTF-8 encoder.");
    jstring utf8 = env->NewStringUTF("UTF-8");
    if (!utf8) throw std::runtime_error("Could not name the UTF-8 encoding.");
    std::vector<std::string> result;
    result.reserve(count);
    for (jsize i = 0; i < count; ++i) {
        jobject value = env->GetObjectArrayElement(array, i);
        if (!value) throw std::runtime_error("Missing workload argument.");
        auto bytes = static_cast<jbyteArray>(env->CallObjectMethod(value, get_bytes, utf8));
        env->DeleteLocalRef(value);
        if (!bytes) throw std::runtime_error("Could not encode a workload argument.");
        const jsize size = env->GetArrayLength(bytes);
        if ((!allow_empty && size == 0) || size > 65536) {
            throw std::runtime_error("Invalid workload argument size.");
        }
        std::string text(size, '\0');
        env->GetByteArrayRegion(bytes, 0, size, reinterpret_cast<jbyte *>(text.data()));
        env->DeleteLocalRef(bytes);
        if (env->ExceptionCheck()) throw std::runtime_error("Could not read a workload argument.");
        if (text.find('\0') != std::string::npos) throw std::runtime_error("Unexpected NUL in workload argument.");
        result.push_back(std::move(text));
    }
    return result;
}

jstring java_utf8(JNIEnv * env, const std::string & utf8) {
    if (env->ExceptionCheck()) return nullptr;
    jclass string_cls = env->FindClass("java/lang/String");
    if (!string_cls) return nullptr;
    jmethodID constructor = env->GetMethodID(string_cls, "<init>", "([BLjava/lang/String;)V");
    if (!constructor) return nullptr;
    jstring encoding = env->NewStringUTF("UTF-8");
    if (!encoding) return nullptr;
    jbyteArray bytes = env->NewByteArray(utf8.size());
    if (!bytes) return nullptr;
    env->SetByteArrayRegion(bytes, 0, utf8.size(), reinterpret_cast<const jbyte *>(utf8.data()));
    if (env->ExceptionCheck()) return nullptr;
    return static_cast<jstring>(env->NewObject(string_cls, constructor, bytes, encoding));
}

std::unique_lock<std::mutex> claim_runtime() {
    std::unique_lock<std::mutex> lock(run_mutex, std::try_to_lock);
    if (!lock.owns_lock()) throw std::runtime_error("Another GGUF operation is already running.");
    return lock;
}

struct LoadedModel {
    // Keep the lock and log handler alive until after the model and file are released.
    std::unique_lock<std::mutex> lock = claim_runtime();
    LogScope log;
    ggml_backend_dev_t devices[2] = {nullptr, nullptr};
    std::string device_name = "CPU";
    const bool gpu;
    std::unique_ptr<FILE, decltype(&fclose)> stream{nullptr, fclose};
    std::unique_ptr<llama_model, decltype(&llama_model_free)> model{nullptr, llama_model_free};
    long load_ms = 0;

    LoadedModel(int fd, bool gpu, const StopSignal * stop = nullptr) : gpu(gpu) {
        check_stop(stop);
        std::call_once(init_flag, [] { llama_backend_init(); });
        if (gpu) {
            for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
                auto dev = ggml_backend_dev_get(i);
                auto type = ggml_backend_dev_type(dev);
                if (type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU) {
                    devices[0] = dev;
                    device_name = ggml_backend_dev_description(dev);
                    break;
                }
            }
            if (!devices[0]) throw std::runtime_error("No GPU device is available to llama.cpp.");
        }
        llama_model_params params = llama_model_default_params();
        params.n_gpu_layers = gpu ? 99 : 0;
        params.devices = devices;  // Empty device list explicitly selects the CPU.
        if (stop) {
            params.progress_callback = [](float, void * user_data) {
                return !static_cast<const StopSignal *>(user_data)->requested();
            };
            params.progress_callback_user_data = const_cast<StopSignal *>(stop);
        }
        // Keep the provider's access grant. Reopening /proc/self/fd can require additional permissions.
        const int copy = dup(fd);
        if (copy < 0) throw std::runtime_error("Cannot duplicate the document handle.");
        stream.reset(fdopen(copy, "rb"));
        if (!stream) {
            close(copy);
            throw std::runtime_error("Cannot open the document stream.");
        }
        if (fseeko(stream.get(), 0, SEEK_SET) != 0)
            throw std::runtime_error("Document cannot seek. Choose a local file in Downloads.");
        char magic[4];
        if (fread(magic, 1, sizeof(magic), stream.get()) != sizeof(magic))
            throw std::runtime_error("Cannot read the GGUF header. Check the download.");
        if (std::memcmp(magic, "GGUF", sizeof(magic)) != 0)
            throw std::runtime_error("Missing GGUF signature. Choose a GGUF model.");
        if (fseeko(stream.get(), 0, SEEK_SET) != 0)
            throw std::runtime_error("Cannot rewind the GGUF document.");
        const auto start = Clock::now();
        model.reset(llama_model_load_from_file_ptr(stream.get(), params));
        load_ms = elapsed_ms(start);
        check_stop(stop);
        if (!model) {
            std::lock_guard<std::mutex> guard(log.stats.error_mutex);
            throw std::runtime_error(std::string("GGUF loader: ") +
                (log.stats.error[0] ? log.stats.error : "Model initialization failed."));
        }
    }
};

std::string run_probe(int fd, bool gpu, const std::vector<Workload> * workloads = nullptr,
        int max_tokens = 0, int context_tokens = 4096) {
    LoadedModel loaded(fd, gpu);
    auto & model = loaded.model;
    if (workloads) return workload_results(model.get(), *workloads, max_tokens, context_tokens,
        loaded.device_name, loaded.log.stats, loaded.load_ms);
    const llama_vocab * vocab = llama_model_get_vocab(model.get());
    const std::string prompt = "Synthetic benchmark. The garden needs two chairs. Reply with OK.";
    int n = -llama_tokenize(vocab, prompt.c_str(), prompt.size(), nullptr, 0, true, true);
    if (n <= 0 || n > 128) return "ERROR: Could not tokenize the synthetic prompt.";
    std::vector<llama_token> tokens(n);
    if (llama_tokenize(vocab, prompt.c_str(), prompt.size(), tokens.data(), n, true, true) < 0)
        return "ERROR: Could not tokenize the synthetic prompt.";
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = 512;
    cp.op_offload = gpu;
    cp.n_batch = 128;
    cp.n_ubatch = 128;
    cp.n_threads = 4;
    cp.n_threads_batch = 4;
    std::unique_ptr<llama_context, decltype(&llama_free)> ctx(llama_init_from_model(model.get(), cp), llama_free);
    if (!ctx) return "ERROR: Could not initialize the inference context.";
    std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(llama_sampler_init_greedy(), llama_sampler_free);
    if (!sampler) return "ERROR: Could not initialize the sampler.";
    auto start = Clock::now();
    if (llama_decode(ctx.get(), llama_batch_get_one(tokens.data(), n)) != 0)
        return "ERROR: Prompt evaluation failed.";
    long prompt_ms = elapsed_ms(start);
    start = Clock::now();
    int generated = 0;
    for (; generated < 16; ++generated) {
        llama_token token = llama_sampler_sample(sampler.get(), ctx.get(), -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        if (llama_decode(ctx.get(), llama_batch_get_one(&token, 1)) != 0)
            return "ERROR: Token generation failed.";
    }
    long decode_ms = elapsed_ms(start);
    std::ostringstream out;
    out << "Requested backend: " << (gpu ? "GPU" : "CPU")
        << "\nDevice: " << ascii(loaded.device_name)
        << "\nGPU layers: " << loaded.log.stats.loaded.load() << "/" << loaded.log.stats.total.load()
        << "\nContext: 512 tokens; threads: 4"
        << "\nModel load: " << loaded.load_ms << " ms"
        << "\nPrompt: " << n << " tokens in " << prompt_ms << " ms"
        << "\nGenerated: " << generated << " tokens in " << decode_ms << " ms";
    return out.str();
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_hinz_ideamap_probe_GgufProbeActivity_runProbe(JNIEnv * env, jobject, jint fd, jboolean gpu) {
    try {
        auto report = ascii(run_probe(fd, gpu));
        return env->NewStringUTF(report.c_str());
    } catch (const std::exception & error) {
        const auto report = ascii(std::string("ERROR: ") + error.what());
        return env->NewStringUTF(report.c_str());
    } catch (...) {
        return env->NewStringUTF("ERROR: Native inference failed.");
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_hinz_ideamap_probe_GgufRuntime_runWorkloads(JNIEnv * env, jobject, jint fd,
        jobjectArray prompts, jint max_tokens, jint context_tokens, jobjectArray grammars) {
    try {
        if (max_tokens < 1 || max_tokens > 2048) {
            throw std::runtime_error("Choose an output allowance from 1 to 2048 tokens.");
        }
        if (context_tokens != 2048 && context_tokens != 4096) {
            throw std::runtime_error("Choose a 2048- or 4096-token context.");
        }
        if (max_tokens >= context_tokens) {
            throw std::runtime_error("The output allowance must leave room for the prompt.");
        }
        auto inputs = read_strings(env, prompts, false);
        auto constraints = read_strings(env, grammars, true);
        if (inputs.size() != constraints.size()) {
            throw std::runtime_error("Provide one grammar entry per workload.");
        }
        std::vector<Workload> workloads;
        workloads.reserve(inputs.size());
        for (size_t i = 0; i < inputs.size(); ++i) {
            workloads.push_back({std::move(inputs[i]), std::move(constraints[i])});
        }
        const auto report = run_probe(fd, true, &workloads, max_tokens, context_tokens);
        return java_utf8(env, report.rfind("ERROR: ", 0) == 0
            ? "{\"error\":" + json_string(report.substr(7)) + "}" : report);
    } catch (const std::exception & error) {
        return java_utf8(env, "{\"error\":" + json_string(error.what()) + "}");
    } catch (...) {
        return java_utf8(env, "{\"error\":\"Native inference failed.\"}");
    }
}

namespace {
void throw_state(JNIEnv * env, const char * message) {
    if (env->ExceptionCheck()) return;
    if (jclass type = env->FindClass("java/lang/IllegalStateException")) env->ThrowNew(type, message);
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_hinz_ideamap_probe_GgufRuntime_openSession(JNIEnv * env, jobject, jint fd, jboolean gpu, jobject cancelled) {
    try {
        StopSignal stop(env, cancelled);
        return reinterpret_cast<jlong>(new LoadedModel(fd, gpu, &stop));
    } catch (...) {
        throw_state(env, "Could not load the GGUF model.");
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_hinz_ideamap_probe_GgufRuntime_generateSection(JNIEnv * env, jobject, jlong handle,
        jobjectArray prompt, jobjectArray grammar, jobject cancelled) {
    try {
        StopSignal stop(env, cancelled);
        if (!handle) throw std::runtime_error("GGUF model is closed.");
        auto inputs = read_strings(env, prompt, false);
        auto constraints = read_strings(env, grammar, true);
        auto * loaded = reinterpret_cast<LoadedModel *>(handle);
        const auto result = run_workload(loaded->model.get(), inputs.front(), constraints.front(), 512, 2048, &stop, loaded->gpu);
        if (!result.ended) throw std::runtime_error("The GGUF section did not finish.");
        return java_utf8(env, result.output);
    } catch (...) {
        // Native errors may contain model output. Keep the app-facing message independent of the text.
        throw_state(env, "Could not finish generating this GGUF section.");
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_hinz_ideamap_probe_GgufRuntime_closeSession(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<LoadedModel *>(handle);
}
