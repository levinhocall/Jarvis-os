#!/usr/bin/env python3
"""Score local UTF-8 CSV/JSONL ASR trials. No audio, uploads, or runtime dependencies."""
import argparse
import csv
import json
import unicodedata
from collections import Counter, defaultdict
from pathlib import Path

LANGUAGES = {
    "hi": "hi", "hi-in": "hi", "hindi": "hi",
    "en": "en", "english": "en", "en-in": "en-IN", "indian english": "en-IN",
    "hi-en": "hinglish", "hinglish": "hinglish",
}


def words(text):
    text = unicodedata.normalize("NFC", unicodedata.normalize("NFKC", text).casefold())
    return "".join(c if unicodedata.category(c)[0] in "LMN" else " "
                   for c in text.replace("\u200c", "").replace("\u200d", "")).split()


def edit_distance(left, right):
    if len(right) > len(left):
        left, right = right, left
    row = list(range(len(right) + 1))
    for i, a in enumerate(left, 1):
        next_row = [i]
        for j, b in enumerate(right, 1):
            next_row.append(min(row[j] + 1, next_row[-1] + 1, row[j - 1] + (a != b)))
        row = next_row
    return row[-1]


def wake_label(value):
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        label = value.strip().casefold()
        if label in ("true", "yes", "1"):
            return True
        if label in ("false", "no", "0"):
            return False
    raise ValueError("both wake fields must be Boolean labels when measured")


def tally(row):
    if not isinstance(row, dict) or None in row:
        raise ValueError("expected a row object without excess columns")
    raw = row.get("language")
    language = LANGUAGES.get(raw.strip().casefold().replace("_", "-")) if isinstance(raw, str) else None
    if not language:
        raise ValueError("language must be hi, en, en-IN, or hinglish")
    stats = Counter(trials=1)
    ref, hyp = row.get("reference"), row.get("hypothesis")
    if ref is not None or hyp is not None:
        if not isinstance(ref, str) or not isinstance(hyp, str):
            raise ValueError("supply both reference and hypothesis strings; empty means silence")
        ref, hyp = words(ref), words(hyp)
        # CER uses normalized Unicode code points, excluding inter-word whitespace.
        # Indic combining marks are retained; no grapheme-cluster approximation.
        ref_chars, hyp_chars = "".join(ref), "".join(hyp)
        stats.update(asr_trials=1, reference_words=len(ref), word_errors=edit_distance(ref, hyp),
                     reference_characters=len(ref_chars), character_errors=edit_distance(ref_chars, hyp_chars))
    expected, detected = row.get("wake_expected"), row.get("wake_detected")
    if any(v is not None and str(v).strip() for v in (expected, detected)):
        labels = {(True, True): "tp", (True, False): "fn", (False, True): "fp", (False, False): "tn"}
        stats.update([labels[wake_label(expected), wake_label(detected)]])
    intent = row.get("intent_expected")
    if intent not in (None, ""):
        observed = row.get("intent_detected")
        if not isinstance(intent, str) or not intent.strip() or (observed is not None and not isinstance(observed, str)):
            raise ValueError("intent labels must be canonical string IDs")
        stats.update(intent_trials=1, intent_hits=int(intent.strip().casefold() == (observed or "").strip().casefold()))
    return language, stats


def ratio(a, b):
    return a / b if b else None


def metrics(c):
    return {
        "trials": c["trials"],
        "asr_trials": c["asr_trials"],
        "word_errors": c["word_errors"],
        "reference_words": c["reference_words"],
        "wer": ratio(c["word_errors"], c["reference_words"]),
        "character_errors": c["character_errors"],
        "reference_characters": c["reference_characters"],
        "cer": ratio(c["character_errors"], c["reference_characters"]),
        "wake": {**{name: c[name] for name in ("tp", "fn", "fp", "tn")},
                 "detection_rate": ratio(c["tp"], c["tp"] + c["fn"]),
                 "false_accept_rate_per_trial": ratio(c["fp"], c["fp"] + c["tn"]),
                 "false_reject_rate": ratio(c["fn"], c["fn"] + c["tp"])},
        "intent_classification": {"trials": c["intent_trials"], "correct": c["intent_hits"],
                                  "accuracy": ratio(c["intent_hits"], c["intent_trials"])},
    }


def score(rows, dataset):
    groups = defaultdict(Counter)
    total = Counter()
    for i, row in enumerate(rows, 1):
        try:
            language, stats = tally(row)
        except ValueError as error:
            raise ValueError(f"trial {i}: {error}") from None
        groups[language].update(stats)
        total.update(stats)
    if not total:
        raise ValueError("no trials")
    return {"dataset": dataset, "rates_are_fractions": True,
            "cer_unit": "normalized_unicode_code_points_excluding_whitespace", "overall": metrics(total),
            "by_language": {key: metrics(value) for key, value in sorted(groups.items())}}


def read_rows(path):
    with path.open(encoding="utf-8-sig", newline="") as source:
        if path.suffix.lower() == ".csv":
            rows = csv.DictReader(source, strict=True)
            if not rows.fieldnames or "language" not in rows.fieldnames or len(rows.fieldnames) != len(set(rows.fieldnames)):
                raise ValueError("CSV must have unique headers including language")
            yield from rows
        else:
            for number, line in enumerate(source, 1):
                if line.strip():
                    try:
                        yield json.loads(line)
                    except json.JSONDecodeError:
                        raise ValueError(f"invalid JSONL on line {number}") from None


def self_test():
    result = score([
        dict(language="Hindi", reference="नमस्ते, दुनिया!", hypothesis="नमस्ते दुनिया",
             wake_expected=True, wake_detected=True, intent_expected="greet", intent_detected="greet"),
        dict(language="en-IN", reference="Open Maps", hypothesis="open",
             wake_expected=True, wake_detected=False, intent_expected="open_maps"),
        dict(language="Hinglish", reference="music बजाओ", hypothesis="Music बजाओ!",
             wake_expected=False, wake_detected=True),
        dict(language="English", wake_expected=False, wake_detected=False),
    ], "synthetic")
    out = result["overall"]
    assert out["wer"] == 1 / 6 and out["wake"]["false_reject_rate"] == 0.5
    assert out["wake"]["false_accept_rate_per_trial"] == 0.5
    assert out["intent_classification"]["accuracy"] == 0.5
    assert result["by_language"]["en"]["wer"] is None and result["by_language"]["hi"]["wer"] == 0
    assert words("नमस्ते, दु\u200dनिया! Ａ") == ["नमस्ते", "दुनिया", "a"]
    assert result["by_language"]["hi"]["cer"] == 0
    assert result["by_language"]["hinglish"]["cer"] == 0
    assert result["by_language"]["en"]["cer"] is None
    assert result["by_language"]["en-IN"]["cer"] == 4 / 8
    _, hindi = tally(dict(language="hi", reference="कि", hypothesis="की"))
    assert (hindi["reference_characters"], hindi["character_errors"]) == (2, 1)
    _, silence = tally(dict(language="hi-en", reference="", hypothesis="अ"))
    assert silence["character_errors"] == 1 and metrics(silence)["cer"] is None
    print("Synthetic WER/CER scorer self-test passed; no speech recognition accuracy measured.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", nargs="?", type=Path, help="CSV or JSONL")
    parser.add_argument("--dataset", choices=("synthetic", "measured", "unspecified"), default="unspecified")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        if args.input is not None:
            parser.error("choose --self-test or an input")
        self_test()
        return
    if args.input is None or args.input.suffix.lower() not in (".csv", ".jsonl"):
        parser.error("provide a .csv or .jsonl input")
    try:
        print(json.dumps(score(read_rows(args.input), args.dataset), ensure_ascii=False, indent=2))
    except (OSError, ValueError, csv.Error) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
