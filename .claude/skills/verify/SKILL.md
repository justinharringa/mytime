---
name: verify
description: Check a change to the My Time app before committing it. Runs the tests, draws the screens the change touches and has you look at them by day, by night, small and with large text, and lists what only a phone can show. Use after any change to the app, the timecalc library or the Gradle build, and whenever asked whether a change works. Not for a change to docs or comments only.
---

# Verify a change to My Time

There is no emulator in CI, in the dev container or in a cloud session. Robolectric
stands in for the phone, and with native graphics it draws the screens much as a phone does.
So a change to a screen can be **looked at** here. Do that. Green tests say that nothing
known broke, not that the screen looks right.

**Only docs, comments or `.claude/` changed?** Skip this, and say so.

**Releasing is the owner's.** Checking a release script never means running one for real:
`scripts/version.sh` without `--dry-run` pushes a tag that starts a release, and no test covers
it. The Play scripts have tests: `python3 -m unittest discover -s scripts -p 'test_*.py'`.

## 1. Run the tests of what you touched

```
./gradlew :mytime:testDebugUnitTest --tests '*ThemeTest'
./gradlew :libraries:timecalc:test
```

- **"429 Too Many Requests" from Maven Central** is the network, not your change. Wait a
  minute and run it again; what was fetched is cached.
- **A test that fails once and then passes is a bug**, in the test or in the app. Find what it
  depends on. Do not skip it, and do not call it flaky and move on. To run a test again that
  has passed, add `--rerun` after the task, or Gradle answers from its cache and runs nothing.
- **`generate…OssLicenses` failed**, and not because of a download: stop and ask. See
  `CLAUDE.md`.
- No Android SDK, or no way to download one: say so, and let the PR's `build` check run it.
  Never report a step you could not run as passed.

## 2. Look at the screen

For any change to what is drawn, write a **throwaway** test that saves pictures with
`Screen.savePictures`, and open every one of them. Put it in
`mytime/src/test/java/com/harringa/mytime/`, so that it can use `PickerScreens`:

```java
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 36})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ThrowawayTest {
    @Rule public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();
    @Rule public final Screen screen = new Screen();

    @Test
    public void pictures() {
        CheckInContentProvider provider = CheckInContentProvider.getInstance(ApplicationProvider.getApplicationContext());
        CheckIns.save(provider, LocalDateTime.of(2026, 1, 5, 9, 0));
        for (String size : List.of(PickerScreens.PHONE, PickerScreens.PHONE_BY_NIGHT, PickerScreens.LOW)) {
            for (float text : new float[] {1f, 2f}) {
                RuntimeEnvironment.setQualifiers(size);   // both before the launch, in this order
                RuntimeEnvironment.setFontScale(text);
                try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                    Waits.waitUntil("the list", () -> screen.rowCount() == 1);
                    // here, whatever brings up what you changed
                    screen.savePictures(size + "-" + text + "-api" + Build.VERSION.SDK_INT);
                }
            }
        }
    }
}
```

```
rm -rf mytime/build/pictures
./gradlew :mytime:testDebugUnitTest --rerun --tests '*ThrowawayTest'
```

`--rerun` matters: without it Gradle can answer from its cache, and you look at old pictures.
They are in `mytime/build/pictures/`, one for each open window: the screen is `-1`, a dialog or
a menu over it `-2`. `SavedPicturesTest` is a working example.

Draw at least these:

| | Why |
|---|---|
| By day and by night | Each colour has a day and a night version |
| API 26 and API 36; for a dialog, 28 and 36 | The library's colours, and the system's from the wallpaper. The test library cannot look at a dialog before 28 |
| A small phone, and one on its side | What has no room is cut off |
| Text at 200% | The same, and the usual place it breaks |
| No check-ins, one, and a day with several | The empty list and the odd number are easy to forget |

Look for text that is cut off or runs into something, a colour that is only right by day,
and anything a finger could not hit. `Node` can answer some of it for you: `isCutOff()`,
`isPartlyHidden()`, `lines()`, `touchBounds()`. The pictures have no status bar, navigation bar
or keyboard. `SystemInsets.give` lays a screen out as if they were there.

## 3. Then, by what you changed

| Changed | Also do |
|---|---|
| Saving, deleting or counting check-ins | Try midnight and the nights the clocks change: `TimeZoneRule` has `moveToWhereItIs`, `letPassOnTheClock` and `moveToWhereTheClocksChange` |
| Export or import | Export, import into an **empty** database in the same time zone, and export again: the same file. Into the database it came from proves nothing, because an import only adds. `CheckInTransferTest` has the pattern |
| A tap, a dialog or a message | Try a double tap, a rotation while it is open, and leaving the app and coming back |
| Anything a user does | Check it with TalkBack's actions (`forTalkBack()`, `actions()`, `accessibilityClick()`) and with a keyboard (`isUsedWithAKeyboard()` before the launch, then `press()`) |
| Dependencies, R8 or resources | The release bundle, below. The shrinker first runs there |

For a bug, write the test first and see it fail for the right reason. For a guard you are
relying on, take it out, see a test fail, and put it back.

The release bundle, with a key that is thrown away:

```
dir=$(mktemp -d)
keytool -genkeypair -keystore "$dir/throwaway.jks" -storetype PKCS12 -alias ci -keyalg RSA \
  -keysize 2048 -validity 1 -dname "CN=throwaway" -storepass throwaway -keypass throwaway
UPLOAD_KEYSTORE="$dir/throwaway.jks" UPLOAD_KEY_ALIAS=ci UPLOAD_KEY_PASSWORD=throwaway \
  ./gradlew :mytime:bundleRelease
rm -r "$dir"
```

Give all three variables. Without the first, Gradle looks for a real upload key.

## 4. Before you push

Delete the throwaway test, and see that `git status` shows only what you meant to change. Then,
once, not for every commit:

```
./gradlew build -x assembleRelease
./scripts/check-version-info.sh        # only if versioning changed
```

It takes several minutes, so run it in the background or with a long timeout. It is the main part
of CI's `build` job, not all of it: CI also builds the release bundle, and fails on a JDK warning
there.

## 5. Report

In the PR's **Testing** section: what you ran, which pictures you looked at and what you saw,
and a short **Needs a device** list of what this cannot show, such as the real keyboard,
TalkBack's speech, wallpaper colours or a launcher's icon shape. If users will notice the
change, `CLAUDE.md` says how to label it.
