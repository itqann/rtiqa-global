import csv
import json
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import curriculum_content as c

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / "curriculum/ye/grade-01/science-part-01"

class CurriculumTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.pack = Path(self.tmp.name) / "pack"
        shutil.copytree(PACK, self.pack)

    def mutate(self, table, transform):
        p = self.pack / (table + ".csv")
        with p.open(encoding="utf-8", newline="") as f:
            rows = list(csv.DictReader(f))
        transform(rows)
        with p.open("w", encoding="utf-8", newline="") as f:
            w = csv.DictWriter(f, fieldnames=c.HEADERS[table])
            w.writeheader()
            w.writerows(rows)

    def change(self, table, row, field, value):
        self.mutate(table, lambda rows: rows[row].update({field: value}))

    def fails(self, message):
        with self.assertRaisesRegex(c.ContentError, message):
            c.compile_pack(self.pack)

    def test_complete_pilot_counts_and_order(self):
        p = c.compile_pack(PACK)
        self.assertEqual(len(p["units"]),4)
        self.assertEqual(len(p["lessons"]),14)
        self.assertEqual(len(p["objectives"]),28)
        self.assertEqual(len(p["narration"]),42)
        self.assertEqual(len(p["activities"]),42)
        self.assertEqual(len(p["media_plan"]),42)
        self.assertEqual([l["source_page"] for l in p["lessons"]], [7,11,15,19,31,39,45,50,54,67,71,76,86,91])
        self.assertEqual([l["request"]["moduleOrder"] for l in p["lessons"]], list(range(1,15)))
        self.assertEqual(p["course_request"]["durationMinutes"],112)

    def test_payload_compatible_with_current_android_parser(self):
        p = c.compile_pack(PACK)
        for l in p["lessons"]:
            request=l["request"]
            self.assertEqual(request["lessonType"],"INTERACTIVE")
            self.assertNotIn("unitId",request) # local ID is deliberately not a server UUID
            payload=json.loads(request["interactivePayloadJson"])
            self.assertEqual(set(payload),{"summary_ar","summary_en","steps","takeaways_ar","takeaways_en","checkpoints"})
            self.assertEqual(len(payload["steps"]),4)
            self.assertTrue(all(set(x)=={"title_ar","title_en","body_ar","body_en"} for x in payload["steps"]))
            self.assertEqual(len(payload["checkpoints"]),2)
            for q in payload["checkpoints"]:
                self.assertEqual(len(q["options_ar"]),len(q["options_en"]))
                self.assertIn(q["correct_index"],range(3))
                self.assertTrue(q["explanation_ar"] and q["explanation_en"])
            self.assertTrue(request["content"] and request["contentEn"])

    def test_all_draft_no_fabricated_urls(self):
        p=c.compile_pack(PACK)
        self.assertFalse(p["ready_for_publication"])
        self.assertEqual(p["course_request"]["contentStatus"],"DRAFT")
        self.assertEqual(p["framework_request"]["availabilityStatus"],"IN_REVIEW")
        self.assertFalse(p["course_request"]["isOfflineDownloadable"])
        self.assertNotIn("licenseType",p["course_request"])
        for l in p["lessons"]:
            self.assertNotIn("audioUrl",l["request"])
            self.assertNotIn("videoUrl",l["request"])
        for a in p["media_plan"]:
            self.assertEqual(a["status"],"PLANNED")
            self.assertFalse(a["local_path"] or a["published_url"] or a["sha256"] or a["license"])

    def test_deterministic(self):
        self.assertEqual(c.encode(PACK),c.encode(self.pack))

    def test_duplicate_identifier(self):
        self.mutate("lessons",lambda rows: rows.append(dict(rows[0])))
        self.fails("duplicate identifier")

    def test_dangling_unit(self):
        self.change("lessons",0,"unit_id","UNKNOWN-UNIT")
        self.fails("all units must exist|order must be contiguous")

    def test_duplicate_order(self):
        self.change("lessons",1,"lesson_order","1")
        self.fails("order must be contiguous")

    def test_cross_lesson_objective(self):
        t=c.read_table(self.pack,"objectives")
        self.change("activities",0,"objective_id",t[2]["objective_id"])
        self.fails("objective must belong to same lesson")

    def test_unfulfilled_mastery(self):
        self.mutate("activities",lambda r:r[2].update({"objective_id":r[1]["objective_id"]}))
        self.fails("every objective needs a mastery checkpoint")

    def test_wrong_answer(self):
        self.change("activities",1,"correct_option","D")
        self.fails("one correct option")

    def test_duplicate_answer_options(self):
        t=c.read_table(self.pack,"activities")
        self.change("activities",1,"option_b_ar",t[1]["option_a_ar"])
        self.fails("duplicate choice options")

    def test_missing_translation(self):
        self.change("steps",0,"body_en","")
        self.fails("missing")

    def test_invalid_source_scheme(self):
        self.change("books",0,"source_url","file:///etc/passwd")
        self.fails("HTTPS source URL")

    def test_url_credentials_blocked(self):
        self.change("books",0,"source_url","https://user:secret@example.com/")
        self.fails("HTTPS source URL")

    def test_dangling_media_owner(self):
        self.change("media",0,"owner_id","MISSING-STEP")
        self.fails("asset owner")

    def test_media_fake_url_blocked(self):
        self.change("media",0,"published_url","https://example.com/fake.mp3")
        self.fails("no fabricated")

    def test_media_status_blocked(self):
        self.change("media",0,"status","READY")
        self.fails("draft media")

    def test_unverified_publication_blocked(self):
        self.change("books",0,"verification_status","VERIFIED")
        self.fails("review-pending drafts")

    def test_prerequisite_future(self):
        t=c.read_table(self.pack,"lessons")
        self.change("lessons",0,"prerequisite_lesson_id",t[1]["lesson_id"])
        self.fails("earlier lesson")

    def test_invalid_source_page(self):
        self.change("lessons",0,"source_page","0")
        self.fails("expected 1")

    def test_invalid_phase(self):
        self.change("steps",0,"phase","explain")
        self.fails("observation")

    def test_spreadsheet_formula_prefix(self):
        self.change("lessons",0,"title_ar","=HYPERLINK(1)")
        self.fails("spreadsheet formula prefix")

    def test_bad_header(self):
        p=self.pack/"units.csv"
        p.write_text(p.read_text().replace("unit_id,","wrong_id,",1))
        self.fails("invalid header")

    def test_extra_csv_column(self):
        p=self.pack/"units.csv"
        with p.open("a") as f:
            f.write("too,many,fields,added,to,this,bad,row,now\n")
        self.fails("incorrect column count")

    def make_bindings(self, plan):
        import uuid
        return {"pack_id":plan["pack_id"],"course_id":str(uuid.UUID(int=1)),
                "unit_ids":{u["unit_id"]:str(uuid.UUID(int=n)) for n,u in enumerate(plan["units"],2)}}

    def test_bind_unit_ids(self):
        p=c.compile_pack(PACK)
        b=self.make_bindings(p)
        result=c.bind_lessons(p,b)
        self.assertFalse(result["ready_for_publication"])
        self.assertEqual(len(result["lesson_requests"]),14)
        for l,req in zip(p["lessons"],result["lesson_requests"]):
            self.assertEqual(req["path"],f'/api/v1/courses/{b["course_id"]}/lessons')
            self.assertEqual(req["body"]["unitId"],b["unit_ids"][l["unit_id"]])
            self.assertEqual(req["method"],"POST")

    def test_missing_binding(self):
        p=c.compile_pack(PACK)
        b=self.make_bindings(p)
        b["unit_ids"].pop(next(iter(b["unit_ids"])))
        with self.assertRaisesRegex(c.ContentError,"exactly one"):
            c.bind_lessons(p,b)

    def test_invalid_binding_uuid(self):
        p=c.compile_pack(PACK)
        b=self.make_bindings(p)
        b["course_id"]="not-a-uuid"
        with self.assertRaisesRegex(c.ContentError,"invalid server UUID"):
            c.bind_lessons(p,b)

    def test_duplicate_server_uuid(self):
        p=c.compile_pack(PACK)
        b=self.make_bindings(p)
        keys=list(b["unit_ids"])
        b["unit_ids"][keys[0]]=b["unit_ids"][keys[1]]
        with self.assertRaisesRegex(c.ContentError,"distinct"):
            c.bind_lessons(p,b)

    def test_cli_write_check_and_no_overwrite(self):
        cmd=[sys.executable,"-B",str(ROOT/"scripts/curriculum_content.py"),str(PACK)]
        out=Path(self.tmp.name)/"plan.json"
        subprocess.run(cmd+["--output",str(out)],check=True,capture_output=True)
        subprocess.run(cmd+["--check",str(out)],check=True,capture_output=True)
        self.assertNotEqual(subprocess.run(cmd+["--output",str(out)],capture_output=True).returncode,0)
        out.write_text("{}")
        self.assertNotEqual(subprocess.run(cmd+["--check",str(out)],capture_output=True).returncode,0)

if __name__ == "__main__":
    unittest.main()
