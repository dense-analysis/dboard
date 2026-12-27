// SPDX-License-Identifier: GPL-3.0-only
#include "language.hpp"
#include <jni.h>
#include <memory>
#include <stdexcept>

namespace {
using namespace dboard;

std::string text(JNIEnv* env, jstring value) {
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) throw std::bad_alloc();
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

std::vector<std::string> strings(JNIEnv* env, jobjectArray array) {
    std::vector<std::string> result;
    const auto count = array ? env->GetArrayLength(array) : 0;
    result.reserve(count);
    for (jsize i = 0; i < count; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        if (!item) throw std::invalid_argument("Missing word");
        result.push_back(text(env, item));
        env->DeleteLocalRef(item);
    }
    return result;
}

std::string asset(JNIEnv* env, jbyteArray value) {
    std::string data(env->GetArrayLength(value), '\0');
    env->GetByteArrayRegion(value, 0, data.size(), reinterpret_cast<jbyte*>(data.data()));
    return inflateAsset(data);
}

Language& model(jlong handle) {
    return *reinterpret_cast<Language*>(handle);
}

void fail(JNIEnv* env) {
    if (!env->ExceptionCheck()) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Cannot use language data");
    }
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_dboard_language_Lexicon_create(JNIEnv* env, jobject, jbyteArray dictionary, jbyteArray counts) {
    try {
        auto engine = std::make_unique<Language>();
        engine->dictionary.load(asset(env, dictionary));
        engine->loadContext(asset(env, counts));
        return reinterpret_cast<jlong>(engine.release());
    } catch (...) {
        fail(env);
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_org_dboard_language_Lexicon_destroy(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Language*>(handle);
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_dboard_language_Lexicon_trie(JNIEnv*, jobject, jlong handle, jboolean user) {
    auto& language = model(handle);
    return reinterpret_cast<jlong>((user ? language.personal : language.dictionary).api());
}

extern "C" JNIEXPORT void JNICALL
Java_org_dboard_language_Lexicon_update(JNIEnv* env, jobject, jlong handle, jobjectArray words) {
    try {
        model(handle).taps = {};
        auto& dictionary = model(handle).personal;
        dictionary.clear();
        const int count = env->GetArrayLength(words);
        for (int i = 0; i < count; ++i) {
            auto item = static_cast<jstring>(env->GetObjectArrayElement(words, i));
            if (!item) return;
            dictionary.add(text(env, item), 140);
            env->DeleteLocalRef(item);
        }
    } catch (...) {
        fail(env);
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_dboard_language_Lexicon_feedback(JNIEnv* env, jobject, jlong handle, jstring input, jstring choice,
                                          jfloatArray taps) {
    try {
        auto& language = model(handle);
        std::vector<float> offsets(env->GetArrayLength(taps));
        if (offsets.empty()) return false;
        env->GetFloatArrayRegion(taps, 0, offsets.size(), offsets.data());
        return language.taps.accept(language.dictionary, text(env, input), text(env, choice), offsets);
    } catch (...) {
        fail(env);
        return false;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_org_dboard_language_Lexicon_lookup(JNIEnv* env, jobject, jlong handle, jstring input) {
    try {
        const auto& dictionary = model(handle).dictionary;
        const auto word = lower(text(env, input));
        if (dictionary.excluded(word)) return 2;
        return dictionary.match(word) ? 1 : 0;
    } catch (...) {
        fail(env);
        return 0;
    }
}

// Score a confirmed word in its own small beam. Keep the dictionary's
// spelling and frequency so we don't apply a preference bonus twice.
extern "C" JNIEXPORT jlong JNICALL
Java_org_dboard_language_Lexicon_prefer(JNIEnv* env, jobject, jlong handle, jstring input) {
    try {
        auto& language = model(handle);
        language.preferred.clear();
        if (!input) return 0;
        const auto word = lower(text(env, input));
        for (const auto* source : {&language.personal, &language.dictionary}) {
            if (const auto form = source->match(word)) {
                language.preferred.add(source->text(form), source->form(form).frequency);
                return reinterpret_cast<jlong>(language.preferred.api());
            }
        }
        return 0;
    } catch (...) {
        fail(env);
        return 0;
    }
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_org_dboard_language_Lexicon_priors(JNIEnv* env, jobject, jlong handle, jstring prior, jstring last,
                                        jobjectArray words) {
    try {
        const auto& language = model(handle);
        const auto first = text(env, prior), second = text(env, last);
        const auto count = env->GetArrayLength(words);
        std::vector<float> scores(count);
        for (int i = 0; i < count; ++i) {
            auto item = static_cast<jstring>(env->GetObjectArrayElement(words, i));
            if (!item) return nullptr;
            scores[i] = language.swipePrior(first, second, text(env, item));
            env->DeleteLocalRef(item);
        }
        auto result = env->NewFloatArray(count);
        if (result) env->SetFloatArrayRegion(result, 0, count, scores.data());
        return result;
    } catch (...) {
        fail(env);
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_dboard_language_Lexicon_rank(JNIEnv* env, jobject, jlong handle, jstring input,
                                      jstring prior, jstring last, jfloatArray taps, jboolean personal,
                                      jobjectArray predictions, jfloatArray logits, jobjectArray completions) {
    try {
        const auto neural = strings(env, predictions);
        const auto count = static_cast<jsize>(neural.size());
        std::vector<float> offsets(env->GetArrayLength(taps));
        if (!offsets.empty()) env->GetFloatArrayRegion(taps, 0, offsets.size(), offsets.data());
        std::vector<float> scores;
        if (logits && count > 0 && env->GetArrayLength(logits) == count) {
            scores.resize(count);
            env->GetFloatArrayRegion(logits, 0, count, scores.data());
        }
        const auto typed = text(env, input);
        auto& language = model(handle);
        auto result = language.suggest(typed, text(env, prior), text(env, last), offsets, personal, neural, scores);
        if (completions) language.promoteCompletions(result, typed, personal, strings(env, completions));
        auto array = env->NewObjectArray(result.choices.size() + 2, env->FindClass("java/lang/String"), nullptr);
        if (!array) return nullptr;
        int i = 0;
        auto append = [&](const std::string& value) {
            auto item = env->NewStringUTF(value.c_str());
            if (!item) throw std::bad_alloc();
            env->SetObjectArrayElement(array, i++, item);
            env->DeleteLocalRef(item);
        };
        append(result.excluded ? "2" : result.known ? "1" : "0");
        append(result.correction);
        for (const auto& word : result.choices) append(word);
        return array;
    } catch (...) {
        fail(env);
        return nullptr;
    }
}
