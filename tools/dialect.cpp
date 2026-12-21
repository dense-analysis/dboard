// SPDX-License-Identifier: GPL-3.0-only
// Add the other English dialect without letting it override the local spelling.
#include "lexicon.hpp"
#include <algorithm>
#include <cctype>
#include <fstream>
#include <iostream>
#include <set>
#include <stdexcept>

using namespace dboard;

static std::string content(std::string file) {
    std::ifstream stream(file);
    return inflateAsset(std::string(std::istreambuf_iterator<char>{stream}, {}));
}

static bool acceptable(const Lexicon& dictionary, const std::string& word, const std::string& path) {
    return !dictionary.node(dictionary.find(path)).form && !dictionary.excluded(word) &&
           dictionary.shortcut(word).empty();
}

int main(int argc, char** argv) {
    if (argc < 3 || argc > 6) {
        std::cerr << "dialect PRIMARY.gz SECONDARY.gz [spellings.tsv [min_count [cspell-dir]]] > combined.txt\n";
        return 2;
    }
    auto raw = content(argv[1]);
    Lexicon primary, secondary;
    primary.load(raw);
    secondary.load(content(argv[2]));
    if (!raw.empty() && raw.back() != '\n') raw += '\n';
    std::cout << "# DBoard. Modified AOSP language data. See LatinIME.txt.\n" << raw;
    std::set<std::string> seen;
    for (Lexicon::Id form = 1; form <= secondary.size(); ++form) {
        const auto word = secondary.text(form);
        auto key = lower(word);
        if (primary.match(key) || primary.excluded(key) || !primary.shortcut(key).empty()) continue;
        if (seen.insert(key).second) {
            const int weight = std::clamp(secondary.form(form).frequency - 30, 5, 68);
            std::cout << " word=" << word << ",f=" << weight << '\n';
        }
    }
    std::cerr << "Added " << seen.size() << " spellings\n";
    if (argc == 3) return 0;

    std::ifstream supplement(argv[3]);
    if (!supplement) return 3;
    const int minCount = argc >= 5 ? std::stoi(argv[4]) : 2;
    auto add = [&](const std::string& original, int weight) {
        const auto key = lower(original);
        const auto path = letters(key);
        if (path.empty() || !acceptable(primary, key, path) || !acceptable(secondary, key, path)) return;
        if (seen.insert(path).second) std::cout << " word=" << original << ",f=" << weight << '\n';
    };
    // Read the plain word lists only. No CSpell software is used at build or run time.
    if (argc == 6) {
        const std::string dir = argv[5];
        std::cout << "# Additional technical terms and names. See CSpell.txt.\n";
        auto read = [&](const std::string& name, int minimum, int weight) {
            std::ifstream file(dir + "/" + name + ".txt");
            if (!file) throw std::runtime_error("Missing CSpell input " + name);
            std::string line;
            while (std::getline(file, line)) {
                if (line.size() < static_cast<size_t>(minimum) || line.size() > 22) continue;
                if (std::all_of(line.begin(), line.end(), [](unsigned char c) { return std::isalpha(c); })) {
                    add(line, weight);
                }
            }
        };
        const auto prior = seen.size();
        read("software-terms/dict/computing-acronyms", 4, 52);
        read("software-terms/dict/software-tools", 4, 54);
        read("companies/dict/companies", 5, 54);
        read("software-terms/dict/softwareTerms", 4, 48);
        read("people-names/dict/people-names", 5, 34);
        std::cerr << "Added " << seen.size() - prior << " technical terms and names\n";
    }
    std::cout << "# DBoard supplemental words from training data. See FUTO-corpus.txt.\n";
    const auto prior = seen.size();
    int count;
    std::string word;
    while (supplement >> word >> count) {
        if (count < minCount || word.size() < 5 || word.size() > 23) continue;
        // Cap new entries below the automatic correction threshold.
        int weight = 34;
        for (int n = count; n >= 2 && weight < 68; n /= 2) weight += 5;
        add(word, std::min(68, weight));
    }
    std::cerr << "Added " << seen.size() - prior << " supplementary entries\n";
}
