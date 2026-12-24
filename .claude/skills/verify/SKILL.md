---
name: verify
description: Check a change to the My Time app end to end before committing it. Runs the build and the Robolectric tests, draws the screens the change touches and has you look at them by day, by night, small and with large text, and lists what only a phone can show. Use after any change to the app, the timecalc library, the Gradle build or the release scripts, and whenever asked whether a change works.
---

# Verify a change to My Time

There is no emulator in CI, in the dev container or in a cloud session. Robolectric
stands in for the phone, and with native graphics it draws the screens as a phone does.
So a change to a screen can be **looked at** here. Do that. Green tests say that nothing
known broke, not that the screen looks right.

## 1. Run the checks

While you work, only the tests of what you touched:

```
./gradlew :mytime:testDebugUnitTest --tests '*ThemeTest'
```

Before you commit, what CI's `build` job runs on the code:

```
./gradlew build -x assembleRelease
python3 -m unittest discover -s scripts -p 'test_*.py'     # only if scripts/ changed
./scripts/check-version-info.sh                            # only if versioning changed
```

- **"429 Too Many Requests" from Maven Central** is the network, not your change. Wait a
  minute and run it again; what was fetched is cached.
- **A test that fails once and then passes is a bug**, in the test or in the app. Run the
  whole class, then the whole module, to find what it depends on. Do not skip it, and do
  not call it flaky and move on.
- **`generate…OssLicenses` failed**: stop and ask. See `CLAUDE.md`.
- No Android SDK, or no way to download one: say so, and let the PR's `build` check run it.
  Never report a step you could not run as passed.

## 2. Look at the screen

For any change to what is drawn, write a **throwaway** test that saves pictures, open every
one of them, and delete the test before you commit. Start from the setup in `ThemeTest`:
`@GraphicsMode(GraphicsMode.Mode.NATIVE)`, the `Screen` rule and a few saved check-ins. In
Kotlin, `captureToImage().asAndroidBitmap()` gives the bitmap (`Node.pixels()` in
`testing/Screen.kt` does it), and `Bitmap.compress` writes it as a PNG. Put the pictures
under `mytime/build/`, which Git ignores.

Draw at least these, by setting `RuntimeEnvironment.setQualifiers` and `setFontScale`:

| | Why |
|---|---|
| An ordinary phone, by day and by night | Each colour has a day and a night version |
| API 26 and API 36 | The library's colours, and the system's from the wallpaper |
| A small phone, and one on its side | What has no room is cut off |
| Text at 200% | The same, and the usual place it breaks |
| No check-ins, one, and a day with several | The empty list and the odd number are easy to forget |

Look for text that is cut off or runs into something, a colour that is only right by day,
and anything a finger could not hit.

## 3. Then, by what you changed

| Changed | Also do |
|---|---|
| Saving, deleting or counting check-ins | Try midnight, and the nights the clocks change (`TimeZoneRule` sets the zone) |
| Export or import | Take a file through export, import and export again: the two files are the same |
| A tap, a dialog or a message | Try a double tap, a rotation while it is open, and leaving the app and coming back |
| Anything a user does | Check it with TalkBack's actions (`forTalkBack()`, `actions()`) and with a keyboard (`press()`) |
| Dependencies, R8 or resources | `./gradlew :mytime:bundleRelease` with a throwaway key, as `android-build.yml` does. The shrinker first runs there |

For a bug, write the test first and see it fail for the right reason. For a guard you are
relying on, take it out, see a test fail, and put it back.

## 4. Report

In the PR's **Testing** section: what you ran, which pictures you looked at and what you saw,
and a short **Needs a device** list of what this cannot show, such as the real keyboard,
TalkBack's speech, wallpaper colours or a launcher's icon shape. If users will notice the
change, `CLAUDE.md` says how to label it.
