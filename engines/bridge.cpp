#include <jni.h>
#include <llama.h>
#include <whisper.h>
#include <mtmd.h>
#include <mtmd-helper.h>
#include <algorithm>
#include <cmath>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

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
template<class Context, class Sampler, class Send>
void generate(Context &ctx, Sampler &chain, const llama_vocab *vocab, int limit, Send send) {
    char piece[4096];
    for (int i = 0; i < limit; ++i) {
        auto token = llama_sampler_sample(chain.get(), ctx.get(), -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        const int length = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        ensure(length >= 0);
        if (!send(piece, length) || i + 1 == limit) break;
        ensure(llama_decode(ctx.get(), llama_batch_get_one(&token, 1)) == 0);
    }
}
}

extern "C" JNIEXPORT void JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_chat(JNIEnv *env, jclass, jstring file, jbyteArray input,
                                              jint limit, jfloat heat, jobject sink) {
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
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
            llama_model_load_from_file(path.value, mp), llama_model_free);
        ensure(model != nullptr);
        auto vocab = llama_model_get_vocab(model.get());
        ensure(vocab);
        constexpr int context = 4096, chunk = 128;
        std::vector<llama_token> tokens(context);
        int count = llama_tokenize(vocab, prompt.data(), n, tokens.data(), context, false, true);
        if (count < 0 || count + limit > context) {
            auto error = env->FindClass("java/lang/IllegalArgumentException");
            if (error) env->ThrowNew(error, "Shorten the prompt or reduce chat memory");
            return;
        }
        ensure(count > 0);
        auto cp = llama_context_default_params();
        cp.n_ctx = context;
        cp.n_batch = cp.n_ubatch = chunk;
        cp.n_threads = cp.n_threads_batch = 3;
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(
            llama_init_from_model(model.get(), cp), llama_free);
        ensure(ctx != nullptr);
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> chain(
            llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        ensure(chain != nullptr);
        if (heat > 0) {
            llama_sampler_chain_add(chain.get(), llama_sampler_init_top_k(20));
            llama_sampler_chain_add(chain.get(), llama_sampler_init_top_p(0.9f, 1));
            llama_sampler_chain_add(chain.get(), llama_sampler_init_temp(heat));
            llama_sampler_chain_add(chain.get(), llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
        } else llama_sampler_chain_add(chain.get(), llama_sampler_init_greedy());
        for (int i = 0; i < count; i += chunk) {
            if (!send("", 0)) return; // cancellation checkpoint during prefill
            ensure(llama_decode(ctx.get(), llama_batch_get_one(tokens.data() + i, std::min(chunk, count - i))) == 0);
        }
        generate(ctx, chain, vocab, limit, send);
    } catch (...) { fail(env); }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_bth0mp_fieldkit_mobile_NativeCpu_transcribe(JNIEnv *env, jclass, jstring file, jshortArray audio) {
    try {
        ensure(file && audio);
        const int n = env->GetArrayLength(audio);
        ensure(n >= 8000 && n <= 16000 * 30);
        std::vector<jshort> pcm(n);
        env->GetShortArrayRegion(audio, 0, n, pcm.data());
        ensure(!env->ExceptionCheck());
        std::vector<float> samples(n);
        for (int i = 0; i < n; ++i) samples[i] = pcm[i] / 32768.f;
        setup();
        Path path(env, file);
        auto cp = whisper_context_default_params();
        cp.use_gpu = false;
        std::unique_ptr<whisper_context, decltype(&whisper_free)> ctx(
            whisper_init_from_file_with_params(path.value, cp), whisper_free);
        ensure(ctx != nullptr);
        auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        params.n_threads = 3;
        params.print_progress = params.print_realtime = params.print_timestamps = false;
        params.language = "auto";
        params.translate = false;
        params.no_context = true;
        params.no_timestamps = true;
        params.suppress_blank = true;
        ensure(whisper_full(ctx.get(), params, samples.data(), n) == 0);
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

extern "C" JNIEXPORT void JNICALL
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
        if (!send("", 0)) return;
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
        if (!send("", 0)) return;
        llama_pos past = 0;
        ensure(mtmd_helper_eval_chunks(vision.get(), ctx.get(), chunks.get(), 0, 0, batch, true, &past) == 0);
        if (!send("", 0)) return;
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(llama_sampler_init_greedy(), llama_sampler_free);
        ensure(sampler != nullptr);
        generate(ctx, sampler, vocab, limit, send);
    } catch (...) { fail(env); }
}
