#!/usr/bin/env python3
"""Plan all mandatory emulator groups or retry only failed jobs using exact APKs."""
import argparse, ast, hashlib, json, os, pathlib, re, runpy, subprocess, sys, tempfile, zipfile
ROOT = pathlib.Path(__file__).resolve().parents[2]
GALLERY = (ROOT / "scripts/flip2-e2e.py").exists()
WORKFLOW = ".github/workflows/android-e2e.yml" if GALLERY else ".github/workflows/e2e.yml"
BUILD = "Build and package exact QA APKs"
PLAN = "Plan mandatory Android 11 groups"
HOST = "Host tests and lint passed"
AGG = "All mandatory Android 11 groups passed"
ARTIFACT = "qa-apks"
FILES = {"app.apk", "helper.apk"} | ({"media.zip"} if GALLERY else set())
SHA = re.compile(r"[0-9a-f]{40}")
HEX = re.compile(r"[0-9a-f]{64}")

# Exact authenticated Gallery run whose native APKs were built before the two
# host-fixture assertions were repaired. Do not generalize source-change reuse.
HOST_REPAIR_RUN = "52383993213"
HOST_REPAIR_SOURCE = "48657511bd442897a712e5061b028eeb1ccd85bf"
HOST_REPAIR_BRANCH = "shulem-gallery-modern-0.1.5"
HOST_REPAIR_ARTIFACT = 18088385437
HOST_REPAIR_ZIP_SHA = "4911fc7ec9d31cb68c593b1bd16bd9b4735f78532223dec31076c2a266123e9a"
HOST_REPAIR_TEST_BLOBS = {
    "nine-core/core/src/test/java/life/furrer/nine/core/settings/NineSettingsActivityTest.kt":
        ("610cfc12940442de055f497da67bf4514308feb2", "052fc38f1fb5f2f4b82ec98822d1931f0498ce85"),
    "nine-core/core/src/test/java/life/furrer/nine/core/ui/ThemingTest.kt":
        ("0475df6809630d0a71b1317f281c55cc594c6ecb", "f8a6f464e981dfac721f35374c62d0c7b360f9b1"),
}
HOST_REPAIR_GUARD_PATHS = {
    ".github/workflows/android-e2e.yml",
    ".github/scripts/qa-plan.py",
    ".github/scripts/test-qa-plan.py",
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def inventory():
    if GALLERY:
        source = ast.parse((ROOT / "scripts/flip2-e2e.py").read_text())
        checks = next(n.value for n in source.body if isinstance(n, ast.Assign)
                      and any(isinstance(t, ast.Name) and t.id == "CHECKS" for t in n.targets))
        expected = [n.id for n in checks.elts]
        groups = {
            "short": [],
            "grid": ["grid_and_groups"],
            "folders": ["folder_cards"],
            "theme": ["modern_theme_and_selection", "help_page"],
            "viewer-edit": ["viewer", "crop_on_the_rom", "crop_download_plain", "edit_and_replace"],
            "sharing": ["select_share"],
            "mutations": ["select_trash_restore", "trash_android_prompt", "copy_and_move", "select_all"],
            "video-pickers": ["video", "picking", "viewing"],
        }
        assigned = [case for cases in groups.values() for case in cases]
        require(len(set(assigned)) == len(assigned) and set(assigned) == set(expected),
                "Gallery instrumentation inventory changed")
        return groups, None
    sys.path.insert(0, str(ROOT / ".github/tests"))
    old_argv = sys.argv
    try:
        with tempfile.TemporaryDirectory() as tmp:
            sys.argv = ["one_copy.py", "synthetic-asker.apk", tmp]
            source = runpy.run_path(str(ROOT / ".github/tests/one_copy.py"), run_name="qa_inventory")
    finally:
        sys.argv = old_argv
        sys.path.pop(0)
    ways, orders = list(source["WAYS"]), source["ORDERS"]
    checks = [f.__name__ for f in source["CHECKS"]]
    groups = {
        "setup": [],
        "entry-icon": ways + orders[:5],
        "entry-folder": orders[5:10],
        "entry-zip": orders[10:15],
        "entry-mixed-a": orders[15:22],
        "entry-mixed-b": orders[22:],
        "picker": ["picking_for_another_app", "picker_left_open", "folder_in_another_apps_task", "zip_by_every_name"],
        "editor": ["unsaved_text_is_kept", "second_window"],
        "performance": ["local_search_latest_query", "local_selection_copy_checksum"],
    }
    expected = ways + orders + checks
    assigned = [case for cases in groups.values() for case in cases]
    require(len(set(assigned)) == len(assigned) and set(assigned) == set(expected),
            "MaterialFiles native scenario inventory changed")
    return groups, source


def selector(cases, source):
    if source is None:
        return ",".join(cases)
    # Each multi-opening sequence compares its Back history with the equivalent
    # solo opening. Run those original prerequisite solo cases in the same shard.
    baselines = set()
    for case in cases:
        if case in source["ORDERS"]:
            requested = [way for way in case.split() if way in source["SHOWS"]] or ["icon"]
            baselines.add(requested[-1])
    return ",".join(dict.fromkeys([way for way in source["WAYS"] if way in baselines] + list(cases)))


def matrix(groups, source):
    return [{"group": group, "only": selector(cases, source)} for group, cases in groups.items()]


def sha256(path):
    h = hashlib.sha256()
    with path.open("rb") as data:
        for chunk in iter(lambda: data.read(1024*1024), b""):
            h.update(chunk)
    return h.hexdigest()


def pack(commit, app, helper, directory, media=None):
    require(SHA.fullmatch(commit), "Invalid source commit")
    directory.mkdir(parents=True, exist_ok=False)
    sources = {"app.apk": app, "helper.apk": helper}
    if media is not None:
        sources["media.zip"] = media
    require(set(sources) == FILES, "Required fixture inputs are incomplete")
    for name, src in sources.items():
        require(src.is_file() and src.stat().st_size > 0, f"Missing {name}")
        (directory / name).write_bytes(src.read_bytes())
    manifest = {"source": commit, "files": {name: sha256(directory / name) for name in FILES}}
    (directory / "manifest.json").write_text(json.dumps(manifest, sort_keys=True) + "\n")
    verify(commit, directory)


def verify(commit, directory):
    require(SHA.fullmatch(commit), "Invalid exact source")
    require({p.name for p in directory.iterdir()} == ({"manifest.json"} | FILES), "Unexpected artifact contents")
    require(all(p.is_file() and not p.is_symlink() for p in directory.iterdir()), "Invalid artifact file")
    manifest = json.loads((directory / "manifest.json").read_text())
    require(set(manifest) == {"source", "files"} and manifest["source"] == commit, "Wrong source manifest")
    require(set(manifest["files"]) == FILES, "Missing APK/fixture digests")
    for name, digest in manifest["files"].items():
        apk = directory / name
        require(HEX.fullmatch(digest) and apk.stat().st_size > 0 and sha256(apk) == digest,
                f"APK digest mismatch: {name}")


def prior_retry(run, response, repo, commit, rows):
    require(run.get("head_sha") == commit and run.get("path") == WORKFLOW and
            run.get("event") == "workflow_dispatch" and run.get("run_attempt") == 1 and
            run.get("head_repository", {}).get("full_name", "").lower() == repo.lower() and
            run.get("status") == "completed" and run.get("conclusion") == "failure",
            "Only a completed failed full run of this exact source may be reused")
    jobs = response.get("jobs", [])
    named = {j.get("name"): j.get("conclusion") for j in jobs}
    require(response.get("total_count") == len(jobs) == len(named), "Incomplete or duplicate prior jobs")
    expected = {"Android 11 / " + row["group"] for row in rows}
    actual = {name for name in named if isinstance(name, str) and name.startswith("Android 11 / ")}
    require(actual == expected and all(named[name] in ("success", "failure") for name in expected),
            "Prior run was partial, canceled, skipped, or had a different group inventory")
    require(named.get(PLAN) == "success" and named.get(BUILD) == "success" and named.get(AGG) == "failure",
            "Prior plan/build/full aggregate not verified")
    if GALLERY:
        require(named.get(HOST) == "success", "Prior Gallery host/lint checks failed")
    retry = [row for row in rows if named["Android 11 / " + row["group"]] == "failure"]
    require(retry, "No failed device groups")
    return retry


def validate_host_repair_diff(changed, old, new):
    require(set(changed) == set(HOST_REPAIR_TEST_BLOBS) | HOST_REPAIR_GUARD_PATHS,
            "Only the exact two reviewed Gallery unit fixtures and the retest guard/workflow may change")
    require(set(old) == set(new) == set(HOST_REPAIR_TEST_BLOBS), "Incomplete fixture identity")
    for path, (expected_old, expected_new) in HOST_REPAIR_TEST_BLOBS.items():
        require(old[path] == expected_old and new[path] == expected_new,
                f"Fixture differs from the exact reviewed repair: {path}")


def host_repair_diff(commit):
    require(GALLERY and SHA.fullmatch(commit), "Gallery-only host repair")
    subprocess.run(("git", "merge-base", "--is-ancestor", HOST_REPAIR_SOURCE, commit), check=True)
    changed = [p for p in subprocess.check_output(
        ("git", "diff", "--no-renames", "--name-only", "-z", HOST_REPAIR_SOURCE, commit),
        text=True).split("\0") if p]
    old = {p: command("git", "rev-parse", f"{HOST_REPAIR_SOURCE}:{p}") for p in HOST_REPAIR_TEST_BLOBS}
    new = {p: command("git", "rev-parse", f"{commit}:{p}") for p in HOST_REPAIR_TEST_BLOBS}
    validate_host_repair_diff(changed, old, new)


def host_repair_retry(run, response, repo, rows):
    require(GALLERY and repo.lower() == "shomer-tcl/g9" and str(run.get("id")) == HOST_REPAIR_RUN and
            run.get("head_sha") == HOST_REPAIR_SOURCE and run.get("head_branch") == HOST_REPAIR_BRANCH and
            run.get("path") == WORKFLOW and run.get("event") == "workflow_dispatch" and
            run.get("run_attempt") == 1 and
            run.get("head_repository", {}).get("full_name", "").lower() == repo.lower() and
            run.get("status") == "completed" and run.get("conclusion") == "failure",
            "Only the exact completed failed Gallery run is eligible for host-fixture repair")
    jobs = response.get("jobs", [])
    named = {j.get("name"): j.get("conclusion") for j in jobs}
    require(response.get("total_count") == len(jobs) == len(named), "Incomplete/duplicate original jobs")
    expected = {"Android 11 / " + r["group"] for r in rows}
    mandatory = expected | {PLAN, BUILD, HOST, AGG}
    retest = "Verified original APKs and failed groups passed"
    require(set(named) in (mandatory, mandatory | {retest}) and
            (retest not in named or named[retest] == "skipped"),
            "Original run was not the exact full QA layout")
    require(named.get(PLAN) == "success" and named.get(BUILD) == "success" and
            named.get(HOST) == "failure" and named.get(AGG) == "failure",
            "Original shared build, host failure and full aggregate not verified")
    require(all(named[name] in ("success", "failure") for name in expected),
            "Original native coverage incomplete; full QA required")
    return [r for r in rows if named["Android 11 / " + r["group"]] == "failure"]


def extract_verified_archive(archive, scratch, expected_digest):
    require(HEX.fullmatch(expected_digest) and sha256(archive) == expected_digest, "Original artifact archive digest mismatch")
    with zipfile.ZipFile(archive) as source:
        names = source.namelist()
        require(len(names) == len(set(names)) and set(names) == {"manifest.json"} | FILES,
                "Unexpected original artifact archive entries")
        # Every permitted path is a simple known basename. Copy bytes rather
        # than restoring any archive permission or symlink attributes.
        scratch.mkdir()
        for name in names:
            require(not source.getinfo(name).is_dir(), "Unexpected archive directory")
            with source.open(name) as f, (scratch / name).open("xb") as out:
                import shutil
                shutil.copyfileobj(f, out)


def artifact_auth_config(token):
    # GitHub may change token formats. Accept RFC 6750 bearer token characters,
    # while rejecting control characters and curl-config escape delimiters.
    require(re.fullmatch(r"[A-Za-z0-9._~+/\-]+=*", token), "Missing authenticated artifact access")
    return f'header = "Authorization: Bearer {token}"\n'.encode()


def download_host_repair_archive(repo, scratch):
    response = json.loads(command("gh", "api",
        f"repos/{repo}/actions/runs/{HOST_REPAIR_RUN}/artifacts?name={ARTIFACT}&per_page=100"))
    artifacts = response.get("artifacts", [])
    require(response.get("total_count") == len(artifacts) == 1, "Exactly one original shared artifact required")
    artifact = artifacts[0]
    origin = artifact.get("workflow_run", {})
    require(artifact.get("id") == HOST_REPAIR_ARTIFACT and artifact.get("name") == ARTIFACT and
            artifact.get("expired") is False and artifact.get("digest") == "sha256:" + HOST_REPAIR_ZIP_SHA and
            str(origin.get("id")) == HOST_REPAIR_RUN and origin.get("head_sha") == HOST_REPAIR_SOURCE and
            origin.get("head_branch") == HOST_REPAIR_BRANCH,
            "Original artifact metadata/digest/provenance changed")
    archive = scratch.parent / "prior-gallery-qa.zip"
    # The API returns an HTTPS redirect to the original ZIP. Use curl's
    # standard redirect handling (no --location-trusted: the API bearer is
    # not forwarded across hosts). Pass the header on stdin rather than in
    # command-line arguments or logs; verify the exact archive before extraction.
    config = artifact_auth_config(os.environ.get("GH_TOKEN", ""))
    with archive.open("xb") as out:
        subprocess.run(("curl", "--fail", "--silent", "--show-error", "--location", "--retry", "2",
                        "--proto", "=https", "--proto-redir", "=https", "--config", "-",
                        f"https://api.github.com/repos/{repo}/actions/artifacts/{HOST_REPAIR_ARTIFACT}/zip"),
                       input=config, stdout=out, check=True)
    extract_verified_archive(archive, scratch, HOST_REPAIR_ZIP_SHA)
    verify(HOST_REPAIR_SOURCE, scratch)
    print("Verified original Gallery archive SHA-256:", HOST_REPAIR_ZIP_SHA)
    print("Verified exact original APK and media manifest:", (scratch / "manifest.json").read_text().strip())


def plan():
    env = os.environ
    commit, repo, run_id = (env[key] for key in ("GITHUB_SHA", "GITHUB_REPOSITORY", "GITHUB_RUN_ID"))
    require(SHA.fullmatch(commit) and command("git", "rev-parse", "HEAD") == commit and re.fullmatch("[0-9]+", run_id),
            "Wrong checked-out source/run")
    groups, source = inventory()
    rows = matrix(groups, source)
    prior, only = env.get("PRIOR", ""), env.get("ONLY", "")
    apk_commit = commit
    apk_manifest = ""
    host_repair = False
    require(not (prior and only), "Use either failed-run reuse or selected tests")
    if only:
        require(source is not None, "This workflow does not support selected test names")
        cases = [case.strip() for case in only.split(",") if case.strip()]
        allowed = set(source["WAYS"]) | set(source["ORDERS"]) | {f.__name__ for f in source["CHECKS"]}
        require(cases and set(cases) <= allowed and len(cases) == len(set(cases)), "Unknown/duplicate selected checks")
        rows = [{"group": "selected", "only": selector(cases, source)}]
    if prior:
        require(re.fullmatch("[0-9]+", prior) and prior != run_id, "Invalid prior run")
        run = json.loads(command("gh", "api", f"repos/{repo}/actions/runs/{prior}"))
        jobs = json.loads(command("gh", "api", f"repos/{repo}/actions/runs/{prior}/jobs?per_page=100"))
        require(str(run.get("id")) == prior, "Prior run ID mismatch")
        scratch = pathlib.Path(env["RUNNER_TEMP"]) / "prior-apks"
        if GALLERY and prior == HOST_REPAIR_RUN:
            host_repair_diff(commit)
            rows = host_repair_retry(run, jobs, repo, rows)
            download_host_repair_archive(repo, scratch)
            apk_commit = HOST_REPAIR_SOURCE
            host_repair = True
        else:
            rows = prior_retry(run, jobs, repo, commit, rows)
            scratch.mkdir()
            subprocess.run(("gh", "run", "download", prior, "--repo", repo, "--name", ARTIFACT, "--dir", str(scratch)), check=True)
            verify(commit, scratch)
        apk_manifest = sha256(scratch / "manifest.json")
        run_id = prior
    # A job-level condition skips native work in a host-only repair. Supply
    # a non-runnable placeholder to avoid empty-matrix validation differences
    # across Actions versions; the gate independently requires native skipped.
    require(rows or host_repair, "No native rows outside the reviewed host repair")
    matrix_rows = rows or [{"group": "host-only-no-device", "only": ""}]
    with pathlib.Path(env["GITHUB_OUTPUT"]).open("a") as out:
        out.write("matrix=" + json.dumps({"include": matrix_rows}, separators=(",", ":")) + "\n")
        out.write("apk_run=" + run_id + "\n")
        out.write("apk_commit=" + apk_commit + "\n")
        out.write("apk_manifest=" + apk_manifest + "\n")
        out.write("host_repair=" + str(host_repair).lower() + "\n")
        out.write("run_native=" + str(bool(rows)).lower() + "\n")
    print(json.dumps(rows, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("plan")
    p = sub.add_parser("package")
    p.add_argument("commit")
    for name in ("app", "helper", "directory"):
        p.add_argument(name, type=pathlib.Path)
    p.add_argument("--media", type=pathlib.Path)
    p = sub.add_parser("verify")
    p.add_argument("commit")
    p.add_argument("directory", type=pathlib.Path)
    sub.add_parser("inventory")
    args = parser.parse_args()
    if args.cmd == "plan":
        plan()
    elif args.cmd == "package":
        pack(args.commit, args.app, args.helper, args.directory, args.media)
    elif args.cmd == "verify":
        verify(args.commit, args.directory)
    else:
        print(json.dumps(matrix(*inventory()), indent=2))
