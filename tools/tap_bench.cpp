// SPDX-License-Identifier: GPL-3.0-only
#include "language.hpp"
#ifdef DBOARD_PREDICTION_MODEL
#include "prediction_model.hpp"
#endif
#include <algorithm>
#include <chrono>
#include <fstream>
#include <iostream>
#include <sstream>
#include <map>

using namespace dboard;
using Clock = std::chrono::steady_clock;

std::string readAsset(const std::string& path) {
    std::ifstream file(path);
    return inflateAsset(std::string(std::istreambuf_iterator<char>{file}, {}));
}

struct Stats {
    int n = 0, first = 0, top3 = 0, fixed = 0, wrong = 0;
    void check(const Suggestions& answer, const std::string& target) {
        ++n;
        const auto& list = answer.choices;
        for (size_t i = 0; i < std::min<size_t>(3, list.size()); ++i) {
            if (lower(list[i]) == target) { top3++; if (!i) first++; break; }
        }
        if (!answer.correction.empty()) {
            if (lower(answer.correction) == target) fixed++;
            else wrong++;
        }
    }
};

int main(int argc, char** argv) {
    if (argc < 2) {
        std::cerr << "tap_bench SENTENCES [--dictionary=PATH] [--models=DIR] [--limit=N] [--skip=N] [--verbose]\n";
        return 2;
    }
    auto start = Clock::now();
    Language language;
    const std::string assets = "src/main/assets/dictionaries/";
    auto path = assets + "en_GB_wordlist.combined.gzip";
    std::string models;
    bool verbose = false;
    int limit = 2000;
    int skip = 0;
    const bool examples = std::string(argv[1]) == "--examples";
    for (int i = 2; !examples && i < argc; ++i) {
        std::string arg(argv[i]);
        if (arg.rfind("--dictionary=", 0) == 0) path = arg.substr(13);
        else if (arg.rfind("--models=", 0) == 0) models = arg.substr(9);
        else if (arg.rfind("--limit=", 0) == 0) limit = std::stoi(arg.substr(8));
        else if (arg.rfind("--skip=", 0) == 0) skip = std::stoi(arg.substr(7));
        else if (arg == "--verbose") verbose = true;
        else return 2;
    }
    language.dictionary.load(readAsset(path));
    language.loadContext(readAsset(assets + "context.tsv.gzip"));
    std::cout << "loadMs=" << std::chrono::duration<double, std::milli>(Clock::now() - start).count() << '\n';
    if (examples) {
        for (int i = 2; i < argc; ++i) {
            auto out = language.suggest(argv[i], "", "", {});
            std::cout << argv[i] << " (" << out.known << ") -> " << out.correction << " |";
            for (const auto& word : out.choices) std::cout << " " << word;
            std::cout << '\n';
        }
        return 0;
    }
    std::ifstream lines(argv[1]);
    if (!lines) return 2;
#ifdef DBOARD_PREDICTION_MODEL
    swipe_decoder::SwipeEngine engine;
    if (!models.empty() && !openPredictionModel(engine, language, models)) return 3;
#else
    if (!models.empty()) { std::cerr << "Configure SWIPE_ROOT to enable --models\n"; return 3; }
#endif
    std::map<std::string, Stats> stats;
    std::vector<double> ms;
    std::string line, token;
    int samples = 0;
    while (std::getline(lines, line)) {
        std::istringstream words(line);
        std::string prev, last;
        std::vector<std::string> history, previousNeural;
        while (words >> token) {
            auto word = lower(token);
            word.erase(word.find_last_not_of(".,?!:;\"()") + 1);
            if (letters(word).empty() || word.find('-') != std::string::npos) {
                prev.clear(); last.clear(); history.clear(); previousNeural.clear();
                continue;
            }
            std::vector<std::string> neural;
#ifdef DBOARD_PREDICTION_MODEL
            if (!models.empty() && !last.empty() && samples >= skip - 1 && samples < skip + limit) {
                for (const auto& item : engine.predict_next(history, 12)) neural.push_back(item.first);
            }
#endif
            if (!last.empty() && models.empty()) stats["next"].check(language.suggest("", prev, last, {}), word);
            const bool eligible = word.size() >= 4 && word.size() <= 14;
            if (eligible && samples >= skip && samples < skip + limit) {
                int i = 1 + samples % (word.size() - 2);
                auto attempt = [&](const std::string& key, const std::string& input,
                                   const std::vector<float>& offsets = {}) {
                    auto begin = Clock::now();
                    const auto result = language.suggest(input, prev, last, offsets, false, neural);
                    ms.push_back(std::chrono::duration<double, std::milli>(Clock::now() - begin).count());
                    stats[key].check(result, word);
                    if (verbose && !result.correction.empty() && lower(result.correction) != word)
                        std::cout << key << " " << input << " -> " << result.correction << " expected " << word << "\n";
                };
                attempt("correct", word);
                attempt("missing", std::string(word).erase(i, 1));
                attempt("repeat", std::string(word).insert(i, 1, word[i]));
                auto transposed = word;
                std::swap(transposed[i], transposed[i - 1]);
                if (transposed != word) attempt("transpose", transposed);
                attempt("prefix", word.substr(0, 3));
                if (letters(word) == word) {
                    for (std::string_view row : {"qwertyuiop", "asdfghjkl", "zxcvbnm"}) {
                        const auto key = row.find(word[i]);
                        if (key == row.npos) continue;
                        const bool right = key == 0 || (key < row.size() - 1 && samples % 2);
                        auto adjacent = word;
                        adjacent[i] = row[right ? key + 1 : key - 1];
                        attempt("adjacent", adjacent);
                        std::vector<float> offsets(2 * word.size());
                        offsets[2 * i] = right ? -.45f : .45f;
                        attempt("boundary", adjacent, offsets);
                    }
                    if (!last.empty() && letters(last) == last && last.size() + word.size() <= 24) {
                        const auto joined = last + word;
                        const auto answer = language.suggest(joined, "", prev, {}, false, previousNeural);
                        stats["space"].check(answer, last + " " + word);
                        if (verbose && !answer.correction.empty() && lower(answer.correction) != last + " " + word) {
                            std::cout << "space " << joined << " -> " << answer.correction
                                      << " expected " << last << " " << word << "\n";
                        }
                    }
                }
            }
            if (eligible) ++samples;
            previousNeural = std::move(neural);
            history.push_back(word);
            if (history.size() > 8) history.erase(history.begin());
            prev = last;
            last = word;
        }
    }
    for (auto [label, s] : stats) {
        std::cout << label << " n=" << s.n << " first=" << s.first << " top3=" << s.top3
                  << " fixed=" << s.fixed << " wrong=" << s.wrong << '\n';
    }
    if (ms.empty()) return 3;
    std::sort(ms.begin(), ms.end());
    std::cout << "medianMs=" << ms[ms.size() / 2] << " p95Ms=" << ms[ms.size() * 95 / 100] << '\n';
}
