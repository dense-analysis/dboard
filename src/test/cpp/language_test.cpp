// SPDX-License-Identifier: GPL-3.0-only
#include "language.hpp"
#include <algorithm>
#include <fstream>
#include <iostream>
#include <limits>
#include <sstream>
#include <stdexcept>

#define CHECK(x) do { if (!(x)) throw std::runtime_error(#x); } while (false)

static std::string asset(const std::string& name) {
    std::ifstream in("src/main/assets/dictionaries/" + name + ".gzip");
    return dboard::inflateAsset(std::string(std::istreambuf_iterator<char>{in}, {}));
}

int main() {
    dboard::Language small;
    small.dictionary.load(" word=car,f=140\n word=cat,f=110\n word=cap,f=0\n");
    CHECK(small.suggest("ca", "", "", {}).choices.front() == "car");
    auto inContext = small.suggest("ca", "", "", {}, false, {"cap", "CAT", "cat", "missing9"});
    CHECK(inContext.choices.front() == "cat");
    CHECK(std::count(inContext.choices.begin(), inContext.choices.end(), "cat") == 1);
    CHECK(std::find(inContext.choices.begin(), inContext.choices.end(), "cap") == inContext.choices.end());
    CHECK(small.suggest("car", "", "", {}, false, {"cat"}).correction.empty());
    CHECK(small.suggest("ca", "", "", {}).choices.front() == "car");
    CHECK(small.suggest("cap", "", "", {}).excluded);
    CHECK(!small.suggest("cat", "", "", {}).excluded);
    auto partial = small.suggest("ca", "", "", {});
    small.promoteCompletions(partial, "Ca", false, {"cap", "dog", "cad", "CAT", "cat"});
    CHECK(partial.choices == std::vector<std::string>({"cat", "car"}));
    CHECK(partial.correction.empty());
    dboard::Suggestions typo{false, false, "", {"can", "car"}};
    small.promoteCompletions(typo, "car", false, {"cat", "car"});
    CHECK(typo.choices == std::vector<std::string>({"can", "car"}));
    typo.choices = {"bar", "car"};
    small.promoteCompletions(typo, "ca", false, {"cat"});
    CHECK(typo.choices == std::vector<std::string>({"bar", "cat", "car"}));
    typo.correction = "car";
    small.promoteCompletions(typo, "c", false, {"car"});
    CHECK(typo.choices == std::vector<std::string>({"bar", "cat", "car"}));
    small.personal.add("Carina", 140);
    dboard::Suggestions name{false, false, "", {"Carina", "car"}};
    small.promoteCompletions(name, "ca", true, {"cat", "car"});
    CHECK(name.choices == std::vector<std::string>({"Carina", "cat", "car"}));
    auto offersName = [&](const std::string& prefix) {
        auto words = small.suggest(prefix, "", "", {}).choices;
        return std::find(words.begin(), words.end(), "Carina") != words.end();
    };
    CHECK(!offersName("ca"));
    CHECK(offersName("car"));
    CHECK(!offersName("carima"));
    CHECK(small.suggest("Carina", "", "", {}).known);
    small.loadContext("^\tcat\t40\nmy\tcat\t50\nfix my\tcar\t25\nmy\tcap\t900\n");
    CHECK(small.swipePrior("", "", "Cat") > 0.f);
    CHECK(small.swipePrior("fix", "my", "car") > small.swipePrior("fix", "my", "cat"));
    CHECK(small.swipePrior("feed", "my", "car") == 0.f);
    CHECK(small.swipePrior("feed", "my", "cat") > 0.f);
    CHECK(small.swipePrior("", "my", "cap") == 0.f);
    const std::vector<std::string> proposals = {"cap", "car", "CAR", "cat"};
    const std::vector<float> scores = {20.f, 8.f, 7.f, 4.f};
    const auto rankOnly = small.suggest("", "feed", "my", {}, false, proposals).choices;
    CHECK(rankOnly.front() == "cat");
    CHECK(small.suggest("", "feed", "my", {}, false, proposals, scores).choices.front() == "car");
    CHECK(small.suggest("", "fix", "my", {}, false, {"cat", "car"}, {4.f, 0.f}).choices.front() == "car");
    const auto nan = std::numeric_limits<float>::quiet_NaN();
    for (auto invalid : std::vector<std::vector<float>>{{1.f}, {0, 0, 0, 0}, {1, 2, 3, 4}, {1, nan, 2, 1}}) {
        CHECK(small.suggest("", "feed", "my", {}, false, proposals, invalid).choices == rankOnly);
    }
    CHECK(small.suggest("ca", "feed", "my", {}, false, proposals, scores).choices ==
          small.suggest("ca", "feed", "my", {}, false, proposals).choices);
    dboard::Language adaptive;
    adaptive.dictionary.load(" word=cat,f=130\n word=car,f=130\n word=cay,f=130\n word=cap,f=0\n");
    auto& bias = adaptive.taps;
    const std::vector<float> taps{.03f, .16f, .03f, .16f, .03f, .16f};
    auto accept = [&](const std::string& from, const std::string& to, const std::vector<float>& hits) {
        return bias.accept(adaptive.dictionary, from, to, hits);
    };
    CHECK(!accept("cat", "cat", taps));
    CHECK(!accept("cat", "cup", taps));
    CHECK(!accept("cat", "cap", taps));
    CHECK(!accept("can", "car", taps));
    CHECK(!accept("car", "cat", {}));
    CHECK(!accept("car", "cat", {.01f, .2f, .02f, .2f, nan, 0.f}));
    CHECK(!accept("car", "cat", {.01f, .2f, .02f, .2f, 0.f, 0.f}));
    CHECK(!accept("ca'", "cat", taps));
    CHECK(!accept("cat", "carpet", taps));
    CHECK(bias.adjusted(taps).empty());
    const auto plain = adaptive.suggest("cat", "", "", taps);
    CHECK(plain.choices.front() == "cay");
    for (int i = 0; i < 500; ++i) CHECK(accept("Cat", "Car", taps));
    const auto adjusted = bias.adjusted(taps);
    CHECK(adjusted.size() == taps.size());
    CHECK(std::abs(adjusted[0] + .12f) < .0001f);
    CHECK(std::abs(adjusted[1] - .16f) < .0001f);
    CHECK(adaptive.suggest("cat", "", "", taps).choices.front() == "car");
    CHECK(adaptive.suggest("cat", "", "", taps, false).choices == plain.choices);
    CHECK(bias.adjusted(std::vector<float>(6, 0.f)).empty());
    for (const std::string word : {"car", "cay", "cat", "cayt", "cst", "catt", "cayr", "catr", "cae"}) {
        const auto offsets = std::vector<float>(word.size() * 2, .2f);
        const auto ordinary = adaptive.suggest(word, "", "", offsets, false);
        const auto updated = adaptive.suggest(word, "", "", offsets);
        CHECK(ordinary.correction == updated.correction);
        CHECK(ordinary.known == updated.known);
        if (!ordinary.correction.empty()) {
            CHECK(updated.choices.front() == updated.correction);
            CHECK(std::is_permutation(updated.choices.begin(), updated.choices.end(),
                                      ordinary.choices.begin(), ordinary.choices.end()));
        }
    }
    dboard::Lexicon forms;
    forms.load(" word=shell,f=124\n word=she'll,f=100\n word=shells,f=88\n word=shelter,f=96\n"
               " word=muted,f=0,originalFreq=0,possibly_offensive=true\n"
               " word=hidden,f=0,flags=offensive,originalFreq=96\n"
               " word=filtered,f=15,flags=offensive,originalFreq=15\n");
    CHECK(forms.find("filtered") && !forms.excluded("filtered"));
    CHECK(forms.form(forms.match("muted")).frequency == 75);
    CHECK(forms.form(forms.match("hidden")).frequency == 96);
    const auto stem = forms.find("shel");
    CHECK(forms.node(stem).count == 3);
    CHECK(forms.match("shell") && forms.match("she'll") && forms.match("shelter"));
    const auto alt = forms.api()->get_child(stem, 2);
    CHECK(std::string(forms.api()->get_word(alt)) == "she'll");
    CHECK(forms.api()->get_depth(alt) == 5 && forms.api()->get_child_count(alt) == 0);
    CHECK(forms.api()->get_child_count(forms.find("shell")) == 1);
    CHECK(forms.api()->get_child(stem, 3) == 0);
    for (const std::string dialect : {"GB", "US"}) {
        dboard::Language engine;
        auto& dict = engine.dictionary;
        const auto combined = asset("en_" + dialect + "_wordlist.combined");
        dict.load(combined);
        std::istringstream rows(combined);
        size_t flagged = 0;
        for (std::string row; std::getline(rows, row);) {
            if (row.rfind(" word=", 0) || (row.find("possibly_offensive=true") == std::string::npos &&
                row.find("flags=offensive") == std::string::npos && row.find(":offensive") == std::string::npos))
                continue;
            const auto word = dboard::lower(row.substr(6, row.find(",f=") - 6));
            CHECK(dict.match(word) && !dict.excluded(word));
            // The decoder sees packed terminal nodes, not the full list
            // of tap spellings on a path. Check both entry points.
            const auto path = dboard::letters(word);
            const auto parent = dict.find(path.substr(0, path.size() - 1));
            auto* trie = dict.api();
            bool reachable = false;
            for (int i = 0; i < trie->get_child_count(parent); ++i) {
                const auto child = trie->get_child(parent, i);
                if (trie->is_word(child) && dboard::lower(trie->get_word(child)) == word) {
                    reachable = true;
                    break;
                }
            }
            CHECK(reachable);
            ++flagged;
        }
        CHECK(flagged > 1000);
        engine.loadContext(asset("context.tsv"));
        CHECK(dict.size() > 200000);
        CHECK(dict.match("Kotlin") && dict.match("GitHub") && dict.match("JSON"));
        CHECK(dict.match("TikTok") && dict.match("coronavirus"));
        CHECK(dict.match("The") != 0);
        CHECK(dict.match("don't") != 0);
        CHECK(dict.match("well-known"));
        CHECK(dict.find("wellknown") == dict.find("well-known"));
        CHECK(dboard::letters("well-known") == "wellknown");
        CHECK(dboard::letters("-invalid").empty());
        CHECK(dboard::letters("also--invalid").empty());
        CHECK(dboard::letters("end-").empty());
        CHECK(dict.match("teh") == 0);
        CHECK(dict.find("test42") == 0);
        CHECK(dict.node(dict.find("banan")).form == 0);
        CHECK(dict.api()->get_child_count(0) == 26);
        CHECK(dict.api()->get_depth(dict.find("banana")) == 6);
        CHECK(dict.api()->get_char_idx(dict.find("banana")) == 0);
        CHECK(dict.api()->is_word(dict.find("banana")));
        CHECK(dict.api()->get_log_frequency(dict.find("the")) > 150);
        CHECK(std::string(dict.api()->get_word(dict.find("the"))) == "the");
        CHECK(dict.match("colour") && dict.match("color"));
        const auto main = dict.form(dict.match(dialect == "GB" ? "centre" : "center"));
        const auto other = dict.form(dict.match(dialect == "GB" ? "center" : "centre"));
        CHECK(main.frequency > other.frequency);
        auto correct = [&](const std::string& typed) {
            return engine.suggest(typed, "", "", {}).correction;
        };
        CHECK(correct("teh") == "the");
        CHECK(correct("helllo") == "hello");
        CHECK(correct("tomorow") == "tomorrow");
        CHECK(correct("recieve") == "receive");
        CHECK(correct("wierd") == "weird");
        CHECK(correct("dont") == "don't");
        CHECK(correct("thankyou") == "thank you");
        CHECK(correct("i") == "I");
        CHECK(correct("fukc") == "fuck");
        CHECK(correct("fucknig") == "fucking");
        CHECK(engine.suggest("shti", "", "", {}).choices.front() == "shit");
        for (const std::string word : {"fuck", "shit", "fucking"}) {
            CHECK(correct(word).empty());
            CHECK(dict.api()->get_word(dict.find(word)) == word);
        }
        for (auto word : {"cant", "lets", "it's", "centre", "center", "thud", "HeLo", "WiFi", "JK", "é"}) {
            CHECK(correct(word).empty());
        }
        auto afterThank = engine.suggest("", "", "thank", {}).choices;
        CHECK(!afterThank.empty() && afterThank.front() == "you");
        auto blended = engine.suggest("", "", "thank", {}, false, {"Unknown9", "the", "you", "YOU"}).choices;
        CHECK(blended.front() == "you" && std::count(blended.begin(), blended.end(), "you") == 1);
        CHECK(std::find(blended.begin(), blended.end(), "Unknown9") == blended.end());
        auto unseen = engine.suggest("", "", "ZZXZZX", {}, false, {"the", "apple"}).choices;
        CHECK(unseen.size() == 2 && unseen[0] == "the");
        auto prefix = engine.suggest("yo", "", "thank", {}).choices;
        CHECK(std::find(prefix.begin(), prefix.end(), "you") != prefix.end());
        engine.personal.add("Tehran", 145);
        auto suggestions = engine.suggest("teh", "", "", {});
        CHECK(suggestions.correction == "the");
        CHECK(suggestions.choices.front() == "the");
        CHECK(std::count(suggestions.choices.begin(), suggestions.choices.end(), "the") == 1);
        engine.personal.add("Teh", 145);
        engine.personal.add("Ankh-Morpork", 145);
        CHECK(engine.personal.match("ankh-morpork"));
        CHECK(std::string(engine.personal.api()->get_word(engine.personal.find("ankhmorpork"))) == "Ankh-Morpork");
        CHECK(engine.personal.match("teh"));
        CHECK(correct("teh").empty());
        CHECK(engine.suggest("teh", "", "", {}, false).correction == "the");
        auto* identity = engine.personal.api();
        engine.personal.clear();
        CHECK(identity == engine.personal.api() && !identity->get_child_count(0));
        CHECK(correct("teh") == "the");
        std::cout << dialect << " forms " << dict.size() << '\n';
    }
}
