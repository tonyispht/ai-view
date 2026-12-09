# AI View

Live object recognition for Android, fully offline.

- Boxes with name and confidence for 80 common object types
- Several objects at once, each tracked from frame to frame
- Spoken names (on/off)
- Fast, Accurate and Max modes, adjustable confidence cut-off
- No internet permission

**Install:** download `ai-view.apk` from [Releases](https://github.com/tonyispht/ai-view/releases/latest). Android 8 or newer.

Speech uses the phone's text-to-speech engine. If none is installed (common without Google apps), add one such as RHVoice.

Models: EfficientDet-Lite0, Lite2 and Lite3x (TensorFlow, Apache 2.0), trained on the COCO dataset.
