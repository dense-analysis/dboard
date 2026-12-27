// SPDX-License-Identifier: GPL-3.0-only
#include "prediction_model.hpp"
#include <algorithm>
#include <chrono>
#include <fstream>
#include <iostream>
#include <map>
#include <sstream>
#include <sys/resource.h>

using Clock = std::chrono::steady_clock;
using Words = std::vector<std::string>;
using namespace dboard;

namespace {
std::string asset(const std::string& name) {
    std::ifstream file("src/main/assets/dictionaries/" + name + ".gzip");
    return inflateAsset(std::string(std::istreambuf_iterator<char>{file}, {}));
}

struct Stats {
    size_t count = 0, first = 0, top3 = 0, empty = 0;
    void add(const Words& words, const std::string& target) {
        ++count;
        if (words.empty()) ++empty;
        for (size_t i = 0; i < std::min<size_t>(words.size(), 3); ++i) {
            if (lower(words[i]) == target) {
                if (i == 0) ++first;
                ++top3;
                break;
            }
        }
    }
};

Words blend(const Words& local, const Words& neural, float weight) {
    std::vector<std::pair<std::string, float>> entries;
    auto append = [&](const Words& words, float scale) {
        for (size_t i = 0; i < words.size(); ++i) {
            auto existing = std::find_if(entries.begin(), entries.end(),
                [&](const auto& item) { return item.first == words[i]; });
            const float score = scale / (1.f + i);
            if (existing == entries.end()) entries.emplace_back(words[i], score);
            else existing->second += score;
        }
    };
    append(neural, weight);
    append(local, 1.0f - weight);
    std::stable_sort(entries.begin(), entries.end(), [](auto& a, auto& b) { return a.second > b.second; });
    Words result;
    for (const auto& item : entries) result.push_back(item.first);
    return result;
}
}

int main(int argc, char** argv) {
    if (argc < 3) {
        std::cerr << "predict_bench MODEL_DIR SENTENCES [limit]\n";
        return 2;
    }
    const auto limit = argc > 3 ? std::stoul(argv[3]) : 0;
    Language language;
    language.dictionary.load(asset("en_GB_wordlist.combined"));
    language.loadContext(asset("context.tsv"));
    swipe_decoder::SwipeEngine engine;
    if (!openPredictionModel(engine, language, argv[1])) return 3;

    std::ifstream lines(argv[2]);
    std::vector<double> ms;
    std::map<std::string, Stats> stats;
    size_t gains = 0, losses = 0;
    std::string line, token;
    while ((!limit || ms.size() < limit) && std::getline(lines, line)) {
        std::istringstream words(line);
        Words history;
        while ((!limit || ms.size() < limit) && words >> token) {
            auto target = lower(token);
            target.erase(target.find_last_not_of(".,?!:;\"()") + 1);
            if (letters(target).empty()) { history.clear(); continue; }
            if (!history.empty()) {
                const auto& prior = history.size() < 2 ? "" : history[history.size() - 2];
                auto baseline = language.suggest("", prior, history.back(), {}).choices;
                auto start = Clock::now();
                auto output = engine.predict_next(history, 12);
                Words neural, raw;
                std::vector<float> logits;
                for (const auto& entry : output) {
                    raw.push_back(entry.first);
                    logits.push_back(entry.second);
                    const auto key = lower(entry.first);
                    auto id = language.dictionary.match(key);
                    if (!id || language.dictionary.excluded(key)) continue;
                    const auto* word = language.dictionary.text(id);
                    if (std::find(neural.begin(), neural.end(), word) == neural.end()) neural.emplace_back(word);
                }
                ms.push_back(std::chrono::duration<double, std::milli>(Clock::now() - start).count());
                stats["counts"].add(baseline, target);
                stats["neural"].add(neural, target);
                const auto fused = language.suggest("", prior, history.back(), {}, false, raw);
                if (fused.choices != [&] {
                    auto expected = blend(baseline, neural, .5f);
                    if (expected.size() > 6) expected.resize(6);
                    return expected;
                }()) return 5;
                stats["rankOnly"].add(fused.choices, target);
                const auto scored = language.suggest("", prior, history.back(), {}, false, raw, logits);
                stats["application"].add(scored.choices, target);
                const bool before = !fused.choices.empty() && lower(fused.choices.front()) == target;
                const bool after = !scored.choices.empty() && lower(scored.choices.front()) == target;
                if (before != after) (after ? gains : losses)++;
                for (int weight : {30, 40, 50, 60, 70, 80}) {
                    stats["blend" + std::to_string(weight)].add(blend(baseline, neural, weight / 100.f), target);
                }
            }
            history.push_back(target);
            if (history.size() > 8) history.erase(history.begin());
        }
    }
    if (ms.empty()) return 4;
    std::cout << "firstGained=" << gains << " firstLost=" << losses << '\n';
    for (const auto& [name, value] : stats) {
        std::cout << name << " n=" << value.count << " top1=" << value.first << " top3=" << value.top3
                  << " empty=" << value.empty << '\n';
    }
    std::sort(ms.begin(), ms.end());
    rusage usage{};
    getrusage(RUSAGE_SELF, &usage);
    std::cout << "neuralMedianMs=" << ms[ms.size() / 2] << " neuralP95Ms=" << ms[ms.size()*95/100]
              << " peakKiB=" << usage.ru_maxrss << '\n';
}
