#!/usr/bin/env python3
"""Compile and verify the debug-only block-based curriculum previews."""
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

def build_body_source(pack=PACK):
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

PHYSICS_SOURCE = ROOT / "curriculum/pilots/ohms_law.json"
PHYSICS_ASSET = ASSET.with_name("ohms_law.json")

def block(id_, kind, order, payload, accessibility=None):
    return dict(id=id_, block_type=kind, sort_order=order, payload_json=payload,
                accessibility_json=accessibility or {})

def build_preview(pack=PACK):
    body = json.loads(build_body_source(pack))
    payload = body["interactive_payload"]
    blocks = []
    for i, step in enumerate(payload["steps"]):
        voice = body["narration"][i]
        fields = dict(step, narration_ar=voice["ar"], narration_en=voice["en"])
        if i == 1:
            fields["regions"] = body["regions"]
            fields["widget"] = "body_regions"
            blocks.append(block("discover-body", "explore", i+1, fields, {
                "alt_text_ar": "رسم يوضح الرأس والجذع والأطراف.",
                "alt_text_en": "Diagram showing the head, torso and limbs."
            }))
        else:
            blocks.append(block(f"step-{i+1}", "explanation", i+1, fields))
    for i, question in enumerate(payload["checkpoints"]):
        blocks.append(block(f"check-{i+1}", "quiz", len(blocks)+1, question))
    result = dict(schema_version=2, mode="DRAFT_ONLY", lesson_id=body["lesson_id"],
                  title_ar=body["title_ar"], title_en=body["title_en"],
                  subtitle_ar="العلوم • الصف الأول", subtitle_en="Science · Grade 1",
                  source_note="Draft based on secondary 2017 index; official content and page mapping not verified.",
                  takeaways_ar=payload["takeaways_ar"], takeaways_en=payload["takeaways_en"],
                  blocks=blocks)
    return encode_preview(result)

def validate_preview(root):
    import re
    def expect(ok, field):
        require(ok, "preview", f"invalid {field}")
    def keys(obj, required, optional=()):
        expect(type(obj) is dict and set(required) <= obj.keys() <= set(required) | set(optional), "object fields")
    def plain(s):
        expect(type(s) is str and 0 < len(s.strip()) <= 3000 and len(s) <= 3000 and
               not any(ord(c) < 32 for c in s) and not re.search(r"<|>|javascript:|data:|https?://", s, re.I), "plain text")
    def texts(obj, names):
        for name in names: plain(obj[name])
    def choices(a, lo=2, hi=6):
        expect(type(a) is list and lo <= len(a) <= hi, "list length")
        for v in a: plain(v)
        expect(len(set(a)) == len(a), "duplicate list value")
    fields = "schema_version mode lesson_id title_ar title_en subtitle_ar subtitle_en source_note takeaways_ar takeaways_en blocks".split()
    keys(root, fields)
    expect(type(root["schema_version"]) is int and root["schema_version"] == 2 and root["mode"] == "DRAFT_ONLY", "version/status")
    expect(type(root["lesson_id"]) is str and re.fullmatch(r"[A-Za-z0-9_-]{1,100}", root["lesson_id"]), "lesson id")
    texts(root, "title_ar title_en subtitle_ar subtitle_en source_note".split())
    choices(root["takeaways_ar"],1,10); choices(root["takeaways_en"],1,10)
    expect(len(root["takeaways_ar"]) == len(root["takeaways_en"]), "translations")
    blocks = root["blocks"]
    expect(type(blocks) is list and 1 <= len(blocks) <= 30, "blocks")
    ids = set()
    quiz_count = 0
    for order,b in enumerate(blocks,1):
        keys(b, "id block_type sort_order payload_json accessibility_json".split())
        expect(type(b["id"]) is str and re.fullmatch(r"[a-z0-9-]{1,60}", b["id"]) and b["id"] != "finished" and b["id"] not in ids, "block id")
        ids.add(b["id"])
        expect(type(b["sort_order"]) is int and b["sort_order"] == order, "block order")
        p,a,t = b["payload_json"],b["accessibility_json"],b["block_type"]
        step_fields = "title_ar title_en body_ar body_en".split()
        if t in ("explanation","explore","formula"):
            extra = {"explore":["widget","regions"],"formula":["formula"]}.get(t,[])
            keys(p,step_fields+extra,["narration_ar","narration_en"])
            texts(p,step_fields)
            expect(("narration_ar" in p) == ("narration_en" in p), "narration pair")
            if "narration_ar" in p: texts(p,["narration_ar","narration_en"])
            if t=="explore":
                expect(p["widget"]=="body_regions" and type(p["regions"]) is list and len(p["regions"])==3,"diagram")
                for r, rid in zip(p["regions"], REGIONS):
                    keys(r,FIELDS)
                    expect(r["region_id"]==rid,"region id")
                    texts(r,FIELDS)
                keys(a, ["alt_text_ar","alt_text_en"]); texts(a,["alt_text_ar","alt_text_en"])
            elif t=="formula":
                plain(p["formula"])
                keys(a, ["spoken_ar","spoken_en"]); texts(a,["spoken_ar","spoken_en"])
            else: keys(a, [])
        elif t in ("prediction","quiz"):
            qfields = "question_ar question_en options_ar options_en".split()
            quizfields = "correct_index hint_ar hint_en explanation_ar explanation_en".split() if t=="quiz" else []
            keys(p,qfields+quizfields); keys(a,[])
            texts(p,qfields[:2]); choices(p["options_ar"]); choices(p["options_en"])
            expect(len(p["options_ar"])==len(p["options_en"]),"option translations")
            if t=="quiz":
                quiz_count+=1
                expect(type(p["correct_index"]) is int and 0<=p["correct_index"]<len(p["options_ar"]),"answer")
                texts(p,quizfields[1:])
        elif t=="simulation":
            keys(p,["widget"]); expect(p["widget"] in ("ohms_voltage","ohms_resistance"),"simulation widget")
            keys(a,["alt_text_ar","alt_text_en"]); texts(a,["alt_text_ar","alt_text_en"])
        else: expect(False,"block type")
    expect(quiz_count>0,"missing mastery check")

def encode_preview(root):
    validate_preview(root)
    output=json.dumps(root,ensure_ascii=False,indent=2,sort_keys=True)+"\n"
    require(len(output.encode("utf-8")) <= 32768,"preview","asset too large")
    return output

def build_physics_preview():
    require(PHYSICS_SOURCE.stat().st_size <= 32768 and not PHYSICS_SOURCE.is_symlink(),"preview","invalid physics source")
    return encode_preview(json.loads(PHYSICS_SOURCE.read_text(encoding="utf-8")))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--write", action="store_true", help="regenerate the single debug asset")
    group.add_argument("--check", action="store_true", help="check asset against source tables without writing")
    args = parser.parse_args(argv)
    try:
        for asset, content in [(ASSET, build_preview()), (PHYSICS_ASSET, build_physics_preview())]:
            if args.check:
                require(asset.is_file() and asset.read_text(encoding="utf-8") == content, "preview", "stale debug asset; regenerate with --write")
            else:
                asset.parent.mkdir(parents=True, exist_ok=True)
                asset.write_text(content, encoding="utf-8", newline="\n")
    except (ContentError, OSError, UnicodeError, csv.Error, json.JSONDecodeError) as exc:
        print(f"Curriculum preview: {exc}", file=sys.stderr)
        return 1
    print("Curriculum preview asset verified" if args.check else "Curriculum preview asset generated")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
