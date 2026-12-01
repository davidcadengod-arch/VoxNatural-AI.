#!/usr/bin/env python3
"""Compare released Supertonic INT8 initializers with the pinned official ONNX weights."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path

import numpy as np
import onnx
from onnx import numpy_helper


def digest(path):
    with path.open('rb') as source:
        return hashlib.file_digest(source, 'sha256').hexdigest()


def compare(source_path, release_path):
    source = onnx.load(source_path, load_external_data=False).graph
    release = onnx.load(release_path, load_external_data=False).graph
    original = {tensor.name: tensor for tensor in source.initializer}
    packed = {tensor.name: tensor for tensor in release.initializer}
    axes = {
        node.input[0]: next((attribute.i for attribute in node.attribute if attribute.name == 'axis'), 1)
        for node in release.node if node.op_type == 'DequantizeLinear' and len(node.input) >= 2
    }
    summary, matches, unresolved = Counter(), [], []

    for name, tensor in packed.items():
        if name in original:
            left = numpy_helper.to_array(original[name])
            right = numpy_helper.to_array(tensor)
            if left.dtype == right.dtype and left.shape == right.shape and left.tobytes() == right.tobytes():
                summary['unchanged_initializers'] += 1
            else:
                summary['changed_same_name'] += 1
                unresolved.append({'name': name, 'reason': 'same name with different tensor data'})
            continue

        if not name.endswith('_quantized'):
            summary['added_initializers'] += 1
            continue
        base = name.removesuffix('_quantized')
        source_weight = original.get(base)
        scale = packed.get(base + '_scale')
        zero = packed.get(base + '_zero_point')
        if source_weight is None or scale is None or zero is None:
            summary['unmapped_quantized_initializers'] += 1
            unresolved.append({'name': name, 'reason': 'source, scale or zero point missing'})
            continue

        weight = numpy_helper.to_array(source_weight)
        quantized = numpy_helper.to_array(tensor)
        scales = numpy_helper.to_array(scale)
        zeros = numpy_helper.to_array(zero)
        axis = axes.get(name)
        if scales.size > 1 and axis is None:
            candidates = [i for i, dimension in enumerate(weight.shape) if dimension == scales.size]
            axis = candidates[0] if len(candidates) == 1 else None
        if weight.shape != quantized.shape or quantized.dtype not in (np.int8, np.uint8) or (
            scales.size > 1 and (axis is None or weight.shape[axis] != scales.size)
        ):
            summary['unmapped_quantized_initializers'] += 1
            unresolved.append({'name': name, 'reason': 'shape, dtype or per-channel axis unresolved'})
            continue
        if scales.size > 1:
            shape = [1] * weight.ndim
            shape[axis] = scales.size
            scales = scales.reshape(shape)
            if zeros.size > 1:
                zeros = zeros.reshape(shape)
        values = np.rint(weight.astype(np.float64) / scales) + zeros
        limits = np.iinfo(quantized.dtype)
        expected = np.clip(values, limits.min, limits.max).astype(quantized.dtype)
        equal = int(np.count_nonzero(quantized == expected))
        summary['compared_values'] += weight.size
        summary['identical_values'] += equal
        summary['exact_quantized_tensors' if equal == weight.size else 'partial_quantized_tensors'] += 1
        matches.append({'name': name, 'dtype': str(quantized.dtype), 'shape': weight.shape,
                        'equal_values': equal, 'values': weight.size})

    return {'model': source_path.name, 'original_sha256': digest(source_path), 'int8_sha256': digest(release_path),
            'source_initializers': len(original), 'released_initializers': len(packed), 'summary': dict(summary),
            'quantized_weights': matches, 'unresolved': unresolved}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('original', type=Path)
    parser.add_argument('release', type=Path)
    args = parser.parse_args()
    print(json.dumps([compare(args.original / f'{name}.onnx', args.release / f'{name}.int8.onnx')
                      for name in ('duration_predictor', 'text_encoder', 'vector_estimator', 'vocoder')], indent=2))
