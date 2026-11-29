#!/usr/bin/env python3
"""Immutable run-directory capture with checksums and overwrite refusal."""
from __future__ import annotations

import hashlib
import json
from pathlib import Path

from manifest import validate_manifest


def _digest(path: Path) -> str:
    return 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest()


def write_run(out_dir: Path, manifest: dict, raw_candidates, evaluated_results) -> dict:
    out_dir = Path(out_dir)
    if out_dir.exists() and any(out_dir.iterdir()):
        raise FileExistsError(f'refusing to overwrite existing run directory: {out_dir}')
    out_dir.mkdir(parents=True, exist_ok=True)
    raw_path = out_dir / 'raw-candidates.json'
    eval_path = out_dir / 'evaluated-results.json'
    raw_path.write_text(json.dumps(raw_candidates, indent=2, sort_keys=True) + '\n')
    eval_path.write_text(json.dumps(evaluated_results, indent=2, sort_keys=True) + '\n')
    record = dict(manifest)
    record['artifacts'] = {
        'rawCandidates': _digest(raw_path),
        'evaluatedResults': _digest(eval_path),
    }
    validate_manifest(record)
    manifest_path = out_dir / 'manifest.json'
    manifest_path.write_text(json.dumps(record, indent=2, sort_keys=True) + '\n')
    files = [raw_path, eval_path, manifest_path]
    sums = '\n'.join(f"{_digest(path)[len('sha256:'):]}  {path.name}" for path in files) + '\n'
    (out_dir / 'SHA256SUMS').write_text(sums)
    return record
