# CricLabs product review · 0.41.0

The original review has 11 implemented priorities. Two workflows were retired to simplify setup. Physical field validation remains open. [Validation notes](VALIDATION.md) distinguish automated tests, Android interaction tests and outstanding checks.

## Wagon wheel and highlights

The pitch is centered on the field. The upper batting crease is the origin for shots, fielder placements and animated highlights. Sector labels sit outside the rope. Practice overview explains empty charts and the single-session highlight picker identifies shots by flight and region.

## Shot review and overview

Grounded and lofted shots share the recorded bearing and distance. Dashes and a hollow ring distinguish lofted shots on the wagon wheel and in animated highlights. The editor uses aligned choices and a power slider with a separate Auto control. Practice overview and Scorecard group timing, flight, effort and power readings into tiles. The comparison of hip movement by shot has been removed. The individual Technique report remains available.

## Practice review and reanalysis

Automatic nets runs appear in Home, Scorecard, replay and highlights. Projected directions and distances assume contact and remain editable. Review balls without a path in Practice overview. Completed practice sessions support a fresh video pass through Manage. Reanalysis now checks the decoded frame count against video samples and runs pose inference for every frame. The session card shows progress within each clip. The main wheel and scorecard show sector percentages for plotted shots. Accuracy against labelled, bowler-end nets deliveries remains unverified.

## Portrait framing and replay review

Each start and resume measures the live scene to set zoom. A confirmed camera move starts a new search and can reopen the full view to find a lost subject. The preview and encoder share camera framing. Refit from Options or mark the wicket when detection is uncertain. Low-confidence estimates can be reviewed on older clips with usable motion. Simulated runs stay separate from saved totals until confirmed. A runs-only correction leaves direction unknown. Actual match results remain separate.

## Automatic capture

Bowler clips use recent stance history and can trim adjacent windows at playable boundaries. Shortened tails retain an explicit marker. Replays omit pose and tracking drawings. Review and scoring controls remain available.

A partial wicket can be proposed using a pair of stumps near a visible batter. Two frames must agree. Human-bowler capture checks for shorter movements and starts as soon as the rolling buffer is ready. Replay checks improved on a small calibration sample. A separate live field test is still needed for missed balls, false starts and framing errors.

## Handheld recording

Camera stabilization is automatic on supported devices. Wicket rechecking tolerates small shifts and waits through the follow-through and clip saves. Switch off movement rechecks to keep the guide fixed during a take. The Pixel 10 reported stabilization at all three tested rates. Cricket footage is still needed to measure the effect on scoring accuracy.

## Capture review

Personal and guest sessions have local capture diagnostics. Full silent video is optional. Empty sessions retain troubleshooting information without adding to batting figures. Review checks sampled frames against events and lets the batter recover a delivery. Balance feedback uses supported hip movement. Device and nets testing with adults and juniors is outstanding.

## Wicket alignment

Start, resume and sustained camera movement trigger automatic framing. A steady batter can guide one crop without confirming a wicket. The manual controls Wicket and Re-align freeze the visible preview and look for three upright stumps on the device. The user can tap, move or resize a box, undo adjustments and confirm the batting end before saving. The reference applies to future clips. Automatic recognition of the correct end is unverified in real nets.

## Ranked priorities

| Rank | Feature | Status | Where to use it and what to check |
|---:|---|---|---|
| 1 | Replay outcomes | Implemented | Watch a corner result or a central boundary or wicket. Composite match calls preserve the separate bat and extra amounts. |
| 2 | Coverage beside accuracy | Implemented | Accuracy shows frozen predictions, unknowns, label counts and drill-down matrices. Coverage and accuracy use different denominators. |
| 3 | Missed balls and false starts | Implemented | Recover from the short camera buffer or log a miss. Place and score it later without video. Exclude a false start in replay and restore it from Manage. |
| 4 | One correction everywhere | Implemented | Review ball links contact, shot, delivery and scoring edits. A corrected contact refreshes the technique estimates for that clip. Undo controls are scoped to their kind of edit. Match and virtual results remain separate. |
| 5 | Repeat last setup | Implemented | Repeat last setup opens the last personal nets configuration. Check the source, hand, ball, boundary, field and camera. Confirm or remark the wicket before marking deliveries. Older sessions have limited metadata. |
| 6 | Practice and match scorebooks | Implemented | Enter combinations of bat runs, extras, penalties, boundaries, dismissals and batter out. Compare team runs, wickets, extras and legal balls with an independent scorebook. Scope is the deliveries in one session. |
| 7 | Physical-device evaluation | Field validation pending | Field test supports observer counts, missed and duplicate deliveries, setup notes, independent frame and shot labels, locked labels, frozen estimates, signed errors, absolute errors, coverage and CSV. Repeated Pixel 10 sessions in varied light and noise remain outstanding. |
| 8 | Review six balls quickly | Implemented | Navigate legal overs, skip to unresolved calls, filter rows or play selected clips locally without exporting. Unverified match calls occupy provisional legal slots. |
| 9 | Timing, power and balance | Implemented | Select a decoded contact frame and review the updated estimates from available tracks and poses. Personal timing and power ratings are marked separately. These are visual proxies. |
| 10 | Repeatable drill | Retired | The dedicated setup, prompts and repeat targets were removed. Existing clips, labels, technique reports and manual shot correction remain available. |
| 11 | Interactive field and wheel | Implemented | Inspect eight named regions, save a custom field preset and inspect a delivery's captured or scored field. The off and leg sides follow the batting hand. |
| 12 | Validate personal learning | Implemented | Lock a model before two later same-hand sessions. Compare shared predictions, accuracy and coverage. Adoption requires a minimum improvement. Reset learning per batting hand without deleting scores. |
| 13 | Predictable storage | Implemented | Check free space, estimated clip capacity and favourite usage. Video-only cleanup skips favourites. The whole-session deletion warning includes them. |
| 14 | Compare equivalent swings | Retired | The replay comparison action was removed. Individual frame review remains available. |

## Boundaries of the release

* The independent score is entered by a scorer. The app has no player roster, innings management, bowler figures or connected score feed.
* The app cannot independently certify bowling length, power in watts or body weight on each foot.
* Learning and clip storage stay on the phone. Share an export only when you choose to. No gains in field accuracy, retention or engagement are claimed.
* The 20 screen observations below are a design review, separate from the ranked implementation list. Some refinements and physical checks remain open.

## Screen and component checks

| Review area | Current support | Remaining usability work |
|---|---|---|
| Launch and permissions | Local launch animation, hand setup and permission recovery | Illustrated stance choices and clearer microphone alternatives |
| Home and history | Newest first, personal summary, resume, guest labels, starter prompt and unresolved link | Test outdoor readability |
| Expanded analysis | Full-screen Practice overview with totals, filtered wheel, ranked shots, region counts and replay lists. Back from replay restores the filter and scroll position. | Date ranges, match view and filters saved across launches |
| Session setup | Session type, capture and bowler controls, field preview, options and repeat | Test old source inference |
| Ball and boundary | Four radii, three ball types, colours and source | Clearer selected swatch and trial instructions |
| Camera | Frame-rate choices, guide and movement alert | Outdoor readiness checks on multiple phones |
| Wicket | Realignment and saved history | Make calibration quality visible on replay |
| Field | Drag handles, sliders, custom presets, field history | Test fine adjustments with gloves |
| Recording | Pause, resume, finish, countdown, recovery and reversible exclusions | Measure actual recovery success |
| Calibration | Replay labels, held-out labels and reset | Validate on independent sessions |
| Match review | Composite scoring, undo and unresolved queue | Compare with a live scorer |
| Processing | Progress and recovery on reopen | Per-clip retry and clearer failure reasons |
| Session scorecard | Legal-over pages, filters and unresolved-only view | Test long overs |
| Replay | Source badge, tracks, contact jump and playlist | Test sustained playback |
| Score and shot editors | Grouped actions, flight preview and per-editor undo | Check discoverability |
| Edges and dismissals | Deflection evidence and manual review | Evidence quality and independent validation |
| Technique | Estimated movement, coaching and reference comparisons | Check camera-angle judgements |
| Frame and weight review | Editable contact and recomputed estimates | Compare with high-speed reference |
| Accuracy | Separate matrices, blind labelling and cohort comparison | Collect independent evidence |
| Storage | Selective removal, favourite protection and estimated capacity | Check forecast under changing capture rates |

## Evidence and limits

The audit used the original ranked product review, the source paths below and [validation notes](VALIDATION.md). Screen checks above are a code review. Only flows explicitly listed in validation were exercised on Android for this release.

* [Replay](app/src/main/java/org/netpractice/app/ReplayOutcome.kt), [history and analysis](app/src/main/java/org/netpractice/app/ReviewScreen.kt), [scorecard](app/src/main/java/org/netpractice/app/ScoreReview.kt) and [storage](app/src/main/java/org/netpractice/app/SessionStore.kt)
* [Capture](app/src/main/java/org/netpractice/app/MainActivity.kt), [field tests](app/src/main/java/org/netpractice/app/FieldTestReport.kt) and [delivery gate](app/src/main/java/org/netpractice/app/DeliveryGate.kt)
* [Match ledger](app/src/main/java/org/netpractice/app/MatchLedger.kt), [accuracy](app/src/main/java/org/netpractice/app/AccuracyDashboard.kt) and [personal calibration](app/src/main/java/org/netpractice/app/ShotCalibration.kt)
* [Shot editor](app/src/main/java/org/netpractice/app/ShotReviewView.kt), [field regions](app/src/main/java/org/netpractice/app/PracticeGoals.kt) and [comparison](app/src/main/java/org/netpractice/app/ShotComparison.kt)
