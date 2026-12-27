// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "lexicon.hpp"
#include <unordered_map>

namespace dboard {
struct Suggestions {
    bool known = false;
    bool excluded = false;
    std::string correction;
    std::vector<std::string> choices;
};

// Only aggregate deviations live as long as the open dictionary.
class TapBias {
public:
    bool accept(const Lexicon& dictionary, const std::string& input,
                const std::string& choice, const std::vector<float>& offsets);
    std::vector<float> adjusted(const std::vector<float>& offsets) const;

private:
    float count = 0, x = 0, y = 0;
};

class Language {
public:
    Lexicon dictionary;
    Lexicon personal;
    TapBias taps;
    // One likely successor, for the duration of a single FUTO beam search.
    Lexicon preferred;

    void loadContext(std::string_view counts);
    bool follows(const std::string& prior, uint32_t form) const;
    float swipePrior(const std::string& prior, const std::string& last, const std::string& word) const;
    void promoteCompletions(Suggestions& result, const std::string& input, bool usePersonal,
                            const std::vector<std::string>& candidates) const;
    Suggestions suggest(const std::string& input, const std::string& prior,
                        const std::string& last, const std::vector<float>& offsets,
                        bool usePersonal = true,
                        const std::vector<std::string>& neural = {},
                        const std::vector<float>& logits = {}) const;

private:
    struct Next {
        uint32_t word;
        int count;
    };
    std::unordered_map<std::string, std::vector<Next>> context;
    std::vector<std::pair<std::string, float>> predictions(
        const std::string& prior, const std::string& last, bool nextWord) const;
};
}
