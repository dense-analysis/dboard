// SPDX-License-Identifier: GPL-3.0-only
#include <samplerate.h>
#include <sndfile.h>
#include <algorithm>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <map>
#include <memory>
#include <set>
#include <stdexcept>
#include <string>
#include <vector>

namespace fs = std::filesystem;
using Samples = std::map<std::string, std::pair<fs::path, std::string>>;

std::vector<float> resample(const fs::path& path) {
    SF_INFO info{};
    std::unique_ptr<SNDFILE, decltype(&sf_close)> stream(sf_open(path.c_str(), SFM_READ, &info), sf_close);
    if (!stream || info.channels != 1 || info.frames <= 0 || info.frames > info.samplerate * 120) {
        throw std::runtime_error("Invalid mono input " + path.string() + " " + sf_strerror(stream.get()));
    }
    std::vector<float> samples(info.frames);
    if (sf_readf_float(stream.get(), samples.data(), info.frames) != info.frames) {
        throw std::runtime_error("Incomplete input");
    }
    if (info.samplerate == 16000) return samples;
    SRC_DATA data{};
    data.src_ratio = 16000.0 / info.samplerate;
    std::vector<float> output(info.frames * data.src_ratio + 1);
    data.data_in = samples.data();
    data.input_frames = samples.size();
    data.data_out = output.data();
    data.output_frames = output.size();
    if (src_simple(&data, SRC_SINC_BEST_QUALITY, 1)) throw std::runtime_error("Resampling failed");
    output.resize(data.output_frames_gen);
    return output;
}

// Concatenate consecutive utterances from one chapter. Skip the two existing
// forty-clip samples, and use at most one minute-long recording per reader.
int chapters(const fs::path& root, const Samples& samples, size_t count) {
    std::set<size_t> reserved;
    for (size_t i = 0; i < 80; ++i) reserved.insert(i * samples.size() / 80);
    const auto dir = root / "pcm-chapters";
    fs::create_directories(dir);
    std::ofstream labels(dir / "labels.tsv");
    std::set<std::string> speakers;
    std::vector<float> audio;
    std::string previous, text, first;
    size_t index = 0;
    for (const auto& [id, item] : samples) {
        const auto speaker = id.substr(0, id.find('-'));
        const auto chapter = id.substr(0, id.rfind('-'));
        const bool skip = reserved.count(index++) || speakers.count(speaker);
        if (skip || chapter != previous) {
            text.clear();
            audio.clear();
        }
        previous = chapter;
        if (skip) continue;
        if (audio.empty()) first = id;
        const auto samples = resample(item.first);
        audio.insert(audio.end(), samples.begin(), samples.end());
        if (!text.empty()) text += ' ';
        text += item.second;
        if (audio.size() < 60 * 16000) continue;
        const auto name = first + "_" + id;
        std::ofstream data(dir / (name + ".f32"), std::ios::binary);
        data.write(reinterpret_cast<char*>(audio.data()), audio.size() * sizeof(float));
        labels << "chapters\t" << name << '\t' << text << '\n';
        if (!data || !labels) return 4;
        speakers.insert(speaker);
        if (speakers.size() == count) return 0;
    }
    std::cerr << "Only " << speakers.size() << " eligible readers\n";
    return 3;
}

int main(int argc, char** argv) {
    const bool dev = argc == 4 && std::string(argv[3]) == "--dev";
    const bool connected = argc == 4 && std::string(argv[3]) == "--chapters";
    if ((argc != 3 && !dev && !connected) || !std::stoul(argv[2])) {
        std::cerr << "speech_data DATA_ROOT COUNT_PER_GROUP [--dev|--chapters]\n";
        return 2;
    }
    const fs::path root = argv[1];
    std::map<std::string, Samples> sets;
    std::ifstream index(root / "line_index_all.csv");
    std::string row;
    while (std::getline(index, row)) {
        const auto separator = row.find(", ");
        if (separator == std::string::npos) continue;
        const auto start = separator + 2;
        const auto end = row.find(", ", start);
        if (end == std::string::npos) continue;
        const auto id = row.substr(start, end - start);
        const auto path = root / "uk" / (id + ".wav");
        if (fs::exists(path)) sets[id.substr(0, 3)][id] = {path, row.substr(end + 2)};
    }
    for (const auto& file : fs::recursive_directory_iterator(root / "LibriSpeech/test-clean")) {
        if (file.path().extension() != ".txt") continue;
        std::ifstream lines(file.path());
        while (std::getline(lines, row)) {
            const auto sep = row.find(' ');
            const auto id = row.substr(0, sep);
            sets["libri"][id] = {file.path().parent_path() / (id + ".flac"), row.substr(sep + 1)};
        }
    }
    if (connected) return chapters(root, sets.at("libri"), std::stoul(argv[2]));
    const auto dir = root / (dev ? "pcm-dev" : "pcm");
    fs::create_directories(dir);
    std::ofstream labels(dir / "labels.tsv");
    const size_t count = std::stoul(argv[2]);
    for (const auto& [name, samples] : sets) {
        if (count > samples.size() / (dev ? 2 : 1)) return 3;
        std::cout << name << " sampled " << count << " from " << samples.size() << '\n';
        for (size_t i = 0; i < count; ++i) {
            const auto offset = (i * 2 + (dev ? 1 : 0)) * samples.size() / (count * 2);
            const auto& [id, item] = *std::next(samples.begin(), offset);
            auto pcm = resample(item.first);
            std::ofstream data(dir / (id + ".f32"), std::ios::binary);
            data.write(reinterpret_cast<char*>(pcm.data()), pcm.size() * sizeof(float));
            if (!data) return 4;
            labels << name << '\t' << id << '\t' << item.second << '\n';
        }
    }
    return sets.size() == 3 && labels ? 0 : 5;
}
