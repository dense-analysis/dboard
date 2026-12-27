// SPDX-License-Identifier: GPL-3.0-only
#include "language.hpp"
#include <algorithm>
#include <array>
#include <charconv>
#include <cmath>
#include <limits>

namespace dboard {
namespace {
constexpr size_t MaxLetters = 32;
constexpr float RowBias = .16f;
using Hints = std::vector<std::pair<std::string, float>>;

struct Point {
    float x, y;
};

std::array<Point, 26> positions() {
    std::array<Point, 26> result{};
    const std::array<std::string, 3> rows{"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    for (int y = 0; y < 3; ++y) {
        for (size_t x = 0; x < rows[y].size(); ++x) {
            result[rows[y][x] - 'a'] = {x + (10 - rows[y].size()) * .5f, static_cast<float>(y)};
        }
    }
    return result;
}

float substitution(int pressed, int expected, Point offset) {
    if (pressed == expected) return 0;
    static const auto keys = positions();
    const float dx = keys[pressed].x - keys[expected].x;
    const float dy = keys[pressed].y - keys[expected].y;
    // Compare squared distances to the alternative and the key that was hit.
    // Measured phone taps spread less in row units than in letter widths.
    const float horizontal = dx * (dx + 2 * offset.x);
    const float vertical = dy * (dy + 2 * (offset.y - RowBias));
    return std::clamp(.065f + .63f * (horizontal + 1.85f * vertical), .11f, 1.70f);
}

struct Candidate {
    std::string word;
    float score, edits;
    int freq;
    bool completion;
};

struct Search {
    const Hints& hints;
    const std::string& typed;
    std::string query;
    // Each trie depth reuses the same substitution costs thousands of times.
    using Row = std::array<float, MaxLetters + 1>;
    std::array<Row, 26> replacements;
    std::vector<Candidate> ranked;
    const Lexicon* dict = nullptr;
    bool user = false;
    float limit;

    Search(const Hints& hints, const std::string& typed, const std::vector<float>& offsets)
        : hints(hints), typed(typed), query(letters(typed)),
          limit(query.size() < 4 ? 1.01f : (query.size() < 6 ? 1.52f : 2.05f)) {
        if (query.size() < 2) return;
        for (size_t i = 0; i < query.size(); ++i) {
            const Point offset = offsets.size() == 2 * query.size()
                ? Point{offsets[2 * i], offsets[2 * i + 1]} : Point{};
            for (int ch = 0; ch < 26; ++ch) {
                replacements[ch][i] = substitution(query[i] - 'a', ch, offset);
            }
        }
    }

    float contextBonus(std::string_view word) const {
        for (const auto& [hint, score] : hints) {
            if (hint == word) return score;
        }
        return 0;
    }

    void offer(Candidate candidate) {
        if (ranked.size() >= 8 && candidate.score <= ranked.back().score) return;
        for (auto it = ranked.begin(); it != ranked.end(); ++it) {
            if (it->word == candidate.word) {
                if (it->score >= candidate.score) return;
                ranked.erase(it);
                break;
            }
        }
        auto where = std::find_if(ranked.begin(), ranked.end(), [&](const Candidate& c) {
            return candidate.score > c.score;
        });
        ranked.insert(where, std::move(candidate));
        if (ranked.size() > 8) ranked.pop_back();
    }

    void visit(Lexicon::Id id, float edits, bool prefix) {
        for (auto form = dict->node(id).form; form; form = dict->form(form).next) {
            const char* word = dict->text(form);
            const int freq = dict->form(form).frequency;
            float score = freq * .017f + contextBonus(word) + (user ? .75f : 0.f);
            if (prefix) {
                const int extra = dict->node(id).depth - query.size();
                score -= .14f * extra + .54f;
            } else {
                score -= 2.45f * edits;
            }
            if (typed.find('\'') != std::string::npos && lower(word) != typed) score -= 1.0f;
            if (edits == 0 && !prefix) score += 2.0f;
            offer({word, score, edits, freq, prefix});
        }
    }

    void complete(Lexicon::Id root) {
        for (auto id = dict->node(root).child; id; id = dict->node(id).sibling) {
            const auto& n = dict->node(id);
            if (n.depth > query.size() + 12) continue;
            const float upper = n.maxFreq * .017f - .14f * (n.depth - query.size()) -
                .54f + (user ? .75f : 0.f);
            // Contextual completions are also tested directly in run().
            if (ranked.size() >= 8 && upper < ranked.back().score) continue;
            visit(id, 0, true);
            complete(id);
        }
    }

    void edits(Lexicon::Id parent, const Row& previous, const Row* before) {
        for (auto id = dict->node(parent).child; id; id = dict->node(id).sibling) {
            const auto& n = dict->node(id);
            const char ch = static_cast<char>('a' + n.letter);
            const char prev = static_cast<char>('a' + dict->node(parent).letter);
            const float insert = parent && prev == ch ? .55f : .95f;
            Row row;
            row[0] = previous[0] + insert;
            float minimum = row[0];
            for (size_t j = 1; j <= query.size(); ++j) {
                const auto i = j - 1;
                const float replace = replacements[n.letter][i];
                const float erase = i && query[i] == query[i - 1] ? .50f : .93f;
                float cost = std::min({previous[j] + insert, row[i] + erase, previous[i] + replace});
                if (before && i && query[i - 1] == ch && query[i] == prev) {
                    cost = std::min(cost, (*before)[i - 1] + .54f);
                }
                row[j] = cost;
                minimum = std::min(minimum, cost);
            }
            if (minimum > limit) continue;
            if (row[query.size()] <= limit) visit(id, row[query.size()], false);
            if (n.child && n.depth <= query.size() + 2) edits(id, row, &previous);
        }
    }

    void run(const Lexicon& source, bool personal) {
        dict = &source;
        user = personal;
        const auto id = dict->find(query);
        if (id) {
            visit(id, 0, false);
            complete(id);
        }
        for (const auto& [hint, score] : hints) {
            const auto path = letters(hint);
            if (path.size() <= query.size() || path.compare(0, query.size(), query)) continue;
            const auto matched = dict->find(path);
            if (matched) visit(matched, 0, true);
        }
        // Fuzzy matches to names crowd out unrelated spelling corrections.
        if (personal || query.size() < 2) return;
        Row initial;
        for (size_t i = 0; i <= query.size(); ++i) initial[i] = i * .93f;
        edits(0, initial, nullptr);
    }

    void split(const Language& language) {
        if (query.size() < 4 || query != typed) return;
        const auto& base = language.dictionary;
        for (size_t i = 1; i + 1 < query.size(); ++i) {
            const auto a = base.match(query.substr(0, i));
            const auto b = base.match(query.substr(i));
            if (!a || !b) continue;
            const auto freq = std::min(base.form(a).frequency, base.form(b).frequency);
            if (freq < 80) continue;
            const bool likely = language.follows(query.substr(0, i), b);
            if (!likely && freq < 120) continue;
            const auto score = freq * .017f - (likely ? .7f : 1.6f) + contextBonus(base.text(a));
            offer({std::string(base.text(a)) + " " + base.text(b), score, .62f, freq, false});
        }
    }

    std::string correction(bool known, const std::string& raw) const {
        if (typed == "i" && raw == "i") return "I";
        if (known || ranked.empty() || raw != typed || typed.find('\'') != std::string::npos) return {};
        const auto& best = ranked.front();
        if (best.completion || (best.word.front() >= 'A' && best.word.front() <= 'Z' &&
            best.word.substr(0, 2) != "I'")) return {};
        if (best.edits == 0 && best.freq >= 75) return best.word;
        const float lead = ranked.size() > 1 ? best.score - ranked[1].score : 10.f;
        if (typed.size() == 2 && best.word.size() == 2 && best.freq >= 150 &&
            best.edits <= .48f && lead >= .75f) return best.word;
        if (typed.size() < 3 || best.freq < 75) return {};
        if (best.word.size() == typed.size() && typed.size() >= 4 && best.freq >= 116 &&
            best.edits <= 1.86f && lead >= .82f) return best.word;
        if (best.edits > (typed.size() < 6 ? 1.f : 1.55f)) return {};
        if (best.word.find(' ') != std::string::npos && lead < .80f) return {};
        if (best.edits > .7f && (lead < .38f || best.score < -.35f)) return {};
        if (best.edits > .7f && typed.size() < 5 && best.word.size() < typed.size()) return {};
        if (best.edits > .7f && typed.size() < 5 && lead < .80f) return {};
        if (lead < .43f || (typed.size() == 3 && best.freq < 140)) return {};
        return best.word;
    }
};
}

bool TapBias::accept(const Lexicon& dictionary, const std::string& input,
                     const std::string& choice, const std::vector<float>& offsets) {
    if (input.size() < 2 || input.size() > MaxLetters || input.size() != choice.size() ||
        offsets.size() != input.size() * 2) return false;
    const auto typed = lower(input), target = lower(choice);
    if (typed == target || letters(typed) != typed || letters(target) != target ||
        !dictionary.match(target) || dictionary.excluded(target)) return false;
    static const auto keys = positions();
    float sx = 0, sy = 0;
    for (size_t i = 0; i < typed.size(); ++i) {
        const auto a = keys[typed[i] - 'a'], b = keys[target[i] - 'a'];
        const float dx = offsets[2 * i], dy = offsets[2 * i + 1];
        // Reject the whole alignment if a key is too far away, a tap is
        // missing or the input came from an accessibility click.
        if (std::abs(a.x - b.x) > 1.f || std::abs(a.y - b.y) > 1.f ||
            !(std::abs(dx) <= .6f && std::abs(dy) <= .6f) || (dx == 0 && dy == 0)) return false;
        sx += a.x - b.x + dx;
        sy += a.y - b.y + dy - RowBias;
    }
    if (count >= 512.f) {
        count *= .5f;
        x *= .5f;
        y *= .5f;
    }
    count += typed.size();
    x += sx;
    y += sy;
    return true;
}

std::vector<float> TapBias::adjusted(const std::vector<float>& offsets) const {
    if (count == 0 || offsets.size() < 4 || offsets.size() % 2) return {};
    const float dx = std::clamp(x / (count + 50.f), -.15f, .15f);
    const float dy = std::clamp(y / (count + 50.f), -.15f, .15f);
    if (std::max(std::abs(dx), std::abs(dy)) < .01f) return {};
    auto result = offsets;
    for (size_t i = 0; i < result.size(); i += 2) {
        if (result[i] == 0 && result[i + 1] == 0) return {};
        result[i] -= dx;
        result[i + 1] -= dy;
    }
    return result;
}

void Language::loadContext(std::string_view counts) {
    context.clear();
    while (!counts.empty()) {
        const auto end = counts.find('\n');
        auto line = counts.substr(0, end);
        counts.remove_prefix(end == std::string_view::npos ? counts.size() : end + 1);
        const auto first = line.find('\t'), last = line.rfind('\t');
        if (first == last) continue;
        const auto word = dictionary.match(line.substr(first + 1, last - first - 1));
        if (!word) continue;
        int freq = 0;
        std::from_chars(line.data() + last + 1, line.data() + line.size(), freq);
        if (freq > 0) context[std::string(line.substr(0, first))].push_back({word, freq});
    }
}

bool Language::follows(const std::string& prior, uint32_t form) const {
    auto it = context.find(prior);
    if (it == context.end()) return false;
    return std::any_of(it->second.begin(), it->second.end(),
                       [form](auto candidate) { return candidate.word == form; });
}

// Independent evidence from the bundled sentence counts. Back off to
// the shorter history without counting a phrase again as a bigram.
float Language::swipePrior(const std::string& prior, const std::string& last, const std::string& word) const {
    const auto form = dictionary.match(lower(word));
    if (!form) return 0.f;
    const auto strength = [&](const std::string& key) {
        const auto it = context.find(key);
        if (it == context.end()) return 0.f;
        for (const auto& next : it->second) {
            if (next.word == form) return std::log1p(static_cast<float>(next.count));
        }
        return 0.f;
    };
    // Without preceding words the context model is inactive. Give
    // common spellings a little more weight, centring on the personal
    // trie frequency so an absent (often personal) word stays neutral.
    if (last.empty()) return .075f * strength("^") + .006f * (dictionary.form(form).frequency - 140);
    const auto phrase = (prior.empty() ? "^" : lower(prior)) + " " + lower(last);
    return std::min(1.4f, std::max(.16f * strength(lower(last)), .35f * strength(phrase)));
}

Hints Language::predictions(const std::string& prior, const std::string& last, bool nextWord) const {
    Hints result;
    auto append = [&](const std::string& key, bool phrase) {
        auto found = context.find(key);
        if (found == context.end()) return;
        // Discount sparse two-word rows. Eight extra observations keep a
        // single rare successor from getting all the probability mass.
        float total = 8.f;
        if (nextWord && phrase) {
            for (auto next : found->second) total += next.count;
        }
        for (auto next : found->second) {
            const auto* word = dictionary.text(next.word);
            if (word[0] >= 'A' && word[0] <= 'Z' && word[0] != 'I') continue;
            if (std::none_of(result.begin(), result.end(), [&](const auto& item) { return item.first == word; })) {
                if (nextWord) {
                    result.emplace_back(word, phrase ? next.count / total : 0.f);
                } else {
                    const auto strength = (phrase ? 2.f : 0.f) + std::log1p(static_cast<float>(next.count));
                    result.emplace_back(word, std::min(1.4f, .18f * strength));
                }
            }
            if (result.size() >= 24) break;
        }
    };
    if (!last.empty()) append((prior.empty() ? "^" : prior) + " " + last, true);
    append(last.empty() ? "^" : last, false);
    return result;
}

static Hints allowed(const Lexicon& dictionary, const std::vector<std::string>& neural,
                     const std::vector<float>& logits) {
    Hints result;
    for (size_t i = 0; i < neural.size(); ++i) {
        const auto key = lower(neural[i]);
        const auto form = dictionary.match(key);
        if (!form || dictionary.excluded(key)) continue;
        const auto word = dictionary.text(form);
        if (std::none_of(result.begin(), result.end(), [&](const auto& item) { return item.first == word; })) {
            result.emplace_back(word, logits.size() == neural.size() ? logits[i] : 0.f);
        }
    }
    return result;
}

// The language model is queried once per context. A likely next token
// can also disambiguate nearby spellings of a partially typed word.
static void extendHints(Hints& hints, const Hints& neural) {
    for (size_t i = 0; i < neural.size(); ++i) {
        const auto& word = neural[i].first;
        const auto boost = 1.25f / (1.f + .20f * i);
        auto hit = std::find_if(hints.begin(), hints.end(), [&](const auto& item) { return item.first == word; });
        if (hit == hints.end()) hints.emplace_back(word, boost);
        else hit->second = std::min(2.f, hit->second + boost);
    }
}

// FUTO returns logits. Use the likelihood relative to the leading
// allowed word, never the absolute score. Keep reciprocal ranks as a
// fallback if the model provided no usable score differences.
static std::vector<std::string> combine(const Hints& local, const Hints& neural) {
    const bool scored = neural.size() >= 2 && neural.front().second > neural.back().second &&
        std::all_of(neural.begin(), neural.end(), [](const auto& x) { return std::isfinite(x.second); }) &&
        std::is_sorted(neural.begin(), neural.end(), [](const auto& a, const auto& b) {
            return a.second > b.second;
        });
    Hints scores;
    auto find = [&](const std::string& word) {
        return std::find_if(scores.begin(), scores.end(), [&](const auto& pair) { return pair.first == word; });
    };
    for (const auto& [word, logit] : neural) {
        const auto relative = scored ? std::exp(logit - neural.front().second) : 0.f;
        scores.emplace_back(word, 1.f / (scores.size() + 1) + relative);
    }
    for (size_t i = 0; i < std::min<size_t>(local.size(), 6); ++i) {
        const auto& word = local[i].first;
        const float rank = 1.f / (i + 1) + (scored ? 5.f * local[i].second : 0.f);
        auto entry = find(word);
        if (entry != scores.end()) entry->second += rank;
        else scores.emplace_back(word, rank);
    }
    std::stable_sort(scores.begin(), scores.end(), [](auto& a, auto& b) { return a.second > b.second; });
    std::vector<std::string> result;
    for (size_t i = 0; i < std::min<size_t>(scores.size(), 6); ++i) result.push_back(scores[i].first);
    return result;
}

// Condition the cached predictions on the literal prefix. Only reorder
// completion slots. Once two letters have been tapped, a non-prefix match
// may be a spelling fix and must stay reachable in its original slot.
void Language::promoteCompletions(Suggestions& result, const std::string& input, bool usePersonal,
                                  const std::vector<std::string>& candidates) const {
    if (input.empty() || input.size() > MaxLetters || result.excluded ||
        !result.correction.empty() || candidates.empty()) return;
    const auto typed = lower(input);
    if (letters(typed).empty()) return;
    auto extends = [&](const std::string& key) {
        return key.size() > typed.size() && key.compare(0, typed.size(), typed) == 0;
    };
    auto replaceable = [&](const std::string& word) {
        const auto key = lower(word);
        return (typed.size() == 1 || extends(key)) && !(usePersonal && personal.match(key));
    };
    std::vector<std::string> next;
    auto offer = [&](const std::string& word) {
        if (std::find(next.begin(), next.end(), word) == next.end()) next.push_back(word);
    };
    for (const auto& candidate : candidates) {
        const auto key = lower(candidate);
        if (!extends(key) || dictionary.excluded(key) || (usePersonal && personal.match(key))) continue;
        const auto form = dictionary.match(key);
        if (form) offer(dictionary.text(form));
        if (next.size() == 2) break;
    }
    if (next.empty()) return;
    for (const auto& word : result.choices) if (replaceable(word)) offer(word);
    auto candidate = next.begin();
    for (auto& word : result.choices) {
        if (candidate != next.end() && replaceable(word)) word = *candidate++;
    }
    while (candidate != next.end() && result.choices.size() < 5) {
        result.choices.push_back(*candidate++);
    }
}

Suggestions Language::suggest(const std::string& input, const std::string& prior,
                              const std::string& last, const std::vector<float>& offsets,
                              bool usePersonal, const std::vector<std::string>& neural,
                              const std::vector<float>& logits) const {
    Suggestions result;
    if (input.size() > MaxLetters) return result;
    auto hints = predictions(lower(prior), lower(last), input.empty());
    const auto filtered = allowed(dictionary, neural, logits);
    if (input.empty()) {
        result.choices = combine(hints, filtered);
        return result;
    }
    extendHints(hints, filtered);
    const auto typed = lower(input);
    if (letters(typed).empty()) return result;
    result.excluded = dictionary.excluded(typed);
    result.known = dictionary.match(typed) || result.excluded ||
                   (usePersonal && personal.match(typed));
    const auto shifted = usePersonal ? taps.adjusted(offsets) : std::vector<float>{};
    auto rank = [&](const std::vector<float>& samples, bool correct) {
        Search search(hints, typed, samples);
        search.run(dictionary, false);
        if (!result.known) {
            search.split(*this);
            const auto shortcut = dictionary.shortcut(typed);
            if (!shortcut.empty()) search.offer({shortcut, 10.f, 0.f, 200, false});
        }
        // Only the ordinary search can approve an automatic correction.
        if (correct) result.correction = search.correction(result.known, input);
        if (usePersonal && search.query.size() >= 3) search.run(personal, true);
        std::vector<std::string> choices;
        if (!result.correction.empty()) choices.push_back(result.correction);
        for (const auto& item : search.ranked) {
            if (item.word != input && item.word != result.correction) choices.push_back(item.word);
            if (choices.size() == 5) break;
        }
        return choices;
    };
    if (shifted.empty() || result.known) {
        result.choices = rank(shifted.empty() ? offsets : shifted, true);
    } else {
        result.choices = rank(offsets, true);
        const auto adapted = rank(shifted, false);
        if (result.correction.empty()) {
            result.choices = adapted;
        } else {
            // A repeated explicit correction can pick from the shortlist.
            // Preserve exactly that set and the first automatic fix.
            const auto position = [&](const std::string& word) {
                return std::find(adapted.begin(), adapted.end(), word);
            };
            std::stable_sort(result.choices.begin() + 1, result.choices.end(),
                [&](const auto& a, const auto& b) { return position(a) < position(b); });
        }
    }
    return result;
}
}
