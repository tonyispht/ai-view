# AI View

Live object recognition for Android, fully offline.

- Boxes with name and confidence for 365 object types, or 80 common ones with higher accuracy
- Several objects at once, each tracked from frame to frame
- Spoken names (on/off)
- Fast and Accurate speeds, adjustable confidence cut-off
- No internet permission

**Install:** download `ai-view.apk` from [Releases](https://github.com/tonyispht/ai-view/releases/latest). Android 8 or newer.

Speech uses the phone's text-to-speech engine. If none is installed (common without Google apps), add one such as RHVoice.

## Models

[D-FINE](https://github.com/Peterande/D-FINE) (Apache 2.0), run with ONNX Runtime:

| Buttons | File | Trained on |
|---|---|---|
| 365 types, Fast | `s_obj365.onnx` | Objects365 |
| 365 types, Accurate | `m_obj365.onnx` | Objects365 |
| 80 types, Fast | `s_obj2coco.onnx` | Objects365, then COCO |
| 80 types, Accurate | `m_obj2coco.onnx` | Objects365, then COCO |

D-FINE's authors warn that weights trained on Objects365 may be subject to that dataset's
terms. Check them before using this app commercially. All four models here used it.

`tools/export_models.py` rebuilds the model files.
