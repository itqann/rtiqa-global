import unittest
from unittest.mock import patch
import cloud


class OperatorTests(unittest.TestCase):
    def test_plan_offline(self):
        with patch("sys.argv", ["cloud.py"]), patch.object(cloud, "google") as api, patch("subprocess.run") as proc:
            cloud.main()
            api.assert_not_called()
            proc.assert_not_called()

    def test_all_mutations_require_specific_approval(self):
        for phase in ("secrets","backup","alerts","migrate"):
            with self.subTest(phase=phase), patch("sys.argv", ["cloud.py",phase,"--approve","other"]), \
                    patch("subprocess.run") as proc, self.assertRaises(SystemExit):
                cloud.main()
            proc.assert_not_called()

    def test_principal_email_only(self):
        with patch.object(cloud,"google",return_value={"access":"GRANTED"}) as api:
            self.assertTrue(cloud.permission(cloud.RUNTIME,"//target","test"))
            self.assertEqual(api.call_args.args[2]["accessTuple"]["principal"],cloud.RUNTIME)

    def test_ambiguous_access_is_not_denial(self):
        for value in ("UNKNOWN_INFO_DENIED","UNKNOWN_CONDITIONAL",None):
            with patch.object(cloud,"google",return_value={"access":value}), self.assertRaises(SystemExit):
                cloud.permission(cloud.RUNTIME,"//target","test")

    def test_api_denial_prevents_provision(self):
        with patch("sys.argv",["cloud.py","secrets","--approve","secrets-"+cloud.REF]), \
                patch("subprocess.run"), patch.object(cloud,"audit",side_effect=SystemExit("HTTP_403")), \
                patch.object(cloud,"provision") as provision, self.assertRaises(SystemExit):
            cloud.main()
        provision.assert_not_called()

    def test_foreign_name_collision_never_overwritten(self):
        with patch.object(cloud,"google",return_value={"labels":{}}) as api, self.assertRaises(SystemExit):
            cloud.inventory("builder","1")
        self.assertEqual(api.call_count,1)

    def test_metadata_does_not_read_values(self):
        with patch.object(cloud,"google",return_value=None) as api:
            pending = cloud.inventory("builder","1")
            self.assertEqual(set(pending),set(cloud.FIELDS))
            for entry in api.call_args_list:
                self.assertIn("/secrets/RTIQA_ANDROID_",entry.args[1])
                self.assertNotIn(":access",entry.args[1])

    def test_legacy_access_stops_before_secret_creation(self):
        def metadata(service,path):
            if service=="cloudbuild":
                return {"approvalConfig":{"approvalRequired":True}, "filename":"cloudbuild.yaml",
                        "serviceAccount":"builder@test.iam.gserviceaccount.com"}
            if service=="run":
                return {"template":{"serviceAccount":cloud.RUNTIME,"containers":[{"env":[]}]}}
            return {"projectNumber":"123"}
        with patch.object(cloud,"google",side_effect=metadata), patch.object(cloud,"permission",return_value=True), \
                self.assertRaisesRegex(SystemExit,"legacy access"):
            cloud.audit("global")


if __name__ == "__main__":
    unittest.main()
