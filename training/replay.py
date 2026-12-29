"""Print MoveNet poses and labeled markers for Replay.kt from locally licensed footage."""
from pathlib import Path
import sys
import cv2
import tensorflow as tf

root = Path(__file__).resolve().parent
model = tf.lite.Interpreter(model_path=str(root.parent / "app/src/main/assets/movenet.tflite"), num_threads=1)
model.allocate_tensors()
input_id = model.get_input_details()[0]["index"]
output_id = model.get_output_details()[0]["index"]

manifest = Path(sys.argv[2]) if len(sys.argv) > 2 else root / "markers.txt"
rows = manifest.read_text().splitlines()
for i, row in enumerate(rows):
    if row.startswith("#") or not row:
        continue
    if row.startswith(">"):
        name, left, top, size = row[1:].split()
        x, y, side = map(int, (left, top, size))
        cap = cv2.VideoCapture(str(Path(sys.argv[1]) / name))
        if not cap.isOpened():
            raise ValueError(f"Cannot read {name}")
        fps = cap.get(cv2.CAP_PROP_FPS)
        if not fps or fps != fps or fps == float("inf") or fps < 0:
            raise ValueError(f"Invalid frame rate in {name}: {fps}")
        print("-")
        # Preserve the full frame clock, but run inference only around the labeled events.
        events = []
        for marker_row in rows[i + 1:]:
            if marker_row.startswith(">"):
                break
            if marker_row and not marker_row.startswith("#"):
                events.extend(map(int, marker_row.split()[2:]))
        if not events:
            raise ValueError(f"No markers for {name}")
        frame = -1
        while cap.grab():
            frame += 1
            ms = round(frame * 1000 / fps)
            if ms > max(events) + 800:
                break
            if all(not event - 1200 <= ms <= event + 800 for event in events):
                continue
            ok, image = cap.retrieve()
            if not ok:
                raise ValueError(f"Decode error in {name} at frame {frame}")
            square = image[y:y+side, x:x+side]
            assert square.shape[:2] == (side, side)
            small = cv2.resize(square, (192, 192), interpolation=cv2.INTER_NEAREST_EXACT)
            model.set_tensor(input_id, small[None, :, :, ::-1].copy())
            model.invoke()
            joints = model.get_tensor(output_id).reshape(17, 3)[:, [1, 0, 2]]
            print(ms, *joints.flatten())
        cap.release()
    else:
        split, label, *markers = row.split()
        for marker in markers:
            print("@" + split, name, marker, label)
