# Continuous batting replay

## Historical benchmark

The human-bowler mode now watches for paired hands held to one side, followed by a rapid crossing of the torso. It requires visible shoulders, hips and leg support and limits torso drift. This helps when a batter starts with a high bat. The crossing detector waits 1.25 s after a swing before learning a new guard to reduce repeat marks during resets. Machine-mode stance rules are unchanged.

## Calibration results

The first 125 ms sampling schedule detected 24 of 41 visually marked swings, up from 4 using the previous matcher. Neither produced an unmatched trigger on this schedule. Each sample uses the first available video frame at or after the scheduled time. The first sample is at or after 3 s. A detection pairs one-to-one with a visual marker within 500 ms, counting the raw matcher time. Any other trigger, including a duplicate or a late one, is unpaired.

| Local source name | Frames decoded | Previous hits | Current hits |
|---|---:|---:|---:|
| [40800361.mp4](https://www.pexels.com/video/intense-cricket-batting-practice-session-40800361/) | 1040 | 1/17 | 9/17 |
| [40799662.mp4](https://www.pexels.com/video/dynamic-cricket-batting-practice-in-outdoor-nets-40799662/) | 1137 | 0/19 | 12/19 |
| [32928952.mp4](https://www.pexels.com/video/dynamic-cricket-practice-session-outdoors-32928952/) | 184 | 0/1 | 0/1 |
| [front.mp4](https://github.com/ahmaddii/Pose_Estimation_for_Cricket_Batter/blob/716bdd8cd30a9035859311422d1e93f3ee043251/test_swing.mp4) | 639 | 2/3 | 2/3 |
| [side.mov](https://github.com/alenabygith/sports_pose_analysis-cricket-/blob/19bd8638b02f2d0a7528121fc00a98686947805d/sports_pose_analysis/SampleSideonSideBatting.mov) | 187 | 1/1 | 1/1 |

| Offset in ms | Previous hits | Current hits | Previous unpaired | Current unpaired |
|---:|---:|---:|---:|---:|
| 0 | 4 | 24 | 0 | 0 |
| 25 | 3 | 24 | 0 | 0 |
| 50 | 4 | 18 | 0 | 3 |
| 75 | 2 | 16 | 1 | 4 |
| 100 | 5 | 25 | 0 | 0 |
| All schedules | 18/205 | 107/205 | 1 | 7 |

All five schedules reuse the same 41 swings. Some offsets select the same 24 fps frames. The two similar front-view drills account for all gains and six extra unpaired triggers. One side-on detection was 750 ms late in both versions. The marker file uses visual review of the two long drills at six frames per second, including additional swings and corrected times compared with earlier selected windows. A later check confirmed another stroke at 41.93 s in 40800361. The remaining three sources reuse the earlier visual labels. Timestamps are approximate and the drills informed tuning. These results cover swing motion, including pauses and returns to guard between swings. They cannot establish ball arrival, contact, leaves, actual saved clips, or accuracy on unfamiliar players and cameras.

## Reproduce

Use authorized local copies named as above. No recordings or extracted poses ship with the app. With Kotlin, Java and the packages in requirements.txt installed, run this Bash script from the project directory. Use the same saved poses and the earlier StanceMatcher.kt to compare versions.

```bash
set -eu
videos=/path/to/local/videos
out=build/delivery
mkdir -p "$out"
app=app/src/main/java/org/netpractice/app
kotlinc "$app/PoseFrame.kt" "$app/StanceMatcher.kt" training/DeliveryReplay.kt -include-runtime -d "$out/replay.jar"
while read -r name markers; do
    video="$videos/$name.mp4"
    crop=()
    case "$name" in
        40800361|40799662) crop=(--crop 1140 450 1440) ;;
        32928952) crop=(--crop 0 760 1080) ;;
        side) video="$videos/side.mov" ;;
    esac
    python3 training/delivery_poses.py "$video" "${crop[@]}" > "$out/$name.txt"
    echo "$name"
    java -jar "$out/replay.jar" "$out/$name.txt" 125 $markers
done < training/delivery_markers.txt
```

The replay uses the bundled MoveNet model via TensorFlow Lite 2.16.2, OpenCV 4.11 and nearest-neighbor resizing. Cropped views simulate fixed batter framing. Camera preview scaling, dropped frames and on-device scheduling may change the result.

## Check a single recording

Use the same jar with elapsed milliseconds and 17 MoveNet x, y, confidence triples on each line. Sample at the actual preview cadence, or use frames about 62.5 ms apart for a controlled comparison. Supply your own visual markers after the flag. The following numbers are an example.

```bash
java -jar build/delivery/replay.jar poses.txt --recorded 4000 8500 13200
```

This mode skips the first 1.5 seconds, uses every subsequent observation, and places the mark halfway between the prior observed frame and the confirming frame when a guard has been seen. It reports one match per reference within one second and lists misses and extra triggers. Markers must be more than two seconds apart. The original numeric interval mode retains its historical 3-second warm-up and half-second tolerance.

This checks the pose matcher. Camera sampling, permissions, gate decisions, recording limits and whether the saved clip decodes still need device checks. Keep recordings and pose files outside the source tree.
