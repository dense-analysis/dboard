// SPDX-License-Identifier: GPL-3.0-only
// Replay the word-aligned phone conditions from Vertanen & Kristensson, IUI 2023.
#include "language.hpp"
#ifdef DBOARD_PREDICTION_MODEL
#include "prediction_model.hpp"
#endif
#include <nlohmann/json.hpp>
#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <fstream>
#include <iostream>
#include <map>
#include <sstream>

using namespace dboard;
using Json = nlohmann::json;
using Words = std::vector<std::string>;

namespace {
std::string asset(const std::string& name) {
    std::ifstream file("src/main/assets/dictionaries/" + name + ".gzip");
    return inflateAsset(std::string(std::istreambuf_iterator<char>{file}, {}));
}

struct Point { float x, y; };

struct Layout {
    Point q;
    float dx, dy;
    explicit Layout(const Json& keys) {
        std::map<std::string, Point> centres;
        for (const auto& key : keys) {
            centres[key.at("character")] = Point{key.at("x_center"), key.at("y_center")};
        }
        q = centres.at("q");
        dx = (centres.at("p").x - q.x) / 9;
        dy = (centres.at("z").y - q.y) / 2;
        if (dx <= 0 || dy <= 0) throw std::invalid_argument("Unexpected key spacing");
    }
};

struct Input {
    std::string typed;
    std::vector<float> offsets;

    void add(const Layout& layout, const Json& point) {
        constexpr std::array<std::string_view, 3> rows{"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        const float y = (point.at("y").get<float>() - layout.q.y) / layout.dy;
        const int row = std::clamp(static_cast<int>(std::round(y)), 0, 2);
        const auto keys = rows[row];
        const float x = (point.at("x").get<float>() - layout.q.x) / layout.dx - (10 - keys.size()) * .5f;
        const int col = std::clamp(static_cast<int>(std::round(x)), 0, static_cast<int>(keys.size()) - 1);
        typed += keys[col];
        offsets.push_back(std::clamp(x - col, -.6f, .6f));
        offsets.push_back(std::clamp(y - row, -.6f, .6f));
    }
};

bool visibleChoice(const Suggestions& answer, const std::string& target) {
    for (size_t i = 0; i < std::min<size_t>(2, answer.choices.size()); ++i)
        if (lower(answer.choices[i]) == target) return true;
    return false;
}

struct Stats {
    int total = 0, raw = 0, corrected = 0, first = 0, visible = 0, harmed = 0, wrong = 0, oov = 0;

    void add(const std::string& target, const std::string& typed, const Suggestions& answer,
             const std::string& result, bool known) {
        ++total;
        raw += typed == target;
        corrected += result == target;
        harmed += typed == target && result != target;
        wrong += !answer.correction.empty() && result != target;
        oov += !known;
        first += !answer.choices.empty() && lower(answer.choices.front()) == target;
        visible += typed == target || visibleChoice(answer, target);
    }

    void print(const std::string& group) const {
        std::cout << group << " n=" << total << " raw=" << raw << " corrected=" << corrected
                  << " first=" << first << " visible=" << visible << " harmed=" << harmed << " wrong=" << wrong
                  << " oov=" << oov << " raw%=" << 100. * raw / total
                  << " corrected%=" << 100. * corrected / total
                  << " visible%=" << 100. * visible / total << '\n';
    }
};

struct Spread {
    double x = 0, xx = 0, y = 0, yy = 0;
    int n = 0;
    void add(const Input& input, const std::string& target) {
        if (input.typed.size() != target.size() || input.offsets.empty()) return;
        static const auto centres = [] {
            std::map<char, Point> centres;
            int row = 0;
            for (std::string_view keys : {"qwertyuiop", "asdfghjkl", "zxcvbnm"}) {
                for (size_t i = 0; i < keys.size(); ++i)
                    centres[keys[i]] = {i + (10 - keys.size()) * .5f, static_cast<float>(row)};
                ++row;
            }
            return centres;
        }();
        for (size_t i = 0; i < target.size(); ++i) {
            if (!centres.count(target[i])) continue;
            const auto a = centres.at(input.typed[i]), b = centres.at(target[i]);
            const auto dx = a.x - b.x + input.offsets[i * 2];
            const auto dy = a.y - b.y + input.offsets[i * 2 + 1];
            if (std::abs(dx) > 1 || std::abs(dy) > 1) continue;
            x += dx;
            y += dy;
            xx += dx * dx;
            yy += dy * dy;
            ++n;
        }
    }
    void print(const std::string& key) const {
        if (n) std::cout << "Offsets " << key << " n=" << n << " meanX=" << x / n << " meanY=" << y / n
                         << " sdX=" << std::sqrt(xx / n - x * x / (1. * n * n))
                         << " sdY=" << std::sqrt(yy / n - y * y / (1. * n * n)) << '\n';
    }
};

struct Profile {
    TapBias taps;
    int delta = 0;
    unsigned offered = 0;
};

struct Replay {
    Language language;
    std::map<std::string, Layout> layouts;
    std::map<std::string, Stats> stats;
    std::map<std::string, Spread> spread;
    std::map<std::string, Profile> profiles;
    int adapt = 0, selections = 0, gained = 0, lost = 0;
    bool prefixes = false;
    int prefixGained = 0, prefixLost = 0;
    std::vector<double> ordinaryMs, adaptiveMs;

    void report() {
        if (prefixes) std::cout << "prefixGained=" << prefixGained << " prefixLost=" << prefixLost << '\n';
        if (!adapt || adaptiveMs.empty()) return;
        int improved = 0, regressed = 0;
        for (const auto& [key, profile] : profiles) {
            improved += profile.delta > 0;
            regressed += profile.delta < 0;
        }
        std::sort(ordinaryMs.begin(), ordinaryMs.end());
        std::sort(adaptiveMs.begin(), adaptiveMs.end());
        const auto n = adaptiveMs.size();
        std::cout << "feedback every=" << adapt << " accepted=" << selections
                  << " gained=" << gained << " lost=" << lost << " profiles=" << profiles.size()
                  << " improved=" << improved << " regressed=" << regressed
                  << " baseMs=" << ordinaryMs[n / 2] << " baseP95=" << ordinaryMs[n * 95 / 100]
                  << " adaptedMs=" << adaptiveMs[n / 2] << " adaptedP95=" << adaptiveMs[n * 95 / 100] << '\n';
    }
    size_t accepted = 0, excluded = 0, malformed = 0, unlabelled = 0;
    bool sequential = false, centred = false, neural = false, details = false;
#ifdef DBOARD_PREDICTION_MODEL
    swipe_decoder::SwipeEngine engine;
#endif

    void sentence(const Json& data) {
        if (!data.contains("ref") || !data.at("ref").is_string()) {
            ++unlabelled;
            return;
        }
        const std::string study = data.at("experiment");
        const auto condition = data.value("condition", std::string{"default"});
        const std::string group = study + "/" + condition;
        const auto& layout = layouts.at(data.at("keyboard").get<std::string>());
        std::istringstream tokens(data.at("ref").get<std::string>());
        Words reference;
        for (std::string word; tokens >> word;) reference.push_back(lower(word));
        std::vector<Input> inputs;
        for (const auto& chunk : data.at("chunks")) {
            if (chunk.at("deleted").get<bool>()) continue;
            auto& input = inputs.emplace_back();
            for (const auto& tap : chunk.at("taps")) {
                if (tap.at("input").empty()) { ++malformed; return; }
                input.add(layout, tap.at("input").front());
            }
        }
        if (inputs.size() != reference.size()) { ++malformed; return; }
        ++accepted;
        Profile* profile = nullptr;
        if (adapt) {
            const auto key = group + "/" + data.at("keyboard").get<std::string>() + "/" + data.at("participant").dump();
            profile = &profiles[key];
            language.taps = profile->taps;
        }
        Words history;
        for (size_t i = 0; i < inputs.size(); ++i) {
            const auto& target = reference[i];
            auto& input = inputs[i];
            if (input.typed.empty() || letters(target).empty()) {
                ++excluded;
                history.clear();
                continue;
            }
            if (centred) input.offsets.clear();
            Words predictions, completions;
#ifdef DBOARD_PREDICTION_MODEL
            if (neural && !history.empty()) {
                const auto output = engine.predict_next(history, prefixes ? 128 : 12);
                for (const auto& item : output) {
                    if (predictions.size() == 12) break;
                    predictions.push_back(item.first);
                }
                if (prefixes) completions = matching(output, input.typed);
            }
#endif
            const auto prior = history.size() >= 2 ? history[history.size() - 2] : "";
            const auto last = history.empty() ? "" : history.back();
            // Alternate the first search so a warm trie does not always
            // favour the same ranking. Both use the same neural hints.
            const bool adjustedFirst = profile && ordinaryMs.size() % 2;
            auto rank = [&](bool personal) {
                using Clock = std::chrono::steady_clock;
                const auto start = Clock::now();
                auto answer = language.suggest(input.typed, prior, last, input.offsets, personal, predictions);
                if (!completions.empty()) {
                    const auto correction = answer.correction;
                    const bool before = input.typed == target || visibleChoice(answer, target);
                    language.promoteCompletions(answer, input.typed, personal, completions);
                    if (correction != answer.correction) throw std::logic_error("Completion changed correction");
                    if (!profile || personal) {
                        const bool after = input.typed == target || visibleChoice(answer, target);
                        prefixGained += after && !before;
                        prefixLost += before && !after;
                    }
                }
                if (profile) {
                    const std::chrono::duration<double, std::milli> elapsed = Clock::now() - start;
                    (personal ? adaptiveMs : ordinaryMs).push_back(elapsed.count());
                }
                return answer;
            };
            const auto first = rank(adjustedFirst);
            const auto second = profile ? rank(!adjustedFirst) : Suggestions{};
            const auto& ordinary = adjustedFirst ? second : first;
            const auto& answer = !profile || adjustedFirst ? first : second;
            const auto result = answer.correction.empty() ? input.typed : lower(answer.correction);
            const bool known = language.dictionary.match(target);
            if (profile) {
                if (ordinary.correction != answer.correction)
                    throw std::logic_error("Adjusted an automatic correction");
                const bool before = input.typed == target || visibleChoice(ordinary, target);
                const bool after = input.typed == target || visibleChoice(answer, target);
                profile->delta += after - before;
                gained += after && !before;
                lost += before && !after;
                if (result != target && known && input.typed != target && after &&
                    profile->offered++ % adapt == 0 &&
                    language.taps.accept(language.dictionary, input.typed, target, input.offsets)) {
                    ++selections;
                    profile->taps = language.taps;
                }
            }
            stats[group].add(target, input.typed, answer, result, known);
            stats["all"].add(target, input.typed, answer, result, known);
            if (details) {
                spread[group].add(input, target);
                const auto size = std::to_string(std::min<size_t>(7, input.typed.size()));
                const auto kind = input.typed == target ? "intact-" : answer.known ? "known-" : "unknown-";
                stats[kind + size].add(target, input.typed, answer, result, known);
                if (input.typed != result) {
                    const auto change = [&]() -> std::string {
                        if (result.find(' ') != result.npos) return "split";
                        if (letters(result) == input.typed) return "punctuation";
                        if (result.size() < input.typed.size()) return "shorten";
                        if (result.size() > input.typed.size()) return "lengthen";
                        int count = 0;
                        for (size_t j = 0; j < result.size(); ++j) count += result[j] != input.typed[j];
                        return count == 1 ? "single" : "multiple";
                    }();
                    stats["fix-" + change].add(target, input.typed, answer, result, known);
                }
            }
            history.push_back(sequential ? result : target);
            if (history.size() > 8) history.erase(history.begin());
        }
    }
};

// The pinned 423 MB JSON has one object at indentation level two per sentence.
// Only materialise the chosen partition. Never print participant data.
void read(std::istream& input, const std::string& set, Replay& replay) {
    const auto partition = "\"set\": \"" + set + "\"";
    std::string line, sentence;
    while (std::getline(input, line)) {
        if (line == "  {") sentence.clear();
        if (line == "  }," || line == "  }") {
            if (sentence.find("\"device\": \"phone\"") == sentence.npos ||
                sentence.find(partition) == sentence.npos) continue;
            sentence += '}';
            replay.sentence(Json::parse(sentence));
        } else sentence += line;
    }
}
}

int main(int argc, char** argv) {
    if (argc < 3) {
        std::cerr << "phone_bench DIRECTORY dev_word|test_word [--models=DIR] [--prefixes]"
                     " [--sequential] [--centred] [--details] [--adapt|--half]\n";
        return 2;
    }
    const std::string root = std::string(argv[1]) + "/", set = argv[2];
    if (set != "dev_word" && set != "test_word") return 2;
    Replay replay;
    replay.language.dictionary.load(asset("en_GB_wordlist.combined"));
    replay.language.loadContext(asset("context.tsv"));
    for (int i = 3; i < argc; ++i) {
        const std::string arg(argv[i]);
        if (arg == "--sequential") replay.sequential = true;
        else if (arg == "--adapt") replay.adapt = 1;
        else if (arg == "--half") replay.adapt = 2;
        else if (arg == "--details") replay.details = true;
        else if (arg == "--centred") replay.centred = true;
#ifdef DBOARD_PREDICTION_MODEL
        else if (arg == "--prefixes") replay.prefixes = true;
        else if (arg.rfind("--models=", 0) == 0) {
            if (!openPredictionModel(replay.engine, replay.language, arg.substr(9))) return 3;
            replay.neural = true;
        }
#endif
        else return 2;
    }
    if (replay.prefixes && !replay.neural) return 2;
    std::ifstream file(root + "keyboards.json");
    auto layouts = Json::parse(file);
    for (const auto& layout : layouts) {
        const std::string name = layout.at("keyboard");
        if (name == "iphone4" || name.rfind("nexus4", 0) == 0) {
            replay.layouts.emplace(name, layout.at("keys"));
        }
    }
    std::ifstream data(root + "noisy_typing.json");
    read(data, set, replay);
    std::cout << "set=" << set << " sentences=" << replay.accepted << " unaligned=" << replay.malformed
              << " unlabelled=" << replay.unlabelled
              << " excludedWords=" << replay.excluded << " sequential=" << replay.sequential
              << " centred=" << replay.centred << " neural=" << replay.neural << '\n';
    replay.report();
    for (const auto& [group, stats] : replay.stats) stats.print(group);
    for (const auto& [group, spread] : replay.spread) spread.print(group);
    return replay.accepted ? 0 : 4;
}
