#!/usr/bin/env python3
"""Compare the two published Kitten representations without expanding two checkpoints."""
import argparse
import json
from pathlib import Path

import torch
from kittenml.kittentts2.weights import load_lm_weights, plain_shards, weights_path
from safetensors import safe_open


def compare(directory):
    torch.set_num_threads(4)
    config = json.loads((directory / "config.json").read_text())
    _, shards = plain_shards(directory, config)
    if not shards:
        raise ValueError("There is no BF16 checkpoint")
    packed_file = weights_path(directory, config, "packed")
    with safe_open(str(packed_file), framework="pt") as asset:
        packed_names = {name.split("::", 1)[0] for name in asset.keys()}
    full_names, numerical_differences, byte_differences = set(), [], []
    for shard in shards:
        with safe_open(str(shard), framework="pt") as asset:
            for name in asset.keys():
                full_names.add(name)
                if name not in packed_names:
                    continue
                original = asset.get_tensor(name)
                restored = load_lm_weights(directory, config, "packed", include=lambda key: key == name)[name]
                compatible = original.dtype == restored.dtype and original.shape == restored.shape
                if not compatible or not torch.equal(original, restored):
                    numerical_differences.append(name)
                if not compatible or not torch.equal(original.reshape(-1).view(torch.uint8), restored.reshape(-1).view(torch.uint8)):
                    byte_differences.append(name)
    return dict(tensors=len(full_names), absent_in_packed=sorted(full_names - packed_names),
                absent_in_bf16=sorted(packed_names - full_names), numerical_differences=numerical_differences,
                byte_differences=byte_differences)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("assets", type=Path)
    args = parser.parse_args()
    print(json.dumps(compare(args.assets), indent=2))
