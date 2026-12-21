import copy
import json
import os
import subprocess
import unittest
from unittest.mock import patch
import cloud
import check_api
from pathlib import Path


class OperatorTests(unittest.TestCase):
    def test_plan_offline(self):
        with patch("sys.argv", ["cloud.py"]), patch.object(cloud, "google") as api, patch("subprocess.run") as proc:
            cloud.main()
            api.assert_not_called()
            proc.assert_not_called()

    def test_all_mutations_require_specific_approval(self):
        for phase in ("prepare","bootstrap","secrets","backup","alerts","migrate"):
            with self.subTest(phase=phase), patch("sys.argv", ["cloud.py",phase,"--approve","other"]), \
                    patch("subprocess.run") as proc, self.assertRaises(SystemExit):
                cloud.main()
            proc.assert_not_called()

    def test_principal_email_only(self):
        verdict = self.verdict()
        verdict["accessTuple"] = {"principal": cloud.RUNTIME, "permission": "test",
                                  "fullResourceName": "//target"}
        result = subprocess.CompletedProcess([], 0, json.dumps(verdict).encode(), b"")
        with patch("subprocess.run",return_value=result) as api, patch.object(cloud, "google") as rest:
            self.assertTrue(cloud.permission(cloud.RUNTIME,"//target","test"))
            self.assertEqual(api.call_args.args[0], [
                "gcloud", "policy-intelligence", "troubleshoot-policy", "iam", "//target",
                "--principal-email=" + cloud.RUNTIME, "--permission=test", "--format=json", "--quiet"])
            rest.assert_not_called()

    @staticmethod
    def verdict():
        return {"overallAccessState":"CAN_ACCESS",
                "allowPolicyExplanation":{"allowAccessState":"ALLOW_ACCESS_STATE_GRANTED"},
                "denyPolicyExplanation":{"denyAccessState":"DENY_ACCESS_STATE_NOT_DENIED"}}

    def test_v3_requires_complete_consistent_negative(self):
        result = self.verdict()
        result["overallAccessState"] = "CANNOT_ACCESS"
        with patch.object(cloud,"cli_json",return_value=result):
            with self.assertRaises(SystemExit):
                cloud.permission(cloud.RUNTIME,"//target","test")
            result["allowPolicyExplanation"]["allowAccessState"] = "ALLOW_ACCESS_STATE_NOT_GRANTED"
            self.assertFalse(cloud.permission(cloud.RUNTIME,"//target","test"))

    def test_incomplete_v3_explanations_block_bootstrap(self):
        error = {"code":13,"message":"ERROR_IAM_DENY"}
        for bad in ({"access":"GRANTED","errors":[error]}, {"errors":[error]},
                    {"allowPolicyExplanation":None}, {"denyPolicyExplanation":{}},
                    {"denyPolicyExplanation":{"denyAccessState":"DENY_ACCESS_STATE_DENIED"}},
                    {"denyPolicyExplanation":{"denyAccessState":"DENY_ACCESS_STATE_UNKNOWN_INFO"}},
                    {"allowPolicyExplanation":{"allowAccessState":"ALLOW_ACCESS_STATE_GRANTED",
                     "explainedPolicies":[{"conditionExplanation":{"errors":[error]}}]}},
                    {"overallAccessState":"UNKNOWN_INFO"}, {"overallAccessState":"UNKNOWN_CONDITIONAL"}):
            with patch.object(cloud, "google", side_effect=self.metadata), patch("subprocess.run"), \
                    patch.object(cloud, "cli_json", return_value=dict(self.verdict(), **bad)), \
                    patch("sys.argv",["cloud.py","bootstrap","--approve","bootstrap-"+cloud.REF]), \
                    patch.object(cloud,"provision") as write, self.assertRaisesRegex(SystemExit,"IAM_UNVERIFIED"):
                cloud.main()
            write.assert_not_called()

    def test_reviewer_checks_caller_at_each_level(self):
        chain = [{"resourceId":{"type":kind,"id":ident}} for kind,ident in
                 [("project",cloud.PROJECT),("folder","222"),("organization","333")]]
        with patch.object(cloud,"google",side_effect=[{"ancestor":chain},{},{},{}]) as api:
            cloud.reviewer()
        for call in api.call_args_list[1:]:
            self.assertTrue(call.args[1].endswith(":testIamPermissions"))
            self.assertIn("iam.denypolicies.list",call.args[2]["permissions"])
            self.assertIn("iam.denypolicies.get",call.args[2]["permissions"])

    def test_initial_password_is_interactive_and_project_bound(self):
        with patch("subprocess.run") as proc:
            with self.assertRaises(SystemExit):
                cloud.initial_password("other.example.com")
            proc.assert_not_called()
            cloud.initial_password("aws-0-ap-south-1.pooler.supabase.com")
            argv = proc.call_args.args[0]
            self.assertIn("postgres."+cloud.REF, argv)
            self.assertIn("5432", argv)
            self.assertEqual(argv[-1],r"\password rtiqa_runtime")
            self.assertEqual(proc.call_args.kwargs["env"]["PGSSLMODE"],"verify-full")
            self.assertNotIn("PGPASSWORD",proc.call_args.kwargs["env"])

    def test_initial_password_refused_on_existing_version(self):
        with patch("sys.stdin.isatty",return_value=True), patch.object(cloud,"initial_password") as reset, \
                self.assertRaisesRegex(SystemExit,"existing versions"):
            cloud.provision({"DATABASE_PASSWORD":("path",False,False,True)},"builder","1",True)
        reset.assert_not_called()

    def test_five_secrets_only_after_pooler_and_verified_grants(self):
        fields = {k:(k,False,True,True) for k in cloud.FIELDS}
        granted = {k:(k,False,True,False) for k in cloud.FIELDS}
        def google(service,path,body=None):
            if ":getIamPolicy" in path:
                return {"etag":"etag"}
            if ":setIamPolicy" in path:
                self.assertEqual(body["policy"]["bindings"],[{"role":"roles/secretmanager.secretAccessor",
                                   "members":["serviceAccount:"+cloud.RUNTIME]}])
            if ":addVersion" in path:
                return {"name":path+"/versions/1"}
            return {}
        for blocked in (True,False):
            sequence = [fields, SystemExit("IAM_UNVERIFIED") if blocked else granted, {}]
            with patch("sys.stdin.isatty",return_value=True), patch.object(cloud,"google",side_effect=google) as api, \
                    patch.object(cloud,"inventory",side_effect=sequence), patch.object(cloud,"pooler_inputs",
                    return_value={k:"test" for k in fields if k.startswith("DATABASE")}), \
                    patch("getpass.getpass",return_value="sb_publishable_abcdefghijkl"), \
                    patch.object(cloud,"request",return_value={"mailer_autoconfirm":False,"external":{"email":True}}):
                if blocked:
                    with self.assertRaisesRegex(SystemExit,"IAM_UNVERIFIED"):
                        cloud.provision(fields,"builder","1")
                else:
                    cloud.provision(fields,"builder","1")
                self.assertEqual(sum(":addVersion" in c.args[1] for c in api.call_args_list),0 if blocked else 5)

    def test_ambiguous_access_is_not_denial(self):
        for value in ("UNKNOWN_INFO_DENIED","UNKNOWN_CONDITIONAL",None):
            with patch.object(cloud,"cli_json",return_value={"access":value}), self.assertRaises(SystemExit):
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
            return {"github":{"owner":"itqann","name":"rtiqa-global","push":{"branch":"^main$"}},
                    "approvalConfig":{"approvalRequired":True}, "filename":"cloudbuild.yaml",
                    "serviceAccount":"builder@" + cloud.PROJECT + ".iam.gserviceaccount.com"}
        if service == "run":
            return {"template":{"serviceAccount":cloud.RUNTIME,"containers":[{"env":[]}]}}
        if service == "iam":
            return {"projectId":cloud.PROJECT, "email":path.split("/")[-1]}
        return {"projectNumber":cloud.PROJECT_NUMBER}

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
            self.assertEqual(number,cloud.PROJECT_NUMBER)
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
        result = subprocess.CompletedProcess([], 1, b"{}", b"HTTP 403 sensitive response")
        with patch("subprocess.run", return_value=result) as cli, patch.object(cloud, "google") as rest:
            with self.assertRaisesRegex(SystemExit, "IAM_UNVERIFIED") as exc:
                cloud.permission(cloud.RUNTIME, "//target", "test")
            self.assertNotIn("sensitive", str(exc.exception))
            self.assertEqual(cli.call_count, 1)
            rest.assert_not_called()

    def test_incomplete_or_ambiguous_cli_output_never_accepted(self):
        valid = json.dumps(self.verdict()).encode()
        for raw in [b"", b"not json", b"[]", b"null", valid + b"{}", b'{"a":NaN}',
                    b'{"errors":[{}],"errors":[],' + valid[1:]]:
            with patch("subprocess.run",return_value=subprocess.CompletedProcess([], 0, raw, b"")), \
                    self.assertRaisesRegex(SystemExit,"IAM_UNVERIFIED"):
                cloud.permission(cloud.RUNTIME, "//target", "test")

    def test_rejects_nested_unknowns_and_wrong_request(self):
        for detail in [{"membership":"MEMBERSHIP_UNKNOWN_INFO"},
                       {"allowAccessState":"ALLOW_ACCESS_STATE_UNKNOWN_CONDITIONAL"},
                       {"rolePermission":"ROLE_PERMISSION_UNKNOWN_INFO"},
                       {"permissionMatchingState":"PERMISSION_PATTERN_MATCHING_STATE_UNSPECIFIED"},
                       {"extra":"UNKNOWN_INFO"},{"evaluationStates":[{"errors":[{"code":13}]}]}]:
            verdict = self.verdict()
            verdict["allowPolicyExplanation"]["explainedPolicies"] = [{"bindingExplanations":[detail]}]
            with patch.object(cloud,"cli_json",return_value=verdict), self.assertRaises(SystemExit):
                cloud.permission(cloud.RUNTIME, "//target", "test")
        with patch.object(cloud,"cli_json",return_value=dict(self.verdict(), accessTuple={"principal":"other"})), \
                self.assertRaisesRegex(SystemExit, "request mismatch"):
            cloud.permission(cloud.RUNTIME, "//target", "test")

    def test_partial_iam_explanation_cannot_prove_denial(self):
        with patch.object(cloud,"cli_json",return_value={"access":"NOT_GRANTED","errors":[{}]}), \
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
            self.assertTrue(Path(env["PGSSLROOTCERT"]).read_bytes().endswith(cloud.ROOTS.read_bytes()))
            self.assertIn("generate_series(1,14)",argv[-1])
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


    def test_prepare_lists_all_five_before_iam_and_no_payload_access(self):
        order = []
        def google(service,path,*args,**kwargs):
            if service != "secretmanager":
                return self.metadata(service,path)
            self.assertIn("/secrets/RTIQA_ANDROID_",path)
            self.assertNotIn(":access",path)
            order.append(path)
            return {"versions":[]} if path.endswith("/versions") else {"labels":cloud.LABEL}
        with patch("sys.argv", ["cloud.py","prepare","--approve","prepare-"+cloud.REF,"--commit","a"*40]), \
                patch("subprocess.run"), patch.object(cloud,"google",side_effect=google), \
                patch.object(cloud,"cli_json",return_value={"overallAccessState":"UNKNOWN_INFO"}), \
                patch.object(cloud,"initial_password") as change, self.assertRaisesRegex(SystemExit,"IAM_UNVERIFIED"):
            cloud.main()
        self.assertEqual(len(order),10)
        self.assertEqual(sum(x.endswith("/versions") for x in order),5)
        change.assert_not_called()

    def test_disabled_or_multiple_versions_stop_before_iam(self):
        for versions in ([{"name":"s/versions/1","state":"DISABLED"}],
                         [{"name":"s/versions/2","state":"ENABLED"}],
                         [{"name":"s/versions/1","state":"ENABLED"}]*2):
            with patch.object(cloud,"google",side_effect=[{"labels":cloud.LABEL},{"versions":versions}]), \
                    self.assertRaisesRegex(SystemExit,"pinned version"):
                cloud.secret_snapshot()

    def test_only_new_grants_retry_definitive_absence_and_never_unknown(self):
        snapshot = {k:(k,True,True) for k in cloud.FIELDS}
        snapshot["DATABASE_URL"] = ("DATABASE_URL",False,True)
        acl = {"bindings":[{"role":"roles/secretmanager.secretAccessor",
                            "members":["serviceAccount:"+cloud.RUNTIME]}]}
        with patch.object(cloud,"google",return_value=acl), patch("time.sleep") as sleep, \
                patch.object(cloud,"permission",side_effect=[False]*6+[True]):
            pending = cloud.inventory("builder","1",snapshot,{"DATABASE_URL"})
            self.assertEqual(pending["DATABASE_URL"], ("DATABASE_URL",False,True,False))
            sleep.assert_called_once()
        with patch.object(cloud,"google",return_value=acl), patch("time.sleep") as sleep, \
                patch.object(cloud,"permission",side_effect=[False]*5+[SystemExit("IAM_UNVERIFIED")]), \
                self.assertRaisesRegex(SystemExit,"IAM_UNVERIFIED"):
            cloud.inventory("builder","1",snapshot,{"DATABASE_URL"})
        sleep.assert_not_called()

    def test_resume_existing_versions_only_grants_exact_secret_policy(self):
        field = "DATABASE_PASSWORD"
        path = f"v1/projects/{cloud.PROJECT}/secrets/{cloud.PREFIX}{field}"
        pending = {field:(path,False,False,True)}
        with patch.object(cloud,"inventory",side_effect=[pending,pending,{},{}]), \
                patch.object(cloud,"google",return_value={"etag":"safe"}) as api, \
                patch.object(cloud,"pooler_inputs",return_value={}) as pooler, \
                patch.object(cloud,"initial_password") as reset, patch("sys.stdin.isatty",return_value=True), \
                patch("builtins.input",return_value="RESUME"):
            cloud.prepare({field:(path,False,False)},"builder","1")
            reset.assert_not_called()
            pooler.assert_called_once()
            self.assertEqual(api.call_count,2)
            self.assertEqual(api.call_args.args[1],path+":setIamPolicy")
            self.assertEqual(api.call_args.args[2]["policy"]["bindings"],
                             [{"role":"roles/secretmanager.secretAccessor","members":["serviceAccount:"+cloud.RUNTIME]}])

    def test_ready_does_not_touch_versions_or_reset_password(self):
        with patch.object(cloud,"inventory",return_value={}), patch.object(cloud,"google") as api, \
                patch.object(cloud,"pooler_inputs") as pooler, patch.object(cloud,"initial_password") as reset:
            cloud.prepare({},"builder","1")
            api.assert_not_called()
            reset.assert_not_called()
            pooler.assert_called_once()


    def test_prepare_full_cloud_shell_sequence(self):
        """Exercise routing, gcloud argv/JSON and secret state transitions together."""
        created, granted, written = set(), set(), set()
        snapshots = []
        events = []
        grant = {"role":"roles/secretmanager.secretAccessor","members":["serviceAccount:"+cloud.RUNTIME]}

        def google(service, path, body=None, missing=False):
            if service != "secretmanager":
                self.assertNotEqual(service, "policytroubleshooter")
                return self.metadata(service, path)
            self.assertNotIn(":access",path)
            root = "v1/projects/" + cloud.PROJECT + "/secrets"
            if "?secretId=" in path:
                field = path.split("?secretId="+cloud.PREFIX)[1]
                self.assertIn(field,cloud.FIELDS)
                self.assertEqual(body["labels"],cloud.LABEL)
                self.assertEqual(events[-1],"pooler")
                self.assertNotIn(field,created)
                created.add(field)
                return {}
            self.assertTrue(path.startswith(root+"/"+cloud.PREFIX))
            field = path.split(cloud.PREFIX)[1].split(":")[0].split("/")[0]
            self.assertIn(field,cloud.FIELDS)
            if missing:
                snapshots.append(field)
                return {"labels":cloud.LABEL} if field in created else None
            self.assertIn(field,created)
            if path.endswith("/versions"):
                return {"versions":[{"state":"ENABLED","name":path+"/1"}] if field in written else []}
            if ":getIamPolicy" in path:
                return {"etag":"new","bindings":[grant] if field in granted else []}
            if path.endswith(":setIamPolicy"):
                self.assertEqual(body["policy"]["bindings"],[grant])
                self.assertNotIn(field,granted)
                granted.add(field)
                return {}
            self.assertTrue(path.endswith(":addVersion"))
            self.assertEqual(granted,set(cloud.FIELDS))
            self.assertNotIn(field,written)
            written.add(field)
            return {"name":path.split(":")[0]+"/versions/1"}

        def execute(argv,**kwargs):
            if argv[:2] == ["gcloud","auth"]:
                return subprocess.CompletedProcess(argv,0,"test-token","")
            self.assertEqual(argv[:4],["gcloud","policy-intelligence","troubleshoot-policy","iam"])
            self.assertEqual(snapshots[:5],list(cloud.FIELDS))
            account = argv[5].split("=",1)[1]
            action = argv[6].split("=",1)[1]
            field = argv[4].split("/")[-1]
            verdict = self.verdict()
            if not self.intended(account,argv[4],action) and not (
                    account == cloud.RUNTIME and action == cloud.ACCESS and
                    field.startswith(cloud.PREFIX) and field[len(cloud.PREFIX):] in granted):
                verdict["overallAccessState"]="CANNOT_ACCESS"
                verdict["allowPolicyExplanation"]["allowAccessState"]="ALLOW_ACCESS_STATE_NOT_GRANTED"
            return subprocess.CompletedProcess(argv,0,json.dumps(verdict).encode(),b"")

        def pooler():
            events.append("pooler")
            return {field:"fixture" for field in cloud.FIELDS if field.startswith("DATABASE_")}

        args = ["cloud.py","prepare","--approve","prepare-"+cloud.REF,"--build-id","test","--commit","a"*40]
        with patch("sys.argv",args), patch("sys.stdin.isatty",return_value=True), \
                patch.object(cloud,"google",side_effect=google), patch("subprocess.run",side_effect=execute), \
                patch.object(cloud,"initial_password",side_effect=lambda host:events.append("password")), \
                patch.object(cloud,"pooler_inputs",side_effect=pooler), \
                patch("builtins.input",side_effect=["INITIALIZE","aws-0-ap-south-1.pooler.supabase.com"]), \
                patch("getpass.getpass",return_value="sb_publishable_abcdefghijkl"), \
                patch.object(cloud,"request",return_value={"mailer_autoconfirm":False,"external":{"email":True}}), \
                patch.object(cloud,"verify_image",side_effect=lambda *args:events.append("image")):
            cloud.main()
            self.assertEqual(written,set(cloud.FIELDS))
            self.assertEqual(events,["password","pooler","image"])
            cloud.main()
            self.assertEqual(events,["password","pooler","image","pooler","image"])


class DeployedRuntimeTests(unittest.TestCase):
    def setUp(self):
        self.spec = {
            "serviceAccount": cloud.RUNTIME, "scaling": {"maxInstanceCount": 3},
            "containers": [{"ports": [{"containerPort": 8080}], "env": [
                {"name": "KTOR_ENV", "value": "production"},
                *({"name": field, "valueSource": {"secretKeyRef": {
                    "secret": cloud.PREFIX + field, "version": "1"}}} for field in cloud.FIELDS)
            ]}]
        }
        self.service = {
            "terminalCondition": {"state": "CONDITION_SUCCEEDED"}, "template": self.spec,
            "trafficStatuses": [{"revision":"rtiqa-ktor-api-00001-xyz", "percent":100}]
        }

    def test_active_revision_must_also_be_isolated(self):
        with patch.object(cloud, "google", return_value=self.spec) as api:
            cloud.check_serving(self.service)
            api.assert_called_once_with("run", "v2/" + cloud.SERVICE + "/revisions/rtiqa-ktor-api-00001-xyz")
        for changed in ({"serviceAccount":"other"}, {"scaling":{"maxInstanceCount":20}}, {"volumes":[{}]}):
            with patch.object(cloud, "google", return_value=dict(self.spec, **changed)), self.assertRaises(SystemExit):
                cloud.check_serving(self.service)
        for changed in ({"trafficStatuses":[]}, {"terminalCondition":{}}, {"reconciling":True}):
            with self.assertRaises(SystemExit):
                cloud.check_serving(dict(self.service, **changed))

    def test_version_project_and_mapping_are_mandatory(self):
        for update in ({"secret":"DATABASE_PASSWORD"}, {"secret":"RTIQA_ANDROID_DATABASE_USER"},
                       {"secret":"projects/other/secrets/RTIQA_ANDROID_DATABASE_PASSWORD"}, {"version":"latest"}):
            spec = copy.deepcopy(self.spec)
            spec["containers"][0]["env"][-1]["valueSource"]["secretKeyRef"].update(update)
            with self.assertRaises(SystemExit):
                cloud.check_runtime(spec)
        self.spec["containers"][0]["env"].pop()
        with self.assertRaises(SystemExit):
            cloud.check_runtime(self.spec)

    def test_trigger_is_bound_to_exact_repo_and_push(self):
        github = OperatorTests.metadata("cloudbuild","")["github"]
        for update in ({"owner":"another"}, {"push":{"branch":"main"}}, {"push":{"branch":"^main$","invertRegex":True}}):
            with self.assertRaises(SystemExit):
                cloud.check_trigger_source({"github":dict(github, **update)})
        source = {"repositoryEventConfig": {
            "repository": cloud.ROOT + "/connections/itqann/repositories/android", "push":{"branch":"^main$"}}}
        with patch.object(cloud,"google",return_value={"remoteUri":"https://github.com/itqann/rtiqa-global.git"}):
            cloud.check_trigger_source(source)
        with patch.object(cloud,"google",return_value={"remoteUri":"https://example.org/itqann/rtiqa-global"}), self.assertRaises(SystemExit):
            cloud.check_trigger_source(source)

    def test_developer_connect_and_latest_revision(self):
        link = cloud.ROOT + "/connections/itqann/gitRepositoryLinks/android"
        source = {"developerConnectEventConfig":{"gitRepositoryLink":link, "push":{"branch":"^main$"}}}
        with patch.object(cloud, "google", return_value={"cloneUri":"git@github.com:itqann/rtiqa-global.git"}) as api:
            cloud.check_trigger_source(source)
            api.assert_called_once_with("developerconnect", "v1/" + link)
        self.service["latestReadyRevision"] = cloud.SERVICE + "/revisions/rtiqa-ktor-api-00001-xyz"
        self.service["trafficStatuses"] = [{"percent":100, "type":"TRAFFIC_TARGET_ALLOCATION_TYPE_LATEST"}]
        with patch.object(cloud, "google", return_value=self.spec):
            cloud.check_serving(self.service)

    def test_container_and_operator_share_pinned_ca(self):
        dockerfile = (cloud.HERE.parent / "Dockerfile").read_text()
        self.assertIn(cloud.ROOTS_SHA256, dockerfile)
        self.assertIn(cloud.ROOTS_SHA256, (cloud.HERE / "project-db.sh").read_text())
        with cloud.pooler_roots() as path:
            self.assertEqual(cloud.ROOTS.read_bytes().count(b"BEGIN CERTIFICATE"), 2)
            self.assertTrue(Path(path).read_bytes().endswith(cloud.ROOTS.read_bytes()))
        self.assertFalse(Path(path).exists())
        with patch.object(cloud, "ROOTS_SHA256", "0"*64), self.assertRaises(SystemExit):
            with cloud.pooler_roots():
                self.fail("Unapproved certificate accepted")

    def test_cloud_build_matches_audit(self):
        root = cloud.HERE.parents[2]
        build = (root / "cloudbuild.yaml").read_text()
        self.assertIn("--service-account=" + cloud.RUNTIME + "'", build)
        self.assertIn("--no-traffic", build)
        self.assertIn("--set-secrets=" + ",".join(f"{k}={cloud.PREFIX}{k}:1" for k in cloud.FIELDS) + "'", build)
        self.assertEqual((root / "core-network/api-origin.txt").read_text().strip(), check_api.ORIGIN)

    def test_live_probe_rejects_redirects_and_unready_database(self):
        with patch.object(check_api.http.client, "HTTPSConnection") as client, self.assertRaises(SystemExit):
            client.return_value.getresponse.return_value.status = 302
            check_api.check()
        with patch.object(check_api, "probe", side_effect=[b"OK", b'{"status":"UP","service":"RTIQA Microservice Gateway Engine","database":"DOWN"}']), self.assertRaises(SystemExit):
            check_api.check()


class UnifiedGameReleaseProbeTests(unittest.TestCase):
    def test_direct_release_requires_both_games_even_without_an_explicit_flag(self):
        with patch.dict(check_api.os.environ, {"GITHUB_WORKFLOW_REF":
                "itqann/rtiqa-global/.github/workflows/release.yml@refs/heads/main"}):
            self.assertTrue(check_api.official_release())
        with patch.dict(check_api.os.environ, {"GITHUB_WORKFLOW_REF":
                "itqann/rtiqa-global/.github/workflows/android-phone.yml@refs/heads/main"}):
            self.assertFalse(check_api.official_release())

    def test_publication_requires_exact_combined_contract_and_authentication(self):
        health = json.dumps({"status":"UP","service":"RTIQA Microservice Gateway Engine","database":"UP"}).encode()
        for status in (
                {"environment":"production"},
                {"environment":"production","schema_version":"14","game_sync":"DISABLED"},
                {"environment":"production","schema_version":"16","game_sync":"GAMES"},
                {"environment":"production","schema_version":"16","game_sync":"MATH_SPEED"},
                {"environment":"production","schema_version":"17","game_sync":"MATH_SPEED"},
                {"environment":"production","schema_version":"17","game_sync":"MEMORY_MATRIX"},
                {"environment":"production","schema_version":"16","game_sync":"MATH_SPEED,MEMORY_MATRIX"},
                {"environment":"production","schema_version":"15","game_sync":"MATH_SPEED"}):
            with self.subTest(status=status), patch.object(check_api, "probe",
                    side_effect=[b"OK",health,json.dumps(status).encode(),b""]) as probe:
                with self.assertRaises(SystemExit):
                    check_api.check(expect_math=True)
                self.assertEqual(probe.call_count,4)
        status = {"environment":"production","schema_version":"17","game_sync":"MATH_SPEED,MEMORY_MATRIX"}
        with patch.object(check_api,"probe",
                side_effect=[b"OK",health,json.dumps(status).encode(),b"",b""]) as probe:
            check_api.check(expect_math=True)
            probe.assert_any_call("/api/v1/games/records",401)

    def test_v18_contract_requires_global_curriculum_and_games_and_auth(self):
        health = json.dumps({"status":"UP","service":"RTIQA Microservice Gateway Engine","database":"UP"}).encode()
        for bad_status in (
                {"environment":"production","schema_version":"17","game_sync":"MATH_SPEED,MEMORY_MATRIX","global_curriculum":"DISABLED"},
                {"environment":"production","schema_version":"18","game_sync":"MATH_SPEED,MEMORY_MATRIX","global_curriculum":"DISABLED"},
                {"environment":"production","schema_version":"18","game_sync":"MATH_SPEED","global_curriculum":"ENABLED"}):
            with self.subTest(status=bad_status), patch.object(check_api, "probe",
                    side_effect=[b"OK",health,json.dumps(bad_status).encode(),b""]) as probe:
                with self.assertRaises(SystemExit):
                    check_api.check(expect_v18=True)
                self.assertEqual(probe.call_count, 4)
        ok_status = {"environment":"production","schema_version":"18","game_sync":"MATH_SPEED,MEMORY_MATRIX","global_curriculum":"ENABLED"}
        with patch.object(check_api, "probe",
                side_effect=[b"OK",health,json.dumps(ok_status).encode(),b"",b"",b""]) as probe:
            check_api.check(expect_v18=True)
            probe.assert_any_call("/api/v1/games/records", 401)
            probe.assert_any_call("/api/v1/courses/curricula", 401)


    def test_official_release_rejects_older_schema_and_missing_features(self):
        health = json.dumps({"status":"UP","service":"RTIQA Microservice Gateway Engine","database":"UP"}).encode()
        good = {"environment":"production","schema_version":"19","game_sync":"MATH_SPEED,MEMORY_MATRIX",
                "global_curriculum":"ENABLED","logic_cup":"ENABLED"}
        with patch.dict(check_api.os.environ, {"GITHUB_WORKFLOW_REF":
                "itqann/rtiqa-global/.github/workflows/release.yml@refs/heads/main"}):
            for override in ({"schema_version":"17"}, {"schema_version":"18"},
                             {"global_curriculum":"DISABLED"}, {"logic_cup":"DISABLED"},
                             {"game_sync":"MATH_SPEED"}):
                with self.subTest(override=override), patch.object(check_api, "probe",
                        side_effect=[b"OK",health,json.dumps(good | override).encode(),b""]) as probe:
                    with self.assertRaises(SystemExit):
                        check_api.check(expect_math=True)
                    self.assertEqual(probe.call_count, 4)
            with patch.object(check_api, "probe",
                    side_effect=[b"OK",health,json.dumps(good).encode(),b"",b"",b"",b'{"status":"UNAVAILABLE"}']) as probe:
                check_api.check()
                probe.assert_any_call("/api/v1/games/records", 401)
                probe.assert_any_call("/api/v1/courses/curricula", 401)
                probe.assert_any_call("/api/v1/logic-cup", 200)
            with patch.object(check_api, "probe",
                    side_effect=[b"OK",health,json.dumps(good).encode(),b"",b"",b"",b'{"status":"ACTIVE","questions":[]}']):
                with self.assertRaises(SystemExit):
                    check_api.check()


class ImageTests(unittest.TestCase):
    def setUp(self):
        self.build_id = "12345678-1111-2222-3333-0123456789ab"
        self.commit = "b"*40
        self.tag = cloud.IMAGE + ":" + self.commit
        self.trigger = {"id":"android-trigger"}
        self.digest = "sha256:" + "a"*64
        self.build = {
            "id":self.build_id,"projectId":cloud.PROJECT,"buildTriggerId":self.trigger["id"],
            "serviceAccount":"projects/test/serviceAccounts/builder",
            "substitutions":{"COMMIT_SHA":self.commit,"BRANCH_NAME":"main","REPO_FULL_NAME":"itqann/rtiqa-global"},
            "approval":{"state":"APPROVED","result":{"decision":"APPROVED"}},"status":"FAILURE",
            "steps":[
                {"id":"test-and-package","status":"SUCCESS",
                 "args":["gradlew","-p","deploy/ktor-starter","test","installDist","--no-daemon"]},
                {"name":"gcr.io/cloud-builders/docker","status":"SUCCESS","args":["build","-t",self.tag,
                    "-f","deploy/ktor-starter/Dockerfile","deploy/ktor-starter/build/install/ktor-starter"]},
                {"name":"gcr.io/cloud-builders/docker","status":"SUCCESS","args":["push",self.tag]},
                {"status":"FAILURE","entrypoint":"gcloud","name":"gcr.io/google.com/cloudsdktool/cloud-sdk",
                 "args":["run","deploy","rtiqa-ktor-api","--image="+self.tag,
                    "--service-account="+cloud.RUNTIME,"--region="+cloud.REGION,"--project="+cloud.PROJECT,
                    "--no-traffic","--max-instances=3","--port=8080","--set-secrets="+",".join(f"{k}={cloud.PREFIX}{k}:1" for k in cloud.FIELDS)]}
            ]}
        self.log = {"resource":{"labels":{"build_id":self.build_id}},
                    "textPayload":f"Step #2: {self.commit}: digest: {self.digest} size: 1024"}

    def test_successful_deploy_checks_commit_context_and_identity(self):
        self.build["status"] = self.build["steps"][3]["status"] = "SUCCESS"
        cloud.check_build(self.build, self.build_id, self.trigger, "builder", self.commit)
        with self.assertRaises(SystemExit):
            cloud.check_build(self.build, self.build_id, self.trigger, "builder", "d"*40)
        for step, argument in ((1, "."), (3, "--service-account=foreign"), (3, "--port=8081")):
            build = copy.deepcopy(self.build)
            build["steps"][step]["args"].append(argument)
            with self.assertRaises(SystemExit):
                cloud.check_build(build, self.build_id, self.trigger, "builder", self.commit)

    def test_explicit_push_agrees_with_registry_no_deploy(self):
        with patch.object(cloud,"google",return_value=self.build) as api, \
                patch.object(cloud,"cli_json",side_effect=[[self.log],{"image_summary":{"digest":self.digest}}]) as cli:
            cloud.verify_image("global",self.build_id,self.trigger,"builder",self.commit)
            self.assertEqual(api.call_count,1)
            self.assertEqual(cli.call_args_list[0].args[0][:2],["logging","read"])
            self.assertEqual(cli.call_args_list[1].args[0][:4],["artifacts","docker","images","describe"])

    def test_missing_or_conflicting_push_proof_blocks_reuse(self):
        for logs in ([],[dict(self.log,resource={})],[self.log,dict(self.log,
                      textPayload=self.log["textPayload"].replace("a"*64,"c"*64))]):
            with patch.object(cloud,"cli_json",return_value=logs), self.assertRaises(SystemExit):
                cloud.push_digest(self.build,self.commit)

    def test_retagged_image_rejected(self):
        self.build["results"]={"images":[{"name":self.tag,"digest":self.digest}]}
        with patch.object(cloud,"google",return_value=self.build), \
                patch.object(cloud,"cli_json",return_value={"image_summary":{"digest":"sha256:"+"b"*64}}), \
                self.assertRaisesRegex(SystemExit,"digest mismatch"):
            cloud.verify_image("global",self.build_id,self.trigger,"builder",self.commit)

    def test_wrong_build_approval_or_push_blocks_verification(self):
        for change in [{"approval":{"state":"PENDING"}},{"buildTriggerId":"other"},
                       {"serviceAccount":"other"},{"substitutions":dict(self.build["substitutions"],BRANCH_NAME="other")},
                       {"steps":self.build["steps"][:2]+[{"status":"FAILURE"}]*2}]:
            with self.assertRaises(SystemExit):
                cloud.check_build(dict(self.build,**change),self.build_id,self.trigger,"builder",self.commit)


if __name__ == "__main__":
    unittest.main()
