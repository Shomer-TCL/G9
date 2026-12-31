import copy
import importlib.util
import pathlib
import os
import subprocess
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("qa", pathlib.Path(__file__).with_name("qa-plan.py"))
qa = importlib.util.module_from_spec(spec)
spec.loader.exec_module(qa)
SHA = "a"*40
REPO = "Shomer-TCL/G9" if qa.GALLERY else "Shomer-TCL/MaterialFiles"


class QaPlanTest(unittest.TestCase):
    def setUp(self):
        self.groups, self.source = qa.inventory()
        self.rows = qa.matrix(self.groups, self.source)

    def test_inventory_and_baseline_dependencies(self):
        self.assertEqual(len(self.rows), 8 if qa.GALLERY else 9)
        self.assertEqual(len({r["group"] for r in self.rows}), len(self.rows))
        if not qa.GALLERY:
            for row in self.rows:
                cases = row["only"].split(",")
                for case in cases:
                    if case in self.source["ORDERS"]:
                        requested = [way for way in case.split() if way in self.source["SHOWS"]] or ["icon"]
                        self.assertIn(requested[-1], cases)

    def test_prior_full_failed_groups_only(self):
        run = {"head_sha": SHA, "path": qa.WORKFLOW, "event": "workflow_dispatch", "run_attempt": 1,
               "head_repository": {"full_name": REPO}, "status": "completed", "conclusion": "failure"}
        jobs = [{"name": qa.PLAN, "conclusion": "success"}, {"name": qa.BUILD, "conclusion": "success"},
                {"name": qa.AGG, "conclusion": "failure"}]
        if qa.GALLERY:
            jobs.append({"name": qa.HOST, "conclusion": "success"})
        jobs += [{"name": "Android 11 / "+row["group"], "conclusion": "failure" if i == 1 else "success"}
                 for i, row in enumerate(self.rows)]
        response = {"total_count": len(jobs), "jobs": jobs}
        self.assertEqual(qa.prior_retry(run, response, REPO, SHA, self.rows), [self.rows[1]])
        for bad in (dict(run, head_sha="b"*40), dict(run, run_attempt=2), dict(run, conclusion="success")):
            with self.assertRaises(ValueError):
                qa.prior_retry(bad, response, REPO, SHA, self.rows)
        bad = copy.deepcopy(response)
        bad["jobs"][-1]["conclusion"] = "skipped"
        with self.assertRaises(ValueError):
            qa.prior_retry(run, bad, REPO, SHA, self.rows)
        bad = copy.deepcopy(response)
        bad["jobs"].pop()
        with self.assertRaises(ValueError):
            qa.prior_retry(run, bad, REPO, SHA, self.rows)

    def test_exact_gallery_host_repair_requires_complete_native_outcomes(self):
        run = {"id": int(qa.HOST_REPAIR_RUN), "head_sha": qa.HOST_REPAIR_SOURCE,
               "head_branch": qa.HOST_REPAIR_BRANCH, "path": qa.WORKFLOW, "event": "workflow_dispatch",
               "run_attempt": 1, "head_repository": {"full_name": REPO},
               "status": "completed", "conclusion": "failure"}
        jobs = [{"name": name, "conclusion": outcome} for name, outcome in (
            (qa.PLAN, "success"), (qa.BUILD, "success"), (qa.HOST, "failure"), (qa.AGG, "failure"),
            ("Verified original APKs and failed groups passed", "skipped"),
        )]
        jobs += [{"name": "Android 11 / " + r["group"], "conclusion": "success"} for r in self.rows]
        response = {"total_count": len(jobs), "jobs": jobs}
        self.assertEqual(qa.host_repair_retry(run, response, REPO, self.rows), [])
        jobs[-1]["conclusion"] = "failure"
        self.assertEqual(qa.host_repair_retry(run, response, REPO, self.rows), [self.rows[-1]])
        for changed in (dict(run, status="in_progress"), dict(run, head_sha=SHA),
                        dict(run, run_attempt=2), dict(run, id=1),
                        dict(run, head_repository={"full_name": "someone/G9"})):
            with self.assertRaises(ValueError):
                qa.host_repair_retry(changed, response, REPO, self.rows)
        # Missing, canceled, duplicated or unexpected native results must
        # never be credited by the repair aggregate.
        bad_outcomes = []
        for i in range(4):
            bad = copy.deepcopy(response)
            if i == 0: bad["jobs"][-1]["conclusion"] = "cancelled"
            elif i == 1: bad["jobs"].pop()
            elif i == 2: bad["jobs"][-1]["name"] = bad["jobs"][-2]["name"]
            else: bad["jobs"][2]["conclusion"] = "success"
            bad_outcomes.append(bad)
        for bad in bad_outcomes:
            with self.assertRaises(ValueError):
                qa.host_repair_retry(run, bad, REPO, self.rows)

    def test_host_repair_only_exact_fixture_blobs_and_qa_guard_paths(self):
        old = {p: pair[0] for p, pair in qa.HOST_REPAIR_TEST_BLOBS.items()}
        new = {p: pair[1] for p, pair in qa.HOST_REPAIR_TEST_BLOBS.items()}
        paths = set(old) | qa.HOST_REPAIR_GUARD_PATHS
        qa.validate_host_repair_diff(paths, old, new)
        for changed in (paths | {"app/src/main/AndroidManifest.xml"}, paths | {"build.gradle.kts"}, paths - {next(iter(old))}):
            with self.assertRaises(ValueError):
                qa.validate_host_repair_diff(changed, old, new)
        corrupted = dict(new)
        corrupted[next(iter(corrupted))] = SHA
        with self.assertRaises(ValueError):
            qa.validate_host_repair_diff(paths, old, corrupted)

    def test_artifact_auth_supports_bearer_formats_without_config_injection(self):
        for token in ("ghs_example", "v1.ab-c_d~ef+/==", "eyJ.a-b.c_d"):
            self.assertEqual(qa.artifact_auth_config(token),
                             f'header = "Authorization: Bearer {token}"\n'.encode())
        for token in ("", "two words", "abc\nheader", "abc\rdef", 'abc"def', "abc\\def", "abc=def"):
            with self.assertRaises(ValueError):
                qa.artifact_auth_config(token)

    def test_repaired_host_retest_requires_original_archive_digest_and_exact_entries(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            app = root / "app"
            helper = root / "helper"
            media = root / "media"
            for f in (app, helper, media): f.write_bytes(f.name.encode())
            packaged = root / "packaged"
            qa.pack(qa.HOST_REPAIR_SOURCE, app, helper, packaged, media)
            archive = root / "original.zip"
            with zipfile.ZipFile(archive, "w") as z:
                for f in packaged.iterdir(): z.write(f, f.name)
            digest = qa.sha256(archive)
            extracted = root / "extracted"
            qa.extract_verified_archive(archive, extracted, digest)
            qa.verify(qa.HOST_REPAIR_SOURCE, extracted)
            with self.assertRaises(ValueError):
                qa.extract_verified_archive(archive, root / "wrong-digest", "0"*64)
            with zipfile.ZipFile(archive, "a") as z: z.writestr("unexpected.apk", b"extra")
            with self.assertRaises(ValueError):
                qa.extract_verified_archive(archive, root / "unexpected", qa.sha256(archive))

    def test_emulator_runner_dispatch_is_posix_and_preserves_every_selector(self):
        # reactivecircus launches /usr/bin/sh, not Bash, even for its multiline
        # script input. Exercise the literal workflow dispatch with harmless
        # argv-printing Python stub; no real app or emulator.
        workflow = (qa.ROOT / qa.WORKFLOW).read_text()
        dispatch = [line.strip() for line in workflow.splitlines()
                    if "python3 scripts/android-e2e.py;" in line and "scripts/flip2-e2e.py" in line]
        self.assertEqual(len(dispatch), 1)
        shell = "python3() { printf '%s\\n' \"$@\"; }; " + dispatch[0]
        for row in self.rows:
            env = dict(os.environ, GROUP=row["group"], ONLY=row["only"], RUNNER_TEMP="/tmp/qa-test")
            result = subprocess.run(["/bin/sh", "-c", shell], env=env, text=True, capture_output=True, check=True)
            self.assertEqual(result.stderr, "")
            if row["group"] == "short":
                self.assertEqual(result.stdout.splitlines(), ["scripts/android-e2e.py"])
            else:
                self.assertEqual(result.stdout.splitlines(),
                                 ["scripts/flip2-e2e.py", "/tmp/qa-test/qa-apks/helper.apk", row["only"]])

    def test_artifact_exact_both_digests_and_source(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=pathlib.Path(tmp);app=root/"app";helper=root/"helper";artifact=root/"artifact"
            app.write_bytes(b"synthetic app")
            helper.write_bytes(b"synthetic helper")
            media=root/"media";media.write_bytes(b"synthetic media")
            qa.pack(SHA,app,helper,artifact,media)
            qa.verify(SHA,artifact)
            with self.assertRaises(ValueError):
                qa.verify("b"*40,artifact)
            (artifact/"helper.apk").write_bytes(b"changed helper")
            with self.assertRaises(ValueError):
                qa.verify(SHA,artifact)


if __name__ == "__main__":
    unittest.main()
