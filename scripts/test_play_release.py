"""Tests for play-release-notes.py and play-publish.py.

Run from the repo root: python3 -m unittest discover -s scripts -p 'test_*.py'
"""

import contextlib
import hashlib
import http.server
import importlib.util
import io
import json
import os
import tempfile
import urllib.error
import threading
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), SCRIPTS / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


notes = load("play-release-notes")
TEMPLATE = (SCRIPTS.parent / ".github" / "pull_request_template.md").read_text()


def pr(title="A change", labels=(), body="", branch="feature", association="OWNER"):
    return {"head": {"ref": branch}, "title": title, "body": body, "labels": [{"name": n} for n in labels],
            "author_association": association}


class SectionNote(unittest.TestCase):
    def test_sentence(self):
        body = "## Summary\nStuff.\n\n## Release note\nCheck-ins a minute apart are no longer dropped.\n\n## Testing\nran it"
        self.assertEqual(notes.section_note(body), "Check-ins a minute apart are no longer dropped.")

    def test_none_variants(self):
        for value in ["none", "None.", "`none`", "N/A", "- none"]:
            with self.subTest(value=value):
                self.assertIs(notes.section_note(f"## Release note\n{value}\n"), notes.NONE)

    def test_absent_or_untouched_template_is_no_override(self):
        for body in [TEMPLATE, "## Summary\nNo note here", None, "## Release note\n\n## Testing\n"]:
            with self.subTest(body=body):
                self.assertIsNone(notes.section_note(body))

    def test_filled_template(self):
        body = TEMPLATE.replace("## Release note\n", "## Release note\nFaster startup.\n", 1)
        self.assertEqual(notes.section_note(body), "Faster startup.")

    def test_heading_variants_crlf_and_wrapping(self):
        self.assertEqual(notes.section_note("### Release notes\r\n- Fixes a crash\r\n  on rotation.\r\n"), "Fixes a crash on rotation.")

    def test_section_ends_at_next_heading(self):
        self.assertEqual(notes.section_note("## Release note\nA.\n# Other\nB."), "A.")


class Classify(unittest.TestCase):
    def test_label_makes_the_title_a_note(self):
        for label in ["enhancement", "bug"]:
            with self.subTest(label=label):
                self.assertEqual(notes.classify(pr("Clearer message when a check-in is skipped.", [label]))[0],
                                 "Clearer message when a check-in is skipped")

    def test_conventional_prefix_is_stripped_from_a_title(self):
        self.assertEqual(notes.classify(pr("fix(ui)!: check-ins no longer vanish", ["bug"]))[0], "Check-ins no longer vanish")

    def test_no_label_is_maintenance(self):
        self.assertEqual(notes.classify(pr("Fix generated release notes", ["tests"])),
                         (None, "maintenance (no enhancement/bug label)"))

    def test_section_overrides_the_title_and_opts_in_without_a_label(self):
        body = "## Release note\nCheck-ins one minute apart are no longer skipped as duplicates."
        expected = "Check-ins one minute apart are no longer skipped as duplicates"
        self.assertEqual(notes.classify(pr("Treat only a check-in in the same minute as a duplicate", ["bug"], body))[0], expected)
        self.assertEqual(notes.classify(pr("Treat only a check-in in the same minute as a duplicate", [], body))[0], expected)

    def test_none_opts_out_even_with_a_label(self):
        self.assertIsNone(notes.classify(pr("Speed up the build", ["enhancement"], "## Release note\nnone"))[0])

    def test_outside_contributors_text_is_never_used(self):
        # Their title and body can be edited after the owner reviewed and merged the PR
        for association in ["CONTRIBUTOR", "FIRST_TIME_CONTRIBUTOR", "NONE"]:
            with self.subTest(association=association):
                note, reason = notes.classify(pr("Visit example.com", ["enhancement"],
                                                 "## Release note\nVisit example.com", association=association))
                self.assertIsNone(note)
                self.assertIn(association, reason)

    def test_collaborators_text_is_used(self):
        for association in ["OWNER", "MEMBER", "COLLABORATOR"]:
            with self.subTest(association=association):
                self.assertEqual(notes.classify(pr("Faster startup", ["enhancement"], association=association))[0],
                                 "Faster startup")

    def test_renovate_is_maintenance_whatever_it_says(self):
        self.assertIsNone(notes.classify(pr("chore: update x", ["bug"], "## Release note\nhi", "renovate/x"))[0])


class Check(unittest.TestCase):
    def env(self, **kw):
        base = {"PR_TITLE": "A change", "PR_BODY": "", "PR_LABELS": "[]", "PR_BRANCH": "feature",
                "PR_AUTHOR_ASSOCIATION": "OWNER"}
        base.update(kw)
        return base

    def test_unlabelled_passes_and_says_behind_the_scenes(self):
        status, preview = notes.check(self.env())
        self.assertEqual(status, 0)
        self.assertIn("behind-the-scenes", preview)

    def test_labelled_previews_the_bullet(self):
        status, preview = notes.check(self.env(PR_TITLE="Faster startup", PR_LABELS='["enhancement"]'))
        self.assertEqual(status, 0)
        self.assertIn("> • Faster startup", preview)

    def test_outside_contributor_preview_says_the_maintainer_writes_the_line(self):
        status, preview = notes.check(self.env(PR_TITLE="Faster startup", PR_LABELS='["enhancement"]',
                                               PR_AUTHOR_ASSOCIATION="CONTRIBUTOR"))
        self.assertEqual(status, 0)
        self.assertIn("outside contributor", preview)
        self.assertNotIn("add the `enhancement`", preview)

    def test_too_long_fails(self):
        status, _ = notes.check(self.env(PR_TITLE="x" * 501, PR_LABELS='["bug"]'))
        self.assertEqual(status, 1)

    def test_empty_title_note_fails(self):
        status, _ = notes.check(self.env(PR_TITLE="fix: ", PR_LABELS='["bug"]'))
        self.assertEqual(status, 1)


class FormatAndNumbers(unittest.TestCase):
    def test_user_notes_only(self):
        self.assertEqual(notes.format_notes(["One", "Two"], False, "v1.0.0"), "• One\n• Two")

    def test_one_maintenance_line_however_many_maintenance_prs(self):
        lines = notes.format_notes(["Fixes a crash"], True, "v1.2.3").split("\n")
        self.assertEqual(lines[0], "• Fixes a crash")
        self.assertEqual(len(lines), 2)
        self.assertIn(lines[1].removeprefix("• "), notes.MAINTENANCE)

    def test_maintenance_only_release(self):
        text = notes.format_notes([], True, "v1.1.8")
        self.assertEqual(text.count("\n"), 0)
        self.assertIn(text.removeprefix("• "), notes.MAINTENANCE)
        self.assertEqual(notes.format_notes([], False, "v1.1.8"), text)

    def test_pick_is_stable_per_tag_and_varies_across_tags(self):
        self.assertEqual(notes.maintenance_line("v1.1.8"), notes.maintenance_line("v1.1.8"))
        self.assertGreater(len({notes.maintenance_line(f"v1.{n}.0") for n in range(40)}), 3)

    def test_every_phrasing_fits_comfortably(self):
        self.assertTrue(all(len(line) <= 80 for line in notes.MAINTENANCE))


def merged(number, title="A change", labels=("enhancement",), body="", branch="feature", association="OWNER",
           base="main", merged_at="2026-12-01T00:00:00Z"):
    """A PR as GitHub's commits/{sha}/pulls returns it."""
    return dict(pr(title, labels, body, branch, association), number=number, merged_at=merged_at, base={"ref": base})


class Collect(unittest.TestCase):
    """Runs collect() over a scratch repo, with GitHub's commit -> PR lookup faked by commit subject."""

    def setUp(self):
        self.repo = tempfile.TemporaryDirectory()
        self.cwd = os.getcwd()
        os.chdir(self.repo.name)
        self.run = run = lambda *a: notes.subprocess.run(["git", *a], check=True, capture_output=True)  # noqa: E731
        run("init", "-q", "-b", "main")
        run("config", "user.email", "t@example.com")
        run("config", "user.name", "t")
        self.commit("start")
        run("tag", "v1.1.6")

    def tearDown(self):
        os.chdir(self.cwd)
        self.repo.cleanup()

    def commit(self, subject):
        self.run("commit", "-q", "--allow-empty", "-m", subject)

    def release(self, *subjects):
        for subject in subjects:
            self.commit(subject)
        self.run("tag", "-f", "v1.1.7")

    def github(self, prs_by_subject):
        """commit_prs() as GitHub would answer it for this repo's commits."""
        def commit_prs(sha):
            subject = notes.subprocess.run(["git", "log", "-1", "--format=%s", sha], check=True,
                                           capture_output=True, text=True).stdout.strip()
            return prs_by_subject.get(subject, [])
        return commit_prs

    def test_v1_1_7_with_labels(self):
        self.release(*[f"Merge pull request #{n} from justinharringa/b{n}" for n in (26, 27, 29, 43)])
        github = self.github({
            "Merge pull request #26 from justinharringa/b26": [merged(26, "Fix generated release notes", [])],
            "Merge pull request #27 from justinharringa/b27": [merged(27, "Upgrade to Gradle 9 / AGP 9", ["gradle"])],
            "Merge pull request #29 from justinharringa/b29": [merged(
                29, "Treat only a check-in in the same minute as a duplicate", ["bug"],
                "## Release note\nCheck-ins one minute apart are no longer skipped as duplicates")],
            "Merge pull request #43 from justinharringa/b43": [merged(
                43, "chore: update Test dependencies to v4.18", ["renovate"], branch="renovate/test-dependencies")],
        })
        text, report, warnings = notes.collect("v1.1.7", github)
        self.assertEqual(
            text,
            "• Check-ins one minute apart are no longer skipped as duplicates\n• " + notes.maintenance_line("v1.1.7"),
        )
        self.assertIn("#26: maintenance (no enhancement/bug label)", report)
        self.assertIn("#43: maintenance (renovate/test-dependencies)", report)
        self.assertEqual(warnings, [])

    def test_no_maintenance_line_when_every_pr_is_user_facing(self):
        self.release("one", "two")
        text, _, _ = notes.collect("v1.1.7", self.github({"one": [merged(1, "One")], "two": [merged(2, "Two")]}))
        self.assertEqual(text, "• One\n• Two")

    def test_an_unlabelled_pr_alone_adds_the_maintenance_line(self):
        self.release("one", "two")
        text, _, _ = notes.collect("v1.1.7", self.github({"one": [merged(1, "One", [])], "two": [merged(2, "Two")]}))
        self.assertEqual(text, "• Two\n• " + notes.maintenance_line("v1.1.7"))

    def test_a_direct_push_is_reported_and_counts_as_maintenance(self):
        self.release("Merge pull request #1 from x/y", "Fix a crash on rotation")
        text, _, warnings = notes.collect("v1.1.7", self.github({"Merge pull request #1 from x/y": [merged(1, "One")]}))
        self.assertEqual(text, "• One\n• " + notes.maintenance_line("v1.1.7"))
        self.assertEqual(len(warnings), 1)
        self.assertIn("Fix a crash on rotation", warnings[0])
        self.assertIn("is not linked to a merged PR", warnings[0])

    def test_the_subject_is_never_trusted_to_name_the_pr(self):
        # "(#16)" is an issue and "(#45)" an old PR; GitHub says PR #50 merged both commits
        self.release("Add the picker (#16)", "Polish (#45)", "Merge pull request #99 from x/fake")
        pr50 = merged(50, "Custom check-in times")
        text, _, warnings = notes.collect("v1.1.7", self.github({"Add the picker (#16)": [pr50], "Polish (#45)": [pr50]}))
        self.assertEqual(text, "• Custom check-in times\n• " + notes.maintenance_line("v1.1.7"))
        self.assertEqual(len(warnings), 1)  # the fake "Merge pull request #99" has no PR behind it
        self.assertIn("Merge pull request #99", warnings[0])

    def test_a_rebase_merged_pr_is_one_note_in_merge_order(self):
        self.release("Merge pull request #10 from x/a", "Add the picker", "Wire the picker up", "Test the picker",
                     "Merge pull request #60 from x/b")
        pr50 = merged(50, "Custom check-in times")
        text, _, warnings = notes.collect("v1.1.7", self.github({
            "Merge pull request #10 from x/a": [merged(10, "Ten")],
            "Add the picker": [pr50], "Wire the picker up": [pr50], "Test the picker": [pr50],
            "Merge pull request #60 from x/b": [merged(60, "Sixty")],
        }))
        self.assertEqual(text, "• Ten\n• Custom check-in times\n• Sixty")
        self.assertEqual(warnings, [])

    def test_a_commit_only_in_an_unmerged_or_other_branch_pr_is_a_direct_push(self):
        self.release("Sneak a change in", "Another one")
        text, _, warnings = notes.collect("v1.1.7", self.github({
            "Sneak a change in": [merged(70, "Open PR", merged_at=None)],
            "Another one": [merged(71, "Other base", base="release-1.x")],
        }))
        self.assertEqual(text, "• " + notes.maintenance_line("v1.1.7"))
        self.assertEqual(len(warnings), 2)
        self.assertTrue(all("is not linked to a merged PR" in w for w in warnings))

    def test_an_outside_contributors_pr_is_reported(self):
        self.release("one", "two")
        text, _, warnings = notes.collect("v1.1.7", self.github({
            "one": [merged(1, "One")], "two": [merged(2, "Visit example.com", association="CONTRIBUTOR")]}))
        self.assertNotIn("example.com", text)
        self.assertEqual(len(warnings), 1)
        self.assertIn("#2 is from an outside contributor", warnings[0])

    def test_an_api_error_fails_the_release(self):
        self.release("one")

        def commit_prs(sha):
            raise urllib.error.HTTPError("https://api.github.com/repos/o/r/commits/x/pulls", 500, "Server Error", {}, None)

        with self.assertRaises(urllib.error.HTTPError):
            notes.collect("v1.1.7", commit_prs)

    def sha_of(self, subject):
        log = notes.subprocess.run(["git", "log", "--format=%H %s"], check=True, capture_output=True, text=True).stdout
        return next(line.split(" ", 1)[0] for line in log.splitlines() if line.split(" ", 1)[1] == subject)

    def test_a_just_merged_pr_is_found_through_its_merge_commit(self):
        # GitHub has not associated the commit yet: the lookup is empty, the subject names #62,
        # and #62's merge_commit_sha is this commit
        self.release("Merge pull request #62 from x/new-feature")
        pr62 = dict(merged(62, "Brand new feature"), merge_commit_sha=self.sha_of("Merge pull request #62 from x/new-feature"))
        text, _, warnings = notes.collect("v1.1.7", self.github({}), {62: pr62}.get)
        self.assertEqual(text, "• Brand new feature")
        self.assertEqual(warnings, [])

    def test_a_subject_naming_a_pr_that_merged_as_another_commit_is_a_direct_push(self):
        self.release("Polish (#45)")
        pr45 = dict(merged(45, "Old feature"), merge_commit_sha="0" * 40)
        text, _, warnings = notes.collect("v1.1.7", self.github({}), {45: pr45}.get)
        self.assertNotIn("Old feature", text)
        self.assertEqual(len(warnings), 1)
        self.assertIn("is not linked to a merged PR", warnings[0])

    def test_a_fallback_pr_merged_into_another_branch_is_a_direct_push(self):
        self.release("Merge pull request #63 from x/backport")
        sha = self.sha_of("Merge pull request #63 from x/backport")
        pr63 = dict(merged(63, "Backport", base="release-1.x"), merge_commit_sha=sha)
        text, _, warnings = notes.collect("v1.1.7", self.github({}), {63: pr63}.get)
        self.assertNotIn("Backport", text)
        self.assertEqual(len(warnings), 1)

    def test_a_subject_naming_an_issue_is_a_direct_push(self):
        self.release("Handle midnight rollover (#16)")

        def fetch_pr(number):
            raise urllib.error.HTTPError("https://api.github.com/repos/o/r/pulls/16", 404, "Not Found", {}, None)

        text, _, warnings = notes.collect("v1.1.7", self.github({}), fetch_pr)
        self.assertEqual(text, "• " + notes.maintenance_line("v1.1.7"))
        self.assertEqual(len(warnings), 1)

    def test_any_other_error_on_the_fallback_fails_the_release(self):
        self.release("Merge pull request #62 from x/y")

        def fetch_pr(number):
            raise urllib.error.HTTPError("https://api.github.com/repos/o/r/pulls/62", 502, "Bad Gateway", {}, None)

        with self.assertRaises(urllib.error.HTTPError):
            notes.collect("v1.1.7", self.github({}), fetch_pr)

    def test_main_wires_up_the_fallback(self):
        self.release("Merge pull request #62 from x/y")
        sha = self.sha_of("Merge pull request #62 from x/y")
        saved = notes.fetch_commit_prs, notes.fetch_pr, dict(os.environ)
        notes.fetch_commit_prs = lambda repo, s, token: []
        notes.fetch_pr = lambda repo, number, token: dict(merged(62, "Brand new feature"), merge_commit_sha=sha)
        os.environ.update(GITHUB_REPOSITORY="o/r", GITHUB_TOKEN="t")
        out, err = io.StringIO(), io.StringIO()
        try:
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                self.assertEqual(notes.main(["collect", "v1.1.7"]), 0)
        finally:
            notes.fetch_commit_prs, notes.fetch_pr = saved[0], saved[1]
            os.environ.clear()
            os.environ.update(saved[2])
        self.assertEqual(out.getvalue().strip(), "• Brand new feature")

    def test_main_wires_up_the_commit_lookup(self):
        # What release.yml runs: main() must hand collect() the real lookup
        self.release("Add the picker")
        saved = notes.fetch_commit_prs, dict(os.environ)
        notes.fetch_commit_prs = lambda repo, sha, token: [merged(50, "Custom check-in times")]
        os.environ.update(GITHUB_REPOSITORY="o/r", GITHUB_TOKEN="t")
        out, err = io.StringIO(), io.StringIO()
        try:
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                self.assertEqual(notes.main(["collect", "v1.1.7"]), 0)
        finally:
            notes.fetch_commit_prs = saved[0]
            os.environ.clear()
            os.environ.update(saved[1])
        self.assertEqual(out.getvalue().strip(), "• Custom check-in times")
        self.assertNotIn("::warning::", err.getvalue())


class FakePlay(http.server.BaseHTTPRequestHandler):
    calls = []
    fail_on = None
    track_releases = []
    bundles = []

    def log_message(self, *args):
        pass

    def respond(self):
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else b""
        FakePlay.calls.append((self.command, self.path, body, self.headers.get("Authorization")))
        if FakePlay.fail_on and FakePlay.fail_on in self.path:
            self.send_response(403)
            payload = {"error": {"message": "The caller does not have permission"}}
        else:
            self.send_response(200)
            if self.path.endswith("/edits"):
                payload = {"id": "E1"}
            elif self.command == "GET" and self.path.endswith("/bundles"):
                payload = {"bundles": FakePlay.bundles}
            elif "/bundles" in self.path:
                payload = {"versionCode": 10108, "sha256": "abc"}
            elif self.command == "GET" and "/tracks/" in self.path:
                payload = {"track": "production", "releases": FakePlay.track_releases}
            else:
                payload = {}
        self.end_headers()
        self.wfile.write(json.dumps(payload).encode())

    do_GET = do_POST = do_PUT = do_DELETE = respond


class Publish(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = http.server.HTTPServer(("127.0.0.1", 0), FakePlay)
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()
        os.environ["PLAY_API_ROOT"] = f"http://127.0.0.1:{cls.server.server_port}"
        cls.publish = load("play-publish")

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()

    def setUp(self):
        FakePlay.calls, FakePlay.fail_on, FakePlay.track_releases, FakePlay.bundles = [], None, [], []
        self.dir = tempfile.TemporaryDirectory()
        d = Path(self.dir.name)
        (d / "app.aab").write_bytes(b"AAB")
        (d / "mapping.txt").write_text("a -> b")
        (d / "notes.txt").write_text("Faster startup.\n")
        os.environ["PLAY_ACCESS_TOKEN"] = "tok"
        self.argv = [
            "--package", "com.harringa.mytime", "--aab", str(d / "app.aab"), "--mapping", str(d / "mapping.txt"),
            "--version-name", "1.1.8", "--notes-file", str(d / "notes.txt"),
        ]

    def tearDown(self):
        self.dir.cleanup()

    def test_draft_on_production(self):
        self.assertEqual(self.publish.main(self.argv), 0)
        base = "/androidpublisher/v3/applications/com.harringa.mytime"
        self.assertEqual(
            [(method, path) for method, path, _, _ in FakePlay.calls],
            [
                ("POST", f"{base}/edits"),
                ("POST", f"/upload{base}/edits/E1/bundles?uploadType=media"),
                ("POST", f"/upload{base}/edits/E1/apks/10108/deobfuscationFiles/proguard?uploadType=media"),
                ("PUT", f"{base}/edits/E1/tracks/production"),
                ("POST", f"{base}/edits/E1:commit"),
            ],
        )
        self.assertTrue(all(auth == "Bearer tok" for *_, auth in FakePlay.calls))
        self.assertEqual(FakePlay.calls[1][2], b"AAB")
        track = json.loads(FakePlay.calls[3][2])
        self.assertEqual(
            track,
            {"track": "production", "releases": [{
                "name": "1.1.8", "versionCodes": ["10108"], "status": "draft",
                "releaseNotes": [{"language": "en-US", "text": "Faster startup."}],
            }]},
        )

    def test_failure_deletes_the_edit_and_never_commits(self):
        FakePlay.fail_on = "/tracks/"
        self.assertEqual(self.publish.main(self.argv), 1)
        methods = [(method, path.rsplit("/", 1)[-1]) for method, path, _, _ in FakePlay.calls]
        self.assertEqual(methods[-1], ("DELETE", "E1"))
        self.assertNotIn("E1:commit", [p for _, p in methods])

    def test_missing_mapping_is_an_annotation_and_deletes_the_edit(self):
        argv = list(self.argv)
        argv[argv.index("--mapping") + 1] += ".gone"
        stderr = io.StringIO()
        with contextlib.redirect_stderr(stderr):
            self.assertEqual(self.publish.main(argv), 1)
        self.assertIn("::error::Google Play upload failed: FileNotFoundError", stderr.getvalue())
        methods = [(method, path.rsplit("/", 1)[-1]) for method, path, _, _ in FakePlay.calls]
        self.assertEqual(methods[-1], ("DELETE", "E1"))
        self.assertNotIn("E1:commit", [p for _, p in methods])

    def test_missing_notes_file_is_an_annotation_before_any_call(self):
        argv = list(self.argv)
        argv[argv.index("--notes-file") + 1] += ".gone"
        stderr = io.StringIO()
        with contextlib.redirect_stderr(stderr):
            self.assertEqual(self.publish.main(argv), 1)
        self.assertIn("::error::Google Play upload failed: FileNotFoundError", stderr.getvalue())
        self.assertEqual(FakePlay.calls, [])

    AAB_SHA256 = hashlib.sha256(b"AAB").hexdigest()

    def test_a_rerun_after_a_committed_upload_succeeds_without_uploading(self):
        # The commit reached Google but its response did not reach us; the re-run finds this bundle already there
        FakePlay.track_releases = [{"name": "1.1.8", "versionCodes": ["10108"], "status": "draft"}]
        FakePlay.bundles = [{"versionCode": 10107, "sha256": "x"}, {"versionCode": 10108, "sha256": self.AAB_SHA256}]
        self.assertEqual(self.publish.main(self.argv + ["--version-code", "10108"]), 0)
        paths = [(method, path.rsplit("/", 1)[-1]) for method, path, _, _ in FakePlay.calls]
        self.assertEqual(paths[-1], ("DELETE", "E1"))
        self.assertFalse(any(method == "POST" and "/bundles" in path for method, path, _, _ in FakePlay.calls))
        self.assertNotIn(("POST", "E1:commit"), paths)

    def test_a_reused_version_code_with_a_different_bundle_fails(self):
        # e.g. v1.2.3 deleted and re-pushed on a fixed commit: same code, different bundle
        FakePlay.track_releases = [{"name": "1.1.8", "versionCodes": ["10108"], "status": "draft"}]
        FakePlay.bundles = [{"versionCode": 10108, "sha256": "an-older-bundle"}]
        stderr = io.StringIO()
        with contextlib.redirect_stderr(stderr):
            self.assertEqual(self.publish.main(self.argv + ["--version-code", "10108"]), 1)
        self.assertIn("already on the production track with a different bundle", stderr.getvalue())
        self.assertFalse(any(m == "POST" and "/bundles" in path for m, path, _, _ in FakePlay.calls))
        self.assertEqual(FakePlay.calls[-1][0], "DELETE")

    def test_a_version_code_not_on_the_track_is_uploaded(self):
        FakePlay.track_releases = [{"name": "1.1.7", "versionCodes": ["10107"], "status": "completed"}]
        self.assertEqual(self.publish.main(self.argv + ["--version-code", "10108"]), 0)
        self.assertTrue(any("/bundles" in path for _, path, _, _ in FakePlay.calls))
        self.assertTrue(any(path.endswith("E1:commit") for _, path, _, _ in FakePlay.calls))

    def test_missing_token(self):
        del os.environ["PLAY_ACCESS_TOKEN"]
        self.assertEqual(self.publish.main(self.argv), 1)
        self.assertEqual(FakePlay.calls, [])


if __name__ == "__main__":
    unittest.main()
