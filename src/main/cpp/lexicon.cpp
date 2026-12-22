// SPDX-License-Identifier: GPL-3.0-only
#include "lexicon.hpp"
#include <algorithm>
#include <array>
#include <charconv>
#include <stdexcept>
#include <zlib.h>

namespace dboard {

static char fold(char c) {
    return c >= 'A' && c <= 'Z' ? static_cast<char>(c + 32) : c;
}

std::string lower(std::string_view value) {
    std::string result(value);
    std::transform(result.begin(), result.end(), result.begin(), fold);
    return result;
}

std::string letters(std::string_view value) {
    std::string result;
    for (size_t i = 0; i < value.size(); ++i) {
        const auto c = fold(value[i]);
        if (c >= 'a' && c <= 'z') result.push_back(c);
        else if (c == '-' && i > 0 && i + 1 < value.size() &&
                 value[i - 1] != '-' && value[i - 1] != '\'' && value[i + 1] != '\'') continue;
        else if (c != '\'') return {};
    }
    return result;
}

std::string inflateAsset(std::string_view gzip) {
    constexpr size_t limit = 32 * 1024 * 1024;
    if (gzip.empty() || gzip.size() > limit) throw std::runtime_error("Bad dictionary size");
    z_stream stream{};
    stream.next_in = reinterpret_cast<Bytef*>(const_cast<char*>(gzip.data()));
    stream.avail_in = gzip.size();
    if (inflateInit2(&stream, 16 + MAX_WBITS) != Z_OK) throw std::runtime_error("zlib init");
    struct End { z_stream* s; ~End() { inflateEnd(s); } } cleanup{&stream};
    std::string out;
    std::array<char, 65536> buf;
    int status;
    do {
        stream.next_out = reinterpret_cast<Bytef*>(buf.data());
        stream.avail_out = buf.size();
        status = inflate(&stream, Z_NO_FLUSH);
        out.append(buf.data(), buf.size() - stream.avail_out);
        if (out.size() > limit) throw std::runtime_error("Dictionary too large");
    } while (status == Z_OK);
    if (status != Z_STREAM_END) throw std::runtime_error("Corrupt dictionary");
    return out;
}

Lexicon::Id Lexicon::child(Id parent, int letter) const {
    for (Id i = nodes_[parent].child; i; i = nodes_[i].sibling) {
        if (nodes_[i].letter == letter) return i;
    }
    return 0;
}

Lexicon::Id Lexicon::ensureChild(Id parent, int letter) {
    if (const Id existing = child(parent, letter)) return existing;
    const Id index = nodes_.size();
    Node n;
    n.letter = letter;
    n.depth = nodes_[parent].depth + 1;
    n.sibling = nodes_[parent].child;
    nodes_.push_back(n);
    nodes_[parent].child = index;
    ++nodes_[parent].count;
    return index;
}

void Lexicon::add(std::string_view word, int frequency) {
    if (packed_) throw std::logic_error("Cannot change a packed dictionary");
    if (word.empty() || word.size() > 40 || frequency <= 0 || frequency > 255) return;
    const auto path = letters(word);
    if (path.empty()) return;
    Id id = 0;
    for (char c : path) {
        id = ensureChild(id, c - 'a');
        nodes_[id].maxFreq = std::max<int>(nodes_[id].maxFreq, frequency);
    }
    // Retain distinct forms on the same path, e.g. "shell" and "she'll".
    Id* link = &nodes_[id].form;
    while (*link && forms_[*link].frequency >= frequency) link = &forms_[*link].next;
    const Id offset = words_.size();
    words_.append(word);
    words_ += '\0';
    const Id next = *link;
    *link = forms_.size();
    forms_.push_back({offset, next, frequency});
}

void Lexicon::load(std::string_view combined, bool alternatives) {
    nodes_.reserve(440000);
    forms_.reserve(165000);
    words_.reserve(1600000);
    std::string key;
    while (!combined.empty()) {
        const auto end = combined.find('\n');
        auto row = combined.substr(0, end);
        combined.remove_prefix(end == std::string_view::npos ? combined.size() : end + 1);
        if (!key.empty() && row.substr(0, 11) == "  shortcut=") {
            const auto sep = row.find(",f=whitelist");
            if (sep != std::string_view::npos) shortcuts_.emplace(key, row.substr(11, sep - 11));
        }
        key.clear();
        if (row.substr(0, 6) != " word=") continue;
        row.remove_prefix(6);
        const auto sep = row.find(",f=");
        if (sep == std::string_view::npos) continue;
        int frequency = 0;
        auto parsed = std::from_chars(row.data() + sep + 3, row.data() + row.size(), frequency);
        if (parsed.ec != std::errc{}) continue;
        // Some source entries have their frequency zeroed for content.
        // Recover the corpus weight or use the ordinary correction threshold.
        if (frequency == 0 && (row.find("possibly_offensive=true") != std::string_view::npos ||
                               row.find("flags=offensive") != std::string_view::npos ||
                               row.find(":offensive") != std::string_view::npos)) {
            constexpr std::string_view marker = ",originalFreq=";
            const auto pos = row.find(marker);
            if (pos != std::string_view::npos)
                std::from_chars(row.data() + pos + marker.size(), row.data() + row.size(), frequency);
            if (frequency <= 0) frequency = 75;
        }
        const auto word = row.substr(0, sep);
        if (row.find("not_a_word=true") != std::string_view::npos) {
            key = lower(word);
        } else if (frequency <= 0) {
            excluded_.insert(lower(word));
        } else {
            add(word, frequency);
        }
    }
    if (size() == 0) throw std::runtime_error("No dictionary entries");
    packChildren(alternatives);
}

// The decoder asks for each numbered child in turn. Store siblings consecutively
// for O(1) access. A second terminal lets the context model choose, for example,
// "she'll" or "shell" on one path. Tap search visits both forms on the primary
// node and follows only the original sibling chain.
void Lexicon::packChildren(bool alternatives) {
    std::vector<Node> packed;
    packed.reserve(nodes_.size() + (alternatives ? forms_.size() / 8 : 0));
    packed.push_back(nodes_[0]);
    for (Id parent = 0; parent < packed.size(); ++parent) {
        Id old = packed[parent].child;
        if (!old) continue;
        const Id first = packed.size();
        packed[parent].child = first;
        while (old) {
            auto node = nodes_[old];
            old = node.sibling;
            node.sibling = old ? packed.size() + 1 : 0;
            packed.push_back(node);
        }
        if (!alternatives) continue;
        const Id end = packed.size();
        // Keep within one alphabet's worth of expansions per beam item.
        for (Id i = first; i < end && packed[parent].count < 26; ++i) {
            const auto primary = packed[i].form;
            const auto other = forms_[primary].next;
            if (!other || lower(text(other)) == lower(text(primary))) continue;
            Node terminal;
            terminal.letter = packed[i].letter;
            terminal.depth = packed[i].depth;
            terminal.form = other;
            terminal.maxFreq = forms_[other].frequency;
            packed.push_back(terminal);
            ++packed[parent].count;
        }
    }
    nodes_.swap(packed);
    packed_ = true;
}

Lexicon::Id Lexicon::swipeChild(Id parent, Id index) const {
    const auto& node = nodes_[parent];
    if (index >= node.count) return 0;
    if (packed_) return node.child + index;
    auto id = node.child;
    while (index--) id = nodes_[id].sibling;
    return id;
}

void Lexicon::clear() {
    packed_ = false;
    forms_.assign(1, {});
    nodes_.assign(1, {});
    words_.assign(1, '\0');
    excluded_.clear();
    shortcuts_.clear();
}

bool Lexicon::excluded(std::string_view word) const {
    // An excluded case variant must not veto an available spelling.
    return excluded_.count(std::string(word)) != 0 && !match(word);
}

std::string Lexicon::shortcut(const std::string& typed) const {
    const auto item = shortcuts_.find(typed);
    return item == shortcuts_.end() ? std::string() : item->second;
}

Lexicon::Id Lexicon::find(std::string_view word) const {
    Id id = 0;
    for (char c : word) {
        if (c == '\'' || c == '-') continue;
        const int index = fold(c) - 'a';
        if (index < 0 || index >= 26) return 0;
        id = child(id, index);
        if (!id) return 0;
    }
    return id;
}

Lexicon::Id Lexicon::match(std::string_view word) const {
    for (auto i = nodes_[find(word)].form; i; i = forms_[i].next) {
        if (lower(text(i)) == lower(word)) return i;
    }
    return 0;
}

namespace {
const Lexicon& lex(void* p) { return *static_cast<Lexicon*>(p); }
using Id = Lexicon::Id;
const ITrieVTable table{
    [](void*) { return 26; },
    [](void*) -> Id { return 0; },
    [](void* p, Id i) -> int { return i ? lex(p).node(i).letter : -1; },
    [](void* p, Id i) -> Id { return lex(p).node(i).count; },
    [](void* p, Id i, Id n) { return lex(p).swipeChild(i, n); },
    [](void* p, Id i) { return lex(p).node(i).form != 0; },
    [](void* p, Id i) -> float { return lex(p).form(lex(p).node(i).form).frequency; },
    [](void* p, Id i) -> uint16_t { return lex(p).node(i).depth; },
    [](void* p, Id i) { return lex(p).text(lex(p).node(i).form); },
    [](void*) {}
};
}

Lexicon::Lexicon() : trie_{this, &table} {}
}
