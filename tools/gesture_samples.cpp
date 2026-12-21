// SPDX-License-Identifier: GPL-3.0-only
#include <nlohmann/json.hpp>
#include <fstream>
#include <iostream>
#include <algorithm>

// Export an anonymised integration sample from the MIT dev set. No session IDs or sentences.
int main(int argc, char** argv) {
    if (argc != 2) return 2;
    std::ifstream input(argv[1]);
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
