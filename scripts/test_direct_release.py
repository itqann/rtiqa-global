import copy
import tempfile
import unittest
from pathlib import Path

from direct_release import (APK_TYPE, IMMUTABLE, LATEST, MUTABLE,
                            publish, release_metadata)


class MemoryStore:
    def __init__(self):
        self.objects = {}
        self.writes = []
        self.fail_latest = False

    def head(self, key):
        entry = self.objects.get(key)
        return copy.deepcopy(entry[0]) if entry else None

    def put(self, key, apk, metadata, cache, previous):
        current = self.head(key)
        if (current or {}).get("ETag") != (previous or {}).get("ETag"):
            raise RuntimeError("CAS failed")
        if key == LATEST and self.fail_latest:
            raise RuntimeError("Simulated concurrent update")
        contents = apk.read_bytes()
        self.writes.append(key)
        self.objects[key] = ({"Metadata": dict(metadata), "ContentLength": len(contents),
                              "ContentType": APK_TYPE, "CacheControl": cache,
                              "ETag": str(len(self.writes))}, contents)

    def download(self, key, path):
        path.write_bytes(self.objects[key][1])


class DirectReleaseTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.apk = Path(self.tmp.name) / "test.apk"
        self.apk.write_bytes(b"fixture-not-a-real-apk")
        self.store = MemoryStore()

    def meta(self, code="1", certificate="a" * 64, name="1.0.0"):
        return release_metadata(self.apk, name, code, certificate)

    def test_first_release_immutable_before_latest_and_idempotent(self):
        key = publish(self.store, self.apk, self.meta())
        self.assertEqual(self.store.writes, [key, LATEST])
        self.assertEqual(self.store.head(key)["CacheControl"], IMMUTABLE)
        self.assertEqual(self.store.head(LATEST)["CacheControl"], MUTABLE)
        publish(self.store, self.apk, self.meta())
        self.assertEqual(self.store.writes, [key, LATEST])

    def test_higher_version_preserves_previous(self):
        old = publish(self.store, self.apk, self.meta())
        self.apk.write_bytes(b"updated fixture")
        publish(self.store, self.apk, self.meta("2", name="1.1.0"))
        self.assertEqual(self.store.head(LATEST)["Metadata"]["version-code"], "2")
        self.assertEqual(self.store.head(old)["Metadata"]["version-code"], "1")

    def test_downgrade_rejected(self):
        publish(self.store, self.apk, self.meta("2"))
        with self.assertRaisesRegex(RuntimeError, "downgrade"):
            publish(self.store, self.apk, self.meta())

    def test_same_code_different_bytes_rejected(self):
        publish(self.store, self.apk, self.meta())
        self.apk.write_bytes(b"different")
        with self.assertRaisesRegex(RuntimeError, "already used"):
            publish(self.store, self.apk, self.meta())

    def test_signer_change_rejected(self):
        publish(self.store, self.apk, self.meta())
        with self.assertRaisesRegex(RuntimeError, "identity"):
            publish(self.store, self.apk, self.meta("2", "b" * 64))

    def test_corrupt_immutable_object_does_not_advance_latest(self):
        metadata = self.meta()
        key = "releases/1/rtiqa-global.apk"
        self.store.put(key, self.apk, metadata, IMMUTABLE, None)
        self.store.objects[key] = (self.store.objects[key][0], b"corrupt")
        with self.assertRaisesRegex(RuntimeError, "content mismatch"):
            publish(self.store, self.apk, metadata)
        self.assertIsNone(self.store.head(LATEST))

    def test_failed_latest_update_leaves_previous_release(self):
        publish(self.store, self.apk, self.meta())
        old = self.store.head(LATEST)
        self.store.fail_latest = True
        with self.assertRaisesRegex(RuntimeError, "concurrent"):
            publish(self.store, self.apk, self.meta("2"))
        self.assertEqual(self.store.head(LATEST), old)

    def test_private_package_preparation_does_not_publish_to_r2(self):
        workflow = (Path(__file__).resolve().parents[1] / ".github/workflows/release.yml").read_text()
        self.assertIn('"$CONFIRMATION" == PREPARE || "$CONFIRMATION" == PUBLISH', workflow)
        publish_step = workflow.split("- name: Publish only the verified APK", 1)[1]
        publish_step = publish_step.split("- name:", 1)[0]
        self.assertIn("if: inputs.confirmation == 'PUBLISH'", publish_step)
        self.assertIn("scripts/direct_release.py app/build/outputs/apk/release/app-release.apk", publish_step)
        private_step = workflow.split("- name: Retain verified signed packages privately", 1)[1].split("- name:", 1)[0]
        self.assertIn("app/build/outputs/apk/release/app-release.apk", private_step)
        self.assertIn("app/build/outputs/bundle/release/app-release.aab", private_step)
        self.assertNotIn("keystore", private_step)
        self.assertNotIn("R2_", private_step)
        self.assertLess(workflow.index("Recheck approved main, backend, and private source"),
                        workflow.index("Retain verified signed packages privately"))

    def test_invalid_version_inputs_fail_closed(self):
        for code in ("0", "01", "2100000001", "-1"):
            with self.subTest(code=code), self.assertRaises(RuntimeError):
                self.meta(code)
        for name in ("v1.0.0", "1.0.0-beta", "1.01.0"):
            with self.subTest(name=name), self.assertRaises(RuntimeError):
                self.meta(name=name)
        with self.assertRaises(RuntimeError):
            self.meta(certificate="invalid")


if __name__ == "__main__":
    unittest.main()
