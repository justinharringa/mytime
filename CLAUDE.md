# mytime — notes for agents

An Android app (Kotlin and Jetpack Compose, with unit tests in Java; Gradle modules `:mytime` and `:libraries:timecalc`).
README.md covers the build; VERSIONING.md covers version numbers.

## Labels decide the Google Play release notes

When a `v*` tag is pushed, `release.yml` builds the Play "What's new" text from
the PRs merged since the previous tag (`scripts/play-release-notes.py`) and
uploads it, **unedited**, with the bundle. For each PR you open:

- **Users will notice it** (a new feature, a visible fix): add the
  **`enhancement`** or **`bug`** label. Its title becomes one `•` bullet, so
  word the title for a person using the app. If it already reads like a code
  description ("Treat only a check-in in the same minute as a duplicate"),
  keep it and put the user wording in the body's `## Release note` section
  instead ("Check-ins one minute apart are no longer skipped as duplicates").
  That section replaces the title in the notes.
- **Users won't notice it** (build, CI, tests, docs, refactors, dependency
  bumps, this file): **no label, no section**. That is most PRs here, and the
  right answer: all of them together become one light-hearted
  "behind-the-scenes" bullet, picked from `MAINTENANCE` in the script.
- `bug` is for bugs a user can hit. A CI, build or release-notes fix gets no
  label.
- No PR numbers, class names, SDK levels or jargon in a note. Play shows plain
  text, so no Markdown either; a trailing period is dropped. All notes of a
  release share Play's 500-character limit.
- If the change's behaviour moves after you open the PR, update the label,
  title or section to match. They are read at tag time, so they can still be
  fixed after merge, until the tag is pushed.

The `release-note` check's job summary shows how the PR will appear. It only
fails when the note is empty or too long, so a green check does not mean the
label is right. Renovate PRs (`renovate/*`) are always behind-the-scenes.

## Help and README say what the app does now

A PR that changes what a user sees or can do also changes the Help screen
(`help…` in `strings.xml`) and README where they describe it. Read them for each
such change: `HelpActivityTest` notices a button that was renamed, not a feature
that Help leaves out or has wrong. Help is for a person using the app and stays
at about one screen, so rather change a sentence than add one, and leave out what
the screen itself makes clear.

## The open-source licence list is generated

The About screen's library list comes from Gradle's runtime classpath at build
time (`mytime/oss-licenses.gradle`; README, "Open-source licences"). Do not
keep a list by hand. If `generate…OssLicenses` fails, a library declares a
licence the app has no text for, ships a NOTICE file, or bundles a jar: that is
a decision about what the app may ship, so say so and ask before adding the
licence. Never map an unknown licence URL to a text that is already there, skip
the NOTICE check, or add to `BUNDLED`, to make the build pass. `BUNDLED` holds
the one such decision the owner has made: FlatBuffers inside androidx.emoji2.

## Releasing is the owner's

Never push a tag or dispatch `release.yml`, and never approve a deployment to
the `play` environment. A tag push builds the signed bundle; the `play` job then
waits for the owner's approval before uploading it to the Play production track
**as a draft**, and the owner sends it for review in the Play Console.
