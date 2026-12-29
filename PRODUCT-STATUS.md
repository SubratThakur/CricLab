# CricLabs product review • 0.23.0

The original offline review ranked 14 improvements for 0.17. **2 are complete, 11 are partial and 1 is pending** against the full feature descriptions. The released controls and remaining work are listed separately. A feature counts as complete when its core workflow is available. No status implies a measured gain in real-world accuracy or player engagement.

## Ranked backlog

| Rank | Feature | Status | Available now | Still needed |
|---:|---|---|---|---|
| 1 | Replay outcomes | Complete | Corner badge, timed central celebration, source, unknown and review states. Scrubbing and pausing clear the centre. | Measure how quickly players read the call outdoors. |
| 2 | Coverage beside accuracy | Complete | Separate shot and score counts, coverage, accuracy, unknowns and drill-down confusion matrices with frozen predictions. | Collect independent labels to quantify real-world performance. |
| 3 | Missed balls and false starts | Partial | Mark ball, volume-key backup, duplicate protection and a separate observer tally in Field test. | Reversible “Not a delivery”, missed-ball tally in ordinary nets after the buffer expires, and a clearer countdown. |
| 4 | One correction everywhere | Partial | Edits update replay, wheel, virtual card and highlight exports. Flight preview and shot-edit undo preserve verified results. | Combine review forms, support contact edits and make undo available for all calls. |
| 5 | Repeat last setup | Pending | Saved hand, camera, ball and boundary preferences are reusable. | One action to repeat the last personal setup including field and source, confirm alignment and show changed settings. |
| 6 | Practice and match scorebooks | Partial | Separate totals, guest isolation, verified extras and wickets. Nets supports wide and height no-ball calls, bat runs on height no-balls, and legal overs. | Store simultaneous match bat runs, extra amounts, boundary type, dismissal and dismissed batter. Reconcile against an independent scorebook. |
| 7 | Physical-device evaluation | Partial | Observer taps, signed delays, missed, duplicate and unpaired clips, shot labels and CSV export. | Independent contact-frame references, a locked evaluation cohort and repeated real-phone sessions under varied lighting and noise. |
| 8 | Review six balls quickly | Partial | Six-clip navigation, contact jump and exportable selected highlights. | Next unresolved ball, legal-over grouping and a playlist that needs no video export. |
| 9 | Timing, power and balance | Partial | Frame review, motion estimates, timing and power edits, and weight-transfer comparisons. | Move contact, reanalyse just that clip and distinguish user ratings from measured estimates throughout. |
| 10 | Repeatable drill | Partial | Twelve-ball sets, explicit labels and repeatable shot targets. | Target sector, selectable length, missed attempts, pinned best example and a cue for the next session. |
| 11 | Interactive field and wheel | Partial | Handed axes, fitted boundary, editable fields, built-in presets, per-ball snapshots, five colour filters and four tappable sectors. | Named cricket regions such as cover and midwicket, saved custom presets and easier inspection of historical field positions. |
| 12 | Validate personal learning | Partial | Labelled examples, profile isolation, abstention, original versus personal comparisons and frozen match predictions. | Held-out later sessions with comparable coverage, profile-wide reset and an explicit threshold for adopting a change. |
| 13 | Predictable storage | Partial | Free-space guard, size estimates, video-only removal, retained analysis and confirmed session deletion. | Remaining clip capacity, favourite protection and a storage overview. |
| 14 | Compare equivalent swings | Partial | Side-by-side stills from one session aligned to saved events, with offsets and uncertainty labels. | Saved references across sessions and camera-angle compatibility checks. |

## Recommended next work

1. **Recovery and review** — let an incorrect trigger be excluded and restored without deleting the clip. Reconcile the resulting count with the independent field log.
2. **Scoring** — store a structured match delivery before claiming team totals. Verify a no-ball plus a boundary and a run-out after completed runs.
3. **Real-phone evaluation** — compare the same frozen model on later sessions, recording independent counts and contact times. Report missed clips and abstentions alongside accuracy.
4. **Return to practice** — repeat the last personal setup, preselect a drill and compare with a saved reference.

## Screen and component checks

| Review area | Current support | Remaining usability work |
|---|---|---|
| Launch and permissions | Local launch animation, hand setup and permission recovery | Illustrated stance choices and clearer microphone alternatives |
| Home and history | Newest first, personal summary, resume and guest labels | A first-six-balls prompt and unresolved count |
| Expanded analysis | Filtered wheel, sector counts and replay lists | Date ranges, match view and remembered selection |
| Session setup | Automatic default, manual controls and help | One-line summary and quicker repeat |
| Ball and boundary | Four radii, three ball types, colours and source | Clearer selected swatch and trial instructions |
| Camera | Frame-rate choices, guide and movement alert | Outdoor readiness checks on multiple phones |
| Wicket | Realignment and saved history | Make calibration quality visible on replay |
| Field | Drag handles, sliders, presets, snapshots | Saved custom layouts |
| Recording | Pause, resume, finish and queued processing | Reversible false-start control and missed-ball count |
| Calibration | Drills and editable labels | Independent reference sets and reset |
| Match review | Large correct and incorrect controls and explicit extras | Composite scoring and a skip-to-next queue |
| Processing | Progress and recovery on reopen | Per-clip retry and clearer failure reasons |
| Session scorecard | Six-clip strip, totals, coloured filters and ball rows | Legal-over pages and unresolved-only view |
| Replay | Source badge, tracks, guide and contact jump | Local playback shortlist |
| Score and shot editors | Flight preview, editable shot and delivery call | Single form and complete undo |
| Edges and dismissals | Deflection evidence and manual review | Evidence quality and independent validation |
| Technique | Estimated movement and coaching cues | Comparable saved examples |
| Frame and weight review | Frame stepping and shot-family comparison | Editable contact reference and recomputation |
| Accuracy | Separate matrices, denominators and drill-down | Blind evaluation across later sessions |
| Storage | Selective removal and session deletion | Favourites and capacity forecast |

## Evidence and limits

The audit used the original ranked product review, the source paths below and [validation notes](VALIDATION.md). Screen checks above are a code review. Only flows explicitly listed in validation were exercised on Android for this release.

* [Replay](app/src/main/java/org/netpractice/app/ReplayOutcome.kt), [history and analysis](app/src/main/java/org/netpractice/app/ReviewScreen.kt), [scorecard](app/src/main/java/org/netpractice/app/ScoreReview.kt) and [storage](app/src/main/java/org/netpractice/app/SessionStore.kt)
* [Capture](app/src/main/java/org/netpractice/app/MainActivity.kt), [field tests](app/src/main/java/org/netpractice/app/FieldTestReport.kt) and [delivery gate](app/src/main/java/org/netpractice/app/DeliveryGate.kt)
* [Match ledger](app/src/main/java/org/netpractice/app/MatchLedger.kt), [accuracy](app/src/main/java/org/netpractice/app/AccuracyDashboard.kt) and [personal calibration](app/src/main/java/org/netpractice/app/ShotCalibration.kt)
* [Shot editor](app/src/main/java/org/netpractice/app/ShotReviewView.kt), [drills](app/src/main/java/org/netpractice/app/PracticeGoals.kt) and [comparison](app/src/main/java/org/netpractice/app/ShotComparison.kt)
