# CricLabs · Automatic capture · 0.41.0

Free and open source under the [Apache License 2.0](LICENSE). Android 8.0+ with a rear camera and H.264 encoder. No account, network permission, model download or telemetry. Install as an update over the supplied earlier Net Practice APK to keep existing sessions.

## Reviewing runs, direction and effort

* **Reading the pitch** · The batter stands at the upper crease. Straight is down the screen, with more room in front of the batter. Off is left for a right-hander and right for a left-hander. The distance to the rope represents the selected boundary in every direction. The same layout applies to highlights and editing.
* **Choosing highlights** · Open Create highlights in one session to see the flight and region for each available path. All highlights shows the session name so you can pick shots across sessions. Each selected clip is followed by a 2.3 second wagon wheel.
* **Wagon wheel sectors** show shares of the plotted shots in the current filter. The wheel uses yellow for singles, blue for twos, green for threes, orange for fours, coral for sixes, lilac for wickets and grey for dots. Manual field placements still take priority.
* **Mark contact frame** opens near the best available cue. A swing peak or a possible ball turn can help locate the action. Only a saved mark records your confirmation. With no clear contact, a peak relative to the capture marker cannot establish early or late impact.


* **Runs** includes automatic nets results as soon as analysis finishes. Each shot uses the field at the time of delivery and the session boundary. A measured path takes priority. A swing projection assumes contact. Manual decisions take precedence and match verification stays separate.
* **Wagon wheel** draws one path per playable estimate or saved placement. A solid line and filled dot mark grounded shots. A dashed line and hollow landing ring mark lofted shots. Both end in the chosen direction at the projected or saved distance. Path colours follow the run result. Shots can overlap. Tap a region in **Practice overview** for its replays, or **Review balls without a path** for deliveries with insufficient evidence. Use **Score ball** to add a placement.
* **Swing timing** compares the visible peak with the contact frame when available. If contact is unclear the replay shows the peak relative to the capture marker. The marker may be a step, a machine cue or a manual midpoint. Use **Mark contact frame** to refine the timing. A ball changing direction close to a moving blade can also suggest a contact frame even when stumps are hidden.
* **Power** uses projected exit speed when there is a calibrated ball track. Otherwise CricLabs estimates swing motion relative to the hips. A gap in glove visibility can still yield a path if wrists and elbows agree over a series of frames. These projections use the bowler-end view. Side-on views, camera motion, feints and practice swings can give misleading results. A projection cannot verify actual runs or contact.
* **Manage → Rename session** changes the displayed name without moving files. Clear the name to restore the date. **Settings → Storage** shows free space and the approximate number of clips you can still record.
* To rerun the local decoder, open **Manage → Reanalyse videos** on a completed practice session. This checks every video frame in timestamp order on the phone. Each frame goes through ball and bat tracking and MoveNet pose inference. The previous batter location can guide the crop, but all joints are measured again. A dense set of up to 255 accepted poses per clip is retained for replay, prioritising the swing. Each video must decode completely before it can replace earlier observations. If a path is missing, the app checks the swing window at a second scale. Allow time for a full review. On a Pixel 10, 25 clips at 120 fps took about 28 minutes for the full pass. Capture has priority. Keep the app open until processing finishes. If interrupted, rerun the action. Existing user corrections, cleared scores and removed-video analysis are protected. This action is unavailable for verification and field-test sessions.

## Automatic capture

The live pose detector starts collecting a fresh guard 500 ms after a detected swing while the previous clip is still saving. The 1.25-second duplicate guard remains in place. Full-session recording stays optional.

Replays show the video and scoring result without joint markers, body-weight graphics or ball and bat trails. The separate Technique report and contact controls remain available. For automatic bowler capture the camera can arm once it has 1.5 seconds of usable footage. Give it a few more seconds for a complete first stance.

With a human bowler, keep the batter in view from head to shoes and wait for **Ready** before the first delivery. The app checks for full swings, compact shots and defensive blocks. For a block, it looks for a planted rear foot and the front foot, glove and elbow moving together across multiple observations. It uses hand, elbow and torso movement relative to the hips. Brief gaps in pose detection should cause fewer changes to the ready indicator. A swing is only a clue to a delivery. A leave, a small defensive movement or a practice swing can still lead to a missed or extra clip. Choose **Full video** if you need a backup.

## Handheld recording

For a steadier view, try **Settings → Camera settings → 30 fps**. Include the full bat swing and keep the phone pointed at the striker through the follow-through. Camera stabilization is automatic when supported. Electronic stabilization can crop the edges. The same encoder feeds clips, the rolling buffer and optional full video. Camera status in the capture log shows the reported mode and the requested mode.

Small shakes and brief pans should leave the wicket guide in place. Movement checks pause while recording a manual clip, saving clips and for 4.5 seconds after a delivery mark, a recognized machine trial or a manual stop. The app checks the edges of the preview about five times a second. A large shift triggers faster checks. Nine consistent samples spanning at least 650 ms start a new scan. Camera and processing time add to this delay. Scans can still be affected by low texture or obstructions.

To keep the wicket locked during handheld recording, turn off **Refit the view when the camera moves** in Camera settings. You can still use **Wicket** or **Re-align** when you choose. Starting or resuming the camera still checks the initial view. The lock does not switch off stabilization. Avoid walking while recording. Large pans can move the batter out of view and invalidate the guide.

## Automatic framing with hidden stumps

1. Centre the batting end and include the batter’s head, shoes and full swing. Recording and stance detection work even when the batter covers every stump.
2. Start or resume the session. Zoom starts from the full recording view each time, including Repeat last setup. The app checks multiple preview regions during warmup and fits the swing within the camera’s supported range. A stable batter can guide an automatic fit. After a successful crop, a hidden wicket leaves the view in place. There is no confirmation countdown.
3. If the outside posts are visible, the app can use their measured geometry. Tap **Wicket** or **Re-align** for a manual box. The wicket provides scale for ball tracking. A missing guide can limit trajectory analysis.
4. **Refit the view when the camera moves** looks for the batter or stumps in the current view after the camera settles. If neither is visible across three search areas, the app widens once and searches again. Use **Options → Refit camera view** to trigger the same search yourself.

Sessions stay in portrait. Hold the phone upright. The live preview shows the recording frame at its native aspect ratio. The camera applies one crop to the preview and video. The app looks for a stable wicket or batter, allows room for the swing and checks the view again after zooming. Android may use digital zoom. On cameras limited to a centred crop, place the batter near the centre. A stable batter alone can guide framing without setting a wicket scale.

If the view is still wide, choose **Options → Refit camera view** or mark the wicket manually. The app keeps the wider view if it cannot identify a safe crop. Wait for **Ready** after reframing so the buffer has fresh footage. A pending save or manual clip takes priority. The optional full recording can include the wider setup view. Old videos keep their original framing.

## If the camera saves no balls

1. Choose **New session** and enable **Save full session video on this phone**. On the first prompt, select **Save full video**. The choice is remembered for personal practice. Guest recording starts off. Get permission from everyone in view and have an adult set up recording for children.
2. Check for **REC · Full video** before facing a ball. This saves silent video between deliveries, even if automatic detection never sees a stance. Tap **Mark ball** or a volume key at contact as a backup. During a short manual recording the clip can start up to two seconds early to include a decodable frame.
3. **Pause**, **Finish** and leaving the app stop recording. Resume creates a new part. Wait for saving to finish. In **Sessions**, open **Review video & recover balls** or **Full video & capture log**. Select a part. Tap a timed event or scrub to contact, then choose **Save missed ball**. This adds a separate delivery and queues analysis. Check for duplicates and correct the result. Field tests keep their original observer counts and do not offer video recovery.
4. With **Clips only**, a zero-clip session still has a **Capture log**. A session without deliveries contributes no batting figures. Each session records selected setup and camera actions, stance, detection and save events. Log times help explain missed saves. Review samples frames near events for lighting and body visibility. It offers setup advice and cannot establish what a person intended or train a new model.
5. Open **Manage → Remove full video and log** to free space while keeping saved balls and scores. Removing individual clips alone leaves the full recording intact. **Delete session** removes both.

The app stores these files in private local storage, with no screen capture, recorded microphone audio or upload. Logs are bounded and can omit events under heavy load. At 6 Mb/s allow about 45 MB per minute for full video in addition to ball clips. The app stops the full recording if writes fall behind or space falls below 192 MiB. A crash or loss of power can lose the current part. Older sessions cannot be reconstructed without footage.

**Technique** shows sideways hip movement relative to the feet when multiple frames agree. A single camera cannot measure pressure under each foot. If joints are unclear, keep one batter visible from head to shoes, avoid backlighting and recheck wicket alignment.

## Start a session

Select **New session**. Choose a session type, capture method and bowler type. The line beside **Options** shows the current batter, ball and boundary.

| Choice | When to use it |
|---|---|
| Nets | Practise and review virtual outcomes, video and technique. |
| Match verification | Record a real match. After Finish, compare each suggestion with the actual result, correct it and track accuracy separately from practice. |
| Automatic | Keep the full batter in view. CricLabs saves clips around detected deliveries. |
| Manual | Use Start ball and Stop ball to control each recording. |
| Bowler | Face a human bowler or throwdowns. Automatic capture uses visual cues. |
| Machine | Face a bowling machine. Automatic capture uses the microphone and three trial deliveries. |

For nets, press **Start session** to preview the field. Choose Default, Ring or Deep, or use **Place fielders manually**. Drag a fielder or adjust its controls and press **Use placement**. Confirm with **Start Nets**. Cancelling the chooser leaves setup unchanged.

**Options → Select field** lets you choose the layout before starting, then adjust it while recording or paused. Other options include the batter, ball, boundary, camera settings, setup guide and capture help. **Repeat last setup** reuses the saved field directly and checks alignment automatically.

**Field test** is an optional diagnostic under **Options**. An observer logs each delivery independently so you can find missing or duplicate clips and check timing. Test sessions stay out of practice statistics.

## Practice review

See the [ranked product review](PRODUCT-STATUS.md) for implementation and validation status.

* Tap the stats or mini wagon wheel on Home to open **Practice overview**. The full screen shows runs, overs, balls, fours, sixes and outs across personal nets sessions. Guest sessions, match verification and field tests stay separate.
* Scroll to **Most played shots** to review the shots you play most often, ranked by frequency. Tap a shot name to see its deliveries. Your saved labels take priority over estimates. Wides and deliveries marked No shot are excluded. Deleting a video keeps the delivery in your stats.
* In **Practice overview** or a session **Scorecard**, use the wagon wheel to explore scoring. Tap the coloured **0**, **1–3**, **4**, **6** or **W** button to isolate those plotted outcomes. Tap it again to clear the filter. Direction counts and replay choices follow the filter in Practice overview. The shot rankings cover all practice sessions. The scorecard filters its ball-by-ball list. Overall totals stay fixed.
* Open a nets replay and tap **Delivery**. Select **Wide** or **Height no-ball**. Both add a single extra, kept separate from the batter's runs, and neither advances the legal over. A wide hides any saved shot. A height no-ball retains runs off the bat and suppresses a virtual wicket. To restore the previous score choose **Legal delivery**. The app makes no automatic umpiring decision.
* In **Match verification**, use **Incorrect** or **Log outcome** to enter the actual delivery. A height no-ball hit for four takes **Height no-ball**, 4 bat runs and **Four**. This adds five team runs and zero legal balls. A three-wide delivery takes **Wide** and 2 additional runs. On a run-out after two completed runs enter those runs, the dismissal and which batter was out. Check the preview before saving. Use **Undo last match edit** to reverse the latest change.

## Phase 24 · Repeat, recover and review

1. **Repeat last setup** starts the latest eligible personal nets setup and opens the camera. Check the source, hand, field, ball, boundary and frame rate. Watch for the wicket suggestion or let it confirm automatically. An old session without a stored setup uses the current camera preference and infers the source from its last capture. Check it before play. Machine detection still needs sound trials.
2. During automatic capture tap **Recover ball** promptly. Pick an event 1, 2 or 3 seconds before the tap. The rolling buffer must still cover the shot when you select it. The four-second event limit includes time in the chooser. A near-duplicate can be refused. If the video has expired, log a miss. A tally alone adds no run, legal ball or accuracy label.
3. After Finish open **Manage → Score a missed ball**, select its place in the session and score it manually. The entry has no video or model prediction. Use **Undo one miss** to fix an overcount. In replay choose **Not a delivery** for a false start and **Manage → Restore false start** to reverse it. Field tests retain their separate observer log.
4. **Review ball** groups contact, shot and scoring corrections. Editing contact recalculates technique from available saved motion samples for that ball. It cannot recover occluded frames. Use **Next unresolved** for outstanding calls and **Play selection** on the session card for local sequential playback. Saved favourites are preselected.
5. **Settings → Storage** estimates remaining clip capacity from the median local clip size. Favourites are protected from video-only removal. Deleting an entire session also deletes its favourites after confirmation.
6. Use **Accuracy** to lock a personal model before two future practice sessions. Review the held-out clips before considering adoption. The app requires at least 12 comparable predictions, a coverage difference within five percentage points, at least two additional correct predictions, at least ten percentage points improvement on comparable balls and more correct predictions overall. These are product safeguards for local experiments. They do not guarantee future gains.
7. In **Field test**, log conditions and label the footage before revealing predictions. Mark contact independently on the timeline. Export the report for coverage, missed or duplicate deliveries, signed timing errors and mean absolute error. Missing references stay out of the error calculation.

## Mac installation

On a Mac, open **CricLabs-Phone.command**. Choose 1 for the supplied APK, 2 to test, rebuild and update, or 3 for a local build without a phone. See [the Mac guide](MAC.md) before setting up a new signing key. This release uses the main app ID and version code 27.

## Field test

Choose **New session → Options → Field test**. Use a steady bowler-end view of the full batter. Choose Bowler or Machine before starting. Mark the wicket, and for a machine finish the three calibration balls before logging a test. A field test uses automatic recording only.

1. Ask a second person to tap **Log delivery** or press a volume key once as the ball reaches the batter, even on a miss or a leave. Space balls at least three seconds apart. These marks provide the independent reference and never request a clip. A skipped or extra tap changes the result.
2. Pause and resume as needed. Finish to release the camera and let analysis run. A test stays in Sessions even if no clips were saved. Test sessions are excluded from practice totals and personal learning.
3. Open **Field test report** on the session. Label the expected shot family for each delivery, then refresh after analysis finishes. The comparison uses the original recognition result. An unclassified shot, an unlabelled delivery and a pending analysis are different from a wrong prediction.
4. Choose **Export CSV** and pick a local folder. The report includes the device model, Android version, requested frame rate, delivery source, summary and per-event times. It contains clip filenames and labels, with no video, audio or device identifier. Review these details before sharing.

The nearest observer tap within 1.25 seconds of an estimated contact time receives the clip. The closest clip to that tap supplies the prediction. Further clips for the same tap count as duplicates. Taps without a saved clip are misses. Clips outside the window are unpaired. Failed and unfinished saves are listed separately. These are estimates and should be checked against the observer's notes.

Times in the CSV are milliseconds from test start. Event offset compares the estimated moment of play with the tap. Trigger delay compares the recording request with the tap and can be negative because of human reaction time. Save latency measures time from request to the file callback, including footage after contact. These numbers do not measure camera hardware latency alone.

## Highlights and storage

* Choose **All highlights** above the session list to combine sessions or **Create highlights** on a session card for just that session. Select all or individual saved videos. Finish any paused session and wait for analysis before exporting for the most complete scores.
* The app plays each silent video in chronological order, then shows a 2.3-second animated wagon wheel with that delivery's field, handedness and outcome. Corrected scores take precedence. An unavailable path stays blank. The animated path follows the same direction, flight and length as replay. Unscored clips stay unscored.
* Keep CricLabs open during rendering and pick a local save location. Output is a portrait 720 × 1280 H.264 MP4 at up to 30 fps. The original aspect ratio is preserved. Leave room for the temporary file and the saved copy.
* **Manage → Delete videos only** removes selected videos and retains the balls, scores and stored analysis. **Manage → Delete session** permanently removes the session, including feedback and its test log, after confirmation. Files saved separately through the system picker remain in place.

## Nets capture and analysis

* Use **New session → Automatic → Bowler** for throwdowns. Place a steady phone facing the batter, keep the full body in view, and mark the wicket. The new motion path looks for paired gloves held high on one side moving rapidly across a stable torso. It supplements the existing stance and swing logic. Full-frame views where the batter appears small still miss deliveries. Mark ball or a volume key provides backup.
* Choose **Machine** instead for the microphone workflow. Play three well-spaced trial balls. The app compares candidate release and impact sounds across trials. If several combinations fit, it requests another delivery. A steady noise estimate reduces the effect of motor hum. A click with no bat contact must closely resemble the calibrated release before it can mark a ball.
* For shot recognition, a single high wrist observation no longer invalidates an earlier sustained defensive hold. Missing evidence can still give an unclassified result. Previously analysed videos and your corrections remain intact.
* Tap **Options** for ball, boundary and camera choices. During capture the secondary controls are also in **Options**. Field and wicket actions remain available above the live preview.
* Straight is down and behind is up. For a right-handed batter, off is left and leg is right. For a left-handed batter, off is right and leg is left. The combined wheel aligns equivalent sectors using your saved hand when both hands appear. Each score key uses a coloured box with a number or W for wicket. Sessions without a stored hand use the right-handed convention. Existing angles, field snapshots and scores are unchanged. The bowler-end view is the intended camera position. Side-on or mirrored video can give unreliable direction estimates.

See [test results and limitations](VALIDATION.md), [continuous swing replay](training/DELIVERY.md), [shot markers](training/markers21.txt) and [individual replay results](training/results21.csv). The research scripts use locally obtained recordings. They do not run on the phone.

## Phase 18 · Capture, review and trust

This is the main Android package `org.netpractice.app`. Install over the earlier main app with the same signing certificate. The optional replay prototype has a different application ID and keeps its own sessions. No upload, login or online service is involved.

* **Recording** keeps priority. In Automatic mode, use Mark ball or a volume key near a missed event. A backup press within 1.25 seconds of another mark is treated as the same ball. Two automatic releases use a separate 250 ms check. Failed marks leave the duplicate check so you can retry if the event remains in memory. Once footage leaves the rolling buffer it cannot be recovered. A late trigger can have a shorter lead-in. Pause or Finish in the app and wait for the clip count to settle.
* **Review balls** puts the result in the picture. Runs 0–3, 5 and extras stay in the upper right. Four, six and wicket appear centrally from 350 to 1,300 ms after the estimated event, then dock in the corner. Playback speed affects duration. Pause or scrub to inspect contact. Missing event times use the midpoint. Very late events may leave time only for the corner badge. Original clips remain unchanged.
* **Match** means verified. **Prediction** is the frozen match suggestion. **Nets** and **Estimate** distinguish reviewed and estimated virtual scores. A suspected wicket always requires review. The match editor distinguishes all-run scores from boundaries.
* **Edit shot** lets you correct the name, timing, virtual runs, flight and power. **Save** updates the replay and totals. An explicit runs edit takes priority over field scoring. A run value alone creates no direction on the wagon wheel. The separate match result is preserved. **Reset** clears review overrides. **Undo edit** is available while the same ball is open and saved values are unchanged.
* **Accuracy** shows correct, incorrect and unknown counts for labelled match balls. Accuracy divides by predictions and coverage divides predictions by labels. Tap a nonzero matrix count for the underlying balls. These are self-selected examples. The app cannot infer missed deliveries from clips it never captured.

## Phase 19 · Practice and match review

Home reports personal nets separately from verified matches. Guests contribute to neither. Match scorecards show bat runs, extras, wickets, legal overs and the number still to verify. Fill in older incomplete calls before comparing with an independent scorer. Totals cover recorded deliveries only. This is a single-session scorebook without player rosters, innings changes or bowler figures.

Use the arrows in a scorecard to step through legal overs. A tilde marks an estimate. Overs remain provisional while calls are pending. Tap a ball for replay, filter unresolved calls, or inspect its saved field. Virtual scores stay separate from match results.

From Practice overview, tap the wagon wheel or use the direction list to find shots. Directions use the saved batting hand. Straight points down. Off is left for right-handed batters and right for left-handed batters. The field editor includes Ring, Deep field and Reset presets. Save applies the selected layout. Earlier deliveries retain their field snapshots.

## Shot learning and verification

The accuracy page compares original and personal predictions on exactly the same labelled deliveries where a personal prediction was saved before feedback. Unknown original shots stay in that comparison. Older records have no personal prediction history and are excluded from paired comparisons. A better result in this subset alone does not prove a gain in future matches.

## Phase 17 · Record first, review later

Open **New session → Options → Camera guide** or find the guide in **Settings**. For flight, bat speed and ball tracking, fix the phone behind the bowler with the whole batter visible. Check the live suggestion. Tap **Wicket** for manual adjustment.

The default **Automatic → Bowler** mode uses the wicket marks to focus live pose detection on the striker. Without a wicket it uses the full preview. Repeated low light, glare, framing and visibility problems prompt setup hints. The hints never disable recording. The app uses the camera frame time when its clock can be aligned to the phone. A fallback uses the preview observation time.

While a session is running or paused, video saves, camera movement checks and automatic detection have priority. No saved clip is decoded for analysis. Tap **Finish** to process the queue. Progress updates on the session card without replacing it after each video. The list refreshes once the batch ends. Match verification prompts appear after analysis while you stay on Home. You can return to individual deliveries later. Starting another recording suspends the queue. It resumes after Finish. If Android closes the process, reopening CricLabs queues incomplete videos. Keep the app open for uninterrupted processing.

### Check and correct a delivery

Open **Review balls → Edit shot**. Tap a row to change the shot, timing, flight or runs. Drag the power slider from 0 to 100 along the white, yellow, green and red track. **Auto** beside Power removes just the manual rating when saved. Zero is a real rating. Check the runs preview before saving. Estimated distance uses power and timing. A stronger swing can carry farther. A defensive block has a short range. Timing relative to a capture marker has less influence than timing based on a marked contact frame. These are practice heuristics. Choose an explicit run value to replace the field result. Choose **Auto** to restore automatic scoring. If you save a new landing point the field result replaces your runs edit.

Use **Score ball** to plot direction and distance. A flight edit recalculates the result on the saved field when applicable. Eligible shot labels feed local learning. Guests remain separate. Use match verification for the actual result.

| Reading | Interpretation |
|---|---|
| Timing | Early, Perfect and Late require a contact reference or your own rating. The bat track uses a 50 ms tolerance. The wrist fallback checks speed in 80 ms steps. With only a capture marker, the note reports relative motion. Use **Timing → Mark contact frame** to select visible contact or **Edit shot** for a rating. |
| Bat speed | Peak projected speed of the tracked bat near contact in metres per second. The scale uses a 71.1 cm marked wicket. Motion towards the lens, camera angle and distance from the stumps can bias it. |
| Power | The 0–100 ball-track index reaches 100 at 30 m/s projected exit speed. The separate swing index reaches 100 at 18 torso lengths/s for the blade or 12 for the wrists. These are heuristic reference levels. A manual value is a self-rating. |
| Flight | Initial tracked path classified as Grounded or Lofted. |
| Timing, flight and power | Practice overview and the session scorecard group the counts in cards. Swing peaks relative to a capture marker are separate from actual timing ratings. Mean power is shown by source with the number of readings used. |

A dash means insufficient evidence. Neither a pose label alone nor a manual score establishes bat speed or impact. The green line in frame review remains a separate wrist-speed indicator.

## Review a shot frame by frame

Open **Review balls**, select a delivery and tap **Frame review** once analysis finishes. Drag the slider, use **Previous** and **Next**, or jump to **Peak** for the fastest measured wrist movement. The vertical line marks the selected video time.

- **Blue** shows the hip midpoint between the left and right ankles. A reading of 65% left places the hips closer to the left ankle. It does not mean 65% of force is on that foot. Try a side view with both feet visible.
- **Green** compares the speed of both wrists relative to the shoulders with the fastest usable sample in this window. Compare timing within one stroke. Every usable stroke has its own 100% peak. This cannot rank hitting power between shots or measure watts, bat speed or ball speed.
- **Gaps** indicate uncertain landmarks. Frame review requires the saved video and at least one usable pose. New clips sample each decoded frame from 1.2 seconds before the marker through 0.8 seconds after, capped at 255. Old clips retain their original sampling. Use normal playback for the full delivery.

Automatic capture remains experimental. Hold your guard until stance readiness appears. Keep the whole player in view and check your first recordings. **Mark ball** is the backup. Shot recognition can now suggest a defensive block from a sustained forward stride or a cut or pull from a high lateral swing. These are visual estimates. See [Phase 16 validation](VALIDATION.md#phase-16--nets-replay-and-frame-review).

## Set up a batter

On first use or the first launch after upgrading, choose your batting hand. Start with a **75 m boundary and a white leather ball**. Tap **New session → Options** and use the batter selector to switch hands or play as a guest. Owner changes to hand, ball or boundary are saved locally for future sessions. Earlier sessions keep their recorded settings.

**Guest** is a one-session profile. Guest sessions stay on the device for replay, scoring and deletion. Their results do not affect the personal wagon wheel, totals, accuracy or future learning. Each guest session learns from its own feedback only. Returning home before starting or finishing the guest session restores your preferences. Handedness separates personal feedback histories and groups results in analysis. It does not change the orientation of the camera or flip saved shots.

**Automatic → Bowler** is the default. Hold your guard with your whole body and both hands visible. A swing normally requests 3–5 seconds of lead-in and 3 seconds afterward. Closely spaced bowler swings can shorten the adjacent windows to separate deliveries while keeping the analysis marker. A missed trigger or a long gap between keyframes can still leave part of another stroke in the video. An earlier keyframe may add time. The first ball after startup or a very busy encoder may have a shorter lead-in. Tap **Mark ball** at contact as backup. The camera buffers video in memory while armed. It can miss short strokes or trigger on a practice swing. Try a few deliveries and check the saved clips before relying on it.

## Personal shot labels

Open **Review balls → Review ball → Shot details and ratings** after analysis. Label what you actually played. Skip uncertain deliveries. Labels from earlier sessions remain available without selecting a target before practice. Clips with missing wrist evidence can retain a label for review.

CricLabs compares wrist motion with saved examples from the same batting hand. At least three nearby examples and 75% agreement are required for a personal motion suggestion. This local comparison can help with unclassified shots in nets and match review. It does not retrain the neural network. Removing a video retains its stored example. Deleting the session removes its examples.

In **View full analysis**, check scoring bars, strike rate, boundaries and the wagon wheel. **Review balls → Technique** plots the hands relative to the hips before, near and after the marker when motion is available. The middle point is an estimate. The line connects samples and cannot show an exact bat path or prove contact.

## Home

CricLabs continues Net Practice under the existing Android application ID. Install over the earlier APK using the same signing certificate to retain sessions. Camera preferences and match feedback remain on this phone.

**New session** opens setup. Pick Nets or Match verification, adjust capture and field settings, then tap **Start session**. From setup, **Home** returns to the overview. When paused, use **Paused session** to get back to the resume and finish controls.

Tap the totals or wagon wheel for a larger chart with scoring, direction, shot types and batting-hand breakdowns. The home screen adds up the saved personal practice scorecards, including estimates. Runs, fours, sixes and outs use scored balls only. The practice balls and overs counters include every recorded personal nets delivery, including balls still awaiting review. Six legal balls make one practice over, so 2.3 means 15 balls. This is a practice workload measure. Verified match results, including extras, remain separate. The wagon wheel scales shots to their session boundaries.

Sessions appear newest first. **Scorecard** opens the analysis for that date. **Review balls** opens individual clips and technique reports. Use **Manage** on a completed session to manage videos or delete the session.

## Review accuracy

Select **Match verification** and mark each ball. **Save shot only** records a shot independently. Choose **Unlabelled** to clear a shot label. Use **Later** to defer.

Open **Accuracy** from Home. Read the matrix across each actual shot to see what the app predicted. Compare the original estimates with suggestions shown after local adjustments. Accuracy counts correct predictions among verified balls with a prediction. Coverage shows how often there was a prediction. An unclassified delivery counts toward verified totals when labeled. Earlier sessions with no recorded shot predictions cannot reconstruct them. Small samples may be misleading.

When the base model leaves a shot unclassified, CricLabs can compare reliable wrist positions before, during and after a swing with eligible personal examples for that hand, or feedback within that guest match. At least three close examples must agree, representing at least 75% of similar examples. The dialog identifies suggestions based on those swings. This applies to newly analysed deliveries with sufficient evidence. It cannot recover missing movement from a removed video.

Three or more matching votes with at least 75% agreement in the same situation can adjust future suggestions. Shot votes use the original family and trajectory context, or the original family alone when only pose is available. Other and No shot can be recorded but never become automatic replacements. Learning happens locally as labels accumulate. No model download or account is needed.

## Reclaim storage

Finish a session, then open **Sessions → Manage → Delete videos only**. Select balls or **Select all**. Check the estimated space and confirm **Remove**. This cannot be undone. The app keeps a small record for each deleted video, including its ball number, any stored analysis, field, score and verification. It cannot replay or reanalyse a removed video. If analysis failed, review the clip before removing it. You can still score a ball or open a saved technique report after removal. **Delete session** removes the session and its live training examples. A previously frozen evaluation or adopted profile is a separate local snapshot. Use **Reset personal learning** to clear it. Both controls are unavailable while that session is paused.

The launch animation follows [Android launch guidance](https://developer.android.com/develop/ui/views/launch/splash-screen). Selection and confirmation follow familiar [Google Photos interactions](https://support.google.com/photos/answer/6128858?hl=en&co=GENIE.Platform%3DAndroid). There is no recovery bin.

## Camera setup

On first launch, choose a camera mode and tap **Continue**. The fastest supported target is preselected. The app checks the first rear camera, preview, capture ranges, resolution and H.264 encoder together. Some phones reserve slow motion for the manufacturer’s camera. If the probe cannot read the camera, try **Settings** after granting camera permission. Choose 30 fps in dim light, or try 60 or 120 fps in good light when offered. If startup fails the app tries lower modes. Check the measured fps and target on the preview. Clips preserve real time, so use the replay speed control for slow motion.

**Settings** is beside the ball selector during setup, capture and pause. A new frame-rate choice applies next time the camera opens. Pause and resume to switch within a session, then check the wicket alignment, especially if the aspect ratio changed.

**Camera movement** compares textured areas around the preview perimeter about every 400 ms. A sustained change triggers a new scan. Plain backgrounds, very small shifts or a blocked view can cause missed or false detections. Check the view after remounting. The reference image stays in memory.

### Match verification

1. Select **Match verification** before starting a session. Choose the capture mode and boundary, position the field and mark the striker's wicket. Use a fixed bowler-end view.
2. Capture automatically or use **Start ball** and **Stop ball**. After Finish, review the queued results. **Correct** uses the displayed prediction, including a boundary for a four or six. **Incorrect** opens details for a combined result.
3. If the track is inconclusive, **Log outcome** records the actual result without rating a guess. Tap **Later** to defer. Open **Sessions**, select the clip and use **Verify outcome & shot** or **Actual · Edit** to complete or change feedback. The library shows verified bat runs, wickets and logged extras. Open Accuracy for correct predictions and coverage. The virtual scorecard retains its own simulation.
4. The local rule compares the same boundary, original result, scoring rule, ground or aerial path, 60-degree direction sector and 10 m distance band. A run result needs three matching votes and at least 75% of comparable logged outcomes. This can adjust subsequent run suggestions within and across matches. It never invents a wicket or an extra. The original simulation, displayed prediction and actual result remain separate. Unclassified balls do not train this rule. It does not retrain the pose or tracking models.
5. Feedback stays in the session folder. Deleting a session removes its examples from future comparisons. Deleting or correcting past examples cannot rewrite a prediction already shown. **Nets** mode does not ask for or apply match feedback.

### Phase 11 checks

All 14 JVM suites passed, including 30/60/120 fps frame timing, six-second buffer coverage, ball and bat tracking, microphone echoes, camera displacement, exposure shifts, correction persistence and deletion. The Android 15 emulator in airplane mode offered 1280 × 720 at 30 fps. The live view showed 29–30 fps. Tests covered setup, recording and playback, entering an actual result without a prediction, settings and reopening saved sessions.

A temporary test build queued five synthetic trajectory estimates against simulated camera footage. Three corrections from two runs to one changed the fourth suggestion to one. A correct vote and a deferral remained distinguishable in the clean APK after restart. The virtual results remained unchanged. This proves the software workflow only. Physical 60/120 fps cameras, battery, mount shifts, live audio in noisy nets and changes in real-match accuracy still require device testing.

## Phase 10 field and camera controls

Use **Options → Select field** during setup, live capture or pause. Changes during a session apply to the next delivery. Each mark keeps its field even if the clip is still saving. Use **Pause**, **Resume session** and **Finish** for a single practice. The boundary stays fixed until the session ends. The ball editor defaults to the field at capture for new clips. Select **Rescore using the latest field** to try a different layout. Earlier versions did not record the field for every unscored ball.

Tap **Options → Ball** to choose leather, synthetic or tennis and red, white, pink or neon. Choose **Any ball** for mixed balls or unreliable lighting. The type adjusts motion and blur thresholds. The selected colour filters moving candidates and helps separate the ball from the blade. These are heuristic settings. A mismatched colour can hide the ball. Replay shows the saved selection. A material or colour change restarts automatic calibration when live.

If the phone moves, pause, secure the mount, resume and use **Re-align** (or **Wicket** if unmarked). Align the box with the full height and width of the striker’s wicket on the new view. Wait for saves to complete before aligning. The previous guide remains attached to earlier clips. Re-aligning a saved guide restarts automatic calibration. Movement warnings cannot detect every fall.

### Deflection review

On new calibrated clips, the app checks the incoming and outgoing paths for a consistent direction change near a moving bat. A rising glancing deflection in the stump corridor can prompt a caught-behind check. A change near a visible shin in line on screen, without nearby tracked blade evidence, can prompt an LBW check. Automatic mode can mention a calibrated impact sound within 100 ms of a visual event. Nearby nets can produce similar sounds. The app has no dedicated acoustic nick classifier.

Tap **Deflection** to pause near the suspected event. Open **Score ball** for evidence and use slow replay. A prompt never adds a wicket or runs. Use **Mark wicket** only after review. One view cannot verify a fair catch, bat before pad, legal pitching, impact conditions or projected stump impact. See [MCC Laws 33 and 36](https://www.lords.org/getmedia/a4ef9f77-2a25-4f5b-a286-4601f08e6334/Laws-of-Cricket-2017-Code-4th-Edition-%282026%29_5.pdf). Old cached clips retain their analysis.

## Phase 9 shot recognition

Open **Sessions**, choose a clip, then tap **Technique**. A label ending in **(pose estimate)** comes from the new on-device classifier. It groups cuts and pulls together, combines straight and cover drives, and also estimates leg glances and scoops. The classifier requires visible wrists and torso movement relative to the hands. Keep one batter in view and mark the wicket for independent ball tracking. A pose label cannot change the score. Older technique reports refresh on review while preserving manual decisions.

See the [model card and training instructions](training/MODEL.md) for data, limitations and evaluation.

## Phase 8 changes

The **Technique** report checks blade proximity at contact and compares the early outgoing track against the estimated shot. It requires four clear ball positions spanning at least 85 ms, rejects gaps over 85 ms and checks for conflicting directions. A saved 0.7 report refreshes locally on review from stored tracks and joints. Scoring edits remain intact.

A separate **Possible cross-bat movement** cue can appear even without wicket calibration when contact is unclear. It uses the two wrists moving together above the hips from one side of the torso to the other. It cannot distinguish cuts from pulls, confirm bat contact or change the score. Recheck the gloves and blade on replay, particularly if the keeper overlaps the batter. Footwork and balance feedback require stable measurements. The report describes what was visible without prescribing a correction based on a single frame.

See the [real-footage calibration report](VALIDATION.md) for test conditions, examples and limits. The app processes sessions recorded in CricLabs. The development tests used pre-trimmed clips and do not add a gallery importer.

## Set up a practice

1. For estimates, use a protected, fixed portrait mount near the bowler’s end with a level, centered view. The motion model assumes the phone is about 18 m from the striker’s wicket and 1.3 m above ground. Keep the batter, stumps, bat and early flight visible. Avoid moving backgrounds and glare.
2. Choose **55 m**, **70 m**, **75 m** (default) or **85 m** before starting. Choose **Options → Select field → Place fielders manually** to drag up to nine fielders into place or adjust their angles and distances. Changing the boundary before starting scales their positions proportionally. Each session keeps its own field and boundary.
3. **Manual** needs only camera permission. Tap **Start ball** before each delivery and **Stop ball** after the follow-through. Volume keys also toggle recording. Keep contact near the middle for analysis. The first frames can be lost while the encoder produces a keyframe.
4. **Automatic → Bowler** uses the camera alone. Wait for stance readiness. To use sound, choose **Machine** under **Bowler type** and allow the microphone.
5. For Machine, hold your stance and hit three well-spaced trial balls as prompted. These establish sound profiles. Use **Mark ball** to keep a trial.
6. Wait for **Listening for click + hit**. The camera's ready badge alone indicates video buffer readiness. Recalibrate after moving the phone, changing machine speed or changing batters. **Pause** discards calibration. Hold your stance again after resuming. If the microphone fails or is denied, manual marking remains available.
7. Keep the app visible. **Finish** waits for outstanding saves. Switching apps or locking the phone can interrupt an unfinished clip. **Sessions** supports replay, slow motion, scrubbing, previous/next and confirmed session deletion. Clearing storage or uninstalling deletes clips.

## Calibrate the wicket

CricLabs looks for three upright, evenly spaced stumps as the camera becomes ready. Check that the suggestion is at the batting end. A fence, the nearer stumps, an obstructed view or poor light can mislead the detector.

If no suggestion is available, tap **Manual** or **Wicket** for a starting box. Tap to position the box or drag it over the striker’s stumps. Drag a corner to fit the outer edges from base to bails. Use **Undo** to step back or **Cancel** to keep the previous guide. Only **Save guide** applies your changes. The reference appears on the live view and later replays. Use **Hide guide** during playback to see the original frame. After moving the phone, check the new suggestion. The new reference applies to subsequent clips only.

Wicket calibration is required for scaled trajectory estimates. Manual scoring works without it. The app uses the marked stumps as a scale reference, assuming a height of 71.1 cm. The image coordinates stay in the private session folder. Keep the whole wicket in view and the camera still. Small or tilted guides may prevent an estimate. Wicket markings do not automatically establish a bowled dismissal.

## Automatic tracking and scoring · experimental

Both capture modes queue each completed clip for local analysis. Incomplete analysis resumes on app launch. Opening an older clip can restore missing video dimensions. Video decoding runs one job at a time. The algorithm studies a two-second window around the marker, from 1.2 seconds before to 0.8 seconds after. Automatic clips use the three-second follow-through to infer the marker. Manual start/stop clips use their midpoint. No frames leave the device. Compressed video, track points and scores remain in app-private storage.

- Use **Contact** to pause near inferred contact when available. Slow playback helps inspect the swing without tracking graphics.
- **Estimate** means the projected result is already in Runs. Use **Review** to confirm, edit or clear. A saved correction takes precedence, even when a background analysis finishes later. Choose the latest field explicitly when rescoring a new clip after a field change. The track fit is a consistency score out of 100, with no calibrated accuracy claim.
- **Needs review** means there was insufficient evidence. Use **Score ball** to see the reason and enter a result. Missing calibration, motion blur, an obstructed bat, a tiny ball, a short track or multiple moving objects can all limit coverage. Results are experimental and have not been measured in real nets.

### How the estimate works

The app decodes upright frames up to 640 pixels on the long side. It compares motion against the previous frame and a slowly adapting background, groups moving pixels and follows compact ball candidates and elongated blade candidates. It checks for plausible contact near the stumps and fits the first 250 ms of outgoing motion, requiring at least four ball positions. The model distinguishes rising and low paths and searches for a plausible forward velocity using perspective and gravity. It cannot reliably model edges behind the wicket, depth from one camera, spin, net rebounds or catches in a real match.

Angles run clockwise from straight toward the bowler. The virtual shot distance is capped at 100 m. Aerial estimates use 80% of idealized projectile carry. Ground estimates assume 4 m/s² deceleration. These game assumptions may give different scores from an actual match. A shot traveling into the net is never observed over the whole estimated distance.

## Review technique

Open **Sessions**, select a clip and tap **Technique**. Wait for local analysis to finish. Use **View contact** or **View marker** to check the timing against the replay. Keep one batter in frame from head to shoes, with good contrast around the feet. Mark the wicket before recording for shot classification.

- **Phase 5** uses bundled MoveNet on decoded frames around the mark. The report compares stance and contact for torso lean, knee bend, ankle movement and hip shift relative to the ankles. Hip shift is a two-dimensional proxy for weight transfer. A single view cannot measure foot pressure or reliably show movement toward the camera. The bat path comes from separate blade tracking.
- **Phase 6** checks the blade and outgoing ball against rules for defensive block, straight drive, angled drive, lofted drive, sweep and a combined cut/pull category. These are possible shot families. MoveNet estimates joints. When the tracks are inconclusive the Phase 9 classifier can suggest a stroke from those joints.
- **Phase 7** gives a coaching cue when supported by visible movement. Missing joints, occlusion by pads or weak tracks can leave individual measures blank. Check the replay before changing technique.

The app stores joint coordinates and reports with clips on the device. The source includes the model in app/src/main/assets and the LiteRT libraries in app/libs. Keep both when rebuilding.

## Score a practice

1. Go to **Sessions**, open a clip and choose **Score ball**. Pick **Ground** or **Aerial** and tap the estimated endpoint on the map. On the diagram, direction runs clockwise from straight down at 0° through off at 90°, behind at 180° and leg at 270°. Use the sliders for precision. The inner ring is the selected boundary and the outside ring is 100 m. Estimate where the shot would have gone without a net.
2. Preview the result and reason. Use 0 m for a dot or **Mark wicket** to confirm a dismissal. Save, then advance to the next clip. Reopen a scored ball to edit or clear it. A clip without a score is excluded from runs, balls scored and strike rate. Estimates count until cleared or corrected.
3. Open **Scorecard** for the wagon wheel, runs, wickets, fours, sixes, dots, strike rate and remaining clips. Select a ball in the list to play it. **Edit field** changes the current field. Every saved result retains its own field snapshot unless explicitly rescored. Sessions created without a recorded boundary use 70 m.

### Practice rules

These are transparent game rules, not predictions of match outcomes. An explicitly marked wicket takes priority. Aerial shots reaching the boundary score six. Inside the rope, an aerial landing within 5 m of a fielder suggests checking for a catch. Distance runs stand until the user confirms a wicket. Ground shots stop where the path first enters a 3 m reach circle of a fielder inside the boundary. Historical virtual catches remain as saved. An uninterrupted ground shot reaching the boundary scores four.

For other shots and stops the effective distance awards 0 below 10 m, 1 from 10 m to below 40% of the boundary, 2 from 40% to below 70%, and 3 thereafter. For example, an unblocked 60 m ground shot scores 4 on a 55 m field and 3 on a 70 m field. Strike rate is 100 times runs divided by scored balls. No extras, overs or running between wickets are modeled.

## How detection works

MoveNet checks the preview up to sixteen times per second for Bowler and four times per second for Machine. A stable pose establishes guard. Bowler mode looks for coordinated glove movement, a side-on wrist and elbow swing, or a forward stride with a planted rear foot. A blocked view, distant batter, multiple people or changing camera angle can disrupt tracking. The estimated swing time may differ from contact.

In Machine mode, the microphone analyzes 16 kHz mono samples in memory. Short impulses are compared using frequency bands and sound decay. Three trial pairs establish separate click and bat profiles and a timing window. A transient from another net, a bounce, or a bat tap can confuse calibration. Each sample attempt allows 15 seconds. The phone needs to hear both sounds clearly.

In Machine mode, a recognized stance at release plus a matching click and impact saves a clip around contact. A strong click without a matching impact can save an unconfirmed clip around the median expected arrival time. The review screen distinguishes click-only captures and measured click-to-hit intervals. A click alone cannot establish a miss or wicket. A bat sound without the release click cannot trigger automatic capture. Automatic and manual marks within two seconds of each other are deduplicated. Choose Bowler or Manual if the machine sounds are unreliable.

Clips are silent. Live sound profiles and stance references stay in memory. Shot labels and measured motion examples persist in private app storage. Real-net trigger accuracy remains unmeasured.

## Implementation

Camera2 sends a preview to a TextureView and frames to a MediaCodec AVC encoder. The camera runs continuously while armed. An eight-second RAM history retains whole groups of pictures up to 12, 16 or 24 MiB at 30, 60 or 120 fps respectively. A mark selects the preceding sync frame at or before the three-second lead-in, then collects the follow-through. MP4s can contain extra lead-in, typically up to one keyframe interval. Encoder timing varies by device. At 1080p the target bitrates are 6, 10 and 16 Mb/s for 30, 60 and 120 fps. Budget about 4.5–14 MB per clip depending on rate and keyframes. Capture requires at least 64 MiB free. Manual recording streams to a temporary MP4 until stopped. Its storage cost depends on duration.

Completed clips are published via same-directory rename inside noBackupFilesDir. Partial files are cleaned on cold start. Platform backup is disabled and transfer exclusions are configured. Only camera and microphone permissions are declared. All playback, indexing and deletion run on the phone.

See [tools and datasets](RESEARCH.md) and [component notices](app/src/main/assets/Pose-NOTICE.txt).

## Build without downloading dependencies

The verified path uses a local Android Studio installation on macOS with its JBR, Kotlin compiler and D8 jar, Android SDK platform android-37.0 and build-tools 36.0.0. Bash, awk, unzip and zip are required. Set STUDIO_HOME to the directory containing plugins and jbr, and JAVA_HOME, ANDROID_HOME, KOTLIN_HOME, BUILD_TOOLS or PLATFORM to override paths. Use a recent Studio D8 compatible with your Kotlin compiler. The app targets API 35 and runs from API 26.

```sh
./build-offline.sh test
./build-offline.sh
```

The script creates build/NetPractice.apk and an untracked local test signing key. Retain that key for compatible updates. It is a development key with a public test password. Use a separate protected release key for distribution. The provided APK is test-signed. Rebuilding with a new key requires a different install or uninstalling the old app, which deletes its clips.

The Gradle files provide an alternative Android Studio project configuration with API 35, JDK 17 and Gradle 8.11.1. That path requires locally installed Gradle and cached dependencies or an initial download. Only the direct build script was tested.

## Validation

Run the JVM tests above for timestamp ordering, retention, keyframes, byte limits, recovery, grouping, boundaries, wicket calibration history, field snapshots, score aggregation, deletion, synthetic stance matching, transient detection, calibration and stance gating. For a real-device check, film a running stopwatch, mark on known seconds and inspect the first and last timestamps. Repeat with overlapping marks, pause, interruptions and low light. Verify after a cold restart in airplane mode. Before relying on the recorder for a full practice, test heat, battery drain and missed frames over 30 minutes on the intended phone.

### 0.7.0 test record

All 13 JVM suites passed, including synthetic joint movement, tracking through shot recognition and coaching, and stored analysis compatibility. On an Android 15 emulator in airplane mode, checks covered upgrading from 0.4.0 with a reviewed score, manual camera recording through replay, a synthetic H.264 lofted drive, an ambiguous swing, a general pose test clip and reopening the report after a cold restart. The pose example yielded partial measurements and correctly withheld hip shift with an unclear foot. Real batting footage, automatic machine capture in nets and sustained performance on a physical phone remain unverified.

### 0.10.0 test record

All 12 offline JVM suites passed (15 result groups). Tests covered ball colour filtering and overlap with a bat, motion gaps, synthetic nick and pad deflections, noise and timing checks, ground interceptions, historical catches, delayed analysis after a field change and explicit rescoring.

On an Android 15 emulator in airplane mode, a manual tennis/neon clip was followed by field edits during capture and pause. After resume the camera was realigned and a synthetic/pink ball selected. Finish waited for the second save. Both clips appeared in one session with their respective profiles. Review of the first offered the original field and the optional latest field.

A separate test build supplied synthetic trajectory coordinates and an impact flag on a simulated camera clip. The clean APK displayed the resulting possible caught-behind review with the score still 0/0. This verifies the review workflow. It does not establish sensitivity or specificity on real edges. No physical phone, genuine nicks, pad impacts, catches or noisy adjacent nets were tested in Phase 10.
