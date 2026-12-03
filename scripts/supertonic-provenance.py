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
    dequantizers = {
        node.input[0]: node
        for node in release.node if node.op_type == 'DequantizeLinear' and len(node.input) >= 2
    }
    matrix_weights = {node.input[1] for node in release.node if node.op_type == 'MatMulInteger' and len(node.input) >= 2}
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
        choice = dequantizers.get(name)
        scale = packed.get(choice.input[1]) if choice is not None else packed.get(base + '_scale')
        zero = (packed.get(choice.input[2]) if len(choice.input) > 2 else None) if choice is not None else packed.get(base + '_zero_point')
        if source_weight is None or scale is None or (zero is None and choice is None):
            summary['unmapped_quantized_initializers'] += 1
            missing = 'source weight' if source_weight is None else 'scale' if scale is None else 'zero point'
            unresolved.append({'name': name, 'reason': f'{missing} missing'})
            continue

        weight = numpy_helper.to_array(source_weight)
        quantized = numpy_helper.to_array(tensor)
        scales = numpy_helper.to_array(scale)
        zeros = numpy_helper.to_array(zero) if zero is not None else 0
        transposed = weight.ndim == 2 and weight.shape != quantized.shape and weight.T.shape == quantized.shape
        if transposed:
            weight = weight.T
        axis = next((attribute.i for attribute in choice.attribute if attribute.name == 'axis'), 1) if choice is not None else None
        if axis is None and name in matrix_weights:
            axis = weight.ndim - 1
        if scales.size > 1 and axis is None:
            candidates = [i for i, dimension in enumerate(weight.shape) if dimension == scales.size]
            axis = candidates[0] if len(candidates) == 1 else None
        if weight.shape != quantized.shape or quantized.dtype not in (np.int8, np.uint8, np.int32) or (
            scales.size > 1 and (axis is None or not -weight.ndim <= axis < weight.ndim or weight.shape[axis] != scales.size)
        ):
            summary['unmapped_quantized_initializers'] += 1
            unresolved.append({'name': name, 'reason': 'shape, dtype or per-channel axis unresolved',
                               'source_shape': source_weight.dims[:], 'release_shape': quantized.shape,
                               'dtype': str(quantized.dtype), 'scale_shape': scales.shape, 'axis': axis})
            continue
        if scales.size > 1:
            shape = [1] * weight.ndim
            shape[axis] = scales.size
            scales = scales.reshape(shape)
            if np.size(zeros) > 1:
                zeros = zeros.reshape(shape)
        limits = np.iinfo(quantized.dtype)
        def count_matches(dtype):
            values = np.rint(weight.astype(dtype) / scales.astype(dtype)).astype(np.float64) + zeros
            expected = np.clip(values, limits.min, limits.max).astype(quantized.dtype)
            return int(np.count_nonzero(quantized == expected))

        matches_f32 = count_matches(np.float32)
        matches_f64 = count_matches(np.float64)
        equal = max(matches_f32, matches_f64)
        summary['compared_values'] += weight.size
        summary['identical_values'] += equal
        summary['exact_quantized_tensors' if equal == weight.size else 'partial_quantized_tensors'] += 1
        matches.append({'name': name, 'dtype': str(quantized.dtype), 'shape': weight.shape, 'transposed': transposed,
                        'equal_values_float32': matches_f32, 'equal_values_float64': matches_f64,
                        'values': weight.size})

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
