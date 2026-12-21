#!/usr/bin/env python3
"""Build the one-lesson debug-only Android curriculum preview from reviewed-shape draft tables."""
import argparse
import csv
import json
import sys
from pathlib import Path

from curriculum_content import ContentError, compile_pack, require, text_value

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / "curriculum/ye/grade-01/science-part-01"
ASSET = ROOT / "app/src/debug/assets/curriculum/body_pilot.json"
LESSON_ID = "YE-AD-G01-SCI-P01-2017-U01-L01"
REGIONS = ["head", "torso", "limbs"]
FIELDS = ["region_id", "label_ar", "label_en", "description_ar", "description_en"]

def build_preview(pack=PACK):
    plan = compile_pack(pack)
    matches = [l for l in plan["lessons"] if l["lesson_id"] == LESSON_ID]
    require(len(matches) == 1, "preview", "expected exactly one body lesson")
    lesson = matches[0]
    request = lesson["request"]
    payload = json.loads(request["interactivePayloadJson"])
    narration = [n for n in plan["narration"] if n["lesson_id"] == LESSON_ID]
    narration.sort(key=lambda n: int(n["step_order"]))
    guided = [a for a in plan["activities"] if a["lesson_id"] == LESSON_ID and a["type"] == "guided_practice"]
    require(len(narration) == 3 and len(guided) == 1 and len(payload["steps"]) == 4 and len(payload["checkpoints"]) == 2,
            "preview", "expected three authoring steps, one guided activity and two scored checkpoints")
    path = pack / "preview/body_regions.csv"
    require(path.is_file() and not path.is_symlink() and path.stat().st_size <= 4096, "preview", "missing or oversized diagram labels")
    with path.open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream, strict=True)
        require(reader.fieldnames == FIELDS, "preview", "invalid diagram header")
        regions = list(reader)
    require(len(regions) == 3 and [r["region_id"] for r in regions] == REGIONS, "preview", "expected the three body regions in order")
    for r in regions:
        require(None not in r and all(v is not None for v in r.values()), "preview", "invalid diagram row")
        for k, v in r.items():
            text_value(v, f"preview.{k}", 500)
    result = dict(schema_version=1, mode="DRAFT_ONLY", lesson_id=LESSON_ID,
                  title_ar=request["title"], title_en=request["titleEn"],
                  source_page=lesson["source_page"], source_url=request["sourceUrl"],
                  interactive_payload=payload, regions=regions,
                  narration=[dict(ar=n["narration_ar"], en=n["narration_en"]) for n in narration] +
                            [dict(ar=guided[0]["instruction_ar"], en=guided[0]["instruction_en"])])
    return json.dumps(result, ensure_ascii=False, indent=2, sort_keys=True) + "\n"

def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--write", action="store_true", help="regenerate the single debug asset")
    group.add_argument("--check", action="store_true", help="check asset against source tables without writing")
    args = parser.parse_args(argv)
    try:
        text = build_preview()
        if args.check:
            require(ASSET.is_file() and ASSET.read_text(encoding="utf-8") == text, "preview", "stale debug asset; regenerate with --write")
        else:
            ASSET.parent.mkdir(parents=True, exist_ok=True)
            ASSET.write_text(text, encoding="utf-8", newline="\n")
    except (ContentError, OSError, UnicodeError, csv.Error, json.JSONDecodeError) as exc:
        print(f"Curriculum preview: {exc}", file=sys.stderr)
        return 1
    print("Curriculum preview asset verified" if args.check else "Curriculum preview asset generated")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
