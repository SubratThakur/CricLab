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
