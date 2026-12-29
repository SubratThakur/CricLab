# Offline cricket analysis | Tools and data review

Version 0.17.0 bundles Google’s [MoveNet SinglePose Lightning](https://www.kaggle.com/models/google/movenet/tfLite/singlepose-lightning-tflite-float16/1) and [LiteRT](https://github.com/google-ai-edge/LiteRT) for local pose inference. Both use Apache 2.0. See [notices and hashes](app/src/main/assets/Pose-NOTICE.txt). Bat and ball tracking use local rules. The [cricket pose classifier](training/MODEL.md) uses locally trained weights. No third-party cricket footage is included. See [Phase 8 calibration](VALIDATION.md) for limited real-net observations.

## Shortlist for the next prototype

| Resource | What it could contribute | Decision |
|---|---|---|
| [MediaPipe](https://github.com/google-ai-edge/mediapipe) | Pose landmarks for stance, head position and front-foot movement. | Apache-2.0 framework. Test a bundled model with separate, documented weight licensing. Benchmark right- and left-handed batters in pads. Do not derive pressure under the feet from pose alone. |
| [OpenCV](https://github.com/opencv/opencv) | Camera calibration, image stabilization checks, optical flow and region tracking. | Apache-2.0 current project. Use on-device for visibility checks before attempting ball classification. |
| [Cricket Project ball tracking](https://universe.roboflow.com/cricket-project/ball-tracking-ep61l) | Candidate examples for ball detection. | The listing declares CC BY 4.0. Inspect individual image provenance, annotations and train/test overlap before using. Avoid a hosted inference endpoint. |
| [Cricsheet](https://cricsheet.org/licensing/) | Real delivery outcomes for testing score aggregation and dismissal rules. | Most data uses the Open Data Commons Attribution License. XML match data uses CC BY 4.0. Preserve notices and attribution. It cannot reveal the path of a ball in the nets. |
| [Cricket Strokes](https://arpane4c5.github.io/CricketStrokesDataset.html) | Example of start/end frame annotations for cricket actions. | Match highlights at 25 fps differ from a continuous phone stream. Use the annotation idea. Redistribution rights need checking. |
| [CricPose360](https://github.com/KMobin555/CricPose360) | Pose-based classification research with 3,030 clips. | Exclude until the README and repository license discrepancy, underlying video rights and model terms are resolved. |

## How to establish cricket accuracy

For a Phase 2 pilot, collect consented sessions from a fixed phone at different distances, with adjacent nets, left- and right-handed players, daylight and indoor lighting. An independent observer should log each release, arrival at the batter, contact, leave, miss, pad impact, shadow swing and stray sound. Phase 2 processes microphone samples transiently with permission. No audio is saved. Keep evaluation footage local and separate from any opt-in dataset.

Split by player, session and venue before training. Never split adjacent frames from the same delivery across training and test sets. Compare automatic detections to independent timestamps, match at most one prediction per ball, and report precision, recall, duplicates and absolute timing error. Report results for misses and leaves separately. A collection of only hand-marked clips cannot measure false positives between balls.

For coaching, use two independent cricket coaches to annotate a subset of the same balls, including an “unclear” option. Measure disagreement before making correctness claims. Retain player edits. When estimating virtual scores, show the rule and how many deliveries could be assessed. A net truncates flight, so full-field outcomes remain simulations.
