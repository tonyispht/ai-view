# Better detection models

**Why:** EfficientDet-Lite knows 80 object types and is not accurate enough.

**Approaches considered:** (1) D-FINE trained on Objects365: 365 names, less polished on the common
80. (2) D-FINE fine-tuned on COCO: 80 names, much more accurate. **Picked: both**, selectable.
(YOLO26 was passed over because it is AGPL-3.0.)

**Design:** two buttons, names (365 / 80) and speed (Fast = S, Accurate = M), replacing the three
modes. ONNX Runtime replaces TensorFlow Lite. Boxes, tracking, speech, slider, offline and signing
are unchanged. Weights are stored as float16.

**Not included:** naming arbitrary things (species, car make).
