"""Extract poses from the original coaching images only, without unpacking the archive."""
from pathlib import Path
import hashlib, sys, zipfile
import cv2
import numpy as np
import tensorflow as tf

MODEL = Path(__file__).resolve().parents[1]/'app/src/main/assets/movenet.tflite'
def predictor():
    model = tf.lite.Interpreter(model_path=str(MODEL), num_threads=2)
    model.allocate_tensors()
    inp = model.get_input_details()[0]['index']
    out = model.get_output_details()[0]['index']
    def pose(image):
        image = cv2.resize(image, (192,192), interpolation=cv2.INTER_AREA)
        model.set_tensor(inp, cv2.cvtColor(image,cv2.COLOR_BGR2RGB)[None])
        model.invoke()
        return model.get_tensor(out)[0,0][:,[1,0,2]]
    return pose

if __name__ == '__main__':
    path = Path(sys.argv[1])
    assert hashlib.sha256(path.read_bytes()).hexdigest() == 'e3334fdf6fe2645d9281445c31675bb806572d7d5049f2cc98138f5c70089d06'
    pose = predictor()
    records = []
    with zipfile.ZipFile(path) as z:
        for name in sorted(z.namelist()):
            if not name.endswith('_main.jpg'):
                continue
            im = cv2.imdecode(np.frombuffer(z.read(name),np.uint8),1)
            gray = cv2.cvtColor(im,cv2.COLOR_BGR2GRAY)
            thumb = cv2.resize(gray,(32,32),interpolation=cv2.INTER_AREA)
            records.append((int(name.split('/')[1][0]),pose(im),thumb))
    assert len(records)==600
    labels,poses,thumbs=zip(*records)
    np.savez_compressed('inputs.npz',labels=labels,poses=poses,thumbs=thumbs)
