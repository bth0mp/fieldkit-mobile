#include <jni.h>
#include <cstdlib>
#include <memory>
#include <vector>
#include "stable-diffusion.h"

namespace {
struct Utf {
    JNIEnv *env;
    jstring value;
    const char *str;
    Utf(JNIEnv *e, jstring s): env(e), value(s), str(e->GetStringUTFChars(s, nullptr)) {}
    ~Utf() { if (str) env->ReleaseStringUTFChars(value, str); }
};
void dispose(sd_image_t *im) {
    std::free(im->data);
    std::free(im);
}
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_bth0mp_fieldkit_mobile_Picture_draw(JNIEnv *env, jobject, jstring path, jstring text, jint seed) {
    try {
        Utf file(env, path);
        if (!file.str) return nullptr;
        Utf prompt(env, text);
        if (!prompt.str) return nullptr;
        sd_set_log_callback([](sd_log_level_t, const char*, void*) {}, nullptr);
        sd_ctx_params_t config;
        sd_ctx_params_init(&config);
        config.model_path = file.str;
        config.n_threads = 4;
        config.vae_decode_only = true;
        config.free_params_immediately = true;
        std::unique_ptr<sd_ctx_t, decltype(&free_sd_ctx)> engine(new_sd_ctx(&config), free_sd_ctx);
        if (!engine) return nullptr;
        sd_img_gen_params_t p;
        sd_img_gen_params_init(&p);
        p.prompt = prompt.str;
        p.negative_prompt = "";
        constexpr int side = 384;
        p.width = p.height = side;
        p.batch_count = 1;
        p.seed = seed;
        p.sample_params.sample_method = LCM;
        p.sample_params.scheduler = DISCRETE;
        p.sample_params.sample_steps = 4;
        p.sample_params.guidance.txt_cfg = 1.0f;
        std::unique_ptr<sd_image_t, decltype(&dispose)> image(generate_image(engine.get(), &p), dispose);
        if (!image || !image->data || image->channel != 3 || image->width != side || image->height != side) return nullptr;
        std::vector<jint> pixels(side * side);
        const auto *rgb = image->data;
        for (auto &argb : pixels) {
            argb = 0xff000000u | (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
            rgb += 3;
        }
        auto out = env->NewIntArray(pixels.size());
        if (out) env->SetIntArrayRegion(out, 0, pixels.size(), pixels.data());
        return out;
    } catch (...) { return nullptr; }
}
