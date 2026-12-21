// SPDX-License-Identifier: GPL-3.0-only
#include "lexicon.hpp"
#include <nlohmann/json.hpp>
#include <algorithm>
#include <fstream>
#include <iostream>
#include <map>
#include <set>
#include <vector>

using namespace dboard;
using Counts = std::map<std::string, std::map<std::string, int>>;

// Surface forms are separate from the context tokens. Preserve case and interior hyphens.
static void indexSpellings(Counts& spellings, const std::string& text) {
    std::string word;
    auto letter = [](unsigned char c) { return std::isalpha(c); };
    for (size_t i = 0; i <= text.size(); ++i) {
        const char c = i == text.size() ? '\0' : text[i];
        const bool join = (c == '-' || c == '\'') && !word.empty() && i + 1 < text.size() && letter(text[i + 1]);
        if (letter(c) || join) {
            word += c;
        } else {
            if (word.size() >= 4 && word.size() <= 32) ++spellings[lower(word)][word];
            word.clear();
        }
    }
}

static void countSentence(Counts& counts, const std::string& text, int weight) {
    std::string first, prev = "^", word;
    for (size_t i = 0; i <= text.size(); ++i) {
        char c = i == text.size() ? '.' : text[i];
        if (std::isalpha(static_cast<unsigned char>(c)) || (c == '\'' && !word.empty())) {
            word += c;
            continue;
        }
        if (word.empty()) continue;
        if (word.back() == '\'') word.pop_back();
        word = lower(word);
        if (word.size() < 32 && !word.empty()) {
            counts[prev][word] += weight;
            if (!first.empty()) counts[first + " " + prev][word] += weight;
        }
        first = prev;
        prev = word;
        word.clear();
    }
}

int main(int argc, char** argv) {
    if (argc < 4 || argc > 5) {
        std::cerr << "train CC0.tsv train.jsonl held-out.tsv [spellings.tsv] > context.tsv\n";
        return 2;
    }
    std::ifstream conversations(argv[1]), swipes(argv[2]);
    std::ofstream heldOut(argv[3]);
    if (!conversations || !swipes || !heldOut) return 3;
    std::string row;
    Counts counts, spellings;
    auto observe = [&](const std::string& text, int weight) {
        countSentence(counts, text, weight);
        if (argc == 5) indexSpellings(spellings, text);
    };
    std::set<std::string> unique;
    while (std::getline(conversations, row)) {
        const auto start = row.find("\teng\t");
        if (start == std::string::npos) continue;
        std::string line = row.substr(start + 5, row.find('\t', start + 5) - start - 5);
        if (!unique.insert(line).second) continue;
        if (std::stoull(row) % 10 == 0) heldOut << line << '\n';
        else observe(line, 2);
    }
    while (std::getline(swipes, row)) {
        if (row.find("\"word_idx\":0,") == std::string::npos) continue;
        auto sample = nlohmann::json::parse(row);
        if (sample.at("word_idx") != 0 || !sample["sentence"].is_string()) continue;
        const std::string line = sample["sentence"];
        if (unique.insert(line).second) observe(line, 1);
    }
    if (argc == 5) {
        std::ofstream out(argv[4]);
        for (const auto& [key, variants] : spellings) {
            std::string best;
            int total = 0, highest = 0;
            for (const auto& [word, count] : variants) {
                if (count >= highest) { highest = count; best = word; }
                total += count;
            }
            out << best << '\t' << total << '\n';
        }
        if (!out) return 4;
    }
    std::cerr << "Unique prompts (including held out): " << unique.size() << '\n';
    for (const auto& [context, words] : counts) {
        std::vector<std::pair<int, std::string>> top;
        for (const auto& [word, count] : words) {
            if (count >= 3) top.emplace_back(-count, word);
        }
        std::sort(top.begin(), top.end());
        if (top.size() > 32) top.resize(32);
        for (const auto& [count, word] : top) std::cout << context << '\t' << word << '\t' << -count << '\n';
    }
}
