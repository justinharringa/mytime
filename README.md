# MyTime Android App

A simple Android time tracking application built with Kotlin.

## Features

- Check in with one tap, and out with the next. The button says which it is, and the time that it saves. Or pick another time first: a minute more or less with each tap, or any time and any day. See [The time of a check-in](#the-time-of-a-check-in)
- **A widget** for the home screen, with one button to check in and out, and the time worked so far. See [The widget](#the-widget)
- **Undo** the check-in that you have just made, until you make another. See [Undo](#undo)
- List view of the days, newest first: **Today**, Mon, Jan 5 and, for one more than half a year ago, Jan 5, 2025, in the phone's language. Each check-in is shown with the one that it pairs up with (8:58 AM – 12:04 PM), on the phone's 12 or 24 hours
- **Past midnight**, a shift goes on, and counts as a whole for the day it began on. See [A shift through midnight](#a-shift-through-midnight)
- **When you travel**, each time stays what the clock showed where you were, the days of another time zone have its name above them, and a check-out after a flight counts for the day you checked in. See [The time zone of a check-in](#the-time-zone-of-a-check-in)
- A day's total in green with a check mark once it reaches your daily target, and in red if the day has ended below it. The target is 8 hours, or what you set in **Settings** (in the menu), to the minute
- **Separate lists** for work, guitar and so on, each with its own days, totals and daily target, or none. **New list** in the menu makes the second; who has one sees nothing else of it. See [Separate lists](#separate-lists)
- **Totals** by week, month and year, each with the average of its days. This week's is in the top bar, and opens the others. See [Totals](#totals)
- **A reminder before the target**, a notification while you are checked in. Off until you switch it on. See [The reminder before the target](#the-reminder-before-the-target)
- **Left-handed**, in Settings, puts the minute buttons, Save and Undo closer to the left thumb
- Material 3 design, light or dark with the system setting, in the wallpaper's colours on Android 12+. See [Theme and colours](#theme-and-colours)
- **Change a day**: tap it in the list to see its times, and change, delete or add one, or add a break. One **Save** writes all of it, and **Undo** takes all of it back. See [Changing a day](#changing-a-day)
- Export and import (in the menu): every check-in to a CSV file you choose, and back. See [Export and import](#export-and-import)
- Help screen (in the menu): what the app can do, in about one screen. Before the first check-in, the main screen says how to begin
- About screen (in the menu): version, licence, a link to this repository, and the open-source licences of the libraries in the app
- Runs on Android 8.0+ (API 26)

## Separate lists

Everybody starts with one list, and it has no name. **New list** in the menu makes another, and asks for a name for both of them ("Work" is filled in for the one you have). From then on, the lists have tabs under the top bar, and the big button says which one it saves to: **Check In**, "Guitar · Today, 5:22 PM".

- **A check-in only counts for its own list.** Whether the big button is in or out, the days, the totals, the week in the top bar, Undo and the rule of one check-in in a minute all go by that list alone. So you can be checked in to more than one at once. The tab of each that you are checked in to has a clock.
- **When the tabs do not fit**, they scroll, and the button **All** at the end opens a menu of all lists, which also says since when you are checked in to each. It has a clock while you are checked in to one whose tab is out of sight. There can be 50 lists. On a low screen, as in half of a split one or on a phone on its side, the tabs are in the top bar in place of the week's total, which is in **Totals**.
- **A daily target of its own, or none.** A new list has none until you give it one: no total of it is red or green. The first list keeps the target that it had.
- **Edit list** in the menu, there with the second list, changes the name, the target and the reminder of the list that is open, or deletes it. Before it deletes a list, it says how many check-ins go with it. There is no Undo for that. When only one list is left, the tabs, its name and **Edit list** are gone again, and its target and reminder are in **Settings**.
- The app opens with the list that was open last. A time that you have picked goes back to **Now** when you change to another list.

## The time of a check-in

Under the list is a line that says how things are ("Checked in since 12:41 PM"), five buttons that change the time, and the big button that saves it. The big button says what it will save: **Check In** or **Check Out**, and the day and the time. Whether it is in or out follows from the day's other check-ins, which take turns.

- **Now** is what is picked when you open the app or come back to it. It follows the clock.
- **−1 min** and **+1 min** move the time by a minute with each tap, from now or from the time that is set.
- **Time** opens a time picker: a dial, or two fields to type in where you would rather or the screen has no room for the dial. The day starts as the one that puts the time nearest to now: today or yesterday, so 23:30 picked at 00:10 is yesterday's. Just before midnight, a time that comes within the hour is tomorrow's. If midnight passes while the time picker is open, a time that is further ahead than an hour is of the day that has ended. With the app open past midnight, a time that was picked stays on its day.
- **Day** opens a date picker: a calendar, or a field to type the date in. It goes from the year 2000 to tomorrow. A time that you have set goes to the day you pick. If you have not set one, the time picker opens next: nobody means the time that it happens to be now for another day. **Cancel** there leaves everything as it was. A day that you have picked stays when you correct the time, until a check-in is saved with it.

With another time than now, the line says what the day would come to ("Not saved yet. Today would be 7h 46m."). A time that is put before others swaps those: each that was in is out, and the other way round. The line then warns, with a sign, where that would check you out or in again ("You would be checked out at 9:00 AM. Today: 0h 30m."), or a day would lose time, be missing a time or come to more than 24 hours. It has the total that the day has now as well where that is more.

After a check-in, it is **Now** again: the next one is most likely for that. Two check-ins cannot be saved in the same minute, so the button says **Saved** and from when the next one can be: a minute later, or two after **+1 min**. **−1 min** and **Now** are off until then.

On a narrow screen or with large text, the five buttons take two rows. On a phone on its side, they are beside the big button where that fits. On a low screen with large text they are in one row that scrolls, and the line is only there when it has something new to say. In a strip of a split screen there may only be room for the big button.

When the clocks go back, they show an hour twice. A check-in is saved at the moment it is for, so the two are an hour apart and a day's total is the time that passed. A time that you set in that hour is the one of the two that is nearest to now. The sheet of a day says which of the two each is: 01:30 EDT or 01:30 EST.

What you pick stays for as long as you stay in the app, also through a rotation, and a visit to Totals, Settings, Help, About or a file picker.

## The widget

Touch and hold an empty spot on the home screen, tap **Widgets**, and drag the one of My Time to where you want it. It has the total of the day, which goes up by the minute while you are checked in, a line that says how things are, and one button. A tap on that checks you in or out for the minute it is. A tap anywhere else on the widget opens the app. Made small, it is the button alone.

- **The button never does something else than it says.** What a tap does is decided from the saved check-ins at that moment. If the widget was behind, because Android was late to let the app redraw it, the tap saves nothing, and the widget shows how things are.
- **A touch by accident**: **Undo** takes the button's place for about a minute, or up to two if Android is late to take it away. It deletes that one check-in and no other, and is gone as soon as another one in the list is saved, changed or deleted. In the first second after the button has changed, it does not take a tap, so a double tap saves one check-in and does not undo it.
- **What needs a decision is for the app.** If [the day before is still open](#a-shift-through-midnight) after 14 hours, or a time is saved for later today, the button is **Open My Time**. Within three hours after a check-out in the night, a check-in goes on with the shift of the day before, as in the app. The widget then has the total and the date of that day.
- **With [separate lists](#separate-lists)**, each widget is for one of them, and has its name. Android asks which as you put it there. To change it later, touch and hold the widget (Android 12 and later), or put another one there. If its list is deleted, it says so, and its button is **Pick a list**. It never goes to another one by itself.
- **With large text**, it shows less rather than cut something off, and the text only gets smaller than you have set where that is not enough. What is left out is still read by TalkBack, other than the total while you are checked in, as that goes on.
- **No permission is asked for it, and the battery hardly notices.** The total is a clock of Android's that runs by itself. The app redraws the widget after each change, and at the few times in a day when something else is to be on it, without waking the phone for that. With Android's Battery Saver on, that can be up to an hour late. Without a widget, there is none of this.

## A shift through midnight

A shift that ends after midnight belongs to the day it began on, with all of its times and one total: 10 PM to 6 AM on Monday night is 8h 00m on Monday. The app decides which day a check-in counts for once, when it is saved, and saves that with it. It goes by the time on the big button, not by when you tap.

- **Still checked in?** After midnight, the shift of the day before goes on if its last time is a check-in, and it comes to no more than 14 hours up to the time on the button. The line says "Checked in since 10:00 PM yesterday", and the big button **Check Out**. If that is wrong, because you forgot to check out and are starting a new day, tap **Check in instead** beside the line.
- **After those 14 hours**, the line says "Open since 1:00 PM yesterday", and the big button is a **Check In** for today. If you have worked for that long, tap **Check out instead**. It is there until you check in, or 24 hours after that check-in.
- **A break in the night**: a check-in no more than 3 hours after a check-out of that shift goes on with it, on the day the shift began. The line says so ("Checked out at 2:00 AM. A check-in now counts for Mon, Jan 5."), or the big button while the line has **Undo** or little room ("2:20 AM, for Mon, Jan 5"). After a longer one, a new day begins.
- **When the clocks change**, 10 PM to 6 AM is 7 hours in the one night and 9 in the other, as that is the time that passed.
- **Days from before**: in 1.6 and older, each day was added up by itself, and **Still checked in** saved a time on either side of midnight. Those days keep the totals that they had.

After a flight, the app goes by the last check-in alone, and **Check in instead** is there as well: see [The time zone of a check-in](#the-time-zone-of-a-check-in).

## Changing a day

Tap a day in the list, and a sheet opens with its total and a row for each of its times, marked **In** or **Out**.

- **Tap a time** to set another one, for the same day.
- **The bin** beside a time deletes it.
- **Add a time** is for one that you forgot. A day before today with a check-in that has no pair says **Missing a time**, with a plus sign, unless you are still checked in on it, [past midnight](#a-shift-through-midnight) or [after a flight](#the-time-zone-of-a-check-in): this is where to add it.
- **Add a break** asks when it starts and when it ends, and adds both times or neither. You have to have been checked in from the one to the other, or the sheet says why there is no break.

In the sheet of a day with [a shift through midnight](#a-shift-through-midnight), a time on the next date has that beside it: on Monday's, **6:00 AM** is of Tue, Jan 6. A time that you set goes on the date that makes the most sense: with a check-in at 10 PM, 6 AM is the next morning. Where it could be either, as with 8 AM for a day that only has a 5 PM, it goes to the date where the shift is the shorter one, and that date is a button that puts it on the other.

Nothing is saved at that point. The rows show what is new, what a time was before and what is to be deleted, each with a button that takes that one change back. In and Out follow from the order of the times, so they change with it. The line under the rows says what the day would come to, in the same words and with the same warnings as [on the main screen](#the-time-of-a-check-in). **Save** then writes all the changes at once. If it cannot, it writes none of them, and the sheet still has them. The same goes if the times have changed since the sheet showed them, with an import for instance: it then shows the day as it is now, with your changes, to look at again.

- **Undo** takes back all that one **Save** wrote. It is there, in the sheet and above the buttons of the main screen, until you save a check-in or another change, or leave the app. On the main screen, not while you have another time picked: **Now** brings it back.
- **Cancel** closes the sheet without the changes. So do Back, a swipe down and a tap beside the sheet, but those ask first if there is something to lose. The handle at the top is a button that does the same, for anyone who cannot swipe.
- The changes stay through a rotation, and when you leave the app to look something up.
- A time cannot go where the day has one in the same minute. Two check-ins can be saved at the very same time (an old version of the app allowed it): the day then has a row for each, and deleting one leaves the other.
- A time stays with its day. To move one to another day, delete it, and add it there. For a day that is not in the list, tap **Day** on the main screen, pick it, and set the time.
- With TalkBack, each time and the button beside it are read as "Out, 5:15 PM, was 5:45 PM" and "Change back to 5:45 PM". With a keyboard or a D-pad, go to the day with the arrow keys and press **Enter**. In the sheet, Tab and the arrow keys go from button to button.

## Totals

The top bar of the main screen has the total of this week. A tap on it, or **Totals** in the menu, opens those of every **Week**, **Month** and **Year** that has a check-in, newest first. Where there is no room for the name of the app beside it, as with large text on a phone, the total is there by itself.

- A total is what its days come to in the list, added up, so the same rules hold for it: a shift through midnight or a flight counts for the day that it began on, and for the week, the month and the year of that day, and the night the clocks change for the time that passed. Today counts up to now.
- A day that is **missing a time** has no total and is left out. The total says how many there are, and the one in the top bar has a warning sign then.
- The average is of the days that have a total and are over. Today is not in it, or it would be low every morning, and days off are not either. There is none per week in a month: a month ends in the middle of a week.
- A week begins as the phone's region has it: on Sunday in the US, on Monday in most of Europe, or on the day that is picked in Android's own settings (from Android 14).

There is no target for a week or a month. With [separate lists](#separate-lists), the totals are those of the list that is open, and the title says which that is.

## The reminder before the target

**Reminder before the target**, under the daily target in Settings, shows a notification while you are checked in, 15 minutes before the day's total gets to the target, or as long before as you set: "You reach 8 hours at 5:12 PM". A tap on it opens the app. With [separate lists](#separate-lists), each one with a target has its own switch and time, in **Edit list** and **New list**, and the notification says which list it is for.

- **It says when, not how long until then.** So it is right for as long as it is there. Add a break, or change the target, and it changes without a sound. When the target is reached, it says so ("You reached 8 hours at 5:12 PM"), also without a sound.
- **It is never there while you are checked out.** It goes when you check out, and once the app has you as checked out after [a shift through midnight](#a-shift-through-midnight).
- **Once a day** for each list. None comes if you check in with less time to go than you have set, or if a change that you make puts its time in the past: you are looking at the total then.
- **It can come some minutes late**, up to about 13 by the source of Android itself. It can be more, up to an hour, where Android lets the app run less: with the battery saver on, if you rarely use the app, or on a phone whose maker stops apps in the background. It never comes early. An alarm to the minute takes a permission that is meant for alarm clocks. If the phone was off at the time, it comes when it is on again, if you are still checked in.
- **Permissions.** These two are the only ones that the app has. Android 13 and later ask you whether the app may show notifications (`POST_NOTIFICATIONS`) as you switch the reminder on, and not before. If you say no, the switch stays off, and a line under it leads to Android's settings. If you take the permission back later, none comes, and that line is there as well. Once you allow them again, open the app for the next one to come. Nobody is asked for the other (`RECEIVE_BOOT_COMPLETED`): it is for the reminder to come after a restart as well, and for [the widget](#the-widget) to be right then. Sound and vibration are in Android's settings, as for every app.
- **While it is off**, for all lists, the app has no alarm for it and no kind of notification, and Android does not start it after a restart, unless there is [a widget](#the-widget). Nothing leaves the phone, on or off.

## Undo

After a check-in, the line above the buttons says what was saved ("Checked out at 5:22 PM"), with **Undo** beside it. That deletes the check-in that was just made, and no other. It brings back the day and the time that the check-in was for, to be corrected, so the big button saves it again (or **Check in instead** and **Check out instead**, if it was one of those). It is there until you save another check-in or a change to a day, or leave the app, and not while you have another time picked, where **Now** brings it back, or another list open. After that, delete the check-in [in the sheet of its day](#changing-a-day), which has an Undo of its own.

## Export and import

**Export check-ins** in the menu writes every check-in to a file, in a place and under a name you choose in Android's file picker (it suggests `mytime-2026-01-05.csv`, with the day's date). **Import check-ins** reads such a file back. Both go through the Storage Access Framework, so the app asks for no storage permission and only ever sees the one file you pick.

The file is UTF-8 text: a first line that names the format and its version, then one check-in per line, oldest first (with separate lists, one list after another), then a last line with the number of check-ins. Each line has four values, with commas between them, so a spreadsheet that goes by commas opens the file as four columns.

```
mytime-check-ins-v2,zone,day,list
2026-01-05T09:00-05:00,America/New_York,,
2026-01-05T17:30-05:00,America/New_York,,
mytime-check-ins-end-2,,,
```

- First is the time, as an ISO-8601 date-time: the local time where the check-in was made, followed by the offset from UTC that time had there. Together they are one moment. So a file imported on a phone in another time zone, or after the clocks changed, gives the same check-ins, and the two 01:30s of the night the clocks go back stay two. A check-in saved with seconds by an old version of the app keeps them (`2026-01-05T09:00:30-05:00`).
- A check-in without an offset (`2026-01-05T09:00`), as in a file written by hand, is read as a local time on the phone that imports it. An export never writes one. With a time zone beside it, it is a local time there.
- Second is the ID of the time zone that the check-in was made in. It is empty if that is not known, as for a check-in from before the app saved it (1.5 and older): the time is then the one where the export was made. A zone that the phone does not know is kept as it is. An import never makes up a zone from the offset, which several zones share, and does not add one to a check-in that is saved already.
- `day` is the day that the check-in counts for, as `2026-01-05`, on each one of [a shift through midnight](#a-shift-through-midnight). It is empty for most others: they count for their own date. A day more than three days from the time is not read, and neither is one that is written another way: Excel can make `1/5/2026` of it when it saves the file. Version 1.6 leaves it empty in its files, and answers a file that has something in it with "update the app".
- `list` is the name of [the list](#separate-lists) that the check-in is in, in double quotes if it has a comma or a double quote in it. With one list, it is empty. Version 1.6 answers a file that has something in it with "update the app". The empty values at the end of a line may be missing with their commas, as Excel leaves them out further down a file that it saves; but not on a line without a line end, which may have lost more.
- An import puts each check-in in the list of that name, in upper or lower case, and makes the list if there is none. One without a name goes to the list that is open, as does all of a file from an older version or from a phone with one list. If you only had one list, it needs a name with the second: it takes that of the first list in the file if it has no check-ins, as on a new phone, and otherwise keeps the one that it had when there were others, or is called "My list". The message afterwards names the lists, and which are new. Targets are not in the file, and neither is a list without check-ins. Excel can change a name when it saves the file ("May 2026" becomes "May-26"), and the name it makes is then another list. A name with letters that were lost, as when the file was saved in another encoding than UTF-8, is a wrong line where that can be told. For Excel to know the encoding, an export with a letter in a name that is not one of A to Z begins with a byte order mark.
- A file of version 1, which 1.5 and older write, has only the time on each line, and is imported as before. Those versions answer a file of version 2 with "update the app".
- The last line is how an import knows it has the whole file. A file without it, or with another number of check-ins than it says, was cut short on the way (an upload that stopped, a copy that ran out of space) and is not imported. An export ends every line it writes, so a file that stops in the middle of a line, with what is left of it the start of a check-in or of the last line as an export writes them, is reported as cut short, not as a wrong line.
- An import only adds. It never changes or removes a check-in. It skips a check-in in a minute that already has a saved one in its list (the same rule as for the big button), so importing a file twice adds nothing. A check-in that was deleted in the app after the export is not saved any more, so the file brings it back, unless its minute has another check-in by then: export again after deleting, if the file is to stay a true copy. The message afterwards says how many were added and how many were skipped because they were saved already, or that nothing was added when all of them were.
- The lines of one file are not held against each other. Before the app had that rule, a second tap in the same minute was saved too, and a database from then has such pairs: they come back as they were. A file that has a line twice therefore gets it imported twice.
- The whole file is checked before anything is saved. If any line is wrong, nothing is imported and the message names the line, or says where the file stops if it was cut short.
- Also read: a byte order mark, Windows, Unix or old Mac line endings, blank lines (and those with commas only, below the first line of version 2), spaces around a value, a value in double quotes, and seconds that are zero. Not read: anything else on a line, such as another column or a date written another way; and anything after the last line, such as a second export.
- An export reads its file back the way an import would, and only reports success if that gives every check-in it wrote. Otherwise it says the file is not one to rely on, and why. A cloud drive may still be uploading the file at that moment, or give back the older one it replaces; the message then says so. If the app is stopped before the user has seen how an export went, it says that the next time it opens.
- A file may hold up to 100,000 check-ins, and an import does not take the app past that many in all, so an export of what was imported is never too large to import. It may hold up to 5,000 for one day of a list, and an import does not leave a day with more than that either, counting what is saved for the day already: the list shows a day in one row, and its sheet has a row for each check-in, to be deleted one at a time.

The format is `CheckInCsv` in `mytime/src/main/kotlin/com/harringa/mytime/transfer/`. A change to what a line means, or another column, takes the next version number in the first line, which this version of the app answers with "update the app" rather than a guess.

## The time zone of a check-in

Each check-in is saved with the time zone that the phone is in (or was in that day, for a time you add to an earlier one: see below), and is shown on the clock of that zone from then on, wherever the phone is later. One from before the app saved the zone (1.5 and older) has none, and is shown on the phone's clock. So is one with a zone that the phone does not know, from an import.

Zones are only named where the list has a time that the phone's clock does not show. Who never travels sees none (but for the sheet of a day, in the hour that the clocks show twice), and neither does a phone in New York for a day in Toronto, as their clocks are the same.

- **Days in another zone** are under a heading with its name: **Pacific Time**, **Japan Time**. It stays at the top while the list is scrolled through them. The days of the phone's own zone get one only where they come below those of another.
- **A day in more than one zone**, as with a flight, has no heading and names them itself: 8:00 AM PT – 6:30 PM ET. So does today, once you have landed: 8:00 AM PT – now.
- The names are Android's, in the phone's language. They are the ones for all year (PT, and not PST or PDT). Most zones have no short one, and then it is the country or the city.
- TalkBack says the zone with each such day, as it can get to a day without its heading. The line above the buttons, the big button and the sheet of a day name it with the time.

**A check-out after a flight** counts for the day of its check-in, also where it is another day by then: from Los Angeles in the morning, you land in Tokyo the next afternoon. It is one if the check-in before it is open and at most 16 hours earlier, and the clocks of the two zones differ. (On the same date, in and out take turns as ever, however long that date is with a flight.) When you check out, the day is saved with both, as in a shift through midnight. For a flight from before the app saved it (1.6), or a check-in that you add afterwards, it follows from the times and the zones whenever the list is read (`CheckInsByDay.kt`). In one zone, [a shift through midnight](#a-shift-through-midnight) has a rule of its own.

**A time for a day that is not today** is one on the clock of that day's last check-in, not counting a check-out after a flight into another date, whether you add it in the sheet of the day, pick the day with **Day**, or it is the day that a time you pick falls on. The time picker and the big button say which zone that is, and it is saved with the time. A time that you change stays on the clock that it is on. A date that only has such a check-out is on the clock of that. A day without check-ins is on the clock of the ones before and after it, if those are on the same one (a day that you forgot during a trip), and otherwise on the phone's. A time whose day the app has guessed is on the phone's as well, if it comes within the hour there, or would be yet to come on the other one. If the phone changes its zone while a time is set, the same rule goes for that. A time that is added to a day without zones is saved without one as well, or the two of a pair could end up on two clocks.

The table is in `DatabaseHelper`. A row has the day that it counts for if that is saved with it, and the number of its list, which is a row of a second table. The number of a deleted list is not given to another. An older version of the app does not open a newer database, and leaves it as it is. A phone without the space for new columns shows a message instead of the list, and tries again the next time the app opens. Nothing is lost by that.

## Build Requirements

- **JDK**: the one CI uses, `java-version` in `.github/workflows/android-build.yml`. The root `build.gradle` enforces a minimum and stops with a clear error on an older JDK. Android Studio's bundled JDK works; on the command line, point `JAVA_HOME` at a suitable JDK. The app itself still compiles to Java 17 bytecode.
- **Android SDK**: the platform for `compileSdk` in `mytime/build.gradle` (37.1, which the Jetpack Compose libraries ask for; the app still targets API 36). The Android Gradle Plugin downloads it on the first build if the SDK licences are accepted.
- **Gradle**: the version pinned in `gradle/wrapper/gradle-wrapper.properties` (use the wrapper)
- **Android Gradle Plugin**: the version pinned in the root `build.gradle`

The JDK, Gradle and the plugin are bumped by Renovate, which is why this list names the file rather than a number that would go stale on the next merge.

## Local Development

1. **Clone the repository**
   ```bash
   git clone <repository-url>
   cd mytime
   ```

2. **Build the project**
   ```bash
   ./gradlew build
   ```

3. **Run tests**
   ```bash
   ./gradlew test
   ```
   App module tests use Robolectric, so no emulator or device is needed. For a coverage report, run `./gradlew :mytime:createDebugUnitTestCoverageReport`.

4. **Build debug APK**
   ```bash
   ./gradlew assembleDebug
   ```

5. **Build release APK**
   ```bash
   ./gradlew assembleRelease
   ```

### Dev container

`.devcontainer/` describes a container with everything above already installed, for [VS Code Dev Containers](https://code.visualstudio.com/docs/devcontainers/containers), GitHub Codespaces or the [`devcontainer` CLI](https://github.com/devcontainers/cli). Open the repository in it and run the `./gradlew` commands above; no JDK or Android SDK is needed on the host, only Docker.

It holds what the build reads and nothing more:

- **JDK**: the Temurin release the CI `build` job runs (`java-version` in `.github/workflows/android-build.yml`), from the `eclipse-temurin` image pinned by digest. Renovate groups the two in one **JDK** PR.
- **Android SDK**: the platform for `compileSdk` in `mytime/build.gradle`, plus the `build-tools` version and the `platform-tools` that the pinned Android Gradle Plugin asks for, with the SDK licences accepted. If an AGP bump wants another package, the first build downloads it; update `.devcontainer/Dockerfile` to bake it in.
- **git** (the version comes from `git describe`), with an SSH client for SSH remotes, and **python3** (the `scripts/` tests).

There is no emulator or IDE extension: tests run on Robolectric. The image is `linux/amd64` only, because the Android build tools ship no arm64 Linux binaries, so on Apple Silicon it runs emulated and slower.

The container works as the non-root `ubuntu` user, which the dev container tooling renumbers to match your host user. If you are root on the host, or use rootless Docker, that user cannot write to the checkout: set `"remoteUser": "root"` locally.

## CI/CD Pipeline

This project uses trunk-based development with comprehensive GitHub Actions workflows:

### 🏗️ **Build & Test Workflow** (`android-build.yml`)

**Triggers:** Push to `main`, Pull Requests, Manual dispatch

- Builds the project with the JDK set by `java-version` in the workflow
- Runs all unit tests
- Fails if a library in the release build is under a licence the app has no text for, ships a `NOTICE` file, or is a bare file without Maven coordinates (see [Open-source licences](#open-source-licences))
- Checks CI version numbering (`scripts/check-version-info.sh`)
- Adds a test coverage table to the job summary and uploads the coverage reports
- Generates debug APK (for testing)
- Runs lint checks

### 🚀 **Release Workflow** (`release.yml`)

**Triggers:** Push tags matching `v*` (e.g., `v1.1.0`)

- Builds the signed release App Bundle (AAB)
- Builds the Google Play "What's new" text from the PRs merged since the previous tag (`scripts/play-release-notes.py`): the title of each PR labelled `enhancement` or `bug` becomes a bullet
- Creates the GitHub release with those notes plus the commit list, and attaches the AAB, but only after the Play upload was approved and succeeded (or when Play publishing is not set up): a rejected run publishes no release, here or in Play. Its build artifact (the signed bundle and R8 mapping) can still be downloaded from the run page for 30 days by any signed-in GitHub user, as for any public repository's runs
- Uploads the AAB, its R8 mapping and the notes to the Google Play **production track as a draft** (`scripts/play-publish.py`). This runs in a separate `play` job, the only one allowed to mint the Google sign-in token: the build job, which runs Gradle and third-party actions, cannot.
- Only runs when you push a version tag

### 📝 **Release Note Preview** (`release-note.yml`)

**Triggers:** Pull Requests (opened, edited, synchronized, labelled, unlabelled), except Renovate's

- Shows in its job summary how the PR will appear in the Play "What's new" text: as its own bullet, or folded into the behind-the-scenes bullet. Fails only when the PR's note is empty or over Play's 500-character limit. `CLAUDE.md` says when to label a PR.

### 🔐 **Signing Configuration**

For release builds, the following environment variables must be set in GitHub Secrets:

- `UPLOAD_KEYSTORE`: Base64-encoded upload keystore file
- `UPLOAD_KEY_ALIAS`: Upload key alias
- `UPLOAD_KEY_PASSWORD`: Upload key password

To set up Play App Signing:
1. Enable "Signing by Google Play" in Google Play Console
2. Generate or use the provided upload keystore
3. Encode your upload keystore: `base64 -i your-upload-keystore.jks`
4. Add the encoded string to GitHub Secrets as `UPLOAD_KEYSTORE`
5. Add your upload key alias and password to the other secrets

### 📋 **Release Process**

1. **Create and push a version tag (owner only: a tag push builds the signed bundle and uploads it to Play as a draft; agents and scheduled sessions never do this).** The version name and code come from the tag; see [VERSIONING.md](VERSIONING.md):
   ```bash
   git tag v1.1.1
   git push origin v1.1.1
   ```

2. **GitHub Actions automatically**:
   - Builds the signed release App Bundle (AAB)
   - Once you approve the `play` job (step 3), uploads the AAB and the release notes to Google Play as a draft production release
   - Then creates the GitHub release, with the AAB attached. A rejected run publishes neither (its build artifact stays downloadable from the run page for 30 days, as for any public repository's runs).

3. **Approve the `play` job** on the release workflow run (**Review deployments**), but only after checking it, because this approval is the last thing between a tag and a Play token:
   - **You pushed this tag yourself, just now.** Never approve a run you did not start: an agent session that acts as you can push tags and could approve too.
   - **The commit this run executes is on `main`, and is the one you tagged.** Read it from the run, not from your local tag: a tag can be moved after you push it, and a second run can start under the same name. The run ID is in the run's URL.
     ```bash
     SHA=$(gh api repos/justinharringa/mytime/actions/runs/<run-id> --jq .head_sha)
     git fetch origin && git rev-list --first-parent origin/main | grep -qx "$SHA" && echo "on main: $SHA"
     git rev-parse 'vX.Y.Z^{commit}'   # must print the same SHA
     ```
     GitHub records `head_sha` itself, so the workflow cannot forge it. The run summary's on-main line comes from the tagged commit's own workflow, which a hostile tag could have edited. If more than one release run is waiting for `play`, approve none and find out why.
   - "On `main`" means "came through a PR with `build` green" **only while the Protect main ruleset is enforced as configured**, and even then it is not proof the change was vetted:
     - The ruleset has no bypass list, but an admin, or anything acting as you, can edit or disable it, push, and re-enable it. Its history is under **Settings → Rules → Rulesets → Protect main → History**; check it if anything about a release looks off.
     - It requires no approving review: a solo maintainer cannot approve their own PRs.
     - The required check is anything named `build`. A pull request runs workflows from its own branch, so a PR that changes **any** file under `.github/workflows/` (editing `android-build.yml`, or adding a new workflow with a job named `build`) can make it green without building anything; read every workflow change in a PR before merging. Unless the ruleset pins the check to GitHub Actions (`"integration_id": 15368` on the `build` check), a commit status named `build` posted by any other integration counts too.

     So for a release, the question is whether you recognise every PR merged since the last tag, not only whether the commit is on `main`.

   `v*` tags are protected by two more rulesets: only admins can create them (**Release tags: admins only**), and nobody can move or delete one (**Release tags are immutable**). To delete a bad tag, disable the latter in **Settings → Rules → Rulesets**, delete the tag, and enable it again.

   Then **send it for review** in the Play Console (Publishing overview, or Production → the draft release). You can still edit the notes there first.

How the notes are built, per PR merged since the previous tag:

- Labelled **`enhancement`** or **`bug`**: its title becomes a `•` bullet (any `type(scope):` prefix and trailing period dropped).
- A **`## Release note`** section in the PR body replaces the title, for when the title is worded for developers. Writing one also counts without a label; `none` there keeps a labelled PR out.
- Everything else, Renovate included, is summed up in **one** extra bullet: a light-hearted take on "Behind-the-scenes updates" from `MAINTENANCE` in `scripts/play-release-notes.py`, seeded by the tag so re-runs agree.
- **Only PRs whose author has write access contribute text** (judged by GitHub's `author_association`, which means write access only while this repository is user-owned). A PR's author can edit its title and body after merge, so an outside contributor's PR counts as maintenance whatever its label. So does a commit pushed to `main` without a PR. Both show up as warnings on the release run: if users will notice the change, add its line to the Play draft before sending it for review.

Labels, titles and bodies are read from the GitHub API at tag time, so fix any of them on the merged PR before tagging. The release workflow's log lists how each PR was classified. For example:

```
• Check-ins one minute apart are no longer skipped as duplicates
• Clearer message when a check-in is skipped
• Tightened a few bolts behind the scenes
```

### 🤖 **Google Play publishing (one-time setup)**

`release.yml` authenticates keylessly: GitHub's OIDC token is exchanged through GCP Workload Identity Federation for a short-lived token of the `play-publisher` service account. No JSON key exists. The GCP side lives in the knuckles repo (`infrastructure/terraform/gcp/play_publisher.tf`), which only accepts tokens from this repository's `release.yml` running on a `v*` tag, in the `play` environment.

1. Apply the knuckles GCP stack, and note its `play_publisher_wif_provider_name` and `play_publisher_sa_email` outputs.
2. In the Play Console: **Users and permissions → Invite new users**, enter the service account's email, and under **App permissions** add My Time with **Release to production, exclude devices, and use Play App Signing** and **Release apps to testing tracks**.
3. In this repository's **Settings → Secrets and variables → Actions → Variables**, set `PLAY_WIF_PROVIDER` and `PLAY_SERVICE_ACCOUNT` to those two outputs. They are identifiers, not secrets.
4. Optional: set `PLAY_NOTES_LANGUAGE` if the store listing's default language is not `en-US`.
5. **Before the next tag**, in **Settings → Environments → New environment**, create `play`:
   - **Required reviewers**: yourself. Leave "Prevent self-review" off, or you could never approve your own release.
   - **Deployment branches and tags**: *Selected branches and tags*, with one tag rule, `v*`.

   - **Allow administrators to bypass configured protection rules**: off, or an admin (you, or anything acting as you) can run the job without approving it:
     ```bash
     gh api -X PUT repos/justinharringa/mytime/environments/play --input - <<'EOF'
     {"reviewers": [{"type": "User", "id": 1042638}], "prevent_self_review": false,
      "can_admins_bypass": false,
      "deployment_branch_policy": {"protected_branches": false, "custom_branch_policies": true}}
     EOF
     ```
     (`1042638` is the owner's GitHub user ID. A `PUT` sets every field it names, so this one repeats the reviewer and policy settings above; the `v*` tag rule is a separate object and is kept.)

   This is the gate against a `v*` tag pushed on an unreviewed commit: no token claim says a commit is on `main`, so knuckles only issues the Play token to a job in this environment, and the job waits for your approval. It is only as good as the check you make before approving (see the release steps). Do it before the next tag, because a job that names a missing environment creates it **unprotected**.

Until both variables are set, the `play` job is skipped with a warning and the AAB is only on the GitHub release. Once they are, each release's `play` job waits for you to **Review deployments → Approve** on the workflow run, then uploads the draft.

### 📋 **Workflow Triggers**

- **Push**: Triggers on pushes to `main` branch
- **Pull Request**: Triggers on PRs to `main` branch
- **Manual**: Can be triggered manually via GitHub Actions UI

### 🔄 **Renovate Config Validation** (`renovate-validate.yml`)

**Triggers:** Pull Requests and pushes to `main` that touch `renovate.json`

- Runs `renovate-config-validator --strict` against `renovate.json`. A malformed config does not fail loudly on Renovate's side (it just opens no PRs), so it is checked here.

## Dependency Updates

[Renovate](https://docs.renovatebot.com/) (the Mend-hosted GitHub App) opens the dependency PRs; `renovate.json` at the repository root is the config and explains each rule in its `description` fields. In short:

- **Gradle wrapper**, **Android Gradle Plugin**, **Kotlin** (the Kotlin Gradle plugin and the Compose compiler plugin), **Jetpack Compose** (the BOM), **kotlinx.coroutines**, **androidx.activity**, **Test dependencies** (JUnit, Robolectric, androidx.test), **GitHub Actions** (pinned to commit digests) and the **JDK** (the one `setup-java` installs, together with the dev container's `eclipse-temurin` image) each get their own PR, so a bump can be reviewed against the thing it is coupled to (the AGP ↔ Gradle compatibility matrix, the Kotlin ↔ Gradle and AGP table, Robolectric's supported SDK levels, the JDK guard in `build.gradle`).
- Everything is **manual review**, by choice. The preconditions for automerge exist since 2026-12-20 (the **Protect main** ruleset requires the `build` job, and `allow_auto_merge` is on); the config says how to turn it on.
- No schedule windows and no PR limits, on purpose: an update Renovate holds back is reported identically to one that does not exist. The Dependency Dashboard issue lists everything Renovate sees.
- The daily Renovate triage routine merges the low-risk PRs and notifies about the rest, following `.claude/skills/renovate-triage/SKILL.md`. That file is the authority on what may be merged without a human.

## Development Workflow

This project follows **trunk-based development**:

1. **Create feature branch** from `main`
2. **Make changes** and test locally
3. **Push branch** and create pull request
4. **CI/CD pipeline** automatically tests your changes
5. **Review and merge** to `main` when ready

## Project Structure

```
mytime/
├── .github/workflows/     # GitHub Actions workflows
├── mytime/               # Main Android app module
│   ├── src/main/kotlin/  # Kotlin source code (the screens are in ui/)
│   ├── src/test/java/    # Unit tests (Java, Robolectric)
│   ├── src/test/kotlin/  # What the tests need Kotlin for: finding things on the Compose screens
│   ├── src/main/res/     # Android resources
│   ├── build.gradle      # App module build config
│   └── oss-licenses.gradle # Generates the About screen's open-source licence list
├── libraries/timecalc/   # Time calculation library
├── build.gradle          # Root project build config
└── gradle.properties     # Gradle properties
```

## Dependencies

- **Kotlin**: the standard library, plus **kotlinx.coroutines** for work off the main thread. The app module uses the Android Gradle Plugin's built-in Kotlin; `libraries/timecalc`, a plain JVM library, applies the Kotlin JVM plugin, whose version is pinned in the root `build.gradle`.
- **Jetpack Compose** with **Compose Material 3**: every screen, the theme and the dialogs. The Compose BOM in `mytime/build.gradle` picks the versions of the `androidx.compose` libraries; the Compose compiler is a Kotlin Gradle plugin and has Kotlin's version (root `build.gradle`). There is no Material Components for Android (the library for Views), no AppCompat and no icon library: the icons, the launcher's included, are vector drawables in `res/drawable/`.
- **AndroidX Activity** (`activity-compose`): `ComponentActivity`, `setContent`, `lifecycleScope` and the file pickers' result contracts.
- **Java 8 Time API**: Built-in date/time manipulation (replaced Joda Time)

### Theme and colours

`MyTimeTheme` (`ui/Theme.kt`) is the app's one theme: Material 3 Expressive, light or dark with the system setting, in colours the system makes from the wallpaper on Android 12+ and in the Material library's own scheme below that. Android 8 and 9 have no system dark setting and stay light, unless battery saver or a developer option turns night mode on.

- **No colour is written into a screen.** The screens ask the theme (`MaterialTheme.colorScheme.onSurfaceVariant`), so each has a day and a night version without knowing it. `ThemeTest` fails on a `Color(…)`, a `#rrggbb` or an `@color/` anywhere but `Theme.kt`. The screens' vector drawables are drawn in white, a placeholder that the screen showing them replaces. The exception is the launcher icon's two vectors, `ic_launcher_foreground` and `ic_launcher_background`: a launcher draws them, so they name their own colours.
- **The two colours with a meaning** are `LocalTotalColors` in the theme: one for the total under the daily target of a day that has ended and for a day that is missing a time, one for a total that has reached it, and none for today's until it does, each with a day and a night value. Each has a contrast of at least 4.5:1 (WCAG AA) on the screen's background, for any wallpaper: dynamic colour changes a background's hue but not its lightness. `ThemeTest` checks that against what is drawn, and against the whole range of lightness a background can have.
- **Colour is never the only signal.** The two colours are about equally light, so someone who cannot tell red from green sees no difference between them. A total that has reached the target also gets a check mark, and TalkBack is told every total in words.
- **Edge to edge.** Every screen calls `enableEdgeToEdge()`, which makes the system bars see-through on every Android version and gives them dark icons by day and light ones by night. Material's `Scaffold` and top bar keep what they place clear of the system bars and of a display cutout; the bar with the time and the button does the same for itself.
- **The window behind Compose** has a theme of its own, `AppTheme` in `res/values/styles.xml` and `res/values-night/`: Android's plain Material theme, light and dark. It is what shows before the first frame.

`ThemeTest` runs by day and by night (`qualifiers = "night"`), on API 26 and API 36, with Robolectric's native graphics: it looks at the pixels that are drawn.

### Open-source licences

The About screen lists every library that ships in the app, with its version and licence, followed by the full licence text. Nobody maintains that list: `mytime/oss-licenses.gradle` writes it at build time (`generate<Variant>OssLicenses`, into the `open_source_licenses.json` asset) from the variant's **runtime classpath as Gradle resolves it**, so it includes transitive libraries and follows every dependency bump. Each library's name and licence come from its own POM (or a parent POM, where the licence is inherited).

The build **fails** when a library declares a licence that is not in `LICENSES` in that file, or declares none, naming the library and the licence. `./gradlew check` (so `build`, and CI) generates the release list as well as the debug one, so this shows up on the pull request that adds the library, not at release time. To fix it, read the licence first: some require more than their text (a `NOTICE` file's content, a copyright line). Then add its text under `mytime/licenses/` and an entry to `LICENSES`. Today everything is Apache-2.0, whose text is the repository's own `LICENSE`.

The build also fails when a library ships a `NOTICE` file (none does today): Apache-2.0 asks for such a file's attributions to be shown with the licence, and the About screen has no place for them yet, so that has to be built first. And it fails for a jar or aar added as a file (`files('libs/…')`), and for an aar that bundles further jars under `libs/`: neither has a POM to say what it is.

One bundled jar has been looked into, and is in `BUNDLED` in that file: `androidx.emoji2:emoji2` carries a copy of FlatBuffers (Apache-2.0) in its own package `androidx.emoji2.text.flatbuffer`. Version 1.3 has it in `libs/repackaged.jar`, and later versions have it among their own classes. Wherever it is, the About screen lists it as "FlatBuffers (bundled in androidx.emoji2)". The exception is that one package in that one library: any other file in a jar that emoji2 bundles, and any jar another library bundles, still fails the build. `./gradlew check` runs `checkOssLicenseRules`, which tries these rules on archives made for the purpose.

Not covered: other code that a library has copied in among its own classes, under another licence, without declaring it in its POM.

## Version Management

The project uses a centralized version management system through Gradle tasks:

### Available Tasks

- **`./gradlew showVersion`**: Display current version information including:
  - Version Name and Code
  - Target SDK and Min SDK
  - Java Version
  - Build Type and CI Environment status
  - Git information

- **`./gradlew outputVersionInfo`**: Output version information in CI/CD format:
  ```
  VERSION_NAME=1.1.6
  VERSION_CODE=10106
  TARGET_SDK=36
  MIN_SDK=26
  JAVA_VERSION=17
  ```

### Single Source of Truth

All version information is extracted from the Gradle build configuration, ensuring consistency across:
- Local development
- CI/CD pipelines
- Release generation
- Documentation

This eliminates the need for manual parsing of build.gradle files and reduces the risk of version mismatches.

## Technical Decisions

### Current Architecture
- **Jetpack Compose, not Views**: Material Components for Android, the Material library for Views, went into maintenance mode in 2026, and Material 3 Expressive is developed in Compose. The screens are composable functions in `ui/` (`MainScreen`, `TotalsScreen`, `ListScreen`, `SettingsScreen`, `HelpScreen`, `AboutScreen`; the last four are a `TextScreen`), each with an activity that gives it its state. The activities keep everything else: the database, the file pickers, the exports and imports that outlive a rotation.
- **The list** is a `LazyColumn`, which composes the rows that are on the screen. A row is read by TalkBack as one sentence (`Day.spoken`).
- **What follows from a change** is in one place, `somethingHasChanged()` in `AfterAChange.kt`. `CheckInContentProvider` calls it after each transaction that writes, whoever asked for it, and `Preferences` after a new target or reminder. What it starts reads what is saved when it gets its turn. So a new way to change a check-in needs no thought of it, and something else that has to stay up to date is added there.
- **The widget** (`widget/`) is made of plain `RemoteViews`. Jetpack Glance would have needed a licence that the app has no text for, three more permissions, and has no clock that runs by itself. `lookAt()` works out what is on it (`WidgetContent`) from the check-ins and the time, and when that is another one at the latest, which is when the next alarm is set for (`setWindow`, not waking the phone). The intent of its button has a hash of that content, and a tap saves only if the content worked out at that moment has the same one. The running total is a `TextClock` in a made-up time zone in which the day began at midnight, so to speak. Text is measured in the app before it goes to the launcher (`WidgetViews`). `WidgetClockReceiver` is off in the manifest and switched on with the first widget.
- **The reminder** (`reminder/`) is worked out anew at each look, from the check-ins and the time (`Reminders.look()`): after a change, when the app opens, at an alarm, and after a restart, an update of the app, or another time, time zone or language. Only what was planned and what was shown is saved. `ReminderReceiver` is off in the manifest and switched on with the first reminder. The alarms are inexact ones (`setAndAllowWhileIdle`), which Android may let go off late by three quarters of the time that they were set ahead. So each is set for 4/7 of the way, and the last for the moment itself.
- **Keyboard and D-pad**: Compose scrolls only for Page Up and Page Down, and only while something inside has the focus. So the list takes the focus itself, as one stop for Tab, and `ui/KeyboardScroll.kt` does the rest. In the list the arrow keys go from day to day, as in a `ListView`: the day they are on has a border, Page Up and Page Down go by what is in view, **Enter** there is a tap, which opens the day's sheet. Held down it is still one tap, and does nothing in what that opens. The texts of Help and About are scrolled by the arrow keys and the Page keys: in About once its link has the focus, in Help, which has nothing else to focus, from the arrow in the top bar.
- **The sheet of a day** (`ui/DaySheetDialog.kt`) is Material's `ModalBottomSheet`. What the user changes is in `DayChanges`, which cannot be changed itself, and belongs to the activity: another one takes its place at each step, and none is in the database before **Save**. `CheckInContentProvider.change()` writes one in one transaction, after a look at whether the rows are still what the sheet showed, and returns the rows as they were, whole, with every column. `undo()` puts those back in one transaction as well, or nothing if any of them has changed since.
- **The time picker** is Material's, in a dialog (`ui/CustomTime.kt`). Its state belongs to the activity and is not made with `rememberTimePickerState`, which would bring a time back by itself after the user has left the app. The dial has one size, so `dialFor` decides whether there is room for it. Its window is the whole screen (`decorFitsSystemWindows = false`), for the dialog to make room for the keyboard: Material's does not by itself. On a low, wide screen, a phone on its side, OK and Cancel are beside the fields, where the keyboard does not cover them, and what still has no room scrolls. The dialog can only be closed with a button or Back, and touches are dropped for the length of a double tap after it opens and after it closes. The dialog of the daily target, in Settings, is the same without the dial, and keeps its state itself.
- **Tests stay in Java**, on Robolectric. Compose's test functions can only be called from Kotlin, so `src/test/kotlin/…/testing/Screen.kt` wraps what the tests need: finding a text or a button, tapping it, and what TalkBack is given for it.
- **What Compose costs**: the release APK went from about 0.2 MB to about 1.6 MB. R8 removes most of the libraries, and what is left is the Compose runtime and the Material components the screens use.

## Compliance

This app is compliant with:

- ✅ **Google Play target SDK requirements** (API 36)
- ✅ **Builds on a current LTS JDK** (the one CI pins), with the app compiled to Java 17 bytecode (Kotlin sources, Java unit tests)
- ✅ **Java 8 Time API** support (minSdk 26)
- ✅ **Backward compatibility** (minSdk 26 - Android 8.0+)

## Contributing

1. Fork the repository
2. Create a feature branch from `main`
3. Make your changes
4. Ensure all tests pass (CI/CD will verify)
5. Submit a pull request to `main`

The CI/CD pipeline will automatically test your changes across multiple environments.
