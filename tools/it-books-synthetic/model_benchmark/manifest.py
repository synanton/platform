#!/usr/bin/env python3
"""Provider-neutral external-model experiment manifest validation."""
from __future__ import annotations

import re
from typing import Any

PROFILES = {'GPU5', 'GPU7', 'EXTERNAL_VM', 'SYNTHETIC'}
DIGEST = re.compile(r'^sha256:[0-9a-f]{64}$')
SECRET_KEYS = ('api_key', 'apikey', 'secret', 'password', 'passwd', 'authorization',
               'bearer', 'token', 'credential', 'private_key', 'access_key', 'client_secret')
CREDENTIAL_VALUE = re.compile(
    r'(?i)(?:\b(?:sk-[A-Za-z0-9_-]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|'
    r'github_pat_[A-Za-z0-9_]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16})\b|'
    r'Bearer\s+\S+|-----BEGIN (?:RSA |OPENSSH |EC |PGP )?PRIVATE KEY-----)')


class ManifestError(ValueError):
    pass


def _require(node: dict, fields, where):
    for field in fields:
        if field not in node or node[field] in (None, ''):
            raise ManifestError(f'{where}: missing {field}')


def _scan_secrets(value: Any, path='root'):
    if isinstance(value, dict):
        for key, child in value.items():
            lowered = str(key).lower()
            if any(secret in lowered for secret in SECRET_KEYS):
                raise ManifestError(f'{path}.{key}: secret-like fields are not allowed')
            _scan_secrets(child, f'{path}.{key}')
    elif isinstance(value, list):
        for index, child in enumerate(value):
            _scan_secrets(child, f'{path}[{index}]')
    elif isinstance(value, str) and CREDENTIAL_VALUE.search(value):
        raise ManifestError(f'{path}: credential-like value is not allowed')


def validate_manifest(manifest: dict) -> dict:
    if not isinstance(manifest, dict):
        raise ManifestError('root: manifest must be an object')
    _require(manifest, ['schemaVersion', 'runId', 'profile', 'provider', 'modelId',
                        'modelRevision', 'runtime', 'quantization', 'corpusDigest',
                        'promptDigest', 'schemaDigest', 'evaluatorVersion',
                        'configurationDigest', 'createdAt'], 'root')
    if manifest['schemaVersion'] != 'model-experiment-manifest-v1':
        raise ManifestError('root: unsupported schemaVersion')
    if manifest['profile'] not in PROFILES:
        raise ManifestError('root: unsupported profile')
    for field in ['corpusDigest', 'promptDigest', 'schemaDigest', 'configurationDigest']:
        if not isinstance(manifest[field], str) or not DIGEST.fullmatch(manifest[field]):
            raise ManifestError(f'{field}: must be sha256:<64 lowercase hex>')

    profile = manifest['profile']
    if profile == 'GPU5':
        _require(manifest, ['gpu', 'harnessVersion'], 'GPU5')
        _require(manifest['gpu'], ['node', 'deviceUuid', 'driverVersion', 'cudaVersion'], 'GPU5.gpu')
    elif profile == 'GPU7':
        _require(manifest, ['external', 'harnessVersion'], 'GPU7')
        _require(manifest['external'], ['providerId', 'modelId', 'pricingPolicy'], 'GPU7.external')
    elif profile == 'EXTERNAL_VM':
        _require(manifest, ['externalVm', 'harnessVersion'], 'EXTERNAL_VM')
        _require(manifest['externalVm'], ['provider', 'region', 'gpuModel', 'gpuUuid'], 'EXTERNAL_VM.externalVm')
    else:
        _require(manifest, ['harnessVersion'], 'SYNTHETIC')

    _scan_secrets(manifest)
    return {
        'runId': manifest['runId'],
        'profile': profile,
        'provider': manifest['provider'],
        'modelId': manifest['modelId'],
        'evaluatorVersion': manifest['evaluatorVersion'],
    }
