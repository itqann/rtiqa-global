import copy
import json
import unittest

from curriculum_content import ContentError, compile_pack
from curriculum_preview import (
    ASSET, LESSON_ID, PACK, PHYSICS_ASSET, build_preview, build_physics_preview,
    validate_preview,
)

class CurriculumPreviewTests(unittest.TestCase):
    def test_generated_assets_reproducible_and_bounded(self):
        for build, asset in ((build_preview, ASSET), (build_physics_preview, PHYSICS_ASSET)):
            output = build()
            self.assertEqual(output, asset.read_text(encoding="utf-8"))
            self.assertLess(len(output.encode("utf-8")), 32768)
            preview = json.loads(output)
            self.assertEqual(preview["mode"], "DRAFT_ONLY")
            self.assertEqual(preview["schema_version"], 2)
            self.assertEqual([b["sort_order"] for b in preview["blocks"]], list(range(1, len(preview["blocks"])+1)))
            validate_preview(preview)

    def test_body_exact_existing_content_not_hardcoded_questions(self):
        source = next(l for l in compile_pack(PACK)["lessons"] if l["lesson_id"] == LESSON_ID)
        preview = json.loads(build_preview())
        payload = json.loads(source["request"]["interactivePayloadJson"])
        self.assertEqual(preview["lesson_id"], LESSON_ID)
        self.assertEqual(preview["title_ar"], source["request"]["title"])
        self.assertEqual([b["payload_json"] for b in preview["blocks"] if b["block_type"]=="quiz"], payload["checkpoints"])
        self.assertEqual([{k:v for k,v in b["payload_json"].items() if k in payload["steps"][0]}
                          for b in preview["blocks"] if b["block_type"] in ("explanation","explore")],payload["steps"])
        regions=next(b["payload_json"]["regions"] for b in preview["blocks"] if b["block_type"]=="explore")
        self.assertEqual([r["region_id"] for r in regions], ["head","torso","limbs"])

    def test_physics_has_same_quiz_and_explanation_blocks_and_registered_widgets(self):
        lesson=json.loads(build_physics_preview())
        self.assertEqual([b["payload_json"]["widget"] for b in lesson["blocks"] if b["block_type"]=="simulation"],
                         ["ohms_voltage","ohms_resistance"])
        self.assertEqual([b["payload_json"]["correct_index"] for b in lesson["blocks"] if b["block_type"]=="quiz"],[1,0,2])
        self.assertEqual(next(b["payload_json"]["formula"] for b in lesson["blocks"] if b["block_type"]=="formula"),"I = V ÷ R")

    def test_invalid_payloads_rejected(self):
        body=json.loads(build_preview())
        physics=json.loads(build_physics_preview())
        cases=[]
        def changed(root, modify):
            value=copy.deepcopy(root)
            modify(value)
            cases.append(value)
        changed(body,lambda r:r.update(mode="PUBLISHED"))
        changed(body,lambda r:r.update(schema_version=True))
        changed(body,lambda r:r["blocks"][0].update(block_type="script"))
        changed(body,lambda r:r["blocks"][0]["payload_json"].update(script="alert(1)"))
        changed(body,lambda r:r["blocks"][0]["payload_json"].update(body_ar="<script>alert(1)</script>"))
        changed(body,lambda r:r["blocks"][0]["payload_json"].update(body_ar="javascript:alert(1)"))
        changed(body,lambda r:r["blocks"][1].update(id=r["blocks"][0]["id"]))
        changed(body,lambda r:r["blocks"][1].update(sort_order=1))
        changed(body,lambda r:r["blocks"][-1]["payload_json"].update(correct_index=90))
        changed(body,lambda r:r["blocks"][-1]["payload_json"].update(correct_index=True))
        changed(body,lambda r:r["blocks"][-1]["payload_json"].update(options_en=["Only one"]))
        changed(physics,lambda r:r["blocks"][1]["payload_json"].update(widget="https://example.com/plugin"))
        changed(physics,lambda r:r["blocks"][1]["accessibility_json"].update(alt_text_en=""))
        for n,case in enumerate(cases):
            with self.subTest(n=n),self.assertRaises(ContentError):
                validate_preview(case)

    def test_not_production_assets(self):
        for asset in (ASSET,PHYSICS_ASSET):
            self.assertIn("/src/debug/assets/",asset.as_posix())
            for variant in ("main","release","staging"):
                self.assertFalse(asset.parents[3].joinpath(variant,"assets/curriculum",asset.name).exists())

if __name__ == "__main__":
    unittest.main()
