# Apex: motorsport dash for your ATOTO head unit

Speed, G-force, heading, trip stats, lap timing with a live track map, drag timers and a log of
every drive. Works from GPS alone, so nothing connects to the car's ECU and your Cobb Accessport
stays plugged in.

<p>
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_tyres.png" width="49%" alt="Tyre widgets: pressure and temperature on each corner, pressure gain, lowest tyre, balance and tyre check">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_data.png" width="49%" alt="Co-driver, held G, water cup, corner shape, tilt and gear ladder widgets, Rally skin">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_car.png" width="49%" alt="Timeslip, turbo timer, speed alarm and break time widgets">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_motionBrakingEndurance.png" width="49%" alt="Moving gauges under braking: weight shift, neon road, liquid G, spool, brake glow and warp">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_driveEndurance.png" width="49%" alt="Drive screen, Endurance skin: powder blue rail with a marigold stripe, sunray G dial">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_widgetsG.png" width="49%" alt="G-force widgets on a custom page: G needle, grip used, driving state, G records, corner stats">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_widgetsGauges.png" width="49%" alt="Analog speedo, speed arc, compass rose and the timer widgets, GT skin">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_customEditing.png" width="49%" alt="Editing a custom profile">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_gForce.png" width="49%" alt="G-FORCE screen, Motorsport skin">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_driveRetro.png" width="49%" alt="Drive screen, Retro skin with segment digits">
  <img src="app/src/test/snapshots/images/com.apexdash.ui_ScreenshotTest_trackModeSweep.png" width="49%" alt="Track mode turning the dash red">
</p>

**Download:** `Apex-2.1.0.apk` from the [latest release](https://github.com/chriswelland-svg/apex-dash/releases/latest)
(2.0 MB, Android 8.0 or newer). How it works and why it's built this way: [DESIGN.md](DESIGN.md).
Screenshots of every screen: [app/src/test/snapshots/images](app/src/test/snapshots/images).

**New in 2.1**
- **Tyre pressures and temperatures** from Bluetooth valve-cap sensors: four caps that screw on in place
  of the valve caps and report each tyre's pressure, temperature and sensor battery. Apex reads what they
  broadcast, so nothing pairs and their own phone app still works too. See [Tyre sensors](#tyre-sensors-optional)
  for which ones work.
- **Six new widgets** in a new **TYRES** tab of the widget picker, 68 in all:
  - **TYRES**: each tyre's pressure where it sits on the car, with its temperature and how much it has
    gained since it was cold. Between them, the car with its tyres green, amber or red.
  - **TYRE TEMPS**: each tyre's temperature, coloured from blue (cold) through green to red. Valve caps
    feel the air at the valve, so these read well below the tread's heat.
  - **PRESSURE GAIN**: how much each tyre has gained as it warmed up, as a bar, with a notch where it would
    reach the hot limit.
  - **LOWEST TYRE**: the lowest pressure on the car and which tyre has it.
  - **TYRE BALANCE**: the fronts against the rears and the lefts against the rights.
  - **TYRE CHECK**: each tyre's state, its sensor's battery, and how long since Apex last heard it.
- **Warnings**, as a pop-up and out loud (unless *Voice callouts* is off): a tyre **losing air** (down
  3 psi in a few minutes, or the sensor says so), **low** (under 28 psi to start with), **high** (over
  a 40 psi hot limit to start with), and a **slow leak** (a tyre that has lost about 1.5 psi more than
  the others since they were last pumped up, allowing for the temperature).
  Except for a slow leak, Apex only warns once you're moving, so unscrewing a cap at the pump doesn't set it off.
- **Cold pressures**: Apex notes each tyre's pressure once the car has stood for 45 minutes, so the
  widgets can show how much the tyres have gained and spot a slow leak from one week to the next.
- **Setup > Tyre sensors**: tap **FIND** on a wheel, then unscrew that wheel's cap a turn. Apex sees
  its pressure drop and puts it on that wheel. The same page sets the low warning and the hot limit, and
  lists other sensors it can hear.
- The **demo drive** has four made-up sensors (one with a slow leak, one with a flat battery) so you can
  try the widgets parked.
- Only while a page has a tyre widget (or Setup is open) does Apex listen for the sensors. On Android 12 and
  newer it asks for *Nearby devices* access the first time; tap **ALLOW** on any tyre widget.

**New in 2.0**
- **Every page is yours to edit**, DRIVE, G-FORCE and METRICS included. They're now laid out from the
  same widgets as TRACK DAY and CRUISE and look as they did. Hold any page (or tap EDIT beside it in the
  DRIVE menu) to move, resize, remove or add widgets, rename it, or **RESET** it to how Apex first set it out.
  - **LEDS** on the editing toolbar turns the strip across the top of the page on or off. DRIVE,
    G-FORCE and METRICS start with it on. On every page it shows what *Setup > LED bar* picks (G load,
    speed or off); G-FORCE and METRICS used to show G load whatever that said.
  - The G ball shows its two G numbers underneath when there's room, or the grip-shape key when it's
    wide and short.
  - A big SPEED widget says when location is off or the GPS is still searching, with an **ALLOW GPS**
    button, as the Drive screen did.
  - G-FORCE's 30-second G graph didn't fit the grid alongside everything else. It's **G GRAPH** in the
    picker's *G-FORCE* tab, and goes in the space of two of the small tiles.
  - Your page order, the page you were on, and your TRACK DAY and CRUISE layouts all carry over.
- **WEIGHT SHIFT** shows everyday driving, not just hard driving:
  - The car moves several times further for a gentle G: it dips its nose and slides forward under
    braking, lifts its nose and sits back under acceleration, and leans out in a bend.
  - The patch under each tyre changes colour on one scale in every skin: green when the weight's even,
    through yellow and amber to red as it gets heavier, and shrinking to blue as it gets lighter.
  - A bar under the word has zero in the middle: braking fills it red to the left, acceleration green
    to the right. Each side is full at its own limit, 1 G of braking or 0.6 G of acceleration, the
    points where the car stops diving and squatting.
- **TILT, reworked:** the car stands on its slope beside a dashed level line, with an arc at each end
  sweeping from level to the slope. It's drawn steeper than it really is so a degree or two shows
  plainly (1° looks like 4.5°), and the marks beside it and the number under it read true, now to a
  tenth of a degree.

**New in 1.9**
- **Ten new widgets**, 62 in all, for things other dashes could tell you and this one couldn't. They're in
  the widget picker (hold a custom page, then **+ ADD**). Nothing on the dash changes until you add one.
- **CO-DRIVER** (*GAUGES*): a rally co-driver for roads you've driven before. It shows the next bend before
  you reach it: which way, how tight from 1 (a hairpin) to 6 (barely a bend), how far off, and what
  comes after, beside the road unrolling in front of the car.
  - It learns from your saved drives, so it already knows any road in your log. On track it knows the lap
    from the second time round. On a new road it says so, and has it for next time.
  - **VOICE** reads the bends out ("Left 4, tightens. Into hairpin right"), leaving out any you're already
    slow enough for. It never says how fast to go.
  - Where you've gone both ways at a junction it waits to see which you take, rather than guess.
  - Delete a drive and the roads only it knew are forgotten too. It all stays on the head unit.
- **G-force** (*G-FORCE*):
  - **HELD G:** the most G you've kept up for 1 to 10 seconds, against your best ever. One bump can set a
    peak, but only grip can hold one.
  - **CORNER SHAPE:** the path the G took through your last corner, red on the brakes, amber through the
    turn and green on the way out, with how long you coasted and how much you braked while turning in.
  - **WATER CUP:** the old test of a smooth driver. Build the G gently and the water leans and stays in, even at
    0.8 G. Snatch at it and some slops out. **REFILL** starts again.
- **The car** (*GAUGES* and *TIMERS*):
  - **GEAR LADDER:** your engine speed in every gear at the speed you're doing. The gear that pulls hardest is
    green, and any that would over-rev it say TOO FAST. It learns your gears from one Accessport log with RPM and
    speed in it, including logs you've already added. Tap **RED** to set your red line.
  - **TIMESLIP:** a drag-strip slip that fills in as you run: 60 ft, 330 ft, 1/8, 1000 ft and 1/4 mile. **LIGHTS**
    runs the starting lights and times your reaction. Only at the strip or on closed roads.
  - **TURBO TIMER:** how long to let the turbo cool before you switch off. Like the turbo timers of the 90s it goes by
    how hard you've been driving. It's an estimate, not a temperature.
  - **TILT:** nose up or down, and leaning left or right. It needs the head unit's motion sensor (see *Setup > Motion
    sensor*). Without one it still shows the hill, from GPS. Park on the flat and tap **SET LEVEL** for the truest reading.
- **Everyday:** **SPEED ALARM** speaks up when you go over a speed you set, and **BREAK TIME** counts the time since you last
  stopped for ten minutes and says when it's been two hours. Both only work while they're on one of your pages.

**New in 1.8**
- **Six gauges that move**, for your custom pages (*GAUGES* tab, 52 widgets in all):
  - **WEIGHT SHIFT:** a glowing wireframe car that leans in corners, dives under braking and squats
    under power. The patch under each tyre swells and turns amber, then red, as the weight moves onto it.
  - **LIQUID G:** a porthole of glowing liquid that sloshes up the side like a glass of water would.
    Its surface settles at the mark for your cornering G. Braking lifts it, accelerating drops it.
  - **NEON ROAD:** a neon road that rushes by at your speed and bends with your turns. The hills stay
    put as you turn, and the sun is where the real one is: big and red as it sets, with stars after dark.
  - **WARP:** streaks of light flying past your speed, leaning into your turns and red as you brake.
  - **SPOOL:** a turbo's compressor wheel that spins up and glows as you accelerate, with a mark at
    this drive's best. It follows acceleration G, not boost, which Apex can't read.
  - **BRAKE GLOW:** a drilled brake disc that heats from grey to orange as you brake, throws sparks
    under hard braking, and cools as you drive on. The number is your braking G. The heat is an estimate,
    exaggerated for show.
- They keep moving smoothly between once-a-second GPS readings, and follow a motion sensor almost at
  once if your head unit has one. They take your skin's colours, dim at night and join the start-up
  sweep. When you're parked they stop.

**New in 1.7**
- **ENDURANCE skin** (*Setup > Skin*), in the livery of the 1960s Le Mans racers: the powder blue
  and marigold of the cars that won from 1968 to 1971.
  - The rail is painted like the bodywork, with a marigold stripe between royal blue pinstripes
    down its edge. It turns a dusky blue after dark, and race red with a white stripe in track mode.
  - Midnight panels with powder blue legends and marigold highlights. The LED strip runs powder
    blue to marigold to red.
  - The G ball, compass rose and grip shape sit on a deep blue sunray face, like a racing
    chronograph's dial.
  - On TRACK the lap number sits in an ivory roundel beside the lap clock, like the number on the door.
- **TEMPERATURE widget** (*EVERYDAY* tab, 46 widgets in all), in °F or °C to match your units.
  It reads the head unit's own sensors, with no internet:
  - the cabin air, if the head unit has an air temperature sensor (most don't), labelled CABIN;
  - otherwise the head unit itself, from its circuit board or processor sensor (or its battery's),
    labelled HEAD UNIT. It turns amber with RUNNING HOT from 167 °F (75 °C), handy when it's been
    parked in the sun.
  - It's never the outside air: a head unit has no outside thermometer. If it won't let Apex read
    any of its sensors, the widget says NO SENSOR.
  - Sensors are only read while the widget is on one of your pages. Apex still never uses the
    internet.

**New in 1.6**
- **23 new widgets** for the custom pages, 45 in all. The picker now has a tab for each kind:
  - **G-force:** GRIP USED (a ring showing how much of your best grip you're using), G NEEDLE
    (cornering G on a needle, like a boost gauge, with this drive's peaks marked), DRIVING STATE (a
    big lamp reading BRAKING, THROTTLE, CORNERING or COASTING in the track map's colours),
    G RECORDS (your best-ever cornering, braking and launch G with their dates, and today's to
    beat) and CORNER STATS (corners this drive, with average and best G).
  - **Track days:** TRACK MAP (the live map), DELTA BAR (the gap to your best lap as an LED bar
    from the centre), SECTORS, LAST & BEST (last lap and its gap, best, predicted), IDEAL LAP
    (your best sectors added together) and LAP LIST (every lap with its gap).
  - **Timers:** DRAG TIMER (ARMED, then the running clock, then the result), PERSONAL BESTS (0–60,
    1/4 mile and 60–0) and ROLLING TIMES (30–70, 50–70 and 60–100, latest and best).
  - **Gauges:** ANALOG SPEEDO (a round dial whose needle joins the start-up sweep), SPEED ARC (an
    LED arc around your speed) and COMPASS ROSE (a compass card that turns as you do).
  - **Everyday:** CLOCK (satellite time and date), SUNSET (countdown to sunset or sunrise where
    you are), TRIP COMPUTER, CLIMB (road gradient and climb rate from GPS altitude, approximate),
    GPS SIGNAL (satellites, accuracy and update rate) and ODOMETER (distance over all your saved
    drives).
  - Every widget fits itself to the size you give it, from its smallest up to the whole page.
- **Hello as the GPS locks on:** when the GPS finds you (just after you start the car, or after
  it's been parked out of signal for over 5 minutes), the LEDs, needles and digits sweep up and
  back again like they do as Apex opens, and the voice says "Hello, Chris". A short loss of signal,
  like a tunnel, doesn't set it off. *Setup > Voice greeting* turns the voice on or off, changes the
  name (**NAME**) and plays it (**TEST**). The sweep follows *Setup > Startup sweep* and is skipped
  if the car is moving.
- **Music is gone:** now playing is off the Drive screen, the widgets and Setup, and Apex no longer
  asks for notification access. ALTITUDE has its own panel on the Drive screen again. A NOW PLAYING
  widget on a custom page becomes a TRIP COMPUTER in the same spot, and CRUISE now starts with one.

**New in 1.5**
- **Two custom profiles:** TRACK DAY and CRUISE join Drive, G-Force and Metrics, so DRIVE now has
  five dots. Each starts from a ready-made layout that you can make your own:
  - **Hold anywhere on a custom page** (or tap EDIT next to it in the DRIVE menu) to edit it. The
    rail turns into the editing toolbar: + ADD, UNDO, NAME, RESET, DONE.
  - **Drag a widget** to move it. It snaps to a 12 × 6 grid, and the spot it'll land on lights up
    orange (red if it won't fit). Drop it on another widget to swap the two.
  - **Tap a widget**, then pull its orange corner to resize it, or tap its red cross to remove it.
  - **+ ADD** opens the widget picker: 23 widgets, from speed and the G ball to pedal meters, the
    steering dial, the lap timer with live delta and now playing, each shown live.
  - Editing only works while you're stopped, and closes by itself if you drive off. Changes save as
    you go.

**New in 1.4**
- **One DRIVE tab with profiles:** G-FORCE and METRICS are now profiles inside DRIVE, so the rail
  is down to five tabs. Nothing on the dash switches them:
  - **Tap DRIVE again** to step Drive → G-Force → Metrics → Drive, like a car's DISP button.
  - **Hold DRIVE** for a menu of every profile with a sketch of its layout, and tap one to jump to it.
  - **Swipe the dash** sideways for the next or previous profile. You can switch this off in *Setup > Drive profiles*.
- The dots under DRIVE show which profile you're on, and its name flashes up for a moment when you
  switch. Apex reopens on the profile you used last, and Back returns to Drive.
- Profiles are the groundwork for building your own layouts, coming next.

**New in 1.3**
- **Corner report** (*LOG > a drive > CORNERS*): every corner is found and numbered T1, T2… from
  the start line, with peak G, slowest speed, and speed in and out. Each corner's G is printed
  on the map. A **VS BEST** column shows how each lap did against the fastest lap through that
  corner, and **IDEAL LAP** adds up your best corners. Drives without laps list their hardest
  corners instead.
- **Lap compare** (*COMPARE*): any lap against your best, on one graph by distance round the lap:
  speed, the running gap (green ahead, red behind) and lateral G. Both cars are on the map, and
  **Where the time went** shows what each corner gained or lost.
- **Records** (*LOG > RECORDS*): hardest corner, hardest braking, hardest launch, top speed, best
  0–60 and 1/4 mile across every saved drive, each with its date and a mini map of where it
  happened. Your all-time grip shape is shown with your first and latest drives on top, and peak
  G is charted drive by drive.
- **Voice callouts** (*Setup > Voice callouts*): lap times ("Lap 3, 1 23.4, plus 0.42"), 0–60,
  1/4 mile, 60–0 and rolling times, spoken over the music like a sat-nav. **TEST** plays a sample.
- **Now playing** on the Drive screen: song, artwork, and previous / play / next where altitude was
  (altitude moves up next to the heading). The buttons work straight away. To see the song, tap
  *Setup > Music on Drive screen > ALLOW* and switch on Apex under notification access. Apex
  only reads what's playing.
- **RETRO skin**: an 80s Japanese digital dash with glowing teal seven-segment digits, unlit
  segments faintly visible, and legends printed in reverse.
- **Start-up sweep**: when Apex opens, the LEDs, meters, needles and numbers sweep up and back
  like a cluster at ignition. On RETRO every segment lights, like a lamp test. Switch it off in
  *Setup > Startup sweep*.

**New in 1.2** (ideas from the GT-R's multi-function display)
- **METRICS page:** accelerator and braking meters and a steering-style dial showing how fast the
  car is turning (°/s) and how tight the corner is (radius). Without pedal or steering sensors
  these come from G-force and speed.
- **Rolling times** on TIMERS: 30–70, 40–60, 50–70 and 60–100 mph, timed whenever you pull hard
  through both speeds (not just from a stop). Gentle acceleration doesn't count.
- **G replay in LOG:** replay a drive with the G circle and a G trace moving with the map (tap or
  drag the trace to jump), plus peak and average cornering G for every lap.
- **Accessport logs:** add the datalog from a drive and the replay shows boost, RPM, throttle,
  gear, temperatures, knock and DAM at the cursor, with boost and RPM traces. It lines itself up
  with the drive by matching vehicle speed to GPS speed.

**New in 1.1**
- **G-FORCE screen:** a big G circle that draws your grip shape (the most G you've pulled in every
  direction), readouts that hold each peak for 1.5 s so you can read them, maxima for braking,
  acceleration, left and right, your last corner's G and slowest speed, your last braking zone,
  and a 30-second G graph. The Drive screen's G numbers are bigger and spell out LEFT/RIGHT and
  BRAKING/ACCEL.
- **Skins** (*Setup > Skin*): MOTORSPORT (the original), RALLY (deep blue and gold, slanted
  numbers) and GT (a GT-car multi-function display: gunmetal panels, silver bezels, orange pointers).
- **Track mode goes red:** opening TRACK sweeps the dash to red, like a car switched into race
  mode, and it fades back when you leave. Switch it off under *Setup > Track screen colors*.

---

## Install on the ATOTO

**USB stick (simplest)**
1. Download the APK from the [latest release](https://github.com/chriswelland-svg/apex-dash/releases/latest)
   and copy it onto a USB stick (FAT32/exFAT). If the head unit is online you can also open that
   page in its browser and tap the APK, then continue from step 3.
2. Plug it into the head unit, open the **File Manager** app, find the stick and tap the APK.
3. If Android blocks it, allow installs for the file manager: *Settings > Apps > Special app
   access > Install unknown apps > File Manager > Allow* (older units: *Settings > Security >
   Unknown sources*). Tap the APK again and choose **Install**, then **Open**.

**Wi-Fi debugging (handy for updates)**, if you enable Developer options on the head unit:

```bash
"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" connect <head-unit-ip>:5555
```

```bash
"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" install -r Apex-2.1.0.apk
```

Installing a newer APK over the old one keeps your drives, tracks and bests.

## First run

- **Allow location** when asked. That's all Apex needs. Allow notifications too: the small
  notification is what keeps recording going while you're in maps or another app.
- **Try it parked:** *Setup > Demo drive > 1 Hz* plays a simulated track session. You'll see the
  map draw, lap pop-ups, live delta, sectors, a 0-60 run and a 60-0 stop. *10 Hz* shows what a
  faster GPS looks like. **Turn demo off before driving.**
- **Full screen** hides the head unit's bars. Swipe in from an edge to get them back, or switch it
  off in Setup.
- **Motion sensor:** if your unit has an accelerometer, Apex lines it up with the car by itself.
  Park on level ground for a few seconds, then accelerate and brake in a straight line a couple of
  times. *Setup* shows its status. With no sensor, G-force comes from GPS.

## Using it

- **Drives record by themselves** once you're moving and end after 20 minutes parked or when the
  car is switched off. Find them under **LOG**.
- **G-force:** the dot moves the way you're pushed (up when braking, down when accelerating,
  towards the outside of a turn). The outline is your grip shape for this drive; **RESET** on the
  G-FORCE profile starts it fresh (the drive's log keeps its peak). *Setup > G readouts > Live*
  shows live numbers instead of held peaks.
- **Lap timing:** on **TRACK**, press **SET LINE HERE** as you cross the start/finish line. You can
  also tap your driving line on the map, even after you've driven. Earlier laps are timed too.
  Sectors appear after the first full lap. The track is saved and loads by itself next time you're there.
- **Drag timers:** stop, wait for **ARMED**, launch. 0-30, 0-60, 0-100 km/h, 1/8 and 1/4 mile
  (with trap speed) are timed automatically. Any hard stop from 60 mph records 60-0 distance.
  Only on closed roads or at the strip.
- **Export:** open a drive in **LOG > GPX/CSV**. Files go to *Download/Apex* on the head unit.
- **Accessport logs:** datalog on the Accessport as usual, with **Vehicle Speed** among the logged
  monitors (that's what lines the log up with the drive). Copy the log's CSV to a USB stick, plug
  it into the head unit, open the drive in **LOG** and tap **ADD LOG**. The log is kept with the
  drive. **REMOVE** takes it off again.
- **Rolling times** pop up after a hard pull on the road. During a launch from a stop, or with a
  track loaded, they're recorded quietly on **TIMERS** instead.
- **After a track day:** open the drive in **LOG**. **CORNERS** shows where each lap was quick or
  slow, corner by corner. Tap a corner to jump the cursor to its apex. **COMPARE** puts any lap
  against your best. Pick the lap with the L1, L2… chips.
- **Records** only count real drives. Demo drives show there only until your first real drive is
  saved, so you can try the page while parked.

## Tyre sensors (optional)

Apex reads two kinds of Bluetooth valve-cap sensor. Look for a listing that names the phone app it works
with:

- **TPMSII** (most common on AliExpress and Amazon; sold as VSTM, Visture, ZEEPIN TP630, WISTEK and unbranded).
  Gives pressure, temperature, battery percentage and a fast-leak flag.
- **SYTPMS** (sensors that call themselves "BR", sold by PECHAM and others). Gives pressure, temperature and
  battery voltage.

Get a set of four **external** caps: they fit in a minute and leave the car's own TPMS alone. Kits sold with a
USB receiver or a solar display use their own radio, not Bluetooth, and won't work. Before you buy, check the
head unit lets apps scan Bluetooth: install *nRF Connect* from the Play Store and see if it lists the devices
around you.

Fitting them: screw a cap on each valve, open *Setup > Tyre sensors*, tap **FIND** on a wheel and unscrew that
wheel's cap a turn until Apex finds it, then screw it back on. Do the same for the other three. The tyre keeps
its air while the cap is loose. SYTPMS caps can take a few minutes to report on a parked car, so leave the cap
loose until Apex says it's found. Neither kind needs its phone app: Apex hears them directly.

## Faster GPS (optional)

The built-in GPS updates once a second. For sharper maps and drag times, a 10-25 Hz Bluetooth GPS
(Garmin GLO 2, Dual XGPS160, Qstarz, RaceBox) already works today. Install a Bluetooth GPS app that
supports **mock location**, pick it under *Developer options > Select mock location app*, and Apex
uses the faster fixes automatically. The rail shows the rate (for example "GPS 10 HZ").

---

## Building from source

Already set up on this PC: JDK 17 in `%USERPROFILE%\.jdks`, Android SDK in
`%LOCALAPPDATA%\Android\Sdk` (`local.properties` points to it). You can also open this folder in
Android Studio.

```bash
gradlew.bat assembleRelease
```

The APK lands in `app/build/outputs/apk/release/app-release.apk`.

```bash
gradlew.bat testDebugUnitTest
```

Runs the 168 engine tests (lap, delta, drag, rolling, braking and G-force statistics, lap compare and
corner timing, all checked against the simulator's exact answers, plus Accessport log parsing and
alignment, records, voice callout wording, the GPS-lock greeting, Drive profiles, the custom-profile grid and widget
catalogue, the sun, climb, reading the head unit's temperature sensors, what moves the moving gauges, the co-driver on 40 made-up
mountain roads, tilt from a head unit at an odd angle, learning a car's gears from a log, and reading tyre sensors' broadcasts, finding which wheel
each is on, cold pressures and leaks) and the 147 screen renders (every screen, all five skins,
night mode, track mode, the start-up sweep, the profile menu, every profile and its editor,
every widget at its smallest, wide and short ones, and 1024x600).
The renders use Android's layout renderer, which Windows Smart App Control blocks once it's fully
on (the engine tests and the app build are unaffected). GitHub runs everything, renders included,
for every pull request and every push to `main`: download the screens from the run's
**screenshots** artifact.

```bash
gradlew.bat recordPaparazziDebug
```

Re-renders the screenshots after UI changes.

**Back up the `keystore/` folder.** It holds the signing key. Updates must be signed with the same
key, or Android makes you uninstall first, which deletes your drives. The folder is deliberately
not in this repository. Without it, release builds are signed with the debug key: they install
fine, but can't update an APK signed with the real key.

If Gradle fails with *"Unable to establish loopback connection"* (happens in some sandboxed shells
on Windows), set this first:

```bash
set JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:\Users\Public\apex-jtmp
```

## Credits

Barlow Condensed font by Jeremy Tribby, SIL Open Font License (`licenses/BarlowCondensed-OFL.txt`).
Chakra Petch font by Cadson Demak, SIL Open Font License (`licenses/ChakraPetch-OFL.txt`).
