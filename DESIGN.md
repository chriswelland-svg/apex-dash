# Apex: design spec

A motorsport-style dashboard for an ATOTO Android head unit. Clean, glanceable, and useful every
drive. It needs **no connection to the car's ECU**: everything comes from GPS, plus the head unit's
motion sensor if it has one. Track timing, drag timing and drive logging are built in.

This replaces the original "WRX Track Map & Telemetry" blueprint. The core ideas from that plan are
kept (gate-crossing lap timing, a line colored by braking/throttle/cornering), and the weak spots
are fixed.

---

## 1. What changed from the original blueprint, and why

| Original plan | Problem | What Apex does instead |
|---|---|---|
| G-force from `TYPE_LINEAR_ACCELERATION` + a "Zero Sensors" button | Many head units have no accelerometer/gyro. Subtracting an offset can't correct a tilted dash mount: forward acceleration still leaks into the wrong axes, and hills add gravity. | **G-force from GPS by default**: longitudinal = change in Doppler speed, lateral = speed x turn rate. If an accelerometer exists, Apex **learns the mounting angle by itself** (gravity while parked, "forward" by matching GPS speed changes) and slowly corrects against GPS for hills. No calibration button needed. |
| Fixed zone thresholds (-0.35 g brake, +0.25 g throttle, 0.45 g corner) | On the street almost nothing crosses those, so the line stays grey. | **Adaptive thresholds**: each is a share of how hard *this* drive is being driven (90th percentile), clamped between street and track limits. |
| Start/finish must be dropped at the line before driving | Means stopping on track, or guessing. | Press **SET LINE HERE** while crossing it, or **tap your driving line on the map** at any time (even after the session, from the Log). Every lap already driven is re-timed. Saved tracks **load by themselves** when you return. |
| Sector gates placed by hand | Fiddly. | **Auto sectors**: after the first full lap the lap is split into 3 equal-distance sectors. Splits use timing-screen colors (purple = best ever, green = session best, amber = slower). |
| Linear interpolation of the crossing time | Off when braking or accelerating over the line. | **Speed-aware interpolation** (constant-acceleration model between fixes). Tested: within 15 ms at 10 Hz and 0.2 s at 1 Hz with GPS noise. |
| "Ghost/delta vs fastest lap" (method unspecified) | Time- or distance-based deltas drift when you take a different line. | **Position-matched delta**: each fix is projected onto the reference lap's line, searching only a short distance ahead so close-together sections can't be confused. Also shows predicted lap and theoretical best. |
| Internal GPS assumed good enough; external GPS via mock location | Head-unit GPS is usually 1 Hz (36 m between points at 80 mph). | Everything is designed around 1 Hz: smoothed drawing, interpolated timing, digits that count smoothly between fixes, and accuracy shown honestly on screen. A 10-25 Hz Bluetooth GPS already works through any "mock location" app; native support is on the roadmap. |
| Torque Pro to localhost:8080 bridge | The Cobb Accessport occupies the OBD port, and piping Torque's web upload to localhost is fragile. | Dropped for v1 (you asked for no ECU tie-in). The engine takes any data source, so an OBD dongle or Cobb log import can be added later. |
| No head-unit basics | | Full screen, screen always on, landscape, recording continues in the background (foreground service), crash-safe files, GPS time for timestamps (head-unit clocks drift), automatic night palette at local sunset, large touch targets. |
| Track-only | | **Daily dashboard first**, plus GPS drag timers (0-30, 0-60, 0-100 km/h, 1/8 and 1/4 mile with trap speed, 60-0 braking distance). |

---

## 2. Screens

Left rail: **DRIVE · TRACK · TIMERS · LOG · SETUP**, plus GPS status, recording indicator and a
GPS-synced clock.

**Drive profiles** (1.4): DRIVE holds several pages, its profiles: Drive, G-Force and Metrics
(described below). There is deliberately no switcher on the dash, so each page stays as clean as
a screen of its own:

- **Tap DRIVE again** to step to the next profile, like a car's DISP button: one large target,
  usable on the move.
- **Hold DRIVE** (with a haptic tick where the unit has a motor) to open a menu beside the rail:
  every profile with a sketch of its layout, the current one marked. Tap outside or press Back to
  close it.
- **Swipe** sideways anywhere on the dash: past 12% of the width, and at least twice as far across
  as down. Swipes are watched without taking taps from buttons; once one fires, the rest of that
  touch is used up so it can't also press something. Can be switched off.
- Dots under DRIVE show the profile count and the current one, even from other tabs. On a switch
  the page slides the way you went and the name flashes up for 0.9 s. The last profile is saved and
  reopened at start-up. Back steps out of a profile to the first one before leaving the app.

Profiles are stable string ids in a saved order (`AppSettings.profile`, `profileOrder`). Custom
profiles (1.5) join the same list, menu and gestures.

**Editable pages** (1.5, all of them since 2.0): every profile is a page the user lays out. Each can
be renamed and reset to its starting layout. 1.5 added two, TRACK DAY and CRUISE; 2.0 rebuilt
Drive, G-Force and Metrics the same way, so there's one kind of page and one editor.

- **2.0's conversion:** the three old screens became starting layouts under their old ids, so a
  saved order and last profile carry over, and a save from before 2.0 gains them on load
  (`CustomLayouts.withDefaults`). They're made of the same tiles the screens were, and look as they
  did. A page can have a thin LED strip across its top (`CustomProfile.leds`, toggled with LEDS
  while editing), on for those three; it follows the LED BAR setting everywhere, where G-Force and
  Metrics used to show G load whatever it said. The G ball puts its live readouts under the circle
  when its box is tall enough, and the grip-shape key when it's wide instead. A large SPEED widget
  carries the screen's GPS prompts (ALLOW GPS, GPS off, searching). The 30-second G graph didn't fit
  beside everything else on the grid, so G-Force starts without it; it's in the picker.

- **The grid:** 12 × 6 cells over the dash, 10-unit gaps like every other screen. Each widget is a
  cell rectangle (`PlacedWidget`: column, row, width, height). All editing goes through pure
  functions in `WidgetGrid` (`planMove`, `planResize`, `planAdd`), so every change is checked before
  it happens: nothing can overlap, hang off the edge or shrink below its widget's minimum. A save
  that somehow breaks those rules is repaired on load (`CustomLayouts.sanitize`).
- **Moving:** drag a widget and it follows the finger, slightly lifted. The cell it would land on is
  outlined orange, or red if it can't. A drop past the edge sticks to the edge. Dropped on another
  widget, the two swap when each fits the other's place (the swap partner's new spot is outlined
  dashed); otherwise it goes back.
- **Resizing:** the selected widget has an orange grip in its bottom-right corner. The widget
  redraws at each new size as you pull. A neighbour in the way stops it at the nearest size that
  fits.
- **Widgets:** 68 (45 in 1.6, TEMPERATURE in 1.7, six moving gauges in 1.8, ten in 1.9, six for tyre sensors in 2.1), in six picker tabs: G-FORCE, GAUGES, TRACK DAYS, TIMERS, EVERYDAY and TYRES.
  Every page, the first three included, is made of them. Number
  widgets size their digits to the slot (as tall as it allows, with any line under them kept whole,
  unless they'd run out of width, and sized for their widest value so they don't jump). Richer tiles (pedal meters, steering, G graph,
  heading, max G, sectors) scale as a whole from their natural size. The G ball takes the largest
  circle that fits, and adds rings and the point cloud when big. Round dials (G needle, analog
  speedo, speed arc, grip ring, compass rose) take the largest circle their box allows while
  keeping room under the hub for a readout, and their numbers thin out (every one, every other,
  every fourth, then none) rather than overlap. Lists (laps, bests, rolling times) show as many
  rows as fit at a readable size.
- **Moving gauges** (1.8: WEIGHT SHIFT, LIQUID G, NEON ROAD, WARP, SPOOL, BRAKE GLOW) are the only
  things on the dash that animate all the time. Each is one big number with a picture you can read
  from the corner of your eye, and all the motion comes from the car's.
  - *Between readings:* GPS gives one reading a second, so values glide to each new one in a straight
    line over about that long (`Glide`) rather than jumping or easing to a stop every second.
  - *Cost:* `rememberMotion` redraws at most 30 times a second (12 in the picker), and only redraws:
    nothing is laid out or recomposed. Lines go to the graphics chip in batches from arrays that are
    kept (`GlowPen`). With the car parked and everything settled, a gauge stops redrawing.
    If frames keep coming late for several seconds, it settles for half as many, so a slower head unit's
    dash stays quick (`FrameGate`).
  - *Reading them:* NEON ROAD and WARP fill the whole panel, so a soft shade sits behind their text,
    sized to it, and the number reads even with the sun passing behind it.
  - *Colours:* each skin lends them two (`Skin.neon` and `neon2`). LIQUID G heats up round the colour
    wheel to amber, then red (`heat`): straight across it, blue and amber meet in a muddy khaki.
    WEIGHT SHIFT's tyre patches use the skin's green, blue, amber and red rather than its neon, which
    is amber on MOTORSPORT and left them nowhere to go: green when even, round the wheel to blue as a
    tyre gets lighter and to amber, then red, as it gets heavier (`loadColor`). SPOOL's ring uses the
    LED strip's colours.
  - *No strobing:* a repeating pattern that turns more than half its spacing between frames flickers
    or runs backwards, so wheels level off below that (`showSpin`) and blur instead, and no slow frame
    can carry one past it (`patternStep`).
  - *What's real:* LIQUID G's surface sits at atan(cornering G), as water in the car would, so the
    marks on its rim are a true scale. WEIGHT SHIFT moves 71% of a side's weight per G of cornering and
    42% of an axle's per G of braking, a typical saloon's proportions. Its brake/accel bar has zero in the
    middle and each half on its own scale: full at 1 G of braking and 0.6 G of acceleration. NEON ROAD's bend comes from the
    corner's radius (G over speed squared), and the sun from its real bearing and height.
  - *What's for show:* SPOOL is driven by acceleration. BRAKE GLOW adds up the energy your braking
    scrubs off and cools it in the airflow (`BrakeHeat`), but exaggerated: one hard stop from 60 mph
    glows orange. WEIGHT SHIFT's body moves far more than a real car's (up to 8.6° of pitch and 12.6° of
    roll) and answers a gentle G most (`WireCar.shown`: twice as far as a straight line near zero, easing
    off to all the way at 1 G of cornering or braking and 0.6 G of acceleration), so everyday driving
    shows; its patches do the same with the load change. The bar under it stays to scale, so it can be read.
- **TILT** draws the car side on and from behind on its slope, across a dashed level line, with an arc
  at each end from level to the slope. A road car is seldom more than a few degrees off level, which
  barely turns a picture, so it's drawn steeper than it is (`tiltDrawn`: about five times near level,
  easing off so a steep track still fits); the marks beside it are drawn the same way, so they read
  true, and the number under it is the real angle to a tenth of a degree. The angle itself comes from
  the motion sensor with the car's own acceleration taken off using GPS (`TiltTracker`).
- **Temperature** (TEMPERATURE) uses only the head unit's own sensors, so Apex stays offline.
  In order: Android's ambient temperature sensor (the cabin air; listed by a few head units, and
  dropped if it sends nothing for 10 s), then the best readable thermal zone in
  `/sys/class/thermal` (board or case sensors before the processor's, battery, charger and radio
  ones last; read every 5 s off the main thread), then the battery temperature for units that have
  one. It's labelled CABIN or HEAD UNIT, never outside, since a head unit can't measure the outside
  air; the car's own reading only reaches it through a CAN adapter that other apps can't read.
  Sensors are only used while a page has the widget. The choosing and unit handling
  (`DeviceTemps`) are plain Kotlin with tests.
- **1.9's widgets** are only in the picker: no starting layout has one, and the ones that need
  work in the background (CO-DRIVER, SPEED ALARM, BREAK TIME) only do it while a page has them.
  - *Buttons:* a widget's one setting is a small button in its title row (VOICE, LIGHTS, REFILL, SET LEVEL, RED), so nothing
    was added to Setup. LIGHTS and SET LEVEL only show while the car is still.
  - *CO-DRIVER's road* is drawn from the remembered headings, not positions, so it's a smooth ribbon however rough the GPS was.
    Between fixes the car carries on along it at its last speed and eases on to each new fix (`RoadGlide`).
  - *In the picker* CO-DRIVER and GEAR LADDER show an example if they have nothing of their own to show yet.
- **The catalogue** is an enum (`WidgetType`) whose entries are never renamed or removed, since
  saved pages store widgets by name and an unknown name would fail the whole settings file. A
  retired widget stays in the enum, hidden from the picker, and is swapped on load: 1.6 turned
  NOW PLAYING into a TRIP COMPUTER in the same spot (its smallest size fits inside music's).
- **Editing:** hold a page for about 0.8 s (longer than a normal long press, and only while
  the finger stays still), or tap EDIT in the DRIVE menu. Widgets keep showing live data while you
  edit. The rail becomes the toolbar (+ ADD, UNDO up to 40 steps, LEDS, NAME, RESET, DONE), so the page
  stays exactly the size it is when driving. The widget picker shows every widget as a live
  miniature, laid out at its usual size then shrunk. A new widget goes in the first space that
  fits at its usual size, or the largest smaller size that does.
- **Safety:** editing opens only below about 7 mph (demo mode excepted) and closes itself if the
  car moves off. Swiping between profiles is off while editing.

**Skins** (Setup): every screen is drawn from one palette + typeface + panel style, so a skin
changes the whole dash at once.

| Skin | Look |
|---|---|
| MOTORSPORT | Near-black panels, Barlow Condensed, green/amber/red LED strip, amber highlight (v1.0 look) |
| RALLY | Deep navy and rally-blue panels with cut corners, gold highlights, slanted (italic) numerals, slanted LED blocks |
| GT | Inspired by GT-car multi-function displays: gunmetal glass panels with silver bezels and instrument headers, Chakra Petch type, orange pointers, cyan-to-red glowing LED bars, a ticked bezel on the G dial |
| RETRO | An 80s Japanese digital dash: black glass, teal vacuum-fluorescent seven-segment numbers drawn in code (unlit segments faintly visible, lit ones glowing, slightly slanted), legends printed in reverse, slim slanted LED bars, amber highlights |
| ENDURANCE | The 1960s Le Mans racers' livery: the rail painted powder blue like the bodywork, with a marigold stripe between royal blue pinstripes down its edge; midnight panels, powder blue legends, marigold highlights; round dials on a deep blue sunray face like a racing chronograph's; the lap number on TRACK in an ivory door-number roundel |

The rail, stripe, sunray and roundel colours are palette entries like the rest, so a painted rail
dims at night (to a dusky blue) and turns race red in track mode along with everything else.

**Track mode**: opening TRACK blends the palette to red over about half a second while a red band
sweeps across the screen, like a road car switched into race mode; leaving fades back. Timing
colours keep their meaning (green gaining, red losing, purple best). Can be switched off. On
RETRO the teal numbers turn warm white, so it reads as a red VFD.

**Start-up sweep**: as Apex opens (parked), everything runs to full scale and back over 1.8 s, like
an instrument cluster at ignition. It plays again when the GPS locks on: the first fix after Apex
starts, or the first after the signal has been gone for 5 minutes (a garage, the head unit asleep),
so a tunnel doesn't set it off. A lock that comes mid-sweep lets that sweep finish. The LED strip
and meters fill, the speed counts up to 160 mph, the G readouts to 1.50, the steering needle swings
over and the G dot circles the dial. On RETRO every segment lights at the top of the sweep (the lamp
test). Skipped if the car is already moving; can be switched off.

- **Drive**: huge speed; G circle with your grip shape, a 2-second tail and peak markers, and big
  G readouts with the direction spelled out (LEFT/RIGHT, BRAKING/ACCEL); heading with a sliding
  compass tape; trip distance, drive time, average, max and peak G; altitude. LED strip = G-load
  (or speed). From 1.3 to 1.5 a now-playing panel sat where altitude is. It came out in 1.6 (music
  isn't played alongside Apex), and with it the notification-access permission it needed.
- **G-Force**: the G screen. A large friction circle (felt-force convention: braking pushes the
  dot up) showing your **grip shape** (the convex outline around the most G reached in every
  direction this drive), a cloud of every point driven, quarter-G rings and axis maxima.
  Readouts for lateral, longitudinal and total G **hold each peak for 1.5 s** so they can be read
  at a glance (or show live values). Total shows how much of your best G you're using. Maxima for
  brake, accel, left and right (with reset), **last corner** (peak lateral G, direction, slowest
  speed) and **last braking zone** (peak G, from/to speed). Until 2.0 it also had a **30-second
  graph** with lateral and longitudinal lanes, now the G GRAPH widget. Readings are lightly smoothed and capped at 1.8 g so a pothole or one noisy
  fix can't set a record.
- **Metrics** (after the GT-R's driving page): accelerator and braking meters as LED stacks with
  session-max markers, and a 240-degree steering dial showing turn rate (°/s) with the corner
  radius (r = v²/a) and a centre-zero lateral G bar. Without pedal or steering sensors the
  meters show what the inputs achieve: G and rotation.
- **Track**: live map (rotated to fill the screen once a lap exists) with the line colored by
  braking/throttle/cornering, the best lap as a ghost, timing lines and the car. Running lap clock,
  live delta (big, green/red; the LED strip grows from the center), predicted lap, best/last, sectors.
  Pop-up after each lap ("NEW BEST", "SESSION BEST" or +0.42).
- **Timers**: arms itself when you stop ("ARMED"), runs on launch, interpolates every target between
  GPS fixes. Last and best for each, recent runs, honest accuracy note (about ±0.3 s at 1 Hz).
  **Rolling times** (30–70, 40–60, 50–70, 60–100 mph) are timed inside any continuous pull: the
  pull ends on a lift (2 mph below its best speed) or a flat spot longer than a gear change, and
  pulls averaging under 0.15 g aren't recorded.
- **Log**: every drive saved automatically. Replay with a scrubber and play button, per-lap
  highlight, **G circle at the cursor** (with that lap's grip shape), a **data-logger trace**
  (lateral and longitudinal G, plus boost and RPM with a log attached) that scrubs on touch, a
  lap table with time, **peak and average cornering G** and deltas, **place or move start/finish
  after the fact**, export to GPX/CSV (Download/Apex), delete.
- **Corners** (Log): the best lap's corners are found from lateral G (on above 0.25 g, off below
  0.12 g, the same rules as the G screen's "last corner"; same-direction corners under 25 m apart
  merge into one), then numbered from the line. Every other lap is matched onto the best lap's line
  by position, so a corner is the same stretch of road on every lap. Each corner owns half the
  straight before and after it, so a lap's corner times add up exactly to its lap time. For each
  lap and corner the table shows peak G, minimum speed (the apex), speed in and out, and the time
  against the fastest lap there (**IDEAL LAP** = all the fastest corners added up). G labels sit
  at each apex on the map. Drives without laps list their 30 hardest corners.
- **Compare** (Log): a lap against the session's best, resampled every 4 m along the best lap:
  speed (best in purple), the running gap and lateral G, with corner numbers along the top. The
  map shows both cars at the same distance. **Where the time went** has one bar per corner. Tested
  against the simulator's exact times: the gap is within 40 ms anywhere on the lap at 10 Hz.
- **Records** (Log): each finished drive is summarised once into `records.json`: grip shape, its
  G and speed bests with where they happened, timed runs, and a thinned route (at most 240 points)
  for mini maps. Records are the best across real drives (demo drives only while there are none).
  G is cleaned exactly as on the G screen, so a record always matches a maximum you could have
  seen live. The grip-shape card draws the all-time shape with your first and latest drives over
  it, and a sparkline of peak G per drive.
- **Voice**: Android text-to-speech on the navigation-guidance stream, asking other audio to duck
  while it talks. Lap times, new bests and deltas (LAPS), plus drag, braking and rolling times (ALL).
  The phrases are written for speech: "Lap 3. 1 23.4. Plus 0.42." The same quiet rules as the
  pop-ups apply, so rolling times during a launch or on track aren't read out. The greeting
  ("Hello, Chris.") is spoken as the GPS locks on, at the same moment as the sweep. It has its own
  switch and name in Setup, separate from the callouts.
- **Accessport logs**: pick the datalog CSV with the system file picker. It's parsed by column
  name (any monitor layout), then lined up with the drive by matching its Vehicle Speed to GPS
  speed: every offset is scored (1 s steps, then 0.05 s) with a fitted speed scale, so a speed
  sensor that reads a few percent off still matches. It's rejected if the best match is poor or
  the overlap has no real driving in it. The original CSV and the offset are stored with the
  drive. The replay shows boost, RPM, throttle, gear, coolant and intake temps, feedback knock
  (red when timing is pulled) and DAM (amber/red when it drops).
- **Setup**: units, LED strip mode, night mode, demo drive (1 Hz / 10 Hz), drag-timer rollout,
  delta reference, motion sensor status/reset, full screen, saved tracks, storage, exit.

Layout is drawn on a 1280x720 design canvas and scaled, so it looks the same on 1024x600,
1280x720 (any density) and wide 1920x720 units.

---

## 3. How it works

```
GPS (LocationManager, every fix)   Accelerometer (optional)   Demo simulator
              \                         |                        /
               +-------------> TelemetryEngine (pure Kotlin) <--+
                                |  GpsDynamics   -> G from GPS
                                |  ImuAligner    -> car-frame G from a tilted unit
                                |  ZoneClassifier-> brake / throttle / corner / coast
                                |  LapTimer      -> gates, laps, sectors
                                |  DeltaTracker  -> live delta, predicted lap
                                |  PerfTimer     -> drag + braking timers
                                |  RollingTimer  -> 30-70, 40-60, 50-70, 60-100 mph pulls
                                |  GStats        -> peak hold, grip shape, corners, braking, trace
                                |  ClimbTracker  -> climb rate, road gradient
                                |  BrakeHeat     -> how hot the brakes look (estimated)
                                |  CoDriver      -> bends ahead, on roads it remembers
                                |  HeldG         -> the most G kept up, by how long
                                |  CornerTracer  -> the G's path through a corner
                                |  WaterCup, CoolDown, TiltTracker, BreakTimer, SpeedAlarm
                                |
  Tyre sensors (Bluetooth adverts) -> TpmsDecoder -> TyreMonitor (wheels, cold, leaks), beside the engine
                                |  TripComputer  -> distance, times, peaks
                                v
        EngineHost (Android): drive start/stop, storage, tracks, pop-ups, night mode
                                v
                 Compose UI (DashState snapshot + map model)
```

- **Drives** start when you pass ~5 mph (including the 30 s before, so a standing start is captured)
  and end after 20 min parked or 10 min without GPS (car off). Drives under 300 m with no laps or
  runs are discarded.
- **Storage**: `files/sessions/<id>/samples.bin` (28 bytes per fix, append-only; readable to the
  last full record after a power cut) + `meta.json` checkpointed every 30 s. Tracks in
  `files/tracks/tracks.json`, with each track's best lap kept for cross-session delta.
- **Night mode**: solar elevation from GPS position and time; switches below -2 deg (dusk). The
  SUNSET widget finds the next sunset or sunrise by stepping forward 10 minutes at a time to where
  the sun's top edge crosses the horizon (-0.833 deg, allowing for refraction), then halving the
  step to within 15 s.
- **Climb** (widget): GPS altitude wanders by metres from fix to fix, so climb rate and gradient
  are least-squares slopes over the last 12 s: altitude against time, and against distance
  driven. The gradient waits for 40 m of road, and both are labelled approximate.

- **Co-driver**: every road you've driven is kept as a web of points about 8 m apart or more, each with its heading and the point
  that follows (`RoadMemory`, `roads.bin`, about 11 bytes a point).
  - *Learning* (`RoadLearner`): a drive is followed along the roads already known, and only new stretches are added, so a
    commute is stored once. Leaving a known road marks a fork. A wander to the side that comes back (another lane, GPS bouncing
    off a canyon wall) is thrown away. Each direction is its own road, and turning round starts a new one: joined on, the way back
    would be a hairpin that isn't there the next time you drive on past.
  - *Finding the car* (`RoadTracker`): two fixes in a row have to agree with a remembered road (within 14 m and 22 deg), so a
    crossing or a road alongside doesn't count. Then it follows that road.
  - *Bends* (`BendFinder`): the heading is read every 5 m, smoothed over 10 m either way, and its rate of change is the curve. A
    bend is graded by the radius it drives like: its tightest 15 m, plus what you gain by using 1.5 m of your lane, which
    straightens a kink but not a hairpin. The steps (20, 40, 70, 115, 190, 350 m) are evenly spaced in comfortable speed.
  - *Checked* on 40 made-up mountain roads with 400 bends, learned on one drive and called on another with a few metres of GPS
    error each time: none missed or called the wrong way, 4% one grade out.
  - *Calling*: about 6 s ahead, if at the speed you're doing the bend would take more than 0.14 G. One that wouldn't is looked at again
    on every fix until it's 2 s off, so speeding up towards a bend still gets it called, and a gentle bend can't hide a sharp one after it.
  - It stops at a fork. Just past one, the ways out start close together, so it shows nothing further until a fix fits one closely
    (within 10 m and 15 deg) or the car is 45 m on. It says nothing about speed.
- **Held G**: for each length of time, the highest G the car never dropped below for that long. Best-ever comes from saved drives.
  Those from before 1.9 are worked out from their recorded points, once a second, so they can flatter a little next to a motion sensor.
- **Water cup**: two damped springs (the same as LIQUID G's) driven by the G. A steady lean counts for 55% and the swing on top in
  full, so it's sudden changes that spill. It starts to at half a G and holds a little more as it empties.
- **Tilt**: at rest the sensor reads gravity. On the move it reads the car's acceleration too, so GPS's version of that is taken off, a second
  at a time. Level is the average of the places you stop, or wherever you last tapped SET LEVEL. GPS takes a second or so to see the car
  move off, so the last 1.5 s of each stop are left out (they may hold the pull-away), and so is where a drive starts. The motion
  sensor's own sense of up, for G-force, holds back the same way: a hard launch taken for gravity would tip it 20 degrees.
- **Tyres** (`core/tyres`): Bluetooth valve-cap sensors, read from their adverts with a filtered scan (so Android keeps it going with
  the screen off), only while a page has a tyre widget or Setup is open. Nothing pairs.
  - *Formats* (`TpmsDecoder`): TPMSII, manufacturer ID 0x0100 with 16 bytes (address, pressure in Pa and temperature in 0.01 °C as
    little-endian int32, battery %, fast-leak flag); SYTPMS/"BR", service 0x27A5 with 7 bytes (status, battery in 0.1 V, °C, absolute
    pressure in 0.1 psi big-endian, checksum), of which Android hands over the first two as the manufacturer ID. Layouts from the
    open-source decoders bkbilly/tpms_ble and andi38's BR captures.
  - *Which wheel*: FIND waits up to 2 minutes for a sensor whose pressure changes by 7 kPa (about 1 psi), or a new one reading under 20 kPa
    (just unscrewed). That wheel then stays quiet for 90 s while the cap goes back on.
  - *Cold*: a tyre standing for 45 minutes is cold. Its first reading in the first 5 minutes of a drive still counts (the caps only send
    when the pressure changes, or every so often). The time the car last moved is saved every 2 minutes while moving, since switching off
    can stop Apex without warning, and a gap of 30 s in the GPS counts as stopped.
  - *Slow leak*: each tyre's cold pressure, brought to 20 °C by the gas law (absolute pressure goes with absolute temperature), against
    the same after it was last pumped up (a rise of 7 kPa). Losing 10 kPa more than the median of the others is a slow leak.
  - *Warnings*: losing air is a 20 kPa drop within 3 minutes, or the sensor's own flag. LOW and HIGH clear 5 kPa back the right side.
    All but a slow leak wait until the car moves, since a cap off its valve at the pump reads nothing.
- **Turbo timer**: power per kilogram from acceleration, gradient, drag and rolling resistance. Anything over 25 W/kg heats the turbo,
  and it cools with a 60 s time constant. Flat out it asks for 90 s.
- **Gears** (`GearFit`): in gear, engine speed over road speed is a constant for each gear, so a log bunches up around one value per gear.
  Gears the log doesn't use are filled in if the ones it does match a WRX five-speed's steps to within 1.6%, and are marked with a ~.
- **Time slip**: the same clock as the drag timer. With a motion sensor the launch is timed from the push it feels, which also sharpens
  the drag timer. From GPS alone the reaction time only shows tenths.

## 4. Accuracy you can expect

| | Built-in GPS (1 Hz) | 10 Hz+ Bluetooth GPS |
|---|---|---|
| Lap time | about ±0.1-0.2 s | about ±0.02-0.05 s |
| 0-60 / 1/4 mile | about ±0.3 s | about ±0.05 s |
| G-force (no motion sensor) | updates once per second, smoothed | 10x smoother |
| Map line | smoothed between points | detailed |

## 5. Code map

```
app/src/main/java/com/apexdash/
  core/        pure Kotlin, unit-tested: geo, model, physics, motion, gforce, road, gears, laps, perf, trip, sun, storage, sim, engine, aplog,
               analysis (corners, lap compare, records), voice (callout wording), tyres (sensor formats, tyre monitor, demo sensors)
  data/        settings, sessions, tracks, drag results, remembered roads, export
  sensors/     GPS, accelerometer, head unit temperature, tyre sensors (Bluetooth scan), demo source
  service/     EngineHost (orchestration) + foreground TelemetryService
  ui/          theme + skins, components (LED bar, G circle, dials, compass, map, sectors), screens + widgets
app/src/test/  engine tests against simulator ground truth + Paparazzi screenshots of every screen
```

## 6. Roadmap

1. Native Bluetooth GPS: NMEA over SPP (Garmin GLO 2, XGPS160, Qstarz) and RaceBox Mini BLE (25 Hz + IMU).
2. Optional live engine data from an OBD-II BLE dongle (boost, RPM, coolant, throttle, gear) shown as extra tiles. Needs a splitter while the Accessport is plugged in. (Accessport logs can already be added after a drive.)
3. Reorder, hide and add profiles.
4. Offline speed limits from a map file, and bends on roads you haven't driven yet from the same map.
5. Track rename, compare against the all-time best lap from an earlier session, auto-launch when the head unit wakes, a floating G meter over Maps.
