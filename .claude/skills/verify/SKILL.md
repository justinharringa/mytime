---
name: verify
description: Check a change to the My Time app before committing it. Runs the tests, draws the screens the change touches and has you look at them by day, by night, small, left-handed and with large text, and lists what only a phone can show. Use after any change to the app, the timecalc library or the Gradle build, and whenever asked whether a change works. Not for a change to docs or comments only.
---

# Verify a change to My Time

There is no emulator here, but Robolectric draws the screens much as a phone does. So **look at**
a change to a screen: green tests say that nothing known broke, not that it looks right.

**Releasing is the owner's.** Checking a release script never means running one for real:
`scripts/version.sh` without `--dry-run` pushes a tag that starts a release, and no test covers
it. The Play scripts have tests: `python3 -m unittest discover -s scripts -p 'test_*.py'`.

## 1. Run the tests of what you touched

```
./gradlew :mytime:testDebugUnitTest --tests '*ThemeTest'
./gradlew :libraries:timecalc:test
```

- For a change to what is drawn: `*ThemeTest`, which has the checks that text fits, by language
  and text size, and every class that opens the screen or dialog you touched.
- **"429 Too Many Requests" from Maven Central** is the network, not your change. Wait a
  minute and run it again; what was fetched is cached.
- **A test that fails once and then passes is a bug**, in the test or in the app. Find what it
  depends on. Do not skip it, and do not call it flaky and move on. To run a test again that
  has passed, add `--rerun` after the task, or Gradle answers from its cache and runs nothing.
  `--tests '*SomeTest.someMethod'` runs only the newest of its Android versions: name the class.
- **`generate…OssLicenses` failed**, and not because of a download: stop and ask. See
  `CLAUDE.md`.
- No Android SDK: look for one (`ls -d /opt/android-sdk ~/Android/Sdk`) and set `ANDROID_HOME`.
  No way to get one: say so, and let the PR's `build` check run it.
  Never report a step you could not run as passed.

## 2. Look at the screen

For any change to what is drawn, write a **throwaway** test that saves pictures with
`Screen.savePictures`, in `mytime/src/test/java/com/harringa/mytime/`. This one draws the main
screen before and after a check-in. The package and most imports are those of
`SavedPicturesTest`, and `MyTimeMainActivityUndoTest` has how to bring up every state of the bar:

```java
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ThrowawayTest {
    @Rule public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();
    @Rule public final Screen screen = new Screen();
    @Rule public final TimeZoneRule clock = new TimeZoneRule("UTC");

    @Test
    public void pictures() {
        clock.moveToWhereItIs(LocalTime.of(18, 0));   // before anything is saved: see step 3
        Context context = ApplicationProvider.getApplicationContext();
        CheckInContentProvider provider = CheckInContentProvider.getInstance(context);
        CheckIns.save(provider, LocalDate.now().minusDays(1).atTime(9, 0));
        CheckIns.save(provider, LocalDate.now().atTime(8, 30));
        for (String size : List.of(PickerScreens.PHONE, PickerScreens.SMALL, PickerScreens.LOW)) {
            for (float text : new float[] {1f, 2f}) {
                for (boolean leftHanded : new boolean[] {false, true}) {
                    RuntimeEnvironment.setQualifiers(size);   // both before the launch, in this order
                    RuntimeEnvironment.setFontScale(text);
                    new Preferences(context).setLeftHanded(leftHanded);
                    String name = size + "-" + text + (leftHanded ? "-left" : "-right");
                    try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
                        Waits.waitUntil("the list", () -> screen.rowCount() > 0);
                        // here, whatever brings up what you changed
                        screen.savePictures(name);
                        screen.checkInButton().click();
                        Waits.waitUntil("Undo", () -> screen.saidOfTheCheckIn() != null);
                        screen.savePictures(name + "-saved");
                        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));   // or it is a double tap
                        screen.button("Undo").click();
                        Waits.waitUntil("the undo", () -> screen.saidOfTheCheckIn() == null);
                    }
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

They are in `mytime/build/pictures/`, one for each open window: the screen is `-1`, a dialog or
a menu over it `-2`, on black. `openTimePicker(screen)`, `openDatePicker(screen)` and `screen.openMenu()`
open those; Totals, Settings, Help and About are activities to launch themselves.

**Open every picture**, so draw no more than you will look at. Take each of these once, not every
combination:

| | Why |
|---|---|
| Each size, at 100% and 200% text | What has no room is cut off. 200% on `SMALL` is where it breaks first |
| Left-handed | It mirrors the bar with the buttons, and nothing else shows a mistake in that |
| Each state: no check-ins, checked in, just saved with Undo, a warning for the time that is set, "Check in instead" and "Check out instead" after midnight, a day with several | They share one place, and on `LOW` one can push out another |
| By night (`PHONE_BY_NIGHT`) | Each colour has a day and a night version |
| API 26, and 28 for a dialog, which the test library cannot look at before that | The library's colours, not the system's from the wallpaper |

Is it new, or was it so before? Draw the same in a `git worktree` of `origin/main` and compare.

Look for text that is cut off or **lies over something else**, a colour that is only right by day,
and anything a finger could not hit. `Node` can answer some of it: `isCutOff()`,
`isPartlyHidden()`, `lines()`, `touchBounds()`; the first two also say yes to what has only
scrolled out of view. None of these sees one part over another: compare
`bounds()`. The pictures have no status bar, navigation bar or keyboard; `SystemInsets.give`
lays a screen out as if they were there.

**Delete the throwaway test as soon as you have looked**, before any commit. What it found, a real
test should find from now on.

## 3. Then, by what you changed

| Changed | Also do |
|---|---|
| The database's tables | Every user has one already, and each test starts with a new one. Make a `myTime.db` as the released version does (its `CREATE TABLE`, its version, some rows) and open it with the new code: every check-in is there, and one more can be saved |
| Saving, deleting or counting check-ins | Try midnight and the nights the clocks change, with `TimeZoneRule`. It moves the clock by moving the **time zone, so what is already saved moves too**: set the clock first and save then. To let time pass later, do as `setTheClockForward` in `MyTimeMainActivityUndoTest`: by 6 hours at most, or it fails at some times of the day, and not after `moveToWhereTheClocksChange`. For more, start at the later time and save the check-in in the past |
| The same | Make it fail and make it slow, with `Databases`: the user is told. What the code does not expect has to crash, not vanish in an `async` that nobody awaits |
| Export or import | Export, import into an **empty** database, and export again, in the same time zone and in another: the same check-ins. Into the database it came from proves nothing, because an import only adds. A file from the released version still imports. `CheckInTransferTest` has the patterns |
| A tap, a dialog or a message | Try a double tap, and leaving the app and coming back. Turn the phone with something half typed: `setQualifiers` to the other shape, **then** `recreate()`, or the layout stays the same and hides what is lost |
| Anything a user does | With a keyboard (`isUsedWithAKeyboard()` before the launch, then `press()`): a second Enter does not do what the button has come to mean, and when a button goes away, something else `hasFocus()`. With TalkBack (`forTalkBack()`, `actions()`, `accessibilityClick()`): what changes elsewhere on the screen is a live region while it is news |
| What a user sees or can do | Read Help and README: is what they say of it still right, and is it there at all? `CLAUDE.md` has the rule |
| Dependencies, R8 or resources | The release bundle, below. The shrinker first runs there |

For a bug, write the test first and see it fail for the right reason. For a guard you are
relying on, take it out, see a test fail, and put it back.

The release bundle, with a key that is thrown away. Give all three variables: without the first,
Gradle looks for a real upload key.

```
dir=$(mktemp -d) &&
keytool -genkeypair -keystore "$dir/throwaway.jks" -storetype PKCS12 -alias ci -keyalg RSA \
  -keysize 2048 -validity 1 -dname "CN=throwaway" -storepass throwaway -keypass throwaway &&
UPLOAD_KEYSTORE="$dir/throwaway.jks" UPLOAD_KEY_ALIAS=ci UPLOAD_KEY_PASSWORD=throwaway \
  ./gradlew :mytime:bundleRelease
```

## 4. Before you push

`git status` and `git diff --stat origin/main...` show only what you meant to change. Then, once,
not for every commit:

```
./gradlew build -x assembleRelease
```

It takes several minutes: run it in the background, and change nothing until it is done. CI builds
the release bundle as well.

## 5. Report

In the PR's **Testing** section: what you ran, which pictures you looked at and what you saw,
and a short **Needs a device** list of what this cannot show, such as the real keyboard, how
TalkBack sounds, wallpaper colours or a launcher's icon shape.
