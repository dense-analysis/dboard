// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include "third_party/itrie.h"
#include <string>
#include <string_view>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace dboard {

std::string lower(std::string_view value);
std::string letters(std::string_view value);
std::string inflateAsset(std::string_view gzip);

class Lexicon {
public:
    using Id = uint32_t;
    struct Node {
        Id child = 0, sibling = 0, form = 0;
        uint8_t letter = 0, depth = 0, count = 0, maxFreq = 0;
    };
    struct Form {
        Id offset, next;
        int frequency;
    };

    Lexicon();
    Lexicon(const Lexicon&) = delete;
    Lexicon& operator=(const Lexicon&) = delete;
    void load(std::string_view combined, bool alternatives = true);
    void clear();
    bool excluded(std::string_view lowerCase) const;
    std::string shortcut(const std::string& typed) const;
    void add(std::string_view word, int frequency);
    Id find(std::string_view word) const;
    Id match(std::string_view word) const;
    Id swipeChild(Id parent, Id index) const;
    const Node& node(Id id) const { return nodes_[id]; }
    const Form& form(Id id) const { return forms_[id]; }
    const char* text(Id form) const { return words_.data() + forms_[form].offset; }
    ITrie* api() { return &trie_; }
    size_t size() const { return forms_.size() - 1; }

private:
    Id child(Id parent, int letter) const;
    Id ensureChild(Id parent, int letter);
    void packChildren(bool alternatives);
    bool packed_ = false;
    std::vector<Node> nodes_{Node{}};
    std::vector<Form> forms_{Form{}};
    std::string words_ = std::string(1, '\0');
    std::unordered_set<std::string> excluded_;
    std::unordered_map<std::string, std::string> shortcuts_;
    ITrie trie_;
};
}
