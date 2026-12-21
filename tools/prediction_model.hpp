// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include "language.hpp"
#include "swipe_decoder/engine.hpp"

inline bool openPredictionModel(swipe_decoder::SwipeEngine& engine,
                                dboard::Language& language, const std::string& directory) {
    const auto root = directory + "/";
    swipe_decoder::SwipeEngine::Config cfg;
    cfg.encoder_path = root + "honorable_sturgeon/model_fp32.pte";
    cfg.decoder_path = root + "magic_macaw/model_fp32.pte";
    cfg.scoring_path = root + "scoring.json";
    cfg.lm_model_path = root + "chosen_planarian/context_lm.pte";
    cfg.lm_vocab_path = root + "chosen_planarian/vocab.txt";
    cfg.layout = swipe_decoder::default_en_qwerty();
    cfg.dictionaries = {language.dictionary.api()};
    return engine.init(cfg) && engine.hasLm();
}
