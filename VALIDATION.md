# CricLabs 0.41.0 · Adaptive framing

Start and resume fit the actual preview. Manual realignment can refit an existing crop. A confirmed change in camera position can widen the view once when the subject is lost. A second crop needs a stable target. Movement checks operate during warmup, with faster sampling while the view is changing. The delivery protection interval and movement lock remain in place.

All 37 offline suites passed. Tests include handheld jitter, interrupted checks, stale previews, fast remount detection, a delayed batter, camera limits above and below 4×, crop reprojection and reopening the view only after checking three regions.

Two preview-only Pixel 10 runs at 120 fps selected 2.41× and 2.10×. Camera confirmation took 267 ms and 252 ms after the crop requests. Subject acquisition took 3.61 s and 8.06 s from preview readiness. Clip readiness also requires refilling the rolling buffer. No video or audio was saved. After those runs the later search cadence was changed to wait between complete sweeps, with 470 ms of scheduled delays per sweep plus frame sampling and inference. Live acquisition time with that last adjustment remains unmeasured.

The final build passed controlled tests on the Pixel. Synthetic changing perimeter frames triggered a rescan decision in 960 ms. Generated wicket frames tested full-view recovery, remaining wide for a close wicket and a 2.53× fit for a distant wicket. A physical relocation in a live nets session still needs validation. The installed APK matched the local SHA-256. The temporary helper was removed.

# CricLabs 0.40.0 · Pitch orientation and Pixel 10 checks

The striker is at the upper popping crease, 13% of a rope radius above center. Straight has 1.13 radii of space and Behind has 0.87. The boundary still represents the session distance along each ray. The ground, shot paths, fielders, taps and animated cards share this geometry. The sector margin keeps square shots clear of Point and Square leg. The single-session highlight picker includes flight and region, and empty practice charts explain how to populate them.

## What passed

* All 37 offline JVM suites passed. The geometry test covers 360 bearings, right-handed, left-handed and unspecified batting hands, boundary intersections, distances beyond the rope and inverse placement. Highlight tests cover selected labels, saved flight changes and previous selection snapshots.
* The signed APK was installed in place on a Pixel 10. SHA-256 matched the local APK. The manifest requests only camera and microphone permissions. The temporary test helper was uninstalled and CricLabs cold-launched successfully.
* The rear camera recorded a 2.16 second silent manual guest clip in a separate cache directory. The test paused, resumed, finished, waited for the analysis queue to clear, decoded a frame and verified playback advanced in the app.
* The UI test exercised 39 screens, dialogs and layout states at the device's current settings. It checked for ellipsized or vertically clipped text. Coverage included first-run camera setup, Home, Settings, Storage, camera guidance, Accuracy, session management, both highlight pickers, playback selection, scorecard, saved fields, replay, technique, frame and contact review, score and shot editors, session setup, wicket alignment, capture help, batter, field and ball choices, capture states, diagnostic review, field test and match verification. Delete prompts were cancelled. Some states were opened directly with test data.
* Practice overview used 15 generated deliveries. The checks exercised all five run filters, the ball picker, narrow cards, tapping and dragging with both batting hands, power edits at 0 and 84, cancelling 100, Auto, undo and a flight change.
* Two generated clips ran through the production MP4 exporter. The silent 720 × 1280 AVC file ran for 8.6 seconds with 69 frames per card. The paths extended outwards at sampled frames 4, 15 and 28. The decoded cards showed a solid four with a filled dot and a dashed six with an open ring. The test checked the clip segments and both outcomes before clearing the test cache.

## Limits

The active profile showed zero practice sessions when checked after the in-place update. The previous 25 shots were unavailable for this run. No cause was established. The session storage implementation matches 0.39.0. The preview graphics use synthetic deliveries. This run did not validate automatic detection against a live batter, every permission and error state, or the Android document picker's save destination.

# CricLabs 0.39.0 · Shot review and wagon wheel

The Pixel 10 installation matched the signed APK by SHA-256. The APK requests camera and microphone permissions only. All 37 offline JVM suites passed. Geometry tests check that lofted marks and animated prefixes stay on the stored direction, including mirrored batting views. Metric tests separate personal ratings from estimates and marker-only observations, handle missing values and retain explicit zero ratings.

A temporary signed test helper checked native Android views offscreen and then repeated the checks with the Pixel unlocked. The live 1080-pixel overview chart, metrics cards and sample editor renders matched the offscreen previews byte for byte. The overview showed 25 plotted shots. The helper toggled and reset all five filters, opened the ball picker and checked a narrow 240 dp layout. I inspected the rendered chart, grouped cards and editor. The chart and overview previews use local practice results. The editor preview uses a disposable fixture.

In the fixture the test dragged power to 84 and verified the saved rating after reading it back. It saved zero, cancelled a change to 100, returned to automatic power, undid the edit and changed flight. The test independently verified that Auto restored a supplied estimate. The existing personal edits were unchanged. The test helper was removed and CricLabs relaunched. No new practice video, camera capture or exported highlight video was needed.

# CricLabs 0.38.0 · Frame-by-frame review and wagon wheel

The Pixel 10 processed one practice session with 25 silent videos recorded at about 120 fps. An independent MP4 sample count agreed with every decoder count, first and last presentation time, and count of unique timestamps. All 15,510 samples produced frames, tracker diagnostics and MoveNet inference calls. The tracker can reject a frame as a motion baseline, scene change or ambiguous observation. Up to 255 accepted poses are stored per delivery. The full pass took roughly 28 minutes on this device.

A second scale check revisited the swing window for four unresolved deliveries using the freshly decoded ball and bat tracks. The alternate view supported three additional paths. For one of these the blade gave a peak speed but no bearing. Wrist displacement supported direction within 100 ms of that peak. The final application was installed over the earlier build, and the wheel was checked again using the persisted results. All videos retained their file sizes and modification times, and the original review edit was preserved.

The final wheel had 24 projected directions, up from 17. Seven of the original eight gaps were filled. Of the original 17 directions, ten remained in the same sector and seven changed. One delivery remained unplaced. There were 23 automatic scores, one manual score and one unscored clip. Sixteen clips had a swing peak relative to the capture marker. One timing rating was supplied by the batter. The recordings provided no confirmed contact times. These counts measure coverage. Accuracy of impact, timing, shot family, power and direction still requires labelled reference data. Footage with cuts, foreground players or a very small batter is especially uncertain.

All 37 offline JVM suites passed, including tests for dense pose retention, subject cropping, partial occlusion, competing peaks, orientation and contact refinement near a velocity change. A native Android check opened Practice overview from Home, exercised and reset every run filter, and rendered the attached 1080-pixel chart. The installed APK matched the release SHA-256 and requests only camera and microphone permissions. The temporary test package was uninstalled and CricLabs relaunched.

# CricLabs 0.37.0 · Runs, shot paths and capture recovery

All 37 offline JVM suites passed. The Pixel 10 installation matched the signed APK by SHA-256. The APK requests only camera and microphone permissions.

The current library contained one session with 25 videos. Recomputing from stored measurements on the phone gave 24 runs across 18 scored deliveries. Seventeen paths used swing projections. One existing manual score had no placement. Seven more deliveries lacked sufficient evidence. Five projected paths were recovered by checking wrist and elbow motion together. Eight clips had a swing peak relative to the capture marker and one had a timing rating. No contact was verified in this set. These numbers measure coverage. Labelled deliveries are required to measure accuracy.

Native tests verified Home, overview, the eight-ball missing path picker, scorecard, all 25 replay panels and both highlight pickers. An isolated two-clip test verified rename persistence, progress without intermediate view replacement, corrected scores and a 16.6-second silent portrait MP4 with ground and lofted paths. The generated video was decoded on the Pixel and discarded. The temporary helper and test copies were removed. Personal recordings and edits were preserved.

Synthetic tests covered rapid rearming, duplicate rejection, handedness, arm motion across gaps, contact from a tracked ball turn, scoring and manual corrections. Faster readiness still needs a live nets trial.

# CricLabs 0.36.0 · Swing-based direction, timing and power

All 37 offline suites passed. Tests covered mirrored swings, handedness, camera translation, isolated and missing poses, stationary blade tracks, ambiguous peaks, saved corrections, run totals and match isolation. The Pixel 10 installation matched the delivered APK by SHA-256. The APK still requests only camera and microphone permissions.

## Device verification

The device decoded all 31 original clips across five sessions with the existing video pipeline. The new build applied those observations through guarded refresh and loaded them back from storage. Recording sizes and modification times, user corrections, field histories, cleared entries and extras were checked. The temporary device cache and signed test helper were removed and the app reopened.

* 14 clips supported broad estimated swing directions. The wheel grouped seven straight, four toward cover, two toward point and one toward midwicket.
* 19 clips supported a swing power index. 11 had a distinct peak relative to the capture marker. 29 had enough movement for an effort band. All of these readings used hip-relative wrist motion. No blade path passed the consistency checks on this set.
* No clip had a confirmed contact frame or a measured endpoint. Automatic contact ratings remained empty. The 26 simulated runs stayed separate from confirmed scores.
* Native checks drew the Home wheel, overview and session wheels and verified the gold rays, filtering and reset. The sector picker opened with replay entries. All five session cards and all 31 replay panels were checked against the recomputed results.

This is processing coverage. Direction assumes a bowler-end view. The projected swing and an independently suggested shot family can disagree. Neither reveals where the ball actually landed. There were no labelled landing positions or confirmed impact times to measure accuracy against.

# CricLabs 0.35.0 · Session results and per-ball analysis

All 37 offline JVM suites passed. The installed Pixel 10 APK matched the delivered APK by SHA-256 and launched successfully after cleanup. The APK requests camera and microphone access only.

## Pixel 10 checks

* Reprocessed 31 MP4 clips across five practice sessions on the phone. A temporary instrumentation helper staged fresh decoder results, checked the recordings against their file sizes and modification times and applied results through the app's guarded refresh path. Saved scores, edits, cleared values and extras were preserved. Reopening the store confirmed 31 saved analyses. The staging cache and helper were removed.
* Verified Home, practice overview, session review and replay. There were 26 simulated runs across 19 clips, with no confirmed scores. The latest session had 12 simulated runs across seven of nine clips. A swing simulation assumes contact. It cannot verify actual runs.
* 28 clips had usable wrist motion for swing effort. Three lacked stable motion. No clip supported a reliable outgoing trajectory, power from ball speed, automatic timing or flight. Run mix shows available results while the wagon wheel has no plotted directions.
* In an isolated test session, saved a shot at 50° and 35 m, verified the wheel replaced Run mix and checked that reanalysis preserved the result. No test shot was added to personal sessions.

These checks measure processing coverage and persistence. There were no ground-truth labels for accuracy testing.

# CricLabs 0.34.0 · Delivery separation and automatic framing

The offline build passed all 37 JVM suites. The installed Pixel 10 APK matched the delivered file by SHA-256. The app launched after the update with all five sessions and 31 clips intact. The APK requests only camera and microphone access.

## Observations and limits

A 142.54-second 120 fps phone recording of cricket video playback contained 29 visually identified batting actions. The original session saved nine clips and changed zoom ten times. Its event log included one skipped swing during camera warmup. A single saved clip had its marker between two actions. Several clips started on a prior follow-through.

The comparison used 2,281 MoveNet samples from that full recording at about 16 Hz and one-to-one matching against approximate visible stroke times. The first 19 actions informed detector changes. The final ten were evaluated with frozen settings. The full recording had already been viewed. This is a same-recording comparison, with no independent live accuracy claim.

| Replay measure | 0.33 | 0.34 |
|---|---:|---:|
| First 19 actions within 1 s | 6 | 19 |
| Last 10 actions within 1 s | 3 | 8 |
| All actions within 1 s | 9 | 27 |
| All actions within 0.5 s | 7 | 24 |
| Unmatched triggers at 1 s | 0 | 0 |

The earlier live capture and earlier replay both produced nine triggers at different times. Reduced pose cadence affected results. At 12 Hz the revised detector matched 22–24 actions, and at 8 Hz it matched 15–17 depending on sampling phase. A 120 fps encoder does not guarantee pose inference at 16 Hz.

## Pixel checks

* The instrumented app replayed saved pose observations through the new stance matcher and delivery gate. All 27 marks passed. The test read the actual encoded video, applied the production buffer and adjacent-swing start selection and wrote temporary MP4s with the app writer. Each of 26 complete clips decoded in portrait at its analysis marker and included exactly one reference action. The last mark had only about half a second remaining. It was excluded from the complete-clip count. The harness also ran the offline clip analyzer and verified a score correction after reopening.
* A separate camera-only app using the same framing code requested 120 fps. It automatically made one 1.70× crop and saved a programmatically marked silent clip. The 4.599 s clip had 551 frames, 119.8 fps and portrait rotation. The mean absolute green-channel difference between the preview and decoded frame was 5.94/255 at 90 × 160. A saved pair from before the initial zoom also produced a 1.41× fit with a visible batter and no measured wicket. The physical test checked camera framing and saving, without a live swing-trigger test.
* The final build displayed a suggested sweep and a contact-frame action on a temporary session. The native dialog saved a changed stroke, timing and four runs, and the corrected total survived reopening. Test packages and test clips were removed.

## Shot review

The 22 earlier clips and nine newer clips had no established contact frame or verified runs. Some show the same underlying cricket footage at different scales. Swing size and speed can support a clearly labelled practice simulation only. The updated app withholds contact timing when only the capture marker is available. It checks for a low reach with a sustained crouch and a rising finish, and suppresses some weak classifications. Of the earlier 22 clips, 12 now have suggested families compared with 20 before. Independent human labels and real scoring evidence are still needed to measure recognition accuracy.

---

# CricLabs 0.33.0 · Portrait framing and shot review

All 37 offline JVM suites passed. The Pixel 10 installed APK matched the local build by SHA-256 and the main activity launched. Only camera and microphone permissions are requested. Existing sessions were preserved.

## Replay checks

All 22 clips in four existing sessions had local analysis. None had an existing virtual result. Twenty clips had enough wrist movement to display a possible shot family, marker-relative timing and simulated runs. Two had insufficient evidence. These counts measure estimate availability. No human-labelled reference established correct shots, actual contact times or runs.

A Pixel instrumentation check copied one analysis into a temporary session, accepted a simulation, saved corrections, reloaded the scorecard and reset it. A separate check invoked the native replay controls and edit dialog on the UI thread, saved Sweep, Late and 6, then verified the persisted values from a fresh session read. The test left user scores unchanged. This was a programmatic check of the controls, without a visual layout inspection of the final screen.

## Camera checks

A separate camera-only test app used the same capture, preview and framing code. The Pixel reported centred cropping. Both clips were encoded as 1920 × 1080 with a 90° rotation and decoded upright. The preview was compared with a decoded frame near the mark after downsampling both to 90 × 160.

| Rate | Framing | Zoom | Mean absolute green-channel difference out of 255 |
|---|---|---:|---:|
| 30 fps | Automatic | 1.41× | 2 |
| 120 fps | Test guide after inconclusive scan | 2.20× | 3 |

This checks the field of view on two short takes. Automatic recognition at 120 fps, physical rotation during a take and accuracy during live play remain unverified. Earlier saved footage also included frame pairs without a stable wicket or batter. Centring the batting end is important. Setup footage can remain wide in a full session backup. The test apps and clips were removed.

## Earlier releases

# CricLabs 0.32.0 · Delivery capture and clean replay

All 37 offline JVM suites passed. The installed APK matched the local build by SHA-256. The app requests camera and microphone access and has no network permission.

## What changed

- Automatic bowler mode checks a defensive block over two observations. It looks for a planted rear foot and coordinated movement of the other foot, the gloves and the elbow. A low lean needs evidence of extension to distinguish a drive from bending to take guard.
- A short gap between visible stances can extend the requested clip lead-in without relaxing the gate for a live trigger. The buffer can arm at 1.5 seconds. An automatic clip requests 3–5 seconds before the mark and 3 seconds after. Available history, encoder keyframes and memory limits affect the exact start.
- The original timing convention for older clips is preserved. Manual and backup controls remain available. Replay no longer draws joint, weight, ball or bat tracks over the video.

## Tests on a physical Pixel 10

The updated app retained three sessions and twelve original clips. Review opened the first two clips of the latest session, showed the automatic marker and technique controls, and returned to Home. The old tracking toggle was absent.

The local test read two full videos and one manually marked clip. The eleven automatic clips matched their parent recordings by encoded sample content. There were no gaps above 18 ms inside the matched clips at 120 fps. Only full videos provide a denominator for missed plays.

| Recording | Visible plays | Original session matches | Previous matcher replay | Updated matcher replay |
|---|---:|---:|---:|---:|
| Longer | 20 | 9 | 6 | 14 |
| Shorter | 9 | 1 | 7 | 7 |

These are calibration examples of cricket footage filmed on a display. Visible plays were annotated at quarter-second intervals. Each mark can match one play within one second. A final approach without a visible completed play was excluded. The earlier recordings were made with different app versions. The two matcher columns use the same pose input from 1.5 seconds onward and isolate the change to recognition. The previous matcher had one extra trigger in the longer example. Both updated replays had none. Eleven of the longer recording’s updated marks were within half a second.

The on-device replay decoded full-view footage, sampled MoveNet at about 16 Hz, and ran the installed matcher and delivery gate. The test drove the app’s encoded buffer and MP4 writer from saved video, then verified frame counts and decoded frames at the start, near the marker and close to the end. All 21 test clips passed playback checks. All 14 clips from the longer recording included setup through play. Five of seven from the shorter one included the initial setup and two opened with the batter already set. The comparison allows 125 ms of uncertainty in the start of the stance. Temporary outputs stayed separate from real sessions. The session inventory and capture logs were identical before and after the test, and the temporary instrumentation was uninstalled. This test does not exercise live camera scheduling, concurrent encoder pressure or a microphone. Changes to sampling cadence can change the results. A fresh live nets session with independent delivery counts is still needed.

See [recorded replay instructions](training/DELIVERY.md) for the local matcher comparison. No recordings, diagnostic extracts or private pose inputs are included in the source package.

## Previous release · 0.31.0 automatic capture

All 37 offline JVM suites passed. Coverage includes camera movement, timing, partial wickets, misleading vertical lines, brief pose loss and short strokes. The APK requests camera and microphone access and has no network permission.

## Pixel 10 checks

| Check | Result |
|---|---|
| Camera and recording | An isolated test build on the phone completed first-run setup, automatic nets with full video, Mark ball, pause, resume, a second mark, finish and review of both clips. The camera reported preview and video stabilization at 30 fps. The two recording segments contained 546 and 496 frames. |
| Existing capture logs | Both prior 120 fps sessions reported optical stabilization. One clip was triggered automatically and one was marked by hand. The logs showed repeated loss of the ready state. |
| Wicket detection | The installed detector compared pairs of frames 125 ms apart at 19 preselected candidate times across two recordings. Nine pairs agreed using the partial-wicket path. Visual inspection placed those guides near the batting stumps. The selection deliberately favored promising frames. This checks stability, not accuracy over all deliveries. |
| Update | Installed the signed release APK in place, verified its SHA-256 against the local build, and confirmed both pre-existing sessions and their clip counts. The two temporary test packages were removed. |

The isolated camera run preceded the final wicket smoothing, manual guide and hint changes. The final installed version showed two sessions and two balls on Home. The existing automatic clip opened in review with its swing label and returned to Home. The camera run tested recording and review using the manual backup in automatic mode. No live bowled delivery was presented to the phone.

## Controlled replay

A local replay used about 16 pose samples per second from one 57-second video with nine visually identified swings. With input from frame one, the previous matcher triggered three times near swings and the revised matcher triggered seven times. Omitting the initial 3.1 seconds to approximate buffer startup left eight later swings. The matchers flagged three and six, respectively. This test exercises pose matching only. The recording was used to tune the changes and appears to show footage on a screen. It cannot establish live accuracy, timing against ball contact or the benefit of stabilization.

## Next field check

Record a separate, uninterrupted nets session with a helper counting deliveries. Wait for **Ready** and include leaves, blocks, full strokes, practice swings and a partially hidden wicket. Compare automatic marks and clip timing against the full video, tally missed and duplicate clips, and check the guide after a small shake and a deliberate sustained move. Compare 30 and 120 fps at similar framing and lighting.

## Previous release · 0.30.0 handheld recording

The offline test suite contains 37 JVM suites. Synthetic frames cover small translations, slight roll, exposure changes, a central swing, brief and continuous panning, blocked views, dropped samples and a settled remount. Timing tests exercise the 4.5-second protection window, consecutive marks and pending saves.

## Pixel 10 camera check

A temporary camera-only test used the app’s rear-camera preview, encoder and rolling buffer. Frames were discarded in memory. No microphone or session storage was used. The camera reported these results after startup.

| Frame rate requested | Encoder rate observed | Camera stabilization reported |
|---|---|---|
| 30 fps | 30 fps | Preview and video |
| 60 fps | 60 fps | Optical |
| 120 fps | 120 fps | Optical |

The first high-speed check had no stabilization reading. After binding the callback to the submitting capture session, a 120 fps retest reported optical stabilization. The camera client closed and the test package was removed. These short checks establish supported capture modes on this phone. No recorded nets footage was used to measure shake reduction, wicket accuracy or long-term thermal performance.

## Field check

Use a helper to film at 30 fps while holding the phone. Mark a ball, briefly lower the camera, then return to the original view. Check that the guide remains in place. After the follow-through, move to a different, steady position for several seconds and check that a fresh scan starts. Repeat with **Recheck stumps after a large move** switched off to verify the guide stays locked. Compare the capture log with the clip.

# CricLabs 0.29.0 · Hands-free wicket setup

* The offline builder runs 36 JVM suites. Framing tests cover relative lens reach, missing camera data, off-centre stumps, headroom, the centre crop transform, frame agreement and clearing the old guide at a camera change.
* A local test with synthetic preview frames exercised the production scanner and simulated zoom requests, timeout acceptance, retry cancellation, three misses, manual selection, confirmation and shutdown. An accepted guide takes effect when its suggestion appeared. Rejected candidates are discarded.
* A temporary test app with no camera or microphone permission used the capture controls, live TextureView, wicket detector, placement editor and mount monitor on a Pixel 10. It rendered three posts, simulated the requested zoom and shifted the scene. The detector accepted after the timeout, offered the manual editor after two retries, showed Manual and Retry for a blank frame sequence and confirmed a new position after the mount monitor triggered. An early test tap before the confirmation button appeared had no effect. The test app was removed.
* Device camera metadata reported centre-only cropping. Zoom is bounded using relative physical focal length divided by sensor width and the supported zoom range. Android selects the actual lens. These tests did not measure physical lens switching, live per-frame crop accuracy, detection rates in real nets or sustained 60/120 fps performance.

## At the nets

Mount the phone with all three striker’s stumps visible. Check the guide at the initial position and after a small shift, and verify both clips retain their own alignment. Test Retry and Manual if the wrong end is proposed. Make sure a high backlift and both shoes fit the video. If the preview cannot include the batter and swing together, move the phone back and centre the batting end.

# CricLabs 0.28.0 · Capture review

The offline build runs all 35 JVM suites. The package is org.netpractice.app, version code 28. Android permissions are camera and microphone. No network permission is present.

## Checks for this release

| Scenario | Observed result |
|---|---|
| Automatic bowler mode with no person visible | Zero clips. The session stayed in the library with no increase in practice totals. |
| Full silent video with Pause and Resume | Two playable parts. Capture review identified no stance and sampled frame visibility and light. |
| Recover from the second part | Seeking to about four seconds produced one six-second clip marked Recovered from full video. The scorecard counted one delivery. The simulated scene stayed unscored. |
| Remove full video and log | The recovered delivery, replay and scorecard remained accessible. |
| Short manual Start ball and Stop ball with Clips only | Saved one clip. Capture review showed a log without a full video. |
| Mark ball while automatic capture was waiting for a stance | Saved one clip. Log showed mark tapped, accepted and clip saved. |
| App update | Existing sessions and event log reopened after installation over the prior test build. |
| Synthetic pose tests | Smaller visible batters, unstable ankle positions, overlapping feet, scaling changes, joint confidence and stored observations were exercised. |

UI tests used an Android 15 ARM64 emulator in airplane mode with a synthetic rear camera. They establish the recording and recovery flows only. No physical Pixel, live cricket, junior batting session or audible bowling machine was available for this run. The frame checks use a small sample and camera timestamps. They do not prove contact, user intent or a calibrated weight distribution. Camera interruptions, thermal limits, sustained storage throughput and real detection rates still need field testing.

## Short phone test

With permission, place a single batter in view from head to shoes. Start with full video on, check the recording indicator, then face three deliveries. Use Mark ball on the last. Finish and compare each contact in the video to the log and saved clips. Recover any missed ball once. Check that the replay marker is near contact. Recheck the wicket box and light before changing the detection setup. Remove the full recording and log when finished.

# CricLabs 0.27.0 · Wicket alignment and screen review

The offline builder ran all 34 JVM suites. The APK uses the existing signing certificate, requests camera and microphone only and contains no test footage. Its package is org.netpractice.app, version code 27.

## Wicket detection

* The detector looks for three upright lines with similar geometry, spacing and contrast. It declines ambiguous groups. The scanned frame has a longest side of at most 640 pixels.
* Tests cover bright, dark, noisy, slightly tilted and distant stumps, fences, missing or uneven posts, and invalid input. The editor tests cover legacy guides, all four corners, movement and minimum-sized boxes against image edges.
* A separate emulator test harness supplied a synthetic three-stump scene to the same TextureView editor. The automatic box covered the stumps and Save guide returned the expected normalized position. With the ordinary emulator camera, the main app showed the manual fallback. Moving, resizing, Undo, Save guide and cancelling Re-align were exercised. Undo restored a pixel-identical screenshot. The guide remained on replay.
* The tuning sample comprised 32 frames from eight supplied match recordings. The detector proposed the visible bowler-end wicket in eight frames and declined the other 24. It did not locate the striker’s wicket in this sample. These frames were used during development and do not establish an accuracy rate. Check the batting end on every suggestion.

## Android 15 emulator

Checked in airplane mode at 1080 × 2424, 420 dpi. Existing scores came from a separate test fixture, then the app was updated in place. Screen checks used the 0.27.0 builds during the review.

* First launch, batting hand, camera settings and camera guide. Home, storage, accuracy before and after verification, and the highlights selection screen.
* Practice totals and filtered wheel, replay and Back with retained filter, scorecard, video management and video selection. Changed a suggested match four to a dot. After restart the match showed 0/0 from 0.1 overs and the practice score stayed at 13.
* Ball and session options, field preview, preset selection, manual editor, changing 75 m to 55 m while retaining the ring. Manual recording, disabled calibration and options during recording, pause, resume, finish, analysis and replay. Checked the technique, review, delivery call, manual scoring and insufficient-data comparison screens.

* On the final release APK, saved a named field, checked that a duplicate required confirmation, and cancelled replacement. In Automatic mode the emulated camera correctly waited for a batter. Mark ball saved one clip. Finish returned to Home with eight balls, 1.2 overs and unchanged runs from the earlier scored deliveries.
* Android reported airplane mode on and the installed APK matched the release file byte for byte. The emulator crash log had no CricLabs crash entries. The test did not exercise a real automatic trigger, video export completion or every destructive action.

## Physical device

ADB did not list the Pixel 10 during this run. Pixel installation, all-screen device coverage, real-world wicket detection, batting motion, sound triggers and 60/120 fps capture still require a physical device check. The simulated camera cannot validate those conditions.

# CricLabs 0.26.0 · Practice overview and wicket guide

The offline build passed all 32 JVM test suites. The new suite checks personal session selection, edited shot labels, estimated and confirmed outcomes, mixed batting hands, boundary scaling, run filters, no-balls, wides and retained scores after video removal. The APK requests only camera and microphone permissions and uses the same signing certificate as 0.25.0.

## Pixel 10

Updated 0.25.0 in place and checked the empty Practice overview and Back navigation. After the final label alignment and empty-wheel changes, verified Android version code 26 and the installed APK against the release file by SHA-256. The phone had no personal sessions. The populated overview and guide checks below used an emulator.

## Android 15 emulator in airplane mode

Tested the main APK over a separate fixture installation seeded with synthetic video and known scores. The fixture is excluded from the release.

* One left-handed personal session and one match produced just the personal totals of 13 runs, 1.0 overs, six balls, one four, one six and one dismissal. Opening the mini wheel also opened the full screen.
* Checked each filter and tapped the active filter again to reset. Opened the four's replay and returned to the filtered overview. The rankings showed three drives, two sweeps and one leg glance. Tapping Drive listed its deliveries.
* Checked the guide at standard and 125% text size. All three buttons were at least 48 dp high, separated by 8 dp, with 16 dp side margins. At larger text size they stacked. Checked disabled controls before marking, placed three pins, undid the third, restored it, saved, reopened and cancelled without losing the guide.
* The emulator crash log contained no CricLabs crashes. The camera preview was simulated. These checks do not measure shot detection or calibration accuracy in real nets.

# CricLabs 0.25.0 · Session setup

The offline builder compiled the main Android app. All 31 local JVM suites passed. The signing certificate matches the earlier 0.23.0 APK. The only requested permissions are camera and microphone. Regression tests check that existing clip labels still load, an old target preference cannot tag a new recording, and an older session containing drill metadata remains manageable.

## Pixel 10

Updated the installed 0.23.0 package in place using the same application ID and signing key. Android reported version code 25. The New session screen showed the logo before CricLabs, a Session type group with Nets and Match verification, a Capture group with Manual and Automatic, and a Bowler type group with Bowler and Machine. Options appeared beside the batter and equipment summary. No shot drill control appeared. The phone reached the wicket calibration screen. Camera and recording tests below used a separate emulator to avoid adding practice footage to the phone.

## Android 15 emulator

The distributed APK was tested in airplane mode at 1080 × 2424 and 420 dpi. The launch animation was slowed down on the emulator for inspection. The logo and name shared the same centre line.

* Checked first use, batting hand and camera setup. Selected Match verification, Machine and Manual and checked their explanations. Switched back to Nets.
* Saved Ring through Options. The new-session preview opened with Ring selected. Cancelling a Deep field change kept Ring selected.
* Opened manual placement from Default, dragged the first fielder to Point at 90 degrees and 61 m and confirmed the custom preview. After Start Nets, the live editor still showed Point.
* Recorded a manual clip, stopped recording, paused, resumed and finished. Resume reopened capture directly. Home showed Repeat last setup.
* Opened Field test through Options, verified the observer instructions and returned to automatic Nets. The emulator crash log showed no CricLabs crash.

These are interface and workflow checks. They do not measure recognition accuracy in a real match or nets session.

# Phase 24 · Offline release checks

CricLabs 0.24.0 (24), package \`org.netpractice.app\`. All 31 local JVM suites passed using the offline builder. APK v2 and v3 signatures verified. The certificate matches the supplied 0.23.0 APK. The release requests camera and microphone permissions only. The build reports a deprecated window-insets API. This did not block compilation.

## Android 15 emulator in airplane mode

The test used an isolated Android emulator, an older 0.22.0 fixture with synthetic clips and known practice and match scores, and the production app code. Test-only fixture code and videos are absent from the supplied APK. The following checks span the Phase 24 builds.

| Flow | Observed result |
|---|---|
| Upgrade and setup | Existing sessions survived the update. The left-handed 75 m practice configuration opened from Repeat last setup. Alignment confirmation preceded marking. |
| Recovery | Recovered one buffered clip. A separate missed attempt increased the tally without adding a scored ball. The session showed two attempts and one recorded delivery. |
| Exclusion | Excluding the sole recorded delivery moved the practice ball count from seven to six. The session stayed visible and restoration returned the video with its favourite flag. |
| Score without footage | Placed a missed delivery at the end, marked it wide, then undid the call. It stayed reviewable without video or a fabricated prediction. |
| Composite match score | Four bat runs plus a height no-ball showed 4+NBH on replay, 5/0 and 0.0 overs in the match book, five pending calls and an unchanged virtual 13/1. Undo restored the original prediction. |
| Local playback | Selected balls 1 and 3. Playback advanced to 3, skipping 2 without exporting a movie. |
| Corrected event | Moved from frame 19 of 210 at 600 ms to frame 20 at 633 ms. The editor retained the new event and undo restored the original marker. |
| Storage | The storage panel displayed available capacity, a clip estimate and separate favourite and other video sizes. |

A final run installed the distributed APK with the Mac installer on the same isolated emulator with airplane mode enabled. It repeated setup, saved a buffered clip, verified a four on a height no-ball and confirmed 5/0 and 0.0 overs after a forced stop and cold launch. Android reported version code 24 and the crash log contained no CricLabs crashes.

## Automated regression coverage

* A controlled ten-delivery innings produced 25/1 from 16 bat runs and 9 extras, with seven legal deliveries. Cases include a non-striker run-out after two runs, height no-ball plus four, three wides, a no-ball with leg byes, a six and an all-run four. Independent score reconciliation, undo, legacy entries and video-only removal are tested.
* Session tests exercise an all-missed session after reopen, score-only insertion between clips, favourite protection, exclusion, restoration, independent undo and stale edit rejection.
* Field-test fixtures cover missing, duplicate, failed and unpaired saves, frozen guesses, independent contact references, timing metrics and CSV. Separate tests cover session splits, candidate eligibility, reset and profile isolation. These are controlled test inputs.
* The remaining suites cover camera timing, audio and stance logic, bounded retention, scoring, shot metrics, drills, field presets, calibration, overlays, highlights and storage.

## Outstanding field checks

The Pixel 10 was unavailable to ADB. No installation, launch or sensor measurements on the phone are claimed. A virtual camera and test fixtures cannot establish on-device frame rate, battery use, actual release or impact detection, or cricket accuracy. The Android checks sampled key paths. The full drill, custom preset, cross-session comparison and held-out evaluation interfaces still need physical testing.

For a real-device trial, update in place, confirm earlier sessions, repeat setup and check alignment. Run separate bowler and machine field tests under varied lighting and background noise. Keep an independent count and scorebook. Label shots and mark contact where visible before revealing predictions. Compare missed and duplicate saves, timing errors, shot coverage and legal totals. Collect two later personal practice sessions separately for held-out learning. Never mix that sample with training labels.

# Phase 23 · Wagon-wheel filters and delivery calls

All 29 JVM suites passed. The signed 0.23.0 APK was installed over a test build with controlled sessions on Android 15 in airplane mode. No physical handset was connected.

* A six-ball practice session contained a dot, two scoring shots between one and three runs, a four, a six and a wicket. Each of the five colour buttons showed the expected count. Pressing the active filter again restored all six. The left-handed four went to the right of the wheel. On the session scorecard the sixes filter showed the straight six.
* Marking the original four wide and the six a height no-ball changed 13 bat runs to 9, preserved the wicket, recorded two extras and reduced 1.0 overs to 0.4. The wide disappeared from the five plotted shots. The six stayed visible. The app kept the results after a cold restart.
* In a separate match session the height no-ball was logged as an extra with zero legal balls. Its virtual estimate stayed independent of the practice totals. Automated checks cover generic no-balls, restoring a legal call, delayed analysis, retained scores after video deletion and highlight metadata.
* Both new calls require a human decision. No automated umpiring or independent field accuracy measurement was part of these tests.

See [product status](PRODUCT-STATUS.md) for remaining work.

# Phase 22 · Field testing and highlights

CricLabs 0.22.0 passed 28 local test suites. The Android app retains the original application ID and development signer. The build checks for camera and microphone permissions only. The emulator ran Android 15 in airplane mode. A separate test build of 0.21.0 created local practice sessions, synthetic test videos and a controlled test log. The update used the normal 0.22.0 application. Test setup code, recordings and signing material are excluded from the distribution.

## Observations and shot labels

* In the live emulator camera view, one touch and a volume key logged two deliveries. After pausing and resuming, a third tap logged another delivery. The camera had no batter to follow. All three appeared as misses, zero clips were recorded, and a saved Drive label survived the next app update. The history excluded the field test from the two regular sessions. Cancelling deletion kept the test, and confirming deletion removed it.
* A known log paired three observed deliveries with three saved clips. Two deliveries matched. One delivery was missed and one had a duplicate recording. One expected shot matched and one differed. Median observer-to-trigger delay was 180 ms and median trigger-to-save time was 3000 ms. All eight values matched the exported CSV. These controlled values check accounting, not detector performance.
* Automated tests cover the inclusive pairing limit and an event just outside it, unpaired clips, failures, interrupted writes, unknown or pending predictions, score retention after video removal and safe deletion. Match shots and field-test labels have separate storage. No practice totals are derived from field tests.

## Highlights and wheel

The emulator exported two chosen clips across sessions and all seven available clips. The source patterns were 1.2 seconds at 30 fps portrait or 60 fps landscape. Each was followed by a 2.3 second animated outcome. Decoding returned 210 and 735 frames respectively at 720 × 1280, 30 fps, without audio. The first selected shot was a right-handed six straight down, the second a left-handed four to the right. The all-clips output also showed right-handed off-side shots to the left. Checked the saved scorecard wheel, coloured key, home totals, mixed batting hands and multi-select controls on Android.

The first experimental surface renderer yielded corrupted output on the emulator. The shipped implementation decodes explicit video planes, draws the wheel in a software bitmap and writes full frames to a local AVC encoder. It does not read or record the phone display.

## What still needs a phone

The emulator cannot establish real-world precision, microphone timing, thermal performance or export speed on a particular handset. For a real test, note the phone, lens, lighting and bowling setup. Run **New session → Field test** and ask an observer to mark every delivery at the batter. Log only after calibration, separate deliveries by at least three seconds, label the strokes, and export after analysis finishes. Compare with independent notes and record any extra or missed observer taps. Try a short highlights export before combining a long session.

# Phase 21 · Offline field test record

## Automatic human-bowler detection

We compared 0.20 and 0.21 on the same five video sequences. The [sources, visual markers, individual counts and rerun commands](training/DELIVERY.md) document the exact inputs. The reference was a visible swing after warm-up, with one match allowed per marker within ±500 ms. This is a test of the continuous matcher and does not count every delivery, miss or leave.

The first 8 Hz sampling schedule matched 4 of 41 marked swings in the old matcher and 24 of 41 in this release. Both had zero unmatched triggers on that schedule. Across five schedules, the counts were 18 → 107 matches and 1 → 7 unmatched triggers. The schedules reuse the same 41 swings. Two similar, deliberately framed drills account for all improvements. The timings and videos informed development. This is calibration evidence, not an independent estimate of on-phone performance.

## Bowling-machine audio

| Input | 0.20 paired impacts | 0.21 paired impacts | Click-only matches before → after |
|---|---:|---:|---:|
| Synthetic releases and impacts | 10/10 | 10/10 | 2/2 → 2/2 |
| Synthetic releases and impacts with synthetic motor hum | 0/10 | 8/10 | 0/2 → 1/2 |
| Generated events over recorded nets ambience | 7/10 | 7/10 | 1/2 → 1/2 |

A pair had to match within 25 ms. The mixed track produced four mismatches in timing or event type in each version. The unmodified 42.37 s [human-bowled nets recording by OroborosNZ, CC0](https://freesound.org/people/OroborosNZ/sounds/141249/) yielded no machine marks in either version. The two short original practice clips also yielded no machine marks. A verified recording of an actual machine release and the corresponding impact was unavailable. These controlled comparisons do not establish machine recall or precision.

Use the included JVM tests for the calibration ambiguity, hum and weak click checks. To inspect your own local 16 kHz signed little-endian mono PCM recording, compile the replay utility with the installed Kotlin compiler. Supply the three pairs of manually checked timestamps in milliseconds, release followed by impact. Without trial arguments the utility lists transients. The fixed labels exercise the classifier separately from trial selection.

```bash
app=app/src/main/java/org/netpractice/app
kotlinc "$app/ImpactDetection.kt" training/AudioReplay.kt -include-runtime -d audio-replay.jar
java -jar audio-replay.jar input.pcm
java -jar audio-replay.jar input.pcm calibration.pcm "$release1" "$hit1" "$release2" "$hit2" "$release3" "$hit3"
```

## Recognition and Android workflow

On three Pexels practice videos, 13 of 16 visually marked swing windows received a tentative cut-or-pull prediction. The remaining three swings and all 10 separated guard windows were unclassified in both versions. The [per-window results](training/results21.csv) use overlapping windows and repeated batters. They measure labelling frequency, not the correctness of each shot name. A nearby control at 45.10 s overlapped the 45.72 s swing and was excluded from the separated guards. Both versions fired there. Adding a synthetic late wrist outlier to an otherwise valid defensive hold caused the old recognizer to abstain and the new one to keep the block. No gain in exact shot naming was measured on unmodified footage.

Android 15 emulator checks in airplane mode used a separate fixture installation. Eight muted three-second windows were centred on the four previous side/front shot markers and four between-shot controls. Both versions of the Android decoder returned a defensive block, two cut-or-pull suggestions and one abstention for the four swings. All four controls were unclassified. In a separate recording-path test, preprocessed real frames from 3.0–17.5 s of 40799662 were fed to MoveNet while the video encoder used the emulator camera. The full wide frame produced no saves. With the fixed batter crop used for calibration, one automatic mark passed through the live gate and saved one clip for seven marked swings. This stress test uses controlled input and does not validate a physical camera. The footage, test injection and logging code are excluded from the delivered application.

The main app retained the test sessions during installation over 0.20. The wheel tests include all 360 whole-degree directions for right-handed, left-handed and missing-hand records. The emulator checked the four direction labels, mixed-hand sectors and a dragged left-side fielder at 90°. The Mac command exercised both install and test/build/update. The Android build verified camera and microphone permissions only. No physical Android phone was connected.

## CricLabs 0.20.0 · Phases 18–20

APK v2 and v3 signature verification passed. The application ID and signer match the main 0.17.0 build. The manifest requests camera and microphone only.

All 25 Kotlin/JVM suites passed, including storage, learned predictions, clip buffering, playback labels, corrections and field snapshots. The Android test used a local Android 15 ARM64 emulator with airplane mode enabled.

A separate test build populated local storage with generated six-second clips, tracks and known labels. The main application was installed over it without clearing storage. No seeder or test video is included in the delivered APK.

The initial practice score was 6/0. The virtual flight preview showed 4 → 6. The scorecard and home summary reached 8/0 and retained that score across a restart. Reset returned to Grounded and Undo restored Lofted. Verified match runs remained separate.

An accuracy table cell opened its verified match replay. A wagon-wheel sector opened the corrected practice ball. The scorecard opened a ball from the strip. Side-by-side stills loaded and the time offset changed. Repeating the Drive drill restored it on the next launch.

The emulated camera reached about 29 fps at a requested 30 fps. Pausing, resuming and finishing with an outstanding mark returned to a saved session. An early run duplicated two backup presses. The final build saved one clip when the same two-key sequence was repeated.

No physical phone, live cricket delivery, bowling machine or real microphone impact was tested in this release. The camera run used manual backup marks within Automatic mode. Accuracy and timing on real devices, particularly 60/120 fps and low light, remain unmeasured.

### Repeat the checks

Run `./build-offline.sh test` and `./build-offline.sh` using the local prerequisites in README.md. On a test phone in airplane mode, create a short personal drill and a separate verified match. Score a ground shot beyond the boundary with a clear path, then change its flight in Edit shot. Compare the preview, scorecard, replay and wheel before and after reopening the app. Test Undo on a new edit. Open a populated matrix cell and verify it leads to the right match. For capture checks, mark once with a volume key and once with the on-screen button within one second. Verify one clip is saved, then mark a later delivery and finish while saving.

# Phase 8 real-footage calibration

**Four of eight visually identified cross-bat swings prompted a tentative hand movement cue. None of eight between-swing markers prompted that cue.** No specific stroke family was confirmed in any of the 24 windows. This is a small calibration exercise, without a held-out player or coach labels. The results cannot establish an accuracy rate for general use.

## Method

A temporary local Android build used the same ClipDecoder, MoveNet, tracking, technique and session storage code as the app. It loaded muted H.264 clips cut around visual markers. The Android 15 emulator was in airplane mode. No videos or personal data are in the distribution. Each window ends three seconds after its marker and starts up to three seconds before. The analysis uses the central two seconds. This bypasses live delivery detection. Results depend on marker timing, crop and compression.

### Supplied match recordings

One window per file in the supplied order. The first five use estimated striker stump positions in 640 px crops at 30 fps, with partial occlusion. The final three look from behind the striker and were left uncalibrated. Screen controls and unrelated sections were excluded from analysis.

| Clip | Approximate marker in seconds | Observation |
|---|---:|---|
| sample 1 | 5.17 | Partial blade path |
| sample 2 | 8.37 | Insufficient evidence |
| sample 3 | 10.72 | Insufficient evidence |
| sample 4 | 3.08 | Partial blade path |
| sample 5 | 6.98 | Partial torso measurement |
| sample 6 | 2.47 | Insufficient evidence |
| sample 7 | 7.20 | Insufficient evidence |
| sample 8 | 4.70 | Partial knee measurement |

Both versions 0.7 and 0.8 abstained on all eight shot names. Other players overlap the striker. Pose identity and angle correctness cannot be verified from these measurements alone.

### Nets footage

Two public Pexels practice videos were selected for a consistent front view. Both show similar drills. No clear striker stumps were visible, so the virtual scoring path was deliberately left uncalibrated. The nearby spare stumps are unsuitable as a scale reference. For both videos use a 1440 px square crop at (1140, 450) on the 3840 × 2160 source, scaled to 640 px at 24 fps. Times below are seconds from the beginning. The controls are returns to guard or pauses within the same videos. Adjacent windows overlap.

| Source | Swing markers | Markers with cue | Control markers |
|---|---|---|---|
| [Pexels 40800361](https://www.pexels.com/video/intense-cricket-batting-practice-session-40800361/) | 2.86, 6.52, 11.00, 15.48 | 2.86, 11.00, 15.48 | 3.85, 7.54, 12.05, 16.46 |
| [Pexels 40799662](https://www.pexels.com/video/dynamic-cricket-batting-practice-in-outdoor-nets-40799662/) | 2.86, 6.58, 10.76, 14.00 | 14.00 | 3.85, 7.56, 11.65, 15.00 |

Version 0.7 had no wrist-based cue. The first prototype detected one of eight. The final version checks both gloves together, stable body scale and motion relative to the hips, and rejects hands rising back to guard. It detected four on the same examples. The replay cue asks the player to check the bat angle. It does not infer timing quality, a cut versus pull, flight, contact or runs. Four swings were missed. Joint visibility and frame timing remain limiting factors.

## Verification and remaining work

The offline build passed 13 JVM checks covering all six stroke families, weak tracks, mirrored movements, coaching, storage upgrades and capture/scoring regressions. The installable APK was tested separately with a manual camera mark on the emulator. To measure coaching quality, collect independently labelled clips from additional batters with clearly marked stumps, visible feet, isolated deliveries and no overlapping players. Have coaches label shot, contact and applicable advice independently before comparing against the frozen app. Report abstention separately from incorrect predictions. Test microphone activation, heat and sustained capture on physical hardware.

## Phase 12 offline workflow

All 16 JVM suites passed. On the Android 15 emulator in airplane mode, initial setup, manual recording, an unclassified shot, independent labeling, pausing and finishing worked. Deletion controls were absent for the paused session.

A temporary test APK copied an emulator recording five times and supplied controlled drive and two-run estimates. After three sweep and one-run corrections, the fourth suggestion became sweep and one run. It was accepted and the fifth deferred. A separate verified ball without a prediction counted toward coverage. The suggested matrix showed three drives and one sweep for the four verified sweeps. The original matrix showed four drives. These fixture counts test the workflow only.

Reinstalled the unmodified APK, selected balls 1 and 3, confirmed removal and restarted the process. Three videos remained, with five balls on the wagon wheel and the original score of 10/0. The dashboard, technique report and actual result survived. Confirming full deletion of a separate session left the five-ball session intact. Physical device camera performance and field accuracy of personalized suggestions remain unmeasured.

## Phase 13 real footage and verified examples

**The new check withheld one questionable scoop. All eight supplied windows were then unclassified.** In the sample 5 recording, a high follow-through and overlapping players made the scoop suggestion difficult to support. Seven other windows had already received no label. No window had sufficiently reliable hand positions at all three stages to support learning. There were no independent coach labels and no measured gain in recall. The change was selected on these recordings, so this is a calibration result.

For this offline replay, OpenCV read the eight original recordings at the Phase 8 markers. The first five used a 373 px square centered horizontally on the estimated stumps, with the base 82% down the crop. The others used a 640 px square. Each window supplied 19 RGB frames sampled about 67 ms apart from 600 ms before the marker. TensorFlow Lite 2.16.2 ran the bundled MoveNet model on 192 px squares. The production Kotlin technique code evaluated the resulting 152 poses with a marker only. This isolates pose recognition and bypasses Android decoding, bat and ball tracking and live trigger timing. The earlier public nets results in the model card are historical. Only summary reports remained locally for those drills.

A marker-only scoop now requires reliable paired wrists before, near and after the marker. The positive JVM control retained a three-stage swing and the negative control withheld the same movement with the middle sample missing. Separate controlled match tests recovered an unclassified shot from three verified examples and checked disagreement, clearing feedback, session isolation and frozen suggestions. Those tests demonstrate the learning behavior with synthetic measurements. Real-world usefulness still needs a series of independently labelled deliveries with an unobstructed batter.

### Android 15 workflow

The offline builder ran 17 JVM suites. Both APKs shared the same signing certificate and Android application ID. A session recorded in 0.12.0 remained after installing CricLabs 0.13.0 in airplane mode. Tests exercised camera settings, selecting a pink leather ball, starting a new session, marking a delivery with a volume key, finishing, checking newest-first order, viewing the scorecard and playing a clip. The final APK requests only camera and microphone access.

A development fixture inserted controlled scores and wrist samples for testing. Three verified drives led to a Drive suggestion with an explanation on ball four. The regular APK retained that suggestion. The dashboard example has four sessions, 22 deliveries (3.4 practice overs), 58 runs and two outs, including estimated scores. No fixtures, private footage, training records or signing keys are in the regular package.

## Phase 14 · Offline video replay

**The change reduced false labels on the calibration footage only.** On later sections of the same drills, 8 of 15 visually marked cross-bat swings received a cut-or-pull label. Two of 15 resets also received that label. The new footage did not establish a gain on unfamiliar players.

| Marker set | Reference | 0.13 named shots | 0.14 named shots |
|---|---|---:|---:|
| Calibration | 14 cross-bat swings | 12 | 12 |
| Calibration | 14 returns to guard | 3 | 0 |
| Later sections | 15 cross-bat swings | 8 | 8 |
| Later sections | 15 returns to guard | 2 | 2 |
| Separate nets recording | 1 swing and 1 guard | 0 | 0 |
| Creator-labeled match clips | 3 drives, 2 pulls, 1 forward defense | 1 | 1 |

All named shots in the two drills were cut or pull. With those labels counted as swing detections and abstentions counted as correct on resets, the later sections gave **21/30 correct binary decisions (70%)**, with 8/10 precision and 8/15 recall in both versions. This tests one movement against resets. Exact stroke names were not independently labeled in the nets. Windows may overlap and the same setting and batter appear repeatedly. The later sections were set aside from threshold tuning. Only the separate recording and match clips test different footage.

On the creator-labeled match set the only prediction was a drive for the forward defensive push. That is **0/1 correct among predictions, 1/6 coverage and five abstentions** for both versions. Defense is outside the pose model's four classes. The other five strokes were all in scope and all missed. Partial occlusion and oblique views are important limitations. The app should not be relied on to score or coach from these predictions.

### Sources and labels

- [40800361](https://www.pexels.com/video/intense-cricket-batting-practice-session-40800361/) and [40799662](https://www.pexels.com/video/dynamic-cricket-batting-practice-in-outdoor-nets-40799662/) are the two Pexels drills from earlier phases. The first 28 markers reuse earlier visual labels. The next 30 were selected visually from later frames before scoring. The later false positives were at 31.35 and 41.00 seconds in 40800361.
- [Gokuldham Nar's net practice](https://www.pexels.com/video/dynamic-cricket-practice-session-outdoors-32928952/) has [177 annotated bat frames by Train Matricx](https://huggingface.co/datasets/trainmatricx/cricket-bat-keypoint-detection). These MIT annotations give bat positions, not a shot name. The bat bottom travels from x=217 at frame 107 to x=1022 at frame 116 with a gap around the swing. We used a visual swing marker at 3.70 s and guard at 1.50 s. The [Pexels license](https://www.pexels.com/license/) applies separately to the videos.
- Acabashi's match videos on Wikimedia Commons are [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). The uploader supplied the shot names. We selected the approximate markers and square crops. In manifest order the clips show [two cover drives](https://commons.wikimedia.org/wiki/File:Aythorpe_Roding_CC_v_Terling_CC,_Essex,_England_Video_2_batsman_hits_cover_drives.webm), [pull for four](https://commons.wikimedia.org/wiki/File:Hatfield_Heath_CC_v_Potter_Street_%26_Church_Langley_CC_Video_2_pull_shot_four_runs.webm), [pull](https://commons.wikimedia.org/wiki/File:Hatfield_Heath_CC_v_Potter_Street_%26_Church_Langley_CC_Video_4_pull_shot.webm), [forward defensive push](https://commons.wikimedia.org/wiki/File:Hatfield_Heath_CC_v_Potter_Street_%26_Church_Langley_CC_Video_5_forward_defensive_on_side_push_shot.webm) and [straight drive](https://commons.wikimedia.org/wiki/File:Hatfield_Heath_CC_v_Potter_Street_%26_Church_Langley_CC_Video_6_straight_drive_for_four.webm).

### Repeating the measurement

[markers.txt](training/markers.txt) lists all 66 markers, splits, filenames and crops. Obtain original-resolution files separately and use the names in the manifest. The replay requires local Python dependencies from training/requirements.txt, Kotlin and a JDK. From the project directory in Bash run the following commands.

```bash
mkdir -p build/replay
python3 training/replay.py /path/to/local/videos > build/replay/poses.txt
app=app/src/main/java/org/netpractice/app
kotlinc "$app"/{ReplayOutcome,PracticeGoals,ShotMetrics,ShotReview,WeightTransfer,CameraGuide,ShotCalibration,MatchLearning,MatchLedger,MountCheck,CaptureRates,AvcBuffer,DeliveryGate,SessionStore,StanceMatcher,ImpactDetection,Scoring,Wicket,Trajectory,BallProfile,BallBatTracker,AnalysisCodec,MotionFrame,PoseFrame,Technique,TechniqueMetrics,CricketClassifier,CricketWeights}.kt training/Replay.kt -include-runtime -d build/replay/replay.jar
java -jar build/replay/replay.jar build/replay/poses.txt > build/replay/results.csv
```

The measured run used OpenCV 4.12.0 and the TensorFlow Lite 2.16.2 native interpreter with bundled MoveNet Lightning. The Python helper uses TensorFlow's public wrapper. As of Phase 21 the helper extracts −1200 to +800 ms around each marker at source cadence, covering the full current decoder window; the historical Phase 14 run used ±600 ms and its figures have not been recomputed with the expanded window. An optional second argument selects a different marker manifest. Rounding and decoder differences may affect results. The historical run sampled at approximately 20 fps; the current helper samples every source frame and the Kotlin runner applies the current 255-frame limit and 60 ms coaching cadence. Crops resize directly to 192 px RGB with nearest-neighbor sampling. The Kotlin runner scores pose labels only. It excludes generic motion cues, learned corrections, audio triggers, tracking, Android decoding and scoring. This differs from the compressed Android windows used in earlier phases.

The only recognition change is in hasMarkerSwing. Marker-only cut or pull now needs the wrist midpoint to start at least 0.8 torso lengths above the hips and cross the hip center. The 0.13 rule used 0.6 without a crossing requirement. Both versions used identical poses. No weights were retrained, and no footage or pose files are distributed.

### End-to-end checks

The packaged Python replay and Kotlin runner reproduced all 66 labels in a second run. [Per-marker results](training/results.csv) include both versions. The local Python environment emitted protobuf compatibility warnings during TensorFlow import. The interpreter completed and the predictions matched the initial extraction exactly.

All 17 offline JVM suites passed. On an Android 15 emulator in airplane mode, the app retained a 0.13 recording after upgrade and prompted for batting hand. A left-handed guest used a 55 m boundary without affecting the owner's totals or 75 m preference. After selecting left-handed batting, an 85 m boundary and a neon tennis ball for the owner, those choices survived a process restart. A separate clean setup with a single guest recording showed zero personal sessions. Scored fixture data was used to check the expanded analysis via taps on both the wheel and the stats. No fixture was included in the standalone app. Physical camera, lighting and microphone conditions still require field validation.

## Phase 15 · Guided calibration and automatic capture

The offline test command ran 18 JVM suites successfully. Coverage includes editing a training example, retaining a label without wrist data, excluding guest sessions, separating batting hands, keeping match predictions fixed, detecting a swing after guard and rejecting single-hand gestures. The signed Android package requests camera and microphone only and matches the previous signing certificate.

On an Android 15 emulator in airplane mode, an upgrade retained an existing clip. Manual recording, volume control, playback, drill selection and review were exercised. Two controlled match predictions were accepted and corrected respectively. The clean app showed one correct result from two ratings after reinstalling over the test build.

A separate test build used a controlled joint sequence after inference and a known wrist path at analysis. One swing produced one six-second camera clip. The Drive label persisted in the clean app. Three similar example paths also produced a personal Drive suggestion. These checks cover the event, video and review flow. They do not validate real swing recognition. Chart and match screenshots use test data.

### Replay of real match footage

For each of eight match screen recordings, a fresh Bowler stance matcher received MoveNet poses from the earlier batter crops sampled at about 4 Hz, from up to four seconds before the marked event until two seconds after. This used 183 frames, with no microphone or initial camera warm-up. Only one window established guard. Zero windows triggered a swing. This test bypasses live capture and uses edited match footage, so it cannot estimate recall in a fixed net or the effect of personal training on shot accuracy.

For field validation, use a fixed camera that sees the whole batter. Independently log deliveries and contact times, including misses and blocks. Count captures, missed balls, duplicate clips and practice-swing triggers. Use a later session for testing, with labels withheld until each prediction is recorded. Compare accuracy and coverage by shot before and after personal calibration.

## Phase 16 · Nets replay and frame review

Four swings on two publicly accessible practice recordings formed a small calibration set. I assigned broad labels visually. The samples were used during development. None is an independent accuracy test. No videos, extracted poses or sample-specific weights ship with the app.

| Source | Visual labels and approximate times | 0.15 automatic triggers | 0.16 automatic triggers |
|---|---|---:|---:|
| [Side-on batting](https://github.com/alenabygith/sports_pose_analysis-cricket-/blob/19bd8638b02f2d0a7528121fc00a98686947805d/sports_pose_analysis/SampleSideonSideBatting.mov) | Forward defensive movement at 4.35 s | 0/10 | 5/5 |
| [Front-on nets drill](https://github.com/ahmaddii/Pose_Estimation_for_Cricket_Batter/blob/716bdd8cd30a9035859311422d1e93f3ee043251/test_swing.mp4) | Cut or pull family at 7.10, 12.15 and 16.90 s | 0/30 | 10/15 |

Each denominator counts repeated sampling offsets, not unique deliveries. The old matcher ran every 250 ms and the new one every 125 ms, each with offsets spaced 25 ms apart after a simulated 3 s warm-up. The new matcher triggered once per detected stroke, with no other triggers in the two sequences. One side-on trigger was 750 ms late. The first trial on each recording gave 0/4 previously and 3/4 now. The two changes to cadence and logic were evaluated together. Real phone sampling depends on preview rate and processor load. The eight earlier match windows replayed at 4 Hz still produced zero automatic triggers. A separate [short vertical sample](https://github.com/GoluKumar-Upadhyay/Cricket_pose_estimation_using_opencv/blob/cd2deeb8aba5f921d21808cc922682d0022b3308/cricket.mp4) had its stroke before the three-second warm-up and was excluded.

### Android comparisons

Muted 3.6 s H.264 clips were centred on the four visual markers and four between-shot markers at 5.0, 9.6, 15.0 and 19.5 s in the front-on drill. The source windows overlap. Android 15 in airplane mode ran both decoders on identical clips using manual midpoint timing with no marked wicket or personal examples. Version 0.15 abstained on all eight. Version 0.16 suggested a defensive block and two cut-or-pull shots matching the visual labels. It abstained on the first front-on swing and all four controls. These results concern **pre-cut clips**. They do not measure a joint capture-and-classification rate. No independent coach labels, weight sensors or power measurements were available.

On the side-on clip the app retained 60 pose frames. 28 had usable hip balance and 27 had usable wrist speed. All three front-on swing clips lacked sufficient ankle separation or confidence for balance. Missing data is deliberately visible. Joint swaps, camera perspective, blur and tracking noise can distort both traces. Wrist speed uses paired wrist and shoulder midpoints, normalized by torso height and elapsed time, then scaled to the peak in the review window.

A temporary build replayed the side-on RGB samples into the live MoveNet input while the emulator camera supplied the recorded video. One automatic recording resulted. Separate Android checks covered storing and reopening real footage, frame selection, stepping both ways, peak navigation and the technique view. The release build contains no input substitution. A physical phone in a net remains untested.

### Repeat the detection replay

Use local footage you have permission to analyze. From the project directory with Kotlin, Java and the Python packages in training/requirements.txt installed, run the following commands. Each output timestamp marks a detected movement. Check against the original video and count unpaired triggers as well as misses.

```sh
python3 training/delivery_poses.py local-video.mp4 > /tmp/criclabs-poses.txt
app=app/src/main/java/org/netpractice/app
kotlinc "$app/PoseFrame.kt" "$app/StanceMatcher.kt" training/DeliveryReplay.kt -include-runtime -d /tmp/criclabs-replay.jar
java -jar /tmp/criclabs-replay.jar /tmp/criclabs-poses.txt 125
```

## Phase 17 · Recording priority and shot review

The signed 0.17.0 APK used the same certificate as 0.16.0. The manifest requests camera and microphone only. Offline testing used an Android 15 emulator in airplane mode. No physical Android device was connected.

### Recording and recovery

The development build inserted the same eight saved practice windows from Phase 16, without analyses. On launch, the recovery queue processed all eight. Predictions remained one possible defensive block, two possible cut-or-pull strokes and five abstentions including all four controls. This is a regression check on calibration clips. It does not demonstrate higher shot recognition accuracy.

A temporary test build supplied side-on nets RGB frames at the input of the live pose model while the emulator camera recorded its own preview. One automatic clip was saved before Pause and one after Resume. A test log recorded the following order.

| Local test time | Event |
|---|---|
| 15:23:03.814 | Recording priority enabled |
| 15:23:33.677 | Recording resumed |
| 15:23:50.915 | Finish released the analysis queue |
| 15:23:50.921 | First decoder started |
| 15:23:51.865 | First result saved |
| 15:23:51.866 | Second decoder started |
| 15:23:52.747 | Second result saved |

Neither the injected frames nor the test logs are bundled. The playback test does not evaluate live camera optics, preview latency, real dropped frames, thermal throttling or high-speed recording. Unit tests cover camera clock conversion, wicket-centred sampling, visibility hints and uncertain measurements.

### Shot review

All 23 JVM suites passed. Controlled traces tested early, perfect, late and indeterminate timing, projected bat speed and ball exit speed, invalid scales, missing tracks, weight-transfer grouping and median calculation. Storage tests covered guests, matches, earlier recordings, clearing corrections and removing video without losing edits.

The emulator review example used known synthetic tracks and poses over a practice clip. It showed a projected bat speed of about 7 m/s and a power index of 17. Changing Drive to Leg glance, Perfect to Early, Grounded to Lofted and 17 to 78 persisted after reinstalling the clean APK. Full analysis showed the new name, timing, flight totals, mean power and separate movement bars for Leg glance and Sweep. Screenshots illustrate controlled inputs. They do not establish bat speed or power accuracy.

For a physical benchmark, record the same deliveries with independent high-frame-rate footage and a bat sensor. Compare trigger times, missed and extra captures, usable readings and errors by camera angle and device. Keep the camera fixed across shot families. Actual weight distribution requires independent load measurements.

The clean APK also completed a Manual match session in airplane mode. Start ball and Stop ball saved one delivery. No review interrupted recording. Finish opened the result prompt after analysis. The emulator scene had no reliable ball track, so the app offered Log outcome.
