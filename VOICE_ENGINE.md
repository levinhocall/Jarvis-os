# Phase 5: offline wake and speech

Vosk standby now offers flexible phrase matching or one exact pattern: name only, Hey, Hello, or Wake up. Existing settings remain flexible unless changed. Exact patterns disable fuzzy matching. The existing single microphone lease, confidence gate, owner check, and optional compatible OpenWakeWord mode remain. Stale Vosk callbacks from a retired microphone session are ignored. Offline utterances retain finalized intermediate Vosk segments.

The bundled Vosk model is US English. This change does not make offline Hindi or Hinglish available, and does not claim improved device accuracy. Keep full-vocabulary Vosk decoding until required grammar tokens are verified against the selected model. Real microphone and final device accuracy checks remain deferred.

To score labelled UTF-8 CSV/JSONL: `python3 'Part 7/scripts/score-asr.py' trials.csv --dataset measured`. Use `language` (hi, en, en-IN, hinglish), optional pairs `reference/hypothesis` and `wake_expected/wake_detected`, and optional canonical `intent_expected/intent_detected`. Omit unmeasured fields in JSONL. Empty transcript strings mean silence. WER, wake trials and intent classification are separate; intent accuracy is not task completion. `--self-test` exercises synthetic scorer inputs only.
