"""Extract letterboxed MoveNet poses from local video for DeliveryReplay.kt."""
import argparse
from pathlib import Path
import cv2
import numpy as np
import tensorflow as tf

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('video')
parser.add_argument('--crop', nargs=3, type=int, metavar=('X', 'Y', 'SIDE'),
                    help='Use a fixed square in source pixels, e.g. from markers.txt')
args = parser.parse_args()
model = Path(__file__).resolve().parent.parent / 'app/src/main/assets/movenet.tflite'
engine = tf.lite.Interpreter(model_path=str(model), num_threads=1)
engine.allocate_tensors()
input_id = engine.get_input_details()[0]['index']
output_id = engine.get_output_details()[0]['index']
video = cv2.VideoCapture(args.video)
if not video.isOpened():
    raise ValueError("Cannot open video")
try:
    while True:
        ok, image = video.read()
        if not ok:
            break
        if args.crop:
            left, top, side = args.crop
            h, w = image.shape[:2]
            if min(left, top) < 0 or side <= 0 or left + side > w or top + side > h:
                raise ValueError(f"Requested square lies outside {w}x{h} video")
            image = image[top:top+side, left:left+side]
        h, w = image.shape[:2]
        ratio = 192 / max(w, h)
        width, height = round(w * ratio), round(h * ratio)
        x, y = (192 - width) // 2, (192 - height) // 2
        square = np.zeros((192, 192, 3), dtype=np.uint8)
        square[y:y+height, x:x+width] = cv2.resize(
            image, (width, height), interpolation=cv2.INTER_NEAREST_EXACT
        )[:, :, ::-1]
        engine.set_tensor(input_id, square[None])
        engine.invoke()
        joints = engine.get_tensor(output_id).reshape(17, 3)[:, [1, 0, 2]]
        print(round(video.get(cv2.CAP_PROP_POS_MSEC)), *joints.flatten())
finally:
    video.release()
