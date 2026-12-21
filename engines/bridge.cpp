#include <jni.h>
#include <llama.h>
#include <whisper.h>
#include <mtmd.h>
#include <mtmd-helper.h>
#include <algorithm>
#include <atomic>
#include <cmath>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>
#ifdef _WIN32
#define NOMINMAX
#include <windows.h>
#include <psapi.h>
#else
#include <cstdio>
#include <unistd.h>
#endif

namespace {
void ensure(bool ok) {
    if (!ok) throw std::runtime_error("local engine failed");
}
void fail(JNIEnv *env) {
    if (env->ExceptionCheck()) return;
    auto cls = env->FindClass("java/lang/IllegalStateException");
    if (cls) env->ThrowNew(cls, "Local inference failed");
}
struct Path {
    JNIEnv *env;
    jstring file;
    const char *value;
    Path(JNIEnv *e, jstring f) : env(e), file(f), value(e->GetStringUTFChars(f, nullptr)) { ensure(value); }
    ~Path() { env->ReleaseStringUTFChars(file, value); }
};
jbyteArray bytes(JNIEnv *env, const char *data, int n) {
    auto result = env->NewByteArray(n);
    ensure(result);
    if (n) env->SetByteArrayRegion(result, 0, n, reinterpret_cast<const jbyte *>(data));
    ensure(!env->ExceptionCheck());
    return result;
}
void silent(ggml_log_level, const char *, void *) {}
void setup() {
    static const bool ready = [] {
        llama_log_set(silent, nullptr);
        mtmd_helper_log_set(silent, nullptr);
        whisper_log_set(silent, nullptr);
        llama_backend_init();
        return true;
    }();
    (void)ready;
}
auto emitter(JNIEnv *env, jobject sink) {
    auto cls = env->GetObjectClass(sink);
    ensure(cls);
    auto emit = env->GetMethodID(cls, "emit", "([B)Z");
    ensure(emit);
    return [env, sink, emit](const char *data, int count) {
        auto piece = bytes(env, data, count);
        auto more = env->CallBooleanMethod(sink, emit, piece);
        env->DeleteLocalRef(piece);
        return !env->ExceptionCheck() && more;
    };
}
// `seen`, when given, receives every generated token that entered the context.
template<class Ctx, class Chain, class Send>
int generate(Ctx &ctx, Chain &chain, const llama_vocab *vocab, int limit, Send send,
             std::vector<llama_token> *seen = nullptr) {
    char piece[4096];
    for (int i = 0; i < limit; ++i) {
        auto token = llama_sampler_sample(chain.get(), ctx.get(), -1);
        if (llama_vocab_is_eog(vocab, token)) return 0;
        const int length = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        ensure(length >= 0);
        if (!send(piece, length)) return 2;
        ensure(llama_decode(ctx.get(), llama_batch_get_one(&token, 1)) == 0);
        if (seen) seen->push_back(token);
    }
    // The limit is reached. A reply that would have ended here by itself is complete, not cut off. The
    // callers leave room for `limit` tokens after the prompt, so the last one fits in the context.
    return llama_vocab_is_eog(vocab, llama_sampler_sample(chain.get(), ctx.get(), -1)) ? 0 : 1;
}

constexpr int window = 4096, chunk = 128;
using Model = std::unique_ptr<llama_model, decltype(&llama_model_free)>;
using Context = std::unique_ptr<llama_context, decltype(&llama_free)>;
using Sampler = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>;

// Borrow only weights, on this thread, inside one synchronous diagnostic callback.
// No Java pointer, prompt, sampler or KV cache can survive the callback.
struct Weights {
    std::string path;
    Model model{nullptr, llama_model_free};
    int uses = 0;
};
thread_local Weights *trial = nullptr;
std::atomic<int> prefilled{0};

// The model and context of the last chat reply, kept so that the next reply decodes only what is new.
// `seen` lists, in order, the tokens whose effect is in the context. One reply at a time owns all of this
// (`busy`); the lock covers only the two flags and letting go.
struct Kept {
    std::mutex state;
    bool busy = false, drop = false;
    std::atomic<bool> loaded{false};
    std::string path;
    jlong stamp = 0;
    Model model{nullptr, llama_model_free};
    Context ctx{nullptr, llama_free};
    std::vector<llama_token> seen;
    void clear() {
        ctx.reset();
        model.reset();
        seen.clear();
        path.clear();
        loaded = false;
    }
};
// Never destroyed, so there is no order of teardown to get wrong when the process ends.
Kept &kept() {
    static auto *only = new Kept;
    return *only;
}

// One reply's turn with what is kept. Everything is let go unless the reply left it in a known state,
// and when a release arrived meanwhile.
struct Hold {
    Kept &k;
    bool mine;
    bool sound = false;
    // Not `mine` when the reply does not want it, or while another reply has it.
    Hold(Kept &all, bool want) : k(all) {
        std::lock_guard<std::mutex> lock(k.state);
        mine = want && !k.busy;
        if (mine) k.busy = true;
    }
    ~Hold() {
        if (!mine) return;
        std::lock_guard<std::mutex> lock(k.state);
        k.busy = false;
        if (!sound || k.drop) k.clear();
        k.drop = false;
    }
};

// The prompt as tokens. False, with IllegalArgumentException pending, when prompt and reply cannot both fit.
bool fits(JNIEnv *env, const llama_vocab *vocab, const std::vector<char> &prompt, int limit,
          std::vector<llama_token> &tokens) {
    ensure(vocab);
    tokens.resize(window);
    const int count = llama_tokenize(vocab, prompt.data(), static_cast<int>(prompt.size()), tokens.data(), window, false, true);
    if (count < 0 || count + limit > window) {
        auto error = env->FindClass("java/lang/IllegalArgumentException");
        if (error) env->ThrowNew(error, "Shorten the prompt or reduce chat memory");
        return false;
    }
    ensure(count > 0);
    tokens.resize(count);
    return true;
}

// The same answer from the file's word list alone, before any weights are loaded.
bool fitsFile(JNIEnv *env, const char *path, const std::vector<char> &prompt, int limit,
              std::vector<llama_token> &tokens) {
    auto mp = llama_model_default_params();
    mp.vocab_only = true;
    mp.n_gpu_layers = 0;
    Model words(llama_model_load_from_file(path, mp), llama_model_free);
    ensure(words != nullptr);
    return fits(env, llama_model_get_vocab(words.get()), prompt, limit, tokens);
}

// False when the sink stopped the load.
template<class Send>
bool load(JNIEnv *env, const char *path, Send &send, Model &model) {
    auto mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    // A rejected progress update is final. Never ask the sink again to
    // distinguish a stopped load from a genuine file failure.
    struct LoadProgress { Send &emit; bool stopped; } progress{send, false};
    mp.progress_callback_user_data = &progress;
    mp.progress_callback = [](float, void *data) {
        auto &p = *static_cast<LoadProgress *>(data);
        if (!p.stopped) p.stopped = !p.emit("", 0);
        return !p.stopped;
    };
    model.reset(llama_model_load_from_file(path, mp));
    if (progress.stopped || env->ExceptionCheck()) {
        model.reset();
        return false;
    }
    ensure(model != nullptr);
    return true;
}

Context freshContext(llama_model *model) {
    auto cp = llama_context_default_params();
    cp.n_ctx = window;
    cp.n_batch = cp.n_ubatch = chunk;
    cp.n_threads = cp.n_threads_batch = 3;
    Context ctx(llama_init_from_model(model, cp), llama_free);
    ensure(ctx != nullptr);
    return ctx;
}

Sampler samplerChain(const llama_vocab *vocab, float heat, float penalty) {
    Sampler chain(llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
    ensure(chain != nullptr);
    // Only generated tokens enter this window, never prompt or history.
    if (penalty > 1.f)
        llama_sampler_chain_add(chain.get(), llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, penalty, 0.f, 0.f));
    if (heat > 0) {
        llama_sampler_chain_add(chain.get(), llama_sampler_init_top_k(20));
        llama_sampler_chain_add(chain.get(), llama_sampler_init_top_p(0.9f, 1));
        llama_sampler_chain_add(chain.get(), llama_sampler_init_temp(heat));
        llama_sampler_chain_add(chain.get(), llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    } else llama_sampler_chain_add(chain.get(), llama_sampler_init_greedy());
    return chain;
}

// One reply. With `keep` it uses what the last reply left loaded and leaves its own model and context
// behind. Otherwise it owns its context, and its weights too unless the speed test lends them (`lend`).
template<class Send>
int reply(JNIEnv *env, const char *path, jlong stamp, const std::vector<char> &prompt, int limit, float heat,
          float penalty, bool lend, bool keep, Send &send) {
    Weights cold;
    Context own{nullptr, llama_free};
    // While another reply uses what is kept, this one loads its own copy and keeps nothing.
    Hold hold(kept(), keep);
    const bool held = hold.mine;
    // What is kept is in a known state at every return below. An exception leaves `sound` false.
    const auto stopped = [&hold] {
        hold.sound = true;
        return 2;
    };
    ensure(!lend || (trial && ++trial->uses <= 3));
    auto &k = hold.k;
    if (held && k.model && (k.path != path || k.stamp != stamp)) k.clear();
    auto &model = held ? k.model : lend ? trial->model : cold.model;
    auto &ctx = held ? k.ctx : own;
    auto seen = held ? &k.seen : nullptr;
    std::vector<llama_token> tokens;
    if (model) {
        if (lend) ensure(trial->path == path);
        if (!fits(env, llama_model_get_vocab(model.get()), prompt, limit, tokens)) return stopped();
    } else {
        // A prompt that may not fit, by the three-bytes-per-token estimate the app shows, asks the file's
        // word list first, so it is refused before the weights are read. Reading the word list twice cost
        // about a third of the wait for a short reply, so other prompts skip that and are measured after
        // the load. The speed test always times one plain load.
        const bool doubtful = (prompt.size() + 2) / 3 + static_cast<size_t>(limit) > static_cast<size_t>(window);
        if (!lend && doubtful && !fitsFile(env, path, prompt, limit, tokens)) return stopped();
        if (!load(env, path, send, model)) return stopped();
        if (lend) trial->path = path;
        if (held) {
            k.path = path;
            k.stamp = stamp;
            k.loaded = true;
        }
        if (tokens.empty() && !fits(env, llama_model_get_vocab(model.get()), prompt, limit, tokens)) return stopped();
    }
    auto vocab = llama_model_get_vocab(model.get());
    ensure(vocab);
    const int count = static_cast<int>(tokens.size());
    if (!ctx) {
        ctx = freshContext(model.get());
        if (seen) seen->clear();
    }
    int common = 0;
    if (seen) {
        const int known = static_cast<int>(seen->size());
        while (common < count && common < known && (*seen)[common] == tokens[common]) ++common;
        // Sampling needs the output of the last prompt token, so that one is always decoded.
        if (common == count) --common;
        if (common < known) {
            auto memory = llama_get_memory(ctx.get());
            if (!llama_memory_seq_rm(memory, 0, common, -1)) {
                llama_memory_clear(memory, true);
                common = 0;
            }
            seen->resize(common);
        }
    }
    prefilled = count - common;
    auto chain = samplerChain(vocab, heat, penalty);
    for (int i = common; i < count; i += chunk) {
        if (!send("", 0)) return stopped(); // cancellation checkpoint during prefill
        const int n = std::min(chunk, count - i);
        ensure(llama_decode(ctx.get(), llama_batch_get_one(tokens.data() + i, n)) == 0);
        if (seen) seen->insert(seen->end(), tokens.begin() + i, tokens.begin() + i + n);
    }
    const int result = generate(ctx, chain, vocab, limit, send, seen);
    hold.sound = true;
    return result;
}

int run(JNIEnv *env, jstring file, jlong stamp, jbyteArray input, jint limit, jfloat heat, jfloat penalty,
        bool lend, bool keep, jobject sink) {
    try {
        ensure(file && input && sink && limit > 0 && limit <= 1024 && std::isfinite(heat));
        const int n = env->GetArrayLength(input);
        ensure(n > 0 && n <= 32768);
        std::vector<char> prompt(n);
        env->GetByteArrayRegion(input, 0, n, reinterpret_cast<jbyte *>(prompt.data()));
        ensure(!env->ExceptionCheck());
        auto send = emitter(env, sink);
        setup();
        Path path(env, file);
        ensure(penalty >= 1.f && penalty <= 1.12f);
        return reply(env, path.value, stamp, prompt, limit, heat, penalty, lend, keep, send);
    } catch (...) { fail(env); return 2; }
}
}

extern "C" JNIEXPORT void JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_trial(JNIEnv *env, jclass, jobject body) {
    try {
        ensure(body && !trial);
        auto cls = env->GetObjectClass(body);
        ensure(cls);
        auto run = env->GetMethodID(cls, "run", "()V");
        ensure(run);
        Weights weights;
        trial = &weights;
        env->CallVoidMethod(body, run);
        trial = nullptr; // also on pending Java exception
    } catch (...) { fail(env); }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_retained(JNIEnv *, jclass) {
    return trial && trial->model;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_residentBytes(JNIEnv *, jclass) {
#ifdef _WIN32
    PROCESS_MEMORY_COUNTERS counters{};
    return GetProcessMemoryInfo(GetCurrentProcess(), &counters, sizeof(counters)) ? counters.WorkingSetSize : 0;
#else
    FILE *stat = fopen("/proc/self/statm", "r");
    if (!stat) return 0;
    long pages = 0;
    int fields = fscanf(stat, "%*s %ld", &pages);
    fclose(stat);
    return fields == 1 ? static_cast<jlong>(pages) * sysconf(_SC_PAGESIZE) : 0;
#endif
}

// 0 = end token, 1 = length, 2 = sink cancelled.
extern "C" JNIEXPORT jint JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_generate(JNIEnv *env, jclass, jstring file, jbyteArray input,
                                              jint limit, jfloat heat, jfloat penalty, jboolean lend, jobject sink) {
    return run(env, file, 0, input, limit, heat, penalty, lend, false, sink);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_converse(JNIEnv *env, jclass, jstring file, jlong stamp, jbyteArray input,
                                              jint limit, jfloat heat, jfloat penalty, jobject sink) {
    return run(env, file, stamp, input, limit, heat, penalty, false, true, sink);
}

extern "C" JNIEXPORT void JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_release(JNIEnv *, jclass) {
    auto &k = kept();
    std::lock_guard<std::mutex> lock(k.state);
    // The reply that is using it lets go when it ends.
    if (k.busy) k.drop = true;
    else k.clear();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_kept(JNIEnv *, jclass) { return kept().loaded.load(); }

extern "C" JNIEXPORT jint JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_decoded(JNIEnv *, jclass) { return prefilled.load(); }

namespace {
// Whisper may poll on a worker. Only the JavaVM, global reference and method ID
// cross threads; the calling thread owns the reference through context teardown.
struct SpeechAbort {
    JavaVM *vm = nullptr;
    jobject supplier = nullptr;
    jmethodID poll = nullptr;
    std::atomic<bool> stopped{false};

    static bool check(void *data) {
        auto &state = *static_cast<SpeechAbort *>(data);
        if (state.stopped.load()) return true;
        JNIEnv *local = nullptr;
        const auto status = state.vm->GetEnv(reinterpret_cast<void **>(&local), JNI_VERSION_1_6);
        if (status == JNI_EDETACHED) {
#if defined(__ANDROID__)
            const auto attached = state.vm->AttachCurrentThread(&local, nullptr);
#else
            const auto attached = state.vm->AttachCurrentThread(reinterpret_cast<void **>(&local), nullptr);
#endif
            if (attached != JNI_OK) return state.stopped = true;
        } else if (status != JNI_OK) return state.stopped = true;
        const auto stop = local->CallBooleanMethod(state.supplier, state.poll);
        if (local->ExceptionCheck()) {
            local->ExceptionClear();
            state.stopped = true;
        } else if (stop) state.stopped = true;
        if (status == JNI_EDETACHED) state.vm->DetachCurrentThread();
        return state.stopped.load();
    }
};
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_decodeSpeech(JNIEnv *env, jclass, jstring file, jshortArray audio,
                                                  jstring language, jobject cancelled) {
    try {
        ensure(file && audio && language && cancelled);
        SpeechAbort abort;
        ensure(env->GetJavaVM(&abort.vm) == JNI_OK);
        auto cls = env->GetObjectClass(cancelled);
        ensure(cls);
        abort.poll = env->GetMethodID(cls, "getAsBoolean", "()Z");
        ensure(abort.poll);
        auto release = [env](jobject ref) { env->DeleteGlobalRef(ref); };
        std::unique_ptr<_jobject, decltype(release)> ref(env->NewGlobalRef(cancelled), release);
        abort.supplier = ref.get();
        ensure(abort.supplier);
        const int n = env->GetArrayLength(audio);
        ensure(n >= 8000 && n <= 16000 * 30);
        std::vector<jshort> pcm(n);
        env->GetShortArrayRegion(audio, 0, n, pcm.data());
        ensure(!env->ExceptionCheck());
        std::vector<float> samples(n);
        for (int i = 0; i < n; ++i) samples[i] = pcm[i] / 32768.f;
        setup();
        Path path(env, file), spoken(env, language);
        auto cp = whisper_context_default_params();
        cp.use_gpu = false;
        std::unique_ptr<whisper_context, decltype(&whisper_free)> ctx(
            whisper_init_from_file_with_params(path.value, cp), whisper_free);
        ensure(ctx != nullptr);
        auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        params.n_threads = 3;
        params.print_progress = params.print_realtime = params.print_timestamps = false;
        // Detecting the language runs the encoder a second time. A language the model knows skips that;
        // anything else, including "auto", is detected.
        params.language = whisper_lang_id(spoken.value) >= 0 ? spoken.value : "auto";
        params.translate = false;
        params.no_context = true;
        params.no_timestamps = true;
        params.suppress_blank = true;
        params.abort_callback = SpeechAbort::check;
        params.abort_callback_user_data = &abort;
        const int result = whisper_full(ctx.get(), params, samples.data(), n);
        if (abort.stopped.load()) return bytes(env, "", 0);
        ensure(result == 0);
        std::string text;
        for (int i = 0; i < whisper_full_n_segments(ctx.get()); ++i) {
            auto segment = whisper_full_get_segment_text(ctx.get(), i);
            ensure(segment);
            if (whisper_full_get_segment_no_speech_prob(ctx.get(), i) < 0.7f) text += segment;
            ensure(text.size() <= 16384);
        }
        return bytes(env, text.data(), static_cast<int>(text.size()));
    } catch (...) { fail(env); return nullptr; }
}

// 0 = end token, 1 = length, 2 = sink cancelled, as for generate.
extern "C" JNIEXPORT jint JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_describe(JNIEnv *env, jclass, jstring file, jstring projector,
        jbyteArray rgb, jint width, jint height, jbyteArray question, jobject sink) {
    try {
        ensure(file && projector && rgb && question && sink);
        ensure(width > 0 && height > 0 && width <= 512 && height <= 512);
        const int len = width * height * 3, n = env->GetArrayLength(question);
        ensure(env->GetArrayLength(rgb) == len && n > 0 && n <= 1600);
        std::vector<unsigned char> pixels(len);
        env->GetByteArrayRegion(rgb, 0, len, reinterpret_cast<jbyte *>(pixels.data()));
        ensure(!env->ExceptionCheck());
        std::string q(n, ' ');
        env->GetByteArrayRegion(question, 0, n, reinterpret_cast<jbyte *>(q.data()));
        ensure(!env->ExceptionCheck() && q.find('<') == std::string::npos && q.find('\0') == std::string::npos);
        auto send = emitter(env, sink);
        if (!send("", 0)) return 2;
        setup();
        Path path(env, file), projection(env, projector);
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
            llama_model_load_from_file(path.value, mp), llama_model_free);
        ensure(model != nullptr);
        auto vocab = llama_model_get_vocab(model.get());
        ensure(vocab);
        constexpr int context = 2048, batch = 512, limit = 96;
        auto cp = llama_context_default_params();
        cp.n_ctx = context;
        cp.n_batch = cp.n_ubatch = batch;
        cp.n_threads = cp.n_threads_batch = 3;
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(
            llama_init_from_model(model.get(), cp), llama_free);
        ensure(ctx != nullptr);
        auto vp = mtmd_context_params_default();
        vp.use_gpu = vp.warmup = false;
        vp.n_threads = 3;
        mtmd::context_ptr vision(mtmd_init_from_file(projection.value, model.get(), vp));
        ensure(vision && mtmd_support_vision(vision.get()));
        std::unique_ptr<mtmd_bitmap, decltype(&mtmd_bitmap_free)> bitmap(
            mtmd_bitmap_init(width, height, pixels.data()), mtmd_bitmap_free);
        const mtmd_bitmap *images[] = {bitmap.get()};
        mtmd::input_chunks_ptr chunks(mtmd_input_chunks_init());
        ensure(bitmap && chunks);
        // SmolVLM's chat template, with exactly one media slot.
        std::string prompt = std::string("<|im_start|>User:") + mtmd_default_marker() + q + "<end_of_utterance>\nAssistant:";
        mtmd_input_text text{prompt.c_str(), prompt.size(), false, true};
        ensure(mtmd_tokenize(vision.get(), chunks.get(), &text, images, 1) == 0);
        ensure(mtmd_helper_get_n_tokens(chunks.get()) + limit <= context);
        if (!send("", 0)) return 2;
        llama_pos past = 0;
        ensure(mtmd_helper_eval_chunks(vision.get(), ctx.get(), chunks.get(), 0, 0, batch, true, &past) == 0);
        if (!send("", 0)) return 2;
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(llama_sampler_init_greedy(), llama_sampler_free);
        ensure(sampler != nullptr);
        return generate(ctx, sampler, vocab, limit, send);
    } catch (...) { fail(env); return 2; }
}
