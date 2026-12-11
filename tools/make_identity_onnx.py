"""Write a tiny identity ONNX model (float32 [N] -> [N]) used by :core:native instrumented tests.

Usage: tools/.venv/Scripts/python.exe -I tools/make_identity_onnx.py <out.onnx>
"""
import sys

import onnx
from onnx import TensorProto, helper

inp = helper.make_tensor_value_info("x", TensorProto.FLOAT, ["n"])
out = helper.make_tensor_value_info("y", TensorProto.FLOAT, ["n"])
graph = helper.make_graph([helper.make_node("Identity", ["x"], ["y"])], "identity", [inp], [out])
model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 17)])
model.ir_version = 8  # readable by any ORT >= 1.10
onnx.checker.check_model(model)
onnx.save(model, sys.argv[1])
print("wrote", sys.argv[1])
