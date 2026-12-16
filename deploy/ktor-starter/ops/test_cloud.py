import os
import subprocess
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

    @staticmethod
    def metadata(service, path):
        if service == "cloudbuild":
            return {"approvalConfig":{"approvalRequired":True}, "filename":"cloudbuild.yaml",
                    "serviceAccount":"builder@" + cloud.PROJECT + ".iam.gserviceaccount.com"}
        if service == "run":
            return {"template":{"serviceAccount":cloud.RUNTIME,"containers":[{"env":[]}]}}
        if service == "iam":
            return {"projectId":cloud.PROJECT, "email":path.split("/")[-1]}
        return {"projectNumber":"123"}

    @staticmethod
    def intended(account, target, action):
        return account != cloud.RUNTIME and action in (
            "run.services.get", "run.services.update", "iam.serviceAccounts.actAs",
            "logging.logEntries.create", "artifactregistry.repositories.uploadArtifacts",
            "artifactregistry.repositories.downloadArtifacts")

    def test_legacy_access_stops_before_secret_creation(self):
        for identity in ("runtime","builder"):
            def legacy(account, target, action):
                return self.intended(account,target,action) or (
                    action == cloud.ACCESS and (account == cloud.RUNTIME) == (identity == "runtime"))
            with self.subTest(identity=identity), patch.object(cloud,"google",side_effect=self.metadata), \
                    patch.object(cloud,"permission",side_effect=legacy), self.assertRaisesRegex(SystemExit,"legacy access"):
                cloud.audit("global")

    def test_scoped_deployer_can_act_as_but_cannot_mint_tokens(self):
        with patch.object(cloud,"google",side_effect=self.metadata), patch.object(cloud,"permission",side_effect=self.intended):
            builder, number = cloud.audit("global")
            self.assertNotEqual(builder,cloud.RUNTIME)
            self.assertEqual(number,"123")
        with patch.object(cloud,"google",side_effect=self.metadata), patch.object(cloud,"permission",return_value=True), \
                self.assertRaisesRegex(SystemExit,"cross-account"):
            cloud.audit("global")

    def test_disabled_or_foreign_account_stops_audit(self):
        for changes in ({"disabled":True},{"projectId":"other"}):
            def changed(service,path):
                result = self.metadata(service,path)
                if service == "iam":
                    result.update(changes)
                return result
            with patch.object(cloud,"google",side_effect=changed), self.assertRaisesRegex(SystemExit,"disabled"):
                cloud.audit("global")

    def test_403_does_not_disclose_response_or_allow_fallback(self):
        with patch("http.client.HTTPSConnection") as http, patch.object(cloud,"TOKEN","test",create=True):
            conn = http.return_value
            conn.getresponse.return_value.status = 403
            with self.assertRaisesRegex(SystemExit,"IAM_UNVERIFIED HTTP_403"):
                cloud.permission(cloud.RUNTIME,"//target","test")
            conn.getresponse.return_value.read.assert_not_called()
            self.assertEqual(conn.request.call_args.args[3]["X-Goog-User-Project"],cloud.PROJECT)

    def test_partial_iam_explanation_cannot_prove_denial(self):
        with patch.object(cloud,"google",return_value={"access":"NOT_GRANTED","errors":[{}]}), \
                self.assertRaisesRegex(SystemExit,"IAM_UNVERIFIED"):
            cloud.permission(cloud.RUNTIME,"//target","test")

    def test_no_secret_write_on_failed_pooler_probe(self):
        with patch("sys.stdin.isatty", return_value=True), patch.object(cloud,"google") as google, \
                patch.object(cloud,"pooler_inputs",side_effect=SystemExit("probe failed")), \
                self.assertRaisesRegex(SystemExit,"probe failed"):
            cloud.provision({"DATABASE_PASSWORD":("path",False,False,True)},"builder","1")
        google.assert_not_called()

    def test_pooler_exact_endpoint_tls_and_credential_boundary(self):
        host = "aws-0-ap-south-1.pooler.supabase.com"
        secret = "only-a-test-password:long-enough"
        def probe(argv,env,pass_fds,**kwargs):
            self.assertEqual(env["PGHOST"],host)
            self.assertEqual(env["PGPORT"],"6543")
            self.assertEqual(env["PGUSER"],"rtiqa_runtime."+cloud.REF)
            self.assertEqual(env["PGSSLMODE"],"verify-full")
            self.assertNotIn("PGHOSTADDR",env)
            self.assertNotIn("PGPASSWORD",env)
            self.assertNotIn(secret,str(argv)+str(env))
            self.assertIn("BEGIN READ ONLY",argv[-1])
            self.assertIn("ROLLBACK",argv[-1])
            fd, = pass_fds
            self.assertEqual(os.fstat(fd).st_mode & 0o777,0o600)
            self.assertTrue(os.read(fd,512).decode().startswith(host+":6543:postgres:"+env["PGUSER"]+":"))
            return subprocess.CompletedProcess(argv,0,b"postgres|rtiqa_runtime|rtiqa_runtime|t|t\n")
        with patch.dict(os.environ,{"PGHOSTADDR":"127.0.0.1","PGPASSWORD":"old","POOLER_SSLROOTCERT":"system"}), \
                patch("subprocess.run",side_effect=probe):
            values = cloud.check_pooler(host,secret)
            self.assertEqual(values["DATABASE_URL"],f"postgresql://{host}:6543/postgres")

    def test_pooler_failure_and_bad_context_are_blocking(self):
        for status,out in ((1,b""),(0,b"postgres|postgres|postgres|t|t"),(0,b"postgres|rtiqa_runtime|rtiqa_runtime|f|t")):
            with patch("subprocess.run",return_value=subprocess.CompletedProcess([],status,out)), self.assertRaises(SystemExit):
                cloud.check_pooler("aws-1-ap-south-1.pooler.supabase.com","x"*30)

    def test_pooler_rejects_foreign_endpoints_before_connecting(self):
        with patch("subprocess.run") as proc:
            for host in ("db.example.org","aws-0-eu-west-1.pooler.supabase.com","aws-1-ap-south-1.pooler.supabase.com.evil"):
                with self.assertRaises(SystemExit):
                    cloud.check_pooler(host,"x"*30)
            proc.assert_not_called()


if __name__ == "__main__":
    unittest.main()
