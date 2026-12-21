import json
import unittest

from curriculum_content import compile_pack
from curriculum_preview import ASSET, LESSON_ID, PACK, build_preview

class CurriculumPreviewTests(unittest.TestCase):
    def test_debug_asset_reproducible_and_single_lesson(self):
        output = build_preview()
        self.assertEqual(output, ASSET.read_text(encoding="utf-8"))
        self.assertLess(len(output.encode("utf-8")), 32_768)
        preview = json.loads(output)
        self.assertEqual(preview["mode"], "DRAFT_ONLY")
        self.assertEqual(preview["lesson_id"], LESSON_ID)
        self.assertEqual(len(preview["narration"]), 4)
        self.assertEqual([r["region_id"] for r in preview["regions"]], ["head", "torso", "limbs"])

    def test_exact_existing_payload_not_hardcoded_questions(self):
        source = next(l for l in compile_pack(PACK)["lessons"] if l["lesson_id"] == LESSON_ID)
        preview = json.loads(build_preview())
        self.assertEqual(preview["interactive_payload"], json.loads(source["request"]["interactivePayloadJson"]))
        self.assertEqual(preview["title_ar"], source["request"]["title"])
        self.assertEqual(preview["source_url"], source["request"]["sourceUrl"])

    def test_not_a_production_asset(self):
        self.assertIn("/src/debug/assets/", ASSET.as_posix())
        for variant in ("main", "release", "staging"):
            self.assertFalse(ASSET.parents[3].joinpath(variant,"assets/curriculum/body_pilot.json").exists())

if __name__ == "__main__":
    unittest.main()
