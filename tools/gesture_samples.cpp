// SPDX-License-Identifier: GPL-3.0-only
#include <nlohmann/json.hpp>
#include <algorithm>
#include <cmath>
#include <deque>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <sstream>
#include <unordered_map>

static void stroke(std::ostream& out, const nlohmann::json& points) {
    const double t0 = points.front().at("t");
    out << std::setprecision(9);
    for (const auto& p : points) {
        out << '\t' << p.at("x").get<float>() << ',' << p.at("y").get<float>()
            << ',' << std::llround(p.at("t").get<double>() - t0);
    }
    out << '\n';
}

static std::string target(const nlohmann::json& row) {
    auto word = row.at("word").get<std::string>();
    constexpr auto punctuation = ".,!?;:\"()[] ";
    word.erase(0, word.find_first_not_of(punctuation));
    word.erase(word.find_last_not_of(punctuation) + 1);
    return word;
}

// Compare cold rankings on all strokes, using only contiguous reference
// history. Keep session identifiers and future prompt text out of the TSV.
static int words(std::istream& input, bool group = false) {
    std::unordered_map<std::string, size_t> profiles;
    std::deque<std::string> previous;
    std::string line, session, prompt;
    int index = -1;
    bool written = false;
    while (std::getline(input, line)) {
        const auto row = nlohmann::json::parse(line);
        const auto& points = row.at("data");
        const int i = row.at("word_idx");
        if (i != index + 1 || row.at("session") != session || row.at("sentence") != prompt) previous.clear();
        index = i;
        session = row.at("session");
        prompt = row.at("sentence");
        if (points.empty()) { previous.clear(); continue; }
        auto word = target(row);
        if (group) {
            const auto profile = profiles.emplace(session, profiles.size()).first;
            std::cout << profile->second << '\t';
        }
        std::cout << word << '\t';
        for (const auto& token : previous) std::cout << token << ' ';
        stroke(std::cout, points);
        std::transform(word.begin(), word.end(), word.begin(), [](unsigned char c) { return std::tolower(c); });
        previous.push_back(word);
        if (previous.size() > 8) previous.pop_front();
        written = true;
    }
    return written ? 0 : 1;
}

// Local benchmark only. Retain contiguous twelve-word prompts from the
// public corpus. Replace the session string with an ordinal. The JVM runs
// the actual Android Trace gate before including a sentence in the trial.
static int sentences(std::istream& input) {
    std::unordered_map<std::string, size_t> profiles;
    std::string line, previousSession, previousPrompt;
    std::ostringstream sample;
    bool written = false;
    int index = -1;
    while (std::getline(input, line)) {
        const auto row = nlohmann::json::parse(line);
        const int i = row.at("word_idx");
        const auto& session = row.at("session").get_ref<const std::string&>();
        const auto& prompt = row.at("sentence").get_ref<const std::string&>();
        if (i == 0) {
            previousSession = session;
            previousPrompt = prompt;
            sample.str("");
            std::istringstream words(prompt);
            int count = 0;
            for (std::string token; words >> token;) ++count;
            index = count == 12 ? 0 : -1;
        }
        const auto& points = row.at("data");
        // An interruption invalidates the entire sample. Never stitch
        // retries or fragments from different prompts into a sentence.
        if (index < 0 || i != index || session != previousSession || prompt != previousPrompt || points.empty()) {
            index = -1;
            continue;
        }
        auto word = target(row);
        if (word.empty()) {
            index = -1;
            continue;
        }
        const auto profile = profiles.emplace(session, profiles.size()).first->second;
        sample << profile << '\t' << word;
        stroke(sample, points);
        if (++index == 12) {
            std::cout << sample.str();
            written = true;
            index = -1;
        }
    }
    return written ? 0 : 1;
}

// Export an anonymised integration sample from the MIT dev set. No session IDs or sentences.
int main(int argc, char** argv) {
    if (argc != 2 && argc != 3) return 2;
    std::ifstream input(argv[1]);
    if (argc == 3 && std::string(argv[2]) == "--words") return words(input);
    if (argc == 3 && std::string(argv[2]) == "--profiles") return words(input, true);
    if (argc == 3) return std::string(argv[2]) == "--sentences" ? sentences(input) : 2;
    std::string line;
    int written = 0;
    while (written < 32 && std::getline(input, line)) {
        auto row = nlohmann::json::parse(line);
        const auto word = row.at("word").get<std::string>();
        const auto& points = row.at("data");
        if (word.size() < 3 || word.size() > 10 || row["word_idx"] != 0 || points.size() < 3) continue;
        if (!std::all_of(word.begin(), word.end(), [](unsigned char c) { return std::isalpha(c); })) continue;
        const double t0 = points.front().at("t");
        std::cout << word;
        for (const auto& point : points) {
            std::cout << '\t' << point.at("x").get<float>() << ',' << point.at("y").get<float>()
                      << ',' << point.at("t").get<double>() - t0;
        }
        std::cout << '\n';
        ++written;
    }
    return written == 32 ? 0 : 1;
}
