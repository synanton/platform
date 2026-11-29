#!/usr/bin/env python3
"""Adapters from adjudicated knowledge-annotation-v1 datasets to evaluator inputs."""
from __future__ import annotations

import json
import sys
from pathlib import Path

TOOLS = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
sys.path.insert(0, str(TOOLS / 'knowledge-annotation'))
from v6a_eval import AnnotationStatus, Occurrence, Span  # noqa: E402
from validate_gold_v2 import AnnotationError, validate_dataset  # noqa: E402

LEXICAL_STATUS = {
    'POSITIVE': AnnotationStatus.POSITIVE,
    'NEGATIVE': AnnotationStatus.NEGATIVE,
    'AMBIGUOUS': AnnotationStatus.AMBIGUOUS,
    'OUT_OF_SCOPE': AnnotationStatus.OUT_OF_SCOPE,
}


class GoldV2Error(ValueError):
    pass


def load_gold_v2(path: Path) -> dict:
    dataset = json.loads(Path(path).read_text())
    try:
        validate_dataset(dataset)
    except AnnotationError as error:
        raise GoldV2Error(str(error)) from error
    if dataset.get('schemaVersion') != 'knowledge-annotation-v1':
        raise GoldV2Error('unsupported or missing schemaVersion')
    if dataset.get('datasetStatus') != 'ADJUDICATED':
        raise GoldV2Error('dataset must be ADJUDICATED before evaluation')
    return dataset


def lexical_gold(dataset: dict) -> dict:
    mentions = []
    for occurrence in dataset.get('occurrences', []):
        if occurrence.get('producerTrack') != 'LEXICAL':
            continue
        if occurrence.get('annotationStatus') != 'POSITIVE':
            continue
        if occurrence.get('reviewStatus') != 'HUMAN_ADJUDICATED':
            continue
        span = occurrence['span']
        mentions.append({
            'id': occurrence['occurrenceId'],
            'surface': occurrence['surface'],
            'type': occurrence['semanticType'],
            'span': {'start': span['start'], 'end': span['end']},
        })
    return {'mentions': mentions}


def lexical_inventory(dataset: dict) -> list[Occurrence]:
    return track_inventory(dataset, 'LEXICAL')


def track_gold(dataset: dict, track: str) -> list[Occurrence]:
    gold = []
    for occurrence in dataset.get('occurrences', []):
        if occurrence.get('producerTrack') != track:
            continue
        if occurrence.get('annotationStatus') != 'POSITIVE':
            continue
        if occurrence.get('reviewStatus') != 'HUMAN_ADJUDICATED':
            continue
        span = occurrence['span']
        gold.append(Occurrence(
            occurrence['occurrenceId'], occurrence['surface'], occurrence['semanticType'],
            Span(span['start'], span['end']), AnnotationStatus.POSITIVE, track.lower()))
    return gold


def track_inventory(dataset: dict, track: str) -> list[Occurrence]:
    inventory = []
    for occurrence in dataset.get('occurrences', []):
        if occurrence.get('producerTrack') != track:
            continue
        status = LEXICAL_STATUS.get(occurrence.get('annotationStatus'))
        if status is None:
            raise GoldV2Error(f"unknown annotationStatus for {occurrence.get('occurrenceId')}")
        span = occurrence['span']
        inventory.append(Occurrence(
            occurrence['occurrenceId'], occurrence['surface'], occurrence['semanticType'],
            Span(span['start'], span['end']), status, track.lower()))
    return inventory
