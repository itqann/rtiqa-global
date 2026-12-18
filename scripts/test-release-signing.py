"""Test the owner signing gates without generating or exposing any private key."""
import importlib.util
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("signing", Path(__file__).with_name("configure-release-signing.py"))
signing = importlib.util.module_from_spec(spec)
spec.loader.exec_module(signing)

class SigningGatesTest(unittest.TestCase):
    def test_environment_is_private_and_main_branch_only(self):
        rule = {"deployment_branch_policy": {"custom_branch_policies": True, "protected_branches": False}}
        main = {"type": "branch", "name": "main"}
        with patch.object(signing, "owner_repo", return_value={"private": False}), self.assertRaises(SystemExit):
            signing.protected_environment()
        for branches in ([], [{"type": "tag", "name": "main"}], [dict(main, name="*")], [main, main]):
            with patch.object(signing, "owner_repo", return_value={"private": True}), patch.object(
                    signing, "api", side_effect=[rule, {"branch_policies": branches, "total_count": len(branches)}]
            ), self.assertRaises(SystemExit):
                signing.protected_environment()
        with patch.object(signing, "owner_repo", return_value={"private": True}), patch.object(
                signing, "api", side_effect=[rule, {"branch_policies": [main], "total_count": 1}, [], []]):
            self.assertEqual(signing.protected_environment(), (set(), set()))

    def test_audit_considers_org_and_other_environments(self):
        def metadata(route, select=None):
            if route.startswith("/environments?"):
                return ["archived/release", signing.ENVIRONMENT]
            if route.startswith("/actions/organization-secrets?"):
                return ["PREVIOUS_SIGNING_KEY"]
            if route.startswith("/environments/archived%2Frelease/variables?"):
                return [signing.CERT]
            return []
        with patch.object(signing, "owner_repo"), patch.object(signing, "api", side_effect=metadata):
            secrets, variables, releases = signing.inventory()
            self.assertEqual(secrets, {"PREVIOUS_SIGNING_KEY"})
            self.assertEqual(variables, {signing.CERT})
            self.assertTrue(signing.previous_identity(secrets, set(), releases))
            self.assertTrue(signing.previous_identity(set(), variables, releases))

    def test_secret_value_only_uses_stdin_to_the_pinned_environment(self):
        with patch.object(signing, "run") as invoke:
            signing.gh("secret", "set", "KEY_ALIAS", data=b"fixture")
            invoke.assert_called_once_with(["gh", "secret", "set", "KEY_ALIAS", "--env",
                "android-production-release", "--repo", "github.com/itqann/rtiqa-global"], data=b"fixture")

    def test_fingerprint_normalization_and_rejection(self):
        self.assertEqual(signing.fingerprint(":".join(["AB"] * 32)), "ab" * 32)
        for invalid in ("", "abc", "g" * 64):
            with self.assertRaises(SystemExit):
                signing.fingerprint(invalid)

    def test_play_must_share_the_app_signature_in_single_key_mode(self):
        cert = "a" * 64
        signing.validate_play("unregistered", cert, "", "")
        signing.validate_play("same-key", cert, cert, cert)
        for state, app, upload in (
            ("unregistered", cert, ""),
            ("same-key", "b" * 64, cert),
            ("same-key", cert, "b" * 64),
        ):
            with self.subTest(state=state, app=app, upload=upload), self.assertRaises(SystemExit):
                signing.validate_play(state, cert, app, upload)

    def test_public_variables_are_preserved_or_rejected(self):
        name = signing.CERT
        cert = "a" * 64
        with patch.object(signing, "read_variable", return_value=cert.upper()) as api:
            signing.ensure_variable(name, cert, {name})
            api.assert_called_once_with(name)
        with patch.object(signing, "read_variable", return_value="b" * 64) as api, self.assertRaises(SystemExit):
            signing.ensure_variable(name, cert, {name})
            api.assert_called_once_with(name)
        with patch.object(signing, "gh") as api:
            signing.ensure_variable(name, cert, set())
            api.assert_called_once_with("variable", "set", name, data=cert.encode())

    def test_private_paths_never_inside_checkout_or_public(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp)
            self.assertEqual(signing.private_directory(path), path.resolve())
            path.chmod(0o755)
            with self.assertRaises(SystemExit):
                signing.private_directory(path)
            path.chmod(0o700)
            with patch.object(signing, "ROOT", path.resolve()):
                with self.assertRaises(SystemExit):
                    signing.private_directory(path)

    def test_creation_stops_if_prior_signing_identity_exists(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            primary = root / "owner"
            backup = root / "backup"
            primary.mkdir(mode=0o700)
            backup.mkdir(mode=0o700)
            args = ["configure-release-signing.py", "create", "--keystore", str(primary / "new.jks"),
                    "--backup-dir", str(backup), "--backup-recipient", "a" * 40, "--play-state", "unregistered"]
            for inventory in (({"STORE_PASSWORD"}, set(), []),
                              (set(), {"RTIQA_UPLOAD_CERT_SHA256"}, []),
                              (set(), {"RTIQA_APP_SIGNING_CERT_SHA256"}, []),
                              ({"RELEASE_KEYSTORE"}, set(), []),
                              (set(), set(), [{"tagName":"v1.0.0"}])):
                with self.subTest(inventory=inventory), patch("sys.argv", args), \
                        patch.object(signing, "inventory", return_value=inventory), \
                        patch.object(signing.sys.stdin, "isatty", return_value=True), \
                        patch.object(signing.sys.stderr, "isatty", return_value=True), \
                        patch.object(signing, "verify_backup_recipient"), \
                        patch.dict(signing.os.environ, {"GITHUB_ACTIONS": ""}), \
                        patch.object(signing, "password") as prompt, \
                        self.assertRaisesRegex(SystemExit, "possible previous signing identity"):
                    signing.main()
                prompt.assert_not_called()
                self.assertFalse((primary / "new.jks").exists())

    def test_creation_requires_owner_confirmation_before_password_or_key_generation(self):
        with tempfile.TemporaryDirectory() as temp:
            primary = Path(temp) / "owner"
            backup = Path(temp) / "backup"
            primary.mkdir(mode=0o700)
            backup.mkdir(mode=0o700)
            args = ["configure-release-signing.py", "create", "--keystore", str(primary / "new.jks"),
                    "--backup-dir", str(backup), "--backup-recipient", "a" * 40, "--play-state", "unregistered"]
            with patch("sys.argv", args), \
                    patch.object(signing, "inventory", return_value=(set(), set(), [])), \
                    patch.object(signing.sys.stdin, "isatty", return_value=True), \
                    patch.object(signing.sys.stderr, "isatty", return_value=True), \
                    patch.dict(signing.os.environ, {"GITHUB_ACTIONS": ""}), \
                    patch.object(signing, "verify_backup_recipient"), \
                    patch("builtins.input", return_value="not confirmed"), \
                    patch.object(signing, "password") as prompt, \
                    self.assertRaisesRegex(SystemExit, "absence of a prior official key was not confirmed"):
                signing.main()
            prompt.assert_not_called()
            self.assertFalse((primary / "new.jks").exists())

    def test_owner_backup_roundtrip_on_disposable_fixture(self):
        # Reuse the database drill's isolated one-day GPG identity. No production
        # keystore, password or GitHub access is needed for this check.
        import os
        recipient = os.environ.get("RTIQA_DRILL_RECIPIENT")
        if not recipient:
            with self.assertRaises(SystemExit):
                signing.verify_backup_recipient("unverified")
            return
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp)
            fixture = folder / "random-data"
            fixture.write_bytes(os.urandom(4096))
            signing.encrypted_backup(fixture, folder, recipient, "1" * 64)
            fixture.write_bytes(os.urandom(4096))
            with self.assertRaisesRegex(SystemExit, "does not match"):
                signing.encrypted_backup(fixture, folder, recipient, "1" * 64)


if __name__ == "__main__":
    unittest.main()
