// SPDX-License-Identifier: GPL-3.0-only
#include "lexicon.hpp"
#include "swipe_decoder/engine.hpp"
#include <nlohmann/json.hpp>
#include <sys/resource.h>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <fstream>
#include <iostream>
#include <map>
#include <random>

using Clock = std::chrono::steady_clock;
using namespace dboard;

struct Stats {
    int count = 0, top1 = 0, top4 = 0;
    void add(int rank) {
        ++count;
        top1 += rank == 1;
        top4 += rank > 0 && rank <= 4;
    }
    void show(const std::string& label) const {
        if (!count) return;
        std::cout << label << " n=" << count << " top1=" << top1 * 100.0 / count
                  << "% top4=" << top4 * 100.0 / count << "%\n";
    }
};

struct History {
    std::string id;
    int index = -1;
    std::vector<std::string> words;
    void advance(const nlohmann::json& row) {
        const auto key = row.at("session").get<std::string>() + "/" +
                         row.at("sentence").get<std::string>();
        const int next = row.at("word_idx");
        if (key != id || next != index + 1) words.clear();
        id = key;
        index = next;
        if (words.size() > 8) words.erase(words.begin());
    }
};

// Perturb measurements in key units, not in pixels. Keep the first and last samples.
struct Replay {
    bool sequential = false;
    bool single = false;
    bool alternates = false;
    bool android = false;
    bool adaptive = false;
    float smoothing = 0;
    size_t stride = 1;
    float jitter = 0;
    float speed = 1;
    std::mt19937 random{42};

    bool parse(std::string arg) {
        if (arg == "--sequential") sequential = true;
        else if (arg == "--single") single = true;
        else if (arg == "--alternates") alternates = true;
        else if (arg == "--android") android = true;
        else if (arg == "--adaptive") adaptive = true;
        else if (arg.rfind("--smooth=", 0) == 0) smoothing = std::stof(arg.substr(9));
        else if (arg.rfind("--stride=", 0) == 0) stride = std::stoul(arg.substr(9));
        else if (arg.rfind("--jitter=", 0) == 0) jitter = std::stof(arg.substr(9));
        else if (arg.rfind("--speed=", 0) == 0) speed = std::stof(arg.substr(8));
        else return false;
        return stride >= 1 && stride <= 100 && jitter >= 0 && jitter <= 2 && speed > 0 && speed <= 10 &&
               smoothing >= 0 && smoothing <= 100;
    }

    float noise() {
        if (jitter == 0) return 0;
        // Unit variance, approximately Gaussian. Avoid implementation-specific normal_distribution.
        double sum = -6;
        for (int i = 0; i < 12; ++i) sum += random() / 4294967296.0;
        return jitter * sum;
    }

    swipe_decoder::SwipeSegOwned read(const nlohmann::json& points) {
        swipe_decoder::SwipeSegOwned path;
        const double t0 = points.front().at("t");
        for (size_t i = 0; i < points.size(); ++i) {
            if (i % stride && i + 1 != points.size()) continue;
            const auto& p = points[i];
            float x = p.at("x").get<float>() + noise() / 10;
            float y = p.at("y").get<float>() + noise() / 3;
            float time = (p.at("t").get<double>() - t0) / speed;
            if (android) {
                time = std::clamp(std::round(time), 0.f, 10000.f);
                x = std::clamp(x, -.15f, 1.15f);
                y = std::clamp(y, -.4f, 1.4f);
                if (!path.t.empty() && time < path.t.back()) continue;
                if (path.t.size() == 512) {
                    for (auto* axis : {&path.x, &path.y, &path.t}) {
                        for (size_t j = 1; j < 256; ++j) (*axis)[j] = (*axis)[2 * j];
                        axis->resize(256);
                    }
                }
                if (path.t.size() > 1 && time == path.t.back()) {
                    path.x.back() = x;
                    path.y.back() = y;
                    continue;
                }
            }
            path.x.push_back(x);
            path.y.push_back(y);
            path.t.push_back(time);
        }
        return path;
    }

    bool jittery(const std::vector<float>& x, const std::vector<float>& y, const std::vector<float>& t) const {
        size_t rough = 0;
        for (size_t i = 1; i + 1 < x.size(); ++i) {
            const auto span = t[i + 1] - t[i - 1];
            if (span <= 0 || span > 48) continue;
            const auto fraction = (t[i] - t[i - 1]) / span;
            auto residual = [&](const auto& a) { return a[i] - (a[i - 1] + fraction * (a[i + 1] - a[i - 1])); };
            const auto dx = 10 * residual(x), dy = 3 * residual(y);
            if (dx * dx + dy * dy > .105f * .105f) ++rough;
        }
        return rough >= 6 && rough * 10 >= 7 * (x.size() - 2);
    }

    bool smooth(std::vector<float>& x, std::vector<float>& y, const std::vector<float>& t) const {
        if (smoothing == 0 || x.size() < 3 || (adaptive && !jittery(x, y, t))) return false;
        const auto rawX = x, rawY = y;
        for (size_t i = 1; i + 1 < x.size(); ++i) {
            float weight = 1.f;
            size_t start = i;
            while (start && t[i] - t[start - 1] < smoothing) --start;
            for (size_t j = start; j < x.size() && t[j] - t[i] < smoothing; ++j) {
                if (i == j) continue;
                const auto w = 1.f - std::abs(t[j] - t[i]) / smoothing;
                weight += w;
                x[i] += w * rawX[j];
                y[i] += w * rawY[j];
            }
            x[i] /= weight;
            y[i] /= weight;
        }
        return true;
    }
};

static void addAlternates(const Lexicon& dictionary, Lexicon& extra) {
    for (Lexicon::Id i = 1; i <= dictionary.size(); ++i) {
        const auto word = dictionary.text(i);
        const auto first = dictionary.node(dictionary.find(word)).form;
        if (i != first && lower(word) != lower(dictionary.text(first))) {
            extra.add(word, dictionary.form(i).frequency);
        }
    }
}

// Mirror the letter-grid gate used by Android, in key widths and row heights.
static int tapIndex(const swipe_decoder::KeyboardLayout& layout,
                    const std::vector<float>& x, const std::vector<float>& y,
                    float threshold) {
    if (threshold <= 0) return -1;
    auto distance = [&](float a, float b) {
        return std::hypot(10 * (x.front() - a), 3 * (y.front() - b));
    };
    for (size_t i = 1; i < x.size(); ++i) {
        if (distance(x[i], y[i]) >= threshold) return -1;
    }
    float best = 100;
    int index = -1;
    for (int i = 0; i < layout.num_keys; ++i) {
        const float d = distance(layout.key_cx[i], layout.key_cy[i]);
        if (d < best) { best = d; index = i; }
    }
    return index;
}

int main(int argc, char** argv) {
    if (argc < 4) {
        std::cerr << "swipe_bench DICTIONARY.gzip MODEL_DIR DATA.jsonl [rows] [beam] [encoder|pair|full] [tapRadius]"
                     " [--stride=N] [--jitter=K] [--speed=F] [--sequential] [--alternates|--single]"
                     " [--android] [--smooth=MS] [--adaptive]\n";
        return 2;
    }
    const std::string root = std::string(argv[2]) + "/";
    const int limit = argc > 4 ? std::stoi(argv[4]) : 0;
    const int beam = argc > 5 ? std::stoi(argv[5]) : 100;
    const std::string mode = argc > 6 ? argv[6] : "full";
    const float radius = argc > 7 ? std::stof(argv[7]) : 0.f;
    Replay replay;
    for (int i = 8; i < argc; ++i) {
        if (!replay.parse(argv[i])) { std::cerr << "Invalid option " << argv[i] << '\n'; return 2; }
    }
    if (beam < 1 || beam > 1000 || (mode != "encoder" && mode != "pair" && mode != "full")) return 2;
    const auto start = Clock::now();
    Lexicon dictionary, extra;
    std::ifstream data(argv[1]);
    dictionary.load(inflateAsset(std::string(std::istreambuf_iterator<char>{data}, {})),
                    !replay.single && !replay.alternates);
    if (replay.alternates) addAlternates(dictionary, extra);
    const auto loaded = Clock::now();
    swipe_decoder::SwipeEngine engine;
    swipe_decoder::SwipeEngine::Config cfg;
    cfg.encoder_path = root + "honorable_sturgeon/model_fp32.pte";
    cfg.scoring_path = root + "scoring.json";
    if (mode != "encoder") cfg.decoder_path = root + "magic_macaw/model_fp32.pte";
    if (mode == "full") {
        cfg.lm_model_path = root + "chosen_planarian/context_lm.pte";
        cfg.lm_vocab_path = root + "chosen_planarian/vocab.txt";
    }
    cfg.dictionaries = {dictionary.api()};
    if (extra.size()) cfg.dictionaries.push_back(extra.api());
    cfg.layout = swipe_decoder::default_en_qwerty();
    cfg.beam_width = beam;
    if (!engine.init(cfg) || (mode == "full" && !engine.hasLm()) ||
        (mode != "encoder" && !engine.hasDecoder())) return 3;
    std::cout << "mode=" << mode << " beam=" << beam << " radius=" << radius
              << " extra=" << extra.size() << " stride=" << replay.stride << " jitter=" << replay.jitter
              << " speed=" << replay.speed << " sequential=" << replay.sequential
              << " android=" << replay.android << " smoothing=" << replay.smoothing
              << " adaptive=" << replay.adaptive << " dictionaryMs="
              << std::chrono::duration<double, std::milli>(loaded - start).count()
              << " modelMs=" << std::chrono::duration<double, std::milli>(Clock::now() - loaded).count()
              << std::endl;
    std::map<std::string, Stats> stats;
    std::vector<double> latency;
    std::ifstream input(argv[3]);
    History history;
    int skipped = 0;
    std::string line;
    while ((!limit || latency.size() < static_cast<size_t>(limit)) && std::getline(input, line)) {
        auto row = nlohmann::json::parse(line);
        history.advance(row);
        const auto& points = row.at("data");
        if (points.empty()) { ++skipped; history.words.clear(); continue; }
        auto [x, y, t] = replay.read(points);
        const auto begin = Clock::now();
        int tap = tapIndex(cfg.layout, x, y, radius);
        bool outside = false;
        if (replay.android) {
            int row = static_cast<int>(std::floor(3 * y.front()));
            int key = static_cast<int>(std::floor(10 * x.front() - (row == 1 ? .5f : row == 2 ? 1.5f : 0.f)));
            const std::string rows[] = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
            outside = row < 0 || row >= 3 || x.front() < 0 || x.front() >= 1 ||
                      (row == 2 && (key < 0 || key >= 7));
            if (!outside && (tap != -1 || t.back() <= 0)) {
                key = std::clamp(key, 0, static_cast<int>(rows[row].size()) - 1);
                tap = cfg.layout.letters.find(rows[row][key]);
            }
        }
        std::vector<swipe_decoder::DecodedWord> result;
        bool smoothed = false;
        if (!outside && tap == -1) {
            smoothed = replay.smooth(x, y, t);
            result = engine.recognize(x.data(), y.data(), t.data(), x.size(), history.words, 4, beam);
        } else if (!outside) {
            result.emplace_back().word = cfg.layout.letters.substr(tap, 1);
        }
        latency.push_back(std::chrono::duration<double, std::milli>(Clock::now() - begin).count());
        auto target = lower(row.at("word").get<std::string>());
        constexpr auto punctuation = ".,!?;:\"()[] ";
        target.erase(0, target.find_first_not_of(punctuation));
        target.erase(target.find_last_not_of(punctuation) + 1);
        int rank = 0;
        for (size_t i = 0; i < result.size(); ++i) {
            if (lower(result[i].word) == target) { rank = i + 1; break; }
        }
        stats["all"].add(rank);
        if (smoothed) stats["smoothed"].add(rank);
        stats[outside ? "outside" : tap == -1 ? "swipes" : "taps"].add(rank);
        stats[dictionary.match(target) ? "known" : "OOV"].add(rank);
        const auto& raw = row.at("word").get_ref<const std::string&>();
        if (history.index > 0 && raw.size() > 1 && raw[0] >= 'A' && raw[0] <= 'Z') stats["capitalised"].add(rank);
        if (target.size() >= 9) stats["longWord"].add(rank);
        if (target.find('-') != std::string::npos) stats["hyphen"].add(rank);
        if (!target.empty() && letters(target).empty()) stats["nonLetters"].add(rank);
        const auto form = dictionary.node(dictionary.find(target)).form;
        if (form && dictionary.form(form).next) stats["ambiguous"].add(rank);
        if (form && !dictionary.match(target)) stats["otherForm"].add(rank);
        if (form && dictionary.form(form).frequency < 70) stats["rare"].add(rank);
        if (target.size() <= 3) stats["short"].add(rank);
        stats["length" + std::to_string(std::min<size_t>(5, target.size()))].add(rank);
        if (t.back() < 250 && target.size() > 1) stats["fastMulti"].add(rank);
        if (t.back() >= 250) stats["longer"].add(rank);
        if (std::adjacent_find(target.begin(), target.end()) != target.end()) stats["repeated"].add(rank);
        if (t.back() < 250) stats["fast"].add(rank);
        if (!history.words.empty()) stats["withContext"].add(rank);
        if (!replay.sequential) history.words.push_back(target);
        else if (!result.empty()) history.words.push_back(lower(result.front().word));
        else history.words.clear();
    }
    if (latency.empty()) return 4;
    for (const auto& [name, s] : stats) s.show(name);
    std::sort(latency.begin(), latency.end());
    rusage usage{};
    getrusage(RUSAGE_SELF, &usage);
    std::cout << "medianMs=" << latency[latency.size() / 2] << " p95Ms="
              << latency[latency.size() * 95 / 100] << " peakKiB=" << usage.ru_maxrss
              << " skipped=" << skipped << std::endl;
}
