#!/usr/bin/env python3
"""Compile a review-pending tabular curriculum pack into existing Rtiqa authoring requests.

No network, credentials, database writes, publishing, or asset fetching.
"""
import argparse
import csv
import io
import json
import re
import sys
import uuid
from collections import defaultdict
from pathlib import Path
from urllib.parse import urlsplit

SCHEMA_VERSION = 1
MAX_BYTES = 2_000_000
MAX_ROWS = 5000
IDENTIFIER = re.compile(r"[A-Z0-9][A-Z0-9_-]{2,99}\Z")
COUNTRY = re.compile(r"[A-Z]{2}\Z")
LOCALE = re.compile(r"[a-z]{2,3}(?:-[A-Z]{2})?\Z")
HEADERS = {
    "books": "book_id framework_code framework_title_ar framework_title_en country_code education_system program_type stage grade_level semester part language_code subject title_ar title_en description_ar description_en edition_year source_url source_attribution source_kind verification_status rights_status",
    "units": "unit_id book_id unit_order title_ar title_en description_ar description_en source_page",
    "lessons": "lesson_id unit_id lesson_order source_page title_ar title_en summary_ar summary_en minutes topic_tag prerequisite_lesson_id source_url review_status",
    "objectives": "objective_id lesson_id objective_order skill_code objective_ar objective_en mastery_evidence_ar mastery_evidence_en",
    "steps": "step_id lesson_id step_order phase title_ar title_en body_ar body_en narration_ar narration_en",
    "activities": "activity_id lesson_id objective_id activity_order stage type instruction_ar instruction_en option_a_ar option_b_ar option_c_ar option_a_en option_b_en option_c_en correct_option hint_ar hint_en feedback_ar feedback_en evidence_ar evidence_en",
    "media": "asset_id lesson_id owner_id kind locale description_ar description_en alt_text_ar alt_text_en status delivery local_path published_url sha256 license",
}
HEADERS = {name: fields.split() for name, fields in HEADERS.items()}
OPTIONAL = {
    "books": {"semester"},
    "lessons": {"prerequisite_lesson_id"},
    "activities": {"option_a_ar","option_b_ar","option_c_ar","option_a_en","option_b_en","option_c_en","correct_option"},
    "media": {"local_path","published_url","sha256","license"},
}
KEYS = dict(zip(HEADERS, ("book_id","unit_id","lesson_id","objective_id","step_id","activity_id","asset_id")))
PHASES = {"observe", "explain", "apply"}
MEDIA_KINDS = {"audio", "image", "video", "interactive"}
STAGES = {"practice", "mastery"}

class ContentError(ValueError):
    pass

def require(condition, where, message):
    if not condition:
        raise ContentError(f"{where}: {message}")

def identifier(value, where):
    require(IDENTIFIER.fullmatch(value), where, "invalid stable identifier")

def text_value(value, where, max_length=6000):
    require(value == value.strip() and 0 < len(value) <= max_length, where, "missing, padded, or oversized value")
    require(not any(ord(c) < 32 and c not in "\n\t" or ord(c) == 127 for c in value), where, "control character")
    # Prevent untrusted spreadsheet formula interpretation when authors open CSVs.
    require(not value.startswith(("=", "+", "-", "@", "\t", "\r")), where, "spreadsheet formula prefix")

def integer(value, where, minimum=1, maximum=10000):
    require(re.fullmatch(r"[0-9]{1,6}", value) is not None, where, "expected integer")
    number = int(value)
    require(minimum <= number <= maximum, where, f"expected {minimum}..{maximum}")
    return number

def https(value, where):
    try:
        uri = urlsplit(value)
        valid = bool(uri.scheme == "https" and uri.hostname and "." in uri.hostname
                     and not uri.username and not uri.password and uri.port in (None, 443)
                     and not re.search(r"\s|[\\]", value))
    except ValueError:
        valid = False
    require(valid and len(value) <= 2048, where, "expected HTTPS source URL without credentials")

def read_table(pack, name):
    path = pack / (name + ".csv")
    require(path.is_file() and not path.is_symlink(), name, "missing table or symlink")
    with path.open("rb") as stream:
        data = stream.read(MAX_BYTES + 1)
    require(len(data) <= MAX_BYTES, name, "table too large")
    try:
        reader = csv.DictReader(io.StringIO(data.decode("utf-8-sig"), newline=""), strict=True)
        require(reader.fieldnames == HEADERS[name], name, "invalid header, order, or schema")
        rows = []
        seen = set()
        for row in reader:
            where = f"{name}.csv:{reader.line_num}"
            require(len(rows) < MAX_ROWS, where, "too many rows")
            require(None not in row and all(v is not None for v in row.values()), where, "incorrect column count")
            for field, value in row.items():
                if value or field not in OPTIONAL.get(name, set()):
                    text_value(value, f"{where}.{field}")
            key = row[KEYS[name]]
            identifier(key, where)
            require(key not in seen, where, "duplicate identifier")
            seen.add(key)
            for field in row:
                if (field.endswith("_id") and row[field]) or field in ("framework_code", "skill_code", "topic_tag"):
                    identifier(row[field], f"{where}.{field}")
            rows.append(row)
        require(bool(rows), name, "empty table")
        return rows
    except (UnicodeError, csv.Error) as exc:
        raise ContentError(f"{name}: invalid UTF-8 or CSV ({exc})") from exc

def ordered(rows, parent, order, field):
    groups = defaultdict(list)
    for row in rows:
        groups[row[parent]].append(row)
    for pid, group in groups.items():
        group.sort(key=lambda x: integer(x[order], x[field]))
        require([int(x[order]) for x in group] == list(range(1, len(group)+1)), pid, f"{order} must be contiguous, unique and start at 1")
    return groups

def index(rows, field):
    return {r[field]: r for r in rows}

def validate(pack):
    t = {name: read_table(pack, name) for name in HEADERS}
    require(len(t["books"]) == 1, "books", "one book/version per pack")
    b = t["books"][0]
    require(COUNTRY.fullmatch(b["country_code"]), b["book_id"], "invalid ISO alpha-2 country code syntax")
    require(LOCALE.fullmatch(b["language_code"]), b["book_id"], "invalid language tag syntax")
    require(b["program_type"] in {"SCHOOL","UNIVERSITY","VOCATIONAL","SELF_PACED"}, b["book_id"], "unsupported program type")
    require(b["source_kind"] in {"SECONDARY_INDEX", "PRIMARY_BOOK", "ORIGINAL_CURRICULUM"}, b["book_id"], "invalid source kind")
    require(b["verification_status"] == "REVIEW_PENDING" and b["rights_status"] == "UNVERIFIED", b["book_id"], "this compiler accepts review-pending drafts only")
    integer(b["edition_year"], b["book_id"], 1900, 2200)
    integer(b["part"], b["book_id"], 1, 99)
    https(b["source_url"], b["book_id"])
    for field in ("education_system","stage","grade_level","subject","title_ar","title_en","framework_title_ar","framework_title_en"):
        text_value(b[field], f"books.{field}", {"education_system":100,"stage":80,"grade_level":80,"subject":32}.get(field,255))
    if b["semester"]:
        text_value(b["semester"], "books.semester", 50)
    units = index(t["units"], "unit_id")
    lessons = index(t["lessons"], "lesson_id")
    objectives = index(t["objectives"], "objective_id")
    steps = index(t["steps"], "step_id")
    activities = index(t["activities"], "activity_id")
    all_ids = [r[KEYS[n]] for n,rs in t.items() for r in rs]
    require(len(set(all_ids)) == len(all_ids), "pack", "identifiers must also be unique across tables")
    for u in t["units"]:
        require(u["book_id"] == b["book_id"], u["unit_id"], "unknown book")
        integer(u["source_page"], u["unit_id"])
        for field in ("title_ar","title_en"):
            text_value(u[field], u["unit_id"], 255)
    ug = ordered(t["units"], "book_id", "unit_order", "unit_id")
    lg = ordered(t["lessons"], "unit_id", "lesson_order", "lesson_id")
    require(set(lg) == set(units), "lessons", "every unit needs lessons and all units must exist")
    sequence = [l for u in ug[b["book_id"]] for l in lg[u["unit_id"]]]
    previous = set()
    for l in sequence:
        k = l["lesson_id"]
        integer(l["source_page"], k)
        integer(l["minutes"], k, 1, 90)
        require(l["review_status"] == "REVIEW_PENDING", k, "lesson must remain review-pending")
        require(not l["prerequisite_lesson_id"] or l["prerequisite_lesson_id"] in previous, k, "prerequisite must be an earlier lesson in the same pack")
        https(l["source_url"], k)
        for field in ("title_ar","title_en"):
            text_value(l[field], k, 255)
        previous.add(k)
    og = ordered(t["objectives"], "lesson_id", "objective_order", "objective_id")
    sg = ordered(t["steps"], "lesson_id", "step_order", "step_id")
    ag = ordered(t["activities"], "lesson_id", "activity_order", "activity_id")
    mg = defaultdict(list)
    for group, name in ((og,"objectives"),(sg,"steps"),(ag,"activities")):
        require(set(group) == set(lessons), name, "each lesson needs rows; no dangling lesson reference")
    for k, group in sg.items():
        require([r["phase"] for r in group] == ["observe","explain","apply"], k, "expected observation, explanation and application steps in order")
    for a in t["activities"]:
        k = a["activity_id"]
        require(a["objective_id"] in objectives and objectives[a["objective_id"]]["lesson_id"] == a["lesson_id"], k, "objective must belong to same lesson")
        require(a["stage"] in STAGES, k, "invalid stage")
        option_fields = [f"option_{v}_{lang}" for lang in ("ar","en") for v in "abc"]
        if a["type"] == "choice":
            require(all(a[f] for f in option_fields) and a["correct_option"] in "ABC" and len(a["correct_option"]) == 1, k, "choice needs three bilingual options and one correct option")
            for lang in ("ar","en"):
                require(len({a[f"option_{v}_{lang}"].casefold() for v in "abc"}) == 3, k, "duplicate choice options")
        elif a["type"] == "guided_practice":
            require(a["stage"] == "practice" and not any(a[f] for f in option_fields + ["correct_option"]), k, "guided practice cannot have scored choices")
        else:
            raise ContentError(f"{k}: unsupported activity type")
    for k, group in ag.items():
        require(any(a["type"] == "guided_practice" for a in group), k, "guided application is required")
        mastered = {a["objective_id"] for a in group if a["stage"] == "mastery" and a["type"] == "choice"}
        require(mastered == {o["objective_id"] for o in og[k]}, k, "every objective needs a mastery checkpoint")
    for a in t["media"]:
        k = a["asset_id"]
        require(a["lesson_id"] in lessons, k, "unknown lesson")
        owner = steps.get(a["owner_id"]) or activities.get(a["owner_id"])
        require(owner and owner["lesson_id"] == a["lesson_id"], k, "asset owner must be a step or activity in same lesson")
        require(a["kind"] in MEDIA_KINDS and LOCALE.fullmatch(a["locale"]) and a["delivery"] in {"offline","online_optional"}, k, "invalid media kind, locale or delivery")
        # Planned assets must not masquerade as downloadable files.
        require(a["status"] == "PLANNED" and not any(a[f] for f in ("local_path","published_url","sha256","license")), k, "draft media must be planned with no fabricated paths, URLs or licenses")
        mg[a["lesson_id"]].append(a)
    for k in lessons:
        require({"audio","image"}.issubset({a["kind"] for a in mg[k]}), k, "plan at least audio and image for accessible learning")
    return t, sequence, og, sg, ag

def compile_pack(pack):
    t, sequence, og, sg, ag = validate(pack)
    b = t["books"][0]
    provenance = f'{b["source_attribution"]}. Original Rtiqa draft; source verification and rights review pending.'
    shared = dict(countryCode=b["country_code"], educationSystem=b["education_system"], programType=b["program_type"],
                  stage=b["stage"], gradeLevel=b["grade_level"], semester=b["semester"] or None, languageCode=b["language_code"],
                  sourceAttribution=provenance, sourceUrl=b["source_url"], verificationStatus="REVIEW_PENDING")
    course = dict(shared, title=b["title_ar"], titleEn=b["title_en"],
                  description=b["description_ar"], descriptionEn=b["description_en"],
                  discipline=b["subject"], contentStatus="DRAFT", isOfflineDownloadable=False,
                  durationMinutes=sum(int(l["minutes"]) for l in sequence), targetAgeGroup="ALL")
    framework = dict(shared, code=b["framework_code"], titleAr=b["framework_title_ar"], titleEn=b["framework_title_en"],
                     availabilityStatus="IN_REVIEW")
    unit_requests = [dict(unit_id=u["unit_id"], source_page=int(u["source_page"]), request=dict(
        titleAr=u["title_ar"], titleEn=u["title_en"], descriptionAr=u["description_ar"], descriptionEn=u["description_en"], unitOrder=int(u["unit_order"])))
        for u in sorted(t["units"], key=lambda u: int(u["unit_order"]))]
    lesson_requests = []
    for order,l in enumerate(sequence,1):
        k = l["lesson_id"]
        steps = [dict(title_ar=s["title_ar"], title_en=s["title_en"], body_ar=s["body_ar"], body_en=s["body_en"]) for s in sg[k]]
        checkpoints = []
        for a in ag[k]:
            if a["type"] == "guided_practice":
                steps.append(dict(title_ar="نشاط عملي", title_en="Hands-on practice", body_ar=a["instruction_ar"], body_en=a["instruction_en"]))
            else:
                checkpoints.append(dict(question_ar=a["instruction_ar"], question_en=a["instruction_en"],
                    options_ar=[a[f"option_{v}_ar"] for v in "abc"], options_en=[a[f"option_{v}_en"] for v in "abc"],
                    correct_index="ABC".index(a["correct_option"]), hint_ar=a["hint_ar"], hint_en=a["hint_en"],
                    explanation_ar=a["feedback_ar"], explanation_en=a["feedback_en"]))
        payload = dict(summary_ar=l["summary_ar"], summary_en=l["summary_en"], steps=steps,
                       takeaways_ar=[o["objective_ar"] for o in og[k]], takeaways_en=[o["objective_en"] for o in og[k]],
                       checkpoints=checkpoints)
        # Preserve a text fallback for the existing Android offline/TTS lesson player.
        content_ar = "\n\n".join([l["summary_ar"], *[s["body_ar"] for s in steps]])
        content_en = "\n\n".join([l["summary_en"], *[s["body_en"] for s in steps]])
        request = dict(title=l["title_ar"], titleEn=l["title_en"], content=content_ar, contentEn=content_en,
                       moduleOrder=order, estimatedMinutes=int(l["minutes"]), lessonType="INTERACTIVE",
                       interactivePayloadJson=json.dumps(payload, ensure_ascii=False, separators=(",",":")),
                       topicTag=l["topic_tag"], sourceUrl=l["source_url"], sourceAttribution=provenance)
        lesson_requests.append(dict(lesson_id=k, unit_id=l["unit_id"], source_page=int(l["source_page"]),
                                    prerequisite_lesson_id=l["prerequisite_lesson_id"] or None, request=request))
    return dict(schema_version=SCHEMA_VERSION, pack_id=b["book_id"], mode="DRAFT_ONLY", ready_for_publication=False,
                review_requirements=["Verify original edition and page references", "Obtain and record content/asset rights",
                    "Qualified educator review and approval", "Produce, verify and test offline media and Android learning experience"],
                source=b, framework_request=framework, course_request=course, units=unit_requests, lessons=lesson_requests,
                objectives=t["objectives"], narration=[{k:s[k] for k in ("step_id","lesson_id","step_order","narration_ar","narration_en")} for s in t["steps"]],
                activities=t["activities"], media_plan=t["media"])

def bind_lessons(plan, bindings):
    """Resolve server-allocated IDs without executing or guessing any API operation."""
    require(isinstance(bindings, dict) and set(bindings) == {"pack_id","course_id","unit_ids"}, "bindings", "expected pack_id, course_id and unit_ids")
    require(bindings["pack_id"] == plan["pack_id"], "bindings", "pack identifier mismatch")
    def canonical_uuid(value):
        require(isinstance(value,str), "bindings", "expected UUID string")
        try:
            parsed = uuid.UUID(value)
        except ValueError as exc:
            raise ContentError("bindings: invalid server UUID") from exc
        require(parsed.int != 0 and str(parsed) == value, "bindings", "expected nonzero canonical UUID")
        return value
    course_id = canonical_uuid(bindings["course_id"])
    unit_ids = bindings["unit_ids"]
    require(isinstance(unit_ids,dict) and set(unit_ids) == {u["unit_id"] for u in plan["units"]},
            "bindings", "must provide exactly one server UUID for each authored unit")
    ids = [canonical_uuid(v) for v in unit_ids.values()]
    require(len(set(ids)) == len(ids) and course_id not in ids, "bindings", "server unit UUIDs must be distinct")
    return dict(schema_version=SCHEMA_VERSION, pack_id=plan["pack_id"], mode="DRAFT_ONLY",
                ready_for_publication=False, course_id=course_id,
                warning="Review pending: execute only against an explicitly selected non-production draft; this file performs no writes.",
                lesson_requests=[dict(lesson_id=l["lesson_id"], method="POST",
                    path=f"/api/v1/courses/{course_id}/lessons",
                    body=dict(l["request"], unitId=unit_ids[l["unit_id"]])) for l in plan["lessons"]])

def encode(pack, bindings=None):
    plan = compile_pack(pack)
    if bindings is not None:
        plan = bind_lessons(plan, bindings)
    return json.dumps(plan, ensure_ascii=False, indent=2, sort_keys=True) + "\n"

def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pack", type=Path)
    parser.add_argument("--output", type=Path, help="write draft plan; no upload")
    parser.add_argument("--check", type=Path, help="compare existing plan against current tables")
    parser.add_argument("--bind", type=Path, help="resolve lesson request unit UUIDs from a JSON mapping; no network")
    args = parser.parse_args(argv)
    if args.output and args.check:
        parser.error("use only one of --output and --check")
    try:
        bindings = None
        if args.bind:
            with args.bind.open("rb") as stream:
                raw = stream.read(MAX_BYTES + 1)
            require(len(raw) <= MAX_BYTES, args.bind, "binding file too large")
            bindings = json.loads(raw)
            require(isinstance(bindings, dict), args.bind, "binding file must be a JSON object")
        encoded = encode(args.pack, bindings)
        if args.check:
            require(args.check.read_text(encoding="utf-8") == encoded, args.check, "draft plan is out of date")
        elif args.output:
            require(not args.output.exists() and not args.output.is_symlink(), args.output, "refusing to overwrite existing output; remove explicitly")
            args.output.parent.mkdir(parents=True, exist_ok=True)
            with args.output.open("x", encoding="utf-8", newline="\n") as out:
                out.write(encoded)
        else:
            sys.stdout.write(encoded)
    except (ContentError, OSError, json.JSONDecodeError, UnicodeError) as exc:
        print(f"Curriculum validation failed: {exc}", file=sys.stderr)
        return 1
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
