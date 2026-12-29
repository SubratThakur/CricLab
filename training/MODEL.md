# Cricket pose classifier · model card

The model estimates one of four broad stroke families from visible joint positions. It is supplemental to the bat and ball tracker. It cannot confirm contact, distinguish a miss or leave, estimate runs or decide whether a stroke was appropriate. Scores never depend on this output. The trained Kotlin weights and training code are supplied under the project's Apache 2.0 license.

## Training source and reproducibility

[Awais Ahmad, Cricket Coaching Dataset, version 1](https://www.kaggle.com/datasets/awais69/cricket-coaching-dataset) is marked CC0 by the publisher. The archive digest is checked in extract.py. Rights to every underlying photograph were not independently verified. No source images, training poses or videos are distributed. Private match recordings were not used for training. No direct YouTube download was used.

Use Python 3.9 in an isolated environment with the packages in requirements.txt. The following commands start in the project directory. Obtain the version 1 ZIP separately. Only training needs these tools and data. Rebuilding or running the APK uses the already exported weights.

```sh
project="$PWD"
python3 -m pip install -r training/requirements.txt
mkdir -p build/training
cd build/training
python3 "$project/training/extract.py" /path/to/cricket-coaching-dataset.zip
python3 "$project/training/train.py"
cd "$project"
./build-offline.sh test
./build-offline.sh
```

The extractor uses the same bundled MoveNet Lightning model, takes only the 600 original main images from 3,600 files and skips the five augmented variants per original. Grouping 32×32 grayscale thumbnails above 0.89 Pearson correlation, including reflections, gave 587 groups. Conflicting groups and poses with weak hip, shoulder or wrist landmarks were excluded. One pose per remaining group was kept. Different views of the same player or event may still appear across splits.

A fixed stratified split (seed 91) gave 274 training and 69 test examples. Only the training subset received horizontal mirroring with anatomical joint swaps and Gaussian coordinate jitter. The MLP has 34 hip-centered, torso-normalized inputs, 48 ReLU units and four softmax outputs. Dense weights are exported in output-major order. TensorFlow and Android can differ slightly in landmark estimates. The app runs the small classifier directly in Kotlin.

## Held-out still images

| Actual family | Cut or pull | Drive | Leg glance | Scoop |
|---|---:|---:|---:|---:|
| Cut or pull | 24 | 1 | 1 | 1 |
| Cover or straight drive | 2 | 15 | 0 | 2 |
| Leg glance | 0 | 1 | 5 | 3 |
| Scoop | 0 | 0 | 1 | 13 |

Before abstention, 57/69 were correct (82.6%). At a 0.65 score threshold, 51/55 accepted images were correct (92.7%) and 14/69 were withheld. Scores are not calibrated probabilities. These figures exclude rejected poses and measure isolated images. They do not measure clip-level accuracy, coaching correctness or generalization to new players. Leg glance had only nine test examples.

## Android behavior

The app averages predictions across at least three usable frames from 150 ms before through 450 ms after the selected event and requires wrist travel. A track-based shot has priority. With only a capture marker, the app also requires the wrist midpoint to move at least one torso length within 60–250 ms around the marker. For cuts and pulls it checks starting height, horizontal travel and direction to suppress the return to guard. This can miss compact strokes. Unsupported shots may still resemble a known category. The existing cross-bat movement cue remains available when both classifiers abstain.

## Android 15 video checks

An isolated test build passed silent 640×640 H.264 windows through the production decoder, MoveNet, classifier, report and persistence code in airplane mode. For crop, frame rate and the first 16 marker times, see the [Phase 8 calibration log](../VALIDATION.md). The initial model labelled seven of eight cross-bat swings and also seven of eight resets. The timing and movement checks above were calibrated on those windows. The revised classifier labelled seven swings and zero resets in the same set.

Six more swing markers and six reset markers were selected after freezing those changes. These came from later portions of the same two recordings. All six swings received the tentative cut or pull label. None of the six resets received a label.

| Footage | Additional swing markers (s) | Additional reset markers (s) |
|---|---|---|
| [Pexels 40800361](https://www.pexels.com/video/intense-cricket-batting-practice-session-40800361/) | 20.60, 23.10, 25.15 | 21.70, 24.13, 26.15 |
| [Pexels 40799662](https://www.pexels.com/video/dynamic-cricket-batting-practice-in-outdoor-nets-40799662/) | 20.57, 22.48, 25.10 | 21.64, 23.64, 26.12 |

These markers were visually selected. Adjacent clips overlap. No coach verified shot names. The exercises test cross-bat movement only. Drive, glance and scoop still need video validation. New players, mounting angles and actual live microphone triggers need a separate field trial.

The separate installable APK, with no fixtures or test hooks, opened the saved report and displayed the trained label. A fresh manual volume-key mark on the emulator camera produced a playable clip and an unclassified report. All 12 offline JVM suites passed (14 result groups). A reference sequence generated from a perturbed training pose gave the same class in Python and Kotlin. This is an interoperability check.

## Phase 14 follow-up

Marker-only cut or pull now requires the wrist midpoint to start at least 0.8 torso lengths above the hips and cross the hip center. See the [66-marker offline comparison](../VALIDATION.md#phase-14--offline-video-replay) for coverage, errors, provenance and replay commands. The change reduced false positives only on the calibration split.
