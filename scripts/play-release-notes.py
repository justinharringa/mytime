#!/usr/bin/env python3
"""Builds the Google Play "What's new" text from the PRs in a release.

A PR is a user-facing note when it is labelled `enhancement` or `bug`: its
title becomes one bullet. An optional `## Release note` section in the PR body
(see .github/pull_request_template.md) replaces the title, for when the title
is worded for developers; writing one also counts as opting in, and `none`
there opts out even with a label. Every other PR (no label, Renovate) is
maintenance, and all of them together add ONE light-hearted bullet.

Labels, titles and bodies are read from the GitHub API at tag time, so any of
them can be fixed after merge, until the tag is pushed. Because the author of a
PR can edit its title and body after merge too, only PRs whose author has write
access (OWNER, MEMBER, COLLABORATOR) contribute text; anyone else's PR is
maintenance. Commits that reach main without a PR are maintenance as well. Both
are reported as warnings, so the owner can add a line to the Play draft by hand.

Usage:
  scripts/play-release-notes.py check
      Previews one PR, from $PR_TITLE, $PR_BODY, $PR_LABELS (a JSON list of
      names) and $PR_BRANCH. Fails only if its note is unusable. Used by
      release-note.yml, which writes the preview to the job summary.
  scripts/play-release-notes.py collect <tag>
      Prints the notes for <tag> (PRs merged since the previous v* tag).
      Reads PRs from the GitHub API with $GITHUB_TOKEN and $GITHUB_REPOSITORY.
      Used by release.yml.

Stdlib only, so it runs on a stock runner with no install step.
"""

import json
import os
import random
import re
import subprocess
import sys
import urllib.error
import urllib.request

# Google Play rejects "What's new" text over 500 characters per language.
PLAY_LIMIT = 500

# A PR with one of these labels is a user-facing note. `bug` only for bugs a
# user can hit: a CI or build fix stays unlabelled.
USER_FACING_LABELS = {"enhancement", "bug"}

# Everything that is not user-facing is summed up in ONE of these lines, never
# one line per PR. The pick is seeded by the tag, so a re-run of release.yml
# produces the same text and the GitHub Release and Play agree.
MAINTENANCE = [
    "Behind-the-scenes updates",
    "Some housekeeping under the hood",
    "Oiled the gears and wound the clock",
    "Fresh batteries in the behind-the-scenes clockwork",
    "A little tidying up while nobody was watching the clock",
    "Routine maintenance to keep everything ticking",
    "Tightened a few bolts behind the scenes",
    "Swept the workshop floor behind the scenes",
]

# Branches whose PRs are always maintenance, whatever their labels.
MAINTENANCE_BRANCH_PREFIXES = ("renovate/",)

# A PR's title and body are read at tag time, and its author can edit both after
# the merge. Only take text from authors who could have pushed it to main
# anyway; anyone else's PR is maintenance, and the release log says so.
TRUSTED_AUTHORS = {"OWNER", "MEMBER", "COLLABORATOR"}

NONE_VALUES = {"none", "n/a", "na", "no", "-"}

HEADING = re.compile(r"^#{1,6}\s+(.*?)\s*#*\s*$")
SECTION_TITLE = re.compile(r"release\s+notes?", re.IGNORECASE)
COMMENT = re.compile(r"<!--.*?-->", re.DOTALL)
CONVENTIONAL_PREFIX = re.compile(r"^[a-z]+(\([^)]*\))?!?:\s*")
HASH_PREFIX = re.compile(r"^[0-9a-f]{7,40} ")
MERGE_SUBJECT = re.compile(r"^Merge pull request #(\d+) ")
SQUASH_SUBJECT = re.compile(r"\(#(\d+)\)\s*$")

# Sentinel: the section says `none`.
NONE = object()


def section_note(body):
    """The `## Release note` section's text, NONE for `none`, or None when absent or empty.

    The template's guidance is in HTML comments, so an untouched template reads
    as empty, i.e. as no override.
    """
    lines = COMMENT.sub("", (body or "").replace("\r\n", "\n")).split("\n")
    collected = None
    for line in lines:
        heading = HEADING.match(line)
        if heading:
            if collected is not None:
                break
            if SECTION_TITLE.fullmatch(heading.group(1).strip()):
                collected = []
            continue
        if collected is not None:
            collected.append(line)
    if collected is None:
        return None

    text = " ".join(line.strip().removeprefix("- ").removeprefix("* ").strip() for line in collected)
    text = re.sub(r"\s+", " ", text).strip()
    if not text:
        return None
    if text.rstrip(".").strip().strip("`").lower() in NONE_VALUES:
        return NONE
    return text


def from_title(title):
    """A title as a bullet: no `type(scope):` prefix, first letter capitalised."""
    text = CONVENTIONAL_PREFIX.sub("", (title or "").strip()).strip()
    return text[:1].upper() + text[1:]


def classify(pr):
    """Returns (note, reason): note is the bullet text, or None for maintenance."""
    branch = pr["head"]["ref"]
    if branch.startswith(MAINTENANCE_BRANCH_PREFIXES):
        return None, f"maintenance ({branch})"
    association = pr.get("author_association", "NONE")
    if association not in TRUSTED_AUTHORS:
        return None, f"maintenance (author is {association}, so its title and body are not used)"
    labels = {label["name"] for label in pr.get("labels", [])}
    section = section_note(pr.get("body"))
    if section is NONE:
        return None, "maintenance (release note says none)"
    if section is not None:
        return section.rstrip("."), "note (from the Release note section)"
    matched = sorted(labels & USER_FACING_LABELS)
    if matched:
        return from_title(pr.get("title")).rstrip("."), f"note (title, labelled {', '.join(matched)})"
    return None, "maintenance (no enhancement/bug label)"


def maintenance_line(tag):
    return random.Random(tag).choice(MAINTENANCE)


def format_notes(notes, has_maintenance, tag):
    """A bullet per user-facing note, plus at most one maintenance bullet."""
    lines = list(notes)
    if has_maintenance or not lines:
        lines.append(maintenance_line(tag))
    return "\n".join(f"• {line}" for line in lines)


def pr_numbers(subjects):
    """PR numbers from first-parent commit subjects, oldest first."""
    return [number for number, _ in split_commits(subjects)[0]]


def split_commits(lines):
    """Splits first-parent commits into ([(pr number, line)], [line]), oldest first.

    A line is a commit subject, optionally prefixed by its hash. The second list is
    every commit that names no PR, i.e. a direct push to main.
    """
    prs, direct = [], []
    for line in reversed(lines):
        subject = line.split(" ", 1)[1] if HASH_PREFIX.match(line) else line
        match = MERGE_SUBJECT.match(subject) or SQUASH_SUBJECT.search(subject)
        if not match:
            direct.append(line)
        elif int(match.group(1)) not in [number for number, _ in prs]:
            prs.append((int(match.group(1)), line))
    return prs, direct


def git(*args):
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout.strip()


def previous_tag(tag):
    result = subprocess.run(
        ["git", "describe", "--tags", "--abbrev=0", "--match", "v*", f"{tag}^"],
        capture_output=True,
        text=True,
    )
    return result.stdout.strip() if result.returncode == 0 else ""


def github_get(repo, path, token):
    request = urllib.request.Request(
        f"https://api.github.com/repos/{repo}/{path}",
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "X-GitHub-Api-Version": "2022-11-28",
        },
    )
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def fetch_pr(repo, number, token):
    return github_get(repo, f"pulls/{number}", token)


def fetch_commit_prs(repo, sha, token):
    """The pull requests GitHub associates with a commit (merged or not)."""
    return github_get(repo, f"commits/{sha}/pulls", token)


def merged_into_main(prs):
    """The PR, among those associated with a commit, that merged it into main, or None."""
    for pr in prs:
        if pr.get("merged_at") and pr.get("base", {}).get("ref") == "main":
            return pr
    return None


def collect(tag, fetch, commit_prs=lambda sha: []):
    """Returns (text, report lines, warnings) for the commits between the previous tag and `tag`.

    `fetch(number)` returns a PR; `commit_prs(sha)` returns the PRs GitHub associates
    with a commit. A first-parent commit whose subject names no PR is looked up with
    the latter: a rebase-merged PR leaves its commits on main with no PR marker, and
    is a PR all the same. Only a commit no merged PR into main contains is reported
    as a direct push.

    Warnings name what the notes leave out that a person may have meant to include:
    a direct push to main, a "(#N)" that is not a PR, a PR whose text was not used.
    """
    previous = previous_tag(tag)
    revisions = f"{previous}..{tag}" if previous else tag
    lines = git("log", "--first-parent", "--format=%H %s", revisions).splitlines()

    notes, report, warnings, maintenance = [], [], [], False
    # Oldest first, one entry per PR: (number, commit line, PR if already fetched).
    entries, seen = [], set()
    for line in reversed(lines):
        sha, _, subject = line.partition(" ")
        short = f"{sha[:7]} {subject}"
        match = MERGE_SUBJECT.match(subject) or SQUASH_SUBJECT.search(subject)
        if match:
            number, pr = int(match.group(1)), None
        else:
            pr = merged_into_main(commit_prs(sha))
            if pr is None:
                maintenance = True
                report.append(f"{short}: direct push, not in the notes")
                warnings.append(f"Commit {short} reached main without a PR, so it is not in the Play notes. "
                                "If users will notice it, edit the Play draft's notes before sending it for review.")
                continue
            number = pr["number"]
        if number not in seen:
            seen.add(number)
            entries.append((number, short, pr))

    for number, line, pr in entries:
        try:
            pr = pr or fetch(number)
        except urllib.error.HTTPError as error:
            if error.code != 404:
                raise
            # A subject ending in "(#N)" where #N is an issue, not a PR.
            maintenance = True
            report.append(f"#{number}: not a pull request ({line}), not in the notes")
            warnings.append(f"Commit {line} names #{number}, which is not a pull request, so it is not in "
                            "the Play notes. If users will notice it, edit the Play draft's notes.")
            continue
        note, reason = classify(pr)
        if note:
            notes.append(note)
            report.append(f"#{number}: {reason}: {note}")
        else:
            maintenance = True
            report.append(f"#{number}: {reason}")
            if reason.startswith("maintenance (author is"):
                warnings.append(f"#{number} is from an outside contributor, so its title and body are not "
                                "used in the Play notes. If users will notice it, edit the Play draft's notes.")

    report.insert(0, f"Release {tag}, commits since {previous or 'the first commit'}:")
    return format_notes(notes, maintenance, tag), report, warnings


def check(environ):
    """Previews one PR. Returns (exit status, Markdown preview)."""
    pr = {
        "head": {"ref": environ.get("PR_BRANCH", "")},
        "title": environ.get("PR_TITLE", ""),
        "body": environ.get("PR_BODY", ""),
        "labels": [{"name": name} for name in json.loads(environ.get("PR_LABELS") or "[]")],
        "author_association": environ.get("PR_AUTHOR_ASSOCIATION", "NONE"),
    }
    note, reason = classify(pr)
    if note is None and pr["author_association"] not in TRUSTED_AUTHORS and not pr["head"]["ref"].startswith(MAINTENANCE_BRANCH_PREFIXES):
        return 0, (
            f"**Google Play:** this PR counts toward the release's single behind-the-scenes bullet: {reason}.\n\n"
            "Text from an outside contributor's PR never reaches Play, because it can be edited after merge. "
            "If users will notice this change, the maintainer writes its line in the Play draft before sending it for review."
        )
    if note is None:
        return 0, (
            f"**Google Play:** this PR counts toward the release's single behind-the-scenes bullet: {reason}.\n\n"
            "If users will notice it, add the `enhancement` or `bug` label (its title becomes the bullet), "
            "or write the bullet in a `## Release note` section."
        )
    preview = f"**Google Play:** this PR adds the bullet\n\n> • {note}\n\n_{reason}_"
    if not note:
        return 1, preview + "\n\n**The note is empty.** Give the PR a title, or fill in `## Release note`."
    if len(note) > PLAY_LIMIT:
        return 1, preview + f"\n\n**The note is {len(note)} characters; Google Play allows {PLAY_LIMIT} for the whole release.**"
    return 0, preview


def main(argv):
    if argv[:1] == ["check"]:
        status, preview = check(os.environ)
        print(preview)
        summary = os.environ.get("GITHUB_STEP_SUMMARY")
        if summary:
            with open(summary, "a", encoding="utf-8") as out:
                out.write(preview + "\n")
        if status:
            print("::error::This PR's Google Play note is unusable; see the job summary.")
        return status

    if len(argv) == 2 and argv[0] == "collect":
        repo, token = os.environ["GITHUB_REPOSITORY"], os.environ["GITHUB_TOKEN"]
        text, report, warnings = collect(argv[1], lambda number: fetch_pr(repo, number, token),
                                         lambda sha: fetch_commit_prs(repo, sha, token))
        print("\n".join(report), file=sys.stderr)
        for warning in warnings:
            print(f"::warning::{warning}", file=sys.stderr)
        if len(text) > PLAY_LIMIT:
            print(
                f"::error::Combined release notes are {len(text)} characters; Google Play allows "
                f"{PLAY_LIMIT}. Shorten the titles or `## Release note` sections of the PRs above.",
                file=sys.stderr,
            )
            return 1
        print(text)
        return 0

    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
