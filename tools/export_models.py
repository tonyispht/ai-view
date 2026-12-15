"""Makes the four model files in app/src/main/assets from the published D-FINE weights.

In an empty folder:
  git clone https://github.com/Peterande/D-FINE
  pip install torch torchvision onnx pyyaml scipy tensorboard faster-coco-eval calflops loguru transformers
  download dfine_{s,m}_{obj365,obj2coco}.pth into weights/ from
  https://github.com/Peterande/storage/releases/tag/dfinev1.0
  mkdir out && python export_models.py
"""
import sys, numpy as np, torch, torch.nn as nn, onnx
from onnx import numpy_helper, TensorProto, helper
sys.path.insert(0, 'D-FINE')
from src.core import YAMLConfig

def half_storage(m):
    """Keep weights as float16 in the file; cast back to float32 on load."""
    g, casts = m.graph, []
    for init in list(g.initializer):
        if init.data_type != TensorProto.FLOAT: continue
        a = numpy_helper.to_array(init)
        if a.size < 256 or np.abs(a).max() > 6e4: continue
        name = init.name
        init.CopyFrom(numpy_helper.from_array(a.astype(np.float16), name + '_h'))
        casts.append(helper.make_node('Cast', [name + '_h'], [name], to=TensorProto.FLOAT))
    nodes = casts + list(g.node); del g.node[:]; g.node.extend(nodes)

for name in ['s_obj365', 'm_obj365', 's_obj2coco', 'm_obj2coco']:
    size, ds = name.split('_')
    cfg = YAMLConfig(f'D-FINE/configs/dfine/objects365/dfine_hgnetv2_{size}_{ds}.yml')
    cfg.yaml_cfg['HGNetv2']['pretrained'] = False
    ck = torch.load(f'weights/dfine_{name}.pth', map_location='cpu', weights_only=False)
    cfg.model.load_state_dict(ck['ema']['module'] if 'ema' in ck else ck['model'])
    net = cfg.model.deploy().eval()
    class Raw(nn.Module):
        def __init__(s): super().__init__(); s.net = net
        def forward(s, images):
            o = s.net(images); return o['pred_logits'], o['pred_boxes']
    x = torch.rand(1, 3, 640, 640)
    with torch.no_grad():
        ref = Raw().eval()(x)
        torch.onnx.export(Raw().eval(), (x,), f'out/{name}.onnx', input_names=['images'],
                          output_names=['logits', 'boxes'], opset_version=17, dynamo=False)
    m = onnx.load(f'out/{name}.onnx'); half_storage(m); onnx.checker.check_model(m)
    onnx.save(m, f'out/{name}.onnx')
    print(name, 'classes', ref[0].shape, flush=True)
