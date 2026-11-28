#!/usr/bin/env python3
"""Reproduce the V6-A3 investigation data without modifying frozen artifacts."""
import csv, difflib, json, pathlib, collections

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[5]  # platform/
FIXTURE = ROOT / 'evaluation/it-books/synthetic-ingestion-v1'
RUN = FIXTURE / 'results/run-v6a3'
DATA = HERE.parent / 'data'

def rows(path):
    out = []
    for line in pathlib.Path(path).read_text().splitlines():
        line = line.strip()
        if line.startswith('{'):
            out.append(json.loads(line.replace('\\\\"', '\\"')))
    return out

def mapping(chunk, canonical):
    start = chunk['document_offset_start']
    canonical_slice = canonical[start:chunk['document_offset_end']]
    chunk_text = chunk['chunk_text'].replace('\\n', '\n')
    matcher = difflib.SequenceMatcher(None, chunk_text, canonical_slice, autojunk=False)
    result = [None] * (len(chunk_text) + 1)
    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        if tag == 'equal':
            for offset in range(i2 - i1):
                result[i1 + offset] = start + j1 + offset
            result[i2] = start + j2
    return result, chunk_text

canonical = (DATA / 'canonical-text.txt').read_text()
gold = json.loads((FIXTURE / 'gold/manifest.json').read_text())
chunks = {c['chunk_ordinal']: c for c in rows(RUN / 'raw/chunks-json.txt')}
extraction = rows(RUN / 'raw/extraction-results-json.txt')

# INV-1: gold span audit
with (DATA / 'gold-span-audit.csv').open('w', newline='') as f:
    w = csv.writer(f, lineterminator='\n')
    w.writerow(['gold_id', 'type', 'surface', 'start', 'end', 'exact_match', 'slice', 'notes'])
    for mention in gold['mentions']:
        start, end = mention['span']['start'], mention['span']['end']
        slice_ = canonical[start:end]
        exact = slice_ == mention['surface']
        note = ''
        if not exact:
            note = 'GOLD_SPAN_MISMATCH'
        elif mention['chunkId'].endswith('appendix-a') or mention['chunkId'].endswith('appendix-b'):
            note = 'HEADING_SPAN_EXACT; table chunk range starts at TABLE, not heading'
        w.writerow([mention['id'], mention['type'], mention['surface'], start, end,
                    str(exact).lower(), slice_, note])

# INV-2: occurrence inventory
with (DATA / 'gold-occurrence-inventory.csv').open('w', newline='') as f:
    w = csv.writer(f, lineterminator='\n')
    w.writerow(['gold_id', 'type', 'surface', 'annotated_start', 'annotated_end',
                'occurrence_count', 'unannotated_count', 'all_occurrences'])
    for mention in gold['mentions']:
        surface = mention['surface']
        starts = []
        cursor = canonical.find(surface)
        while cursor != -1:
            starts.append(cursor)
            cursor = canonical.find(surface, cursor + 1)
        annotated = mention['span']['start']
        unannotated = [x for x in starts if x != annotated]
        w.writerow([mention['id'], mention['type'], surface, mention['span']['start'],
                    mention['span']['end'], len(starts), len(unannotated),
                    ';'.join(str(x) for x in starts)])

# INV-4/INV-5: mapped candidates and corrected metrics
maps = {ordinal: mapping(chunk, canonical) for ordinal, chunk in chunks.items()}
extracted = []
for result in extraction:
    chunk = chunks[result['chunk_ordinal']]
    map_, chunk_text = maps[result['chunk_ordinal']]
    for entity in json.loads(result['entities_json']):
        start = map_[entity['charStart']] if entity['charStart'] < len(map_) else None
        end = map_[entity['charEnd']] if entity['charEnd'] < len(map_) else None
        extracted.append({
            'chunkOrdinal': result['chunk_ordinal'],
            'sectionPath': chunk['section_path'],
            'surface': entity['surfaceForm'],
            'type': entity['proposedType'],
            'charStart': entity['charStart'],
            'charEnd': entity['charEnd'],
            'documentStart': start,
            'documentEnd': end,
        })

gold_by_chunk = {c['chunkId']: c for c in gold['chunks']}
metadata = {'author', 'edition', 'document id', 'spdx-license-identifier', 'source', 'version', 'cc0-1'}
stopwords = {'the', 'it', 'in', 'an', 'a', 'and', 'of', 'to', 'is', 'this', 'that', 'for', 'on', 'with', 'as', 'by', 'from'}
gold_surfaces = {m['surface'].casefold() for m in gold['mentions']}
book_title = next(m['surface'] for m in gold['mentions'] if m['type'] == 'Book')
heading_words = set()
for chunk in gold['chunks']:
    heading_words.update(word.casefold() for word in chunk['sectionPath'].split(' > ')[-1].replace(':', ' ').split())
exact_ok = []; exact_type_mismatch = []; unannotated = []; overlap = []
used = set()
for mention in gold['mentions']:
    path = gold_by_chunk[mention['chunkId']]['sectionPath']
    start, end = mention['span']['start'], mention['span']['end']
    surface = mention['surface'].casefold()
    candidates = [(i, x) for i, x in enumerate(extracted)
                  if x['sectionPath'] == path and x['documentStart'] is not None]
    exact = [(i, x) for i, x in candidates
             if x['surface'].casefold() == surface and x['documentStart'] == start and x['documentEnd'] == end]
    overlaps = [(i, x) for i, x in candidates
                if x['surface'].casefold() == surface and not (x['documentEnd'] <= start or x['documentStart'] >= end)]
    if exact:
        i, x = exact[0]; used.add(i)
        (exact_ok if x['type'] == mention['type'] else exact_type_mismatch).append((mention, x))
    elif overlaps:
        i, x = overlaps[0]; used.add(i); overlap.append((mention, x))

for i, x in enumerate(extracted):
    surface = x['surface']
    low = surface.casefold()
    if i in used:
        if any(ext is x for _, ext in exact_ok): category = 'EXACT_TYPE_OK'
        elif any(ext is x for _, ext in exact_type_mismatch): category = 'EXACT_TYPE_MISMATCH'
        else: category = 'OVERLAP'
    elif x['documentStart'] is None:
        category = 'UNMAPPED_CHUNK_PREFIX'
    elif low in gold_surfaces:
        category = 'UNANNOTATED_GOLD_SURFACE'
    elif low in metadata:
        category = 'METADATA_LEAKAGE'
    elif '\n' in surface or '\\n' in surface or '\r' in surface:
        category = 'BOUNDARY_CROSSING'
    elif any(ch.isdigit() for ch in surface):
        category = 'IDENTIFIER_OR_METRIC'
    elif low in stopwords:
        category = 'STOPWORD'
    elif low in heading_words:
        category = 'HEADING_FRAGMENT'
    elif surface.casefold() in book_title.casefold() and surface.casefold() != book_title.casefold():
        category = 'TITLE_FRAGMENT'
    elif surface in {'A Short', 'Short Technical', 'Technical Primer', 'Remote Procedure', 'Procedure Call'}:
        category = 'PHRASE_FRAGMENT'
    else:
        category = 'OTHER_CANDIDATE'
    x['category'] = category

with (DATA / 'extracted-candidate-classification.csv').open('w', newline='') as f:
    fields = ['chunk_ordinal', 'section_path', 'surface_form', 'proposed_type',
              'document_start', 'document_end', 'char_start', 'char_end', 'category']
    w = csv.DictWriter(f, fieldnames=fields, lineterminator='\n'); w.writeheader()
    for x in extracted:
        w.writerow({
            'chunk_ordinal': x['chunkOrdinal'], 'section_path': x['sectionPath'],
            'surface_form': x['surface'], 'proposed_type': x['type'],
            'document_start': x['documentStart'], 'document_end': x['documentEnd'],
            'char_start': x['charStart'], 'char_end': x['charEnd'],
            'category': x['category'],
        })

category_counts = collections.Counter(x['category'] for x in extracted)
type_correct = sum(1 for m, x in exact_ok if m['type'] == x['type'])
corrected = {
    'goldMentionCount': len(gold['mentions']),
    'extractedMentionCount': len(extracted),
    'exactSpanMatchCount': len(exact_ok) + len(exact_type_mismatch),
    'exactSpanAndTypeMatchCount': len(exact_ok),
    'exactTypeMismatchCount': len(exact_type_mismatch),
    'overlapMatchCount': len(overlap),
    'exactRecall': (len(exact_ok) + len(exact_type_mismatch)) / len(gold['mentions']),
    'exactTypeRecall': len(exact_ok) / len(gold['mentions']),
    'unmatchedExtractedCount': len(extracted) - len(used),
    'categoryCounts': dict(sorted(category_counts.items())),
    'exactMatches': [
        {'goldId': m['id'], 'surface': m['surface'], 'goldType': m['type'],
         'extractedType': x['type'], 'span': [x['documentStart'], x['documentEnd']]}
        for m, x in exact_ok + exact_type_mismatch
    ],
    'overlapMatches': [
        {'goldId': m['id'], 'surface': m['surface'], 'goldType': m['type'],
         'extractedSurface': x['surface'], 'extractedType': x['type'],
         'goldSpan': [m['span']['start'], m['span']['end']],
         'extractedSpan': [x['documentStart'], x['documentEnd']]}
        for m, x in overlap
    ],
    'status': 'FAIL',
    'note': 'Corrected chunk-to-canonical mapping via SequenceMatcher; old overlap count was a coordinate-mapping artifact.',
}
(DATA / 'corrected-mention-comparison.json').write_text(json.dumps(corrected, indent=2) + '\n')

# INV-6: provenance matrix
provenance = []
first = extraction[0] if extraction else {}
for key in ['prompt_version', 'prompt_compiled_digest', 'prompt_rendered_digest',
            'schema_version', 'schema_digest', 'finish_reason', 'gateway_request_id',
            'gateway_execution_id', 'extraction_generation']:
    provenance.append({
        'field': key,
        'observed': first.get(key),
        'classification': 'NOT_APPLICABLE' if key in {
            'prompt_version', 'prompt_compiled_digest', 'prompt_rendered_digest',
            'schema_version', 'schema_digest', 'finish_reason',
            'gateway_request_id', 'gateway_execution_id'
        } else 'PRESENT',
    })
with (DATA / 'provenance-matrix.csv').open('w', newline='') as f:
    w = csv.DictWriter(f, fieldnames=['field', 'observed', 'classification'], lineterminator='\n')
    w.writeheader(); w.writerows(provenance)

print('category counts:', dict(sorted(category_counts.items())))
print('exact span:', corrected['exactSpanMatchCount'], 'exact+type:', corrected['exactSpanAndTypeMatchCount'],
      'overlap:', corrected['overlapMatchCount'], 'unmatched:', corrected['unmatchedExtractedCount'])
