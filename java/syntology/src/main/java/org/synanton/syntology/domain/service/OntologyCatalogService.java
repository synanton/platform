package org.synanton.syntology.domain.service;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;
import org.synanton.syntology.domain.model.OntologyGraph;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyCatalogEntry;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.port.out.OntologyAdapter;
import org.synanton.syntology.domain.port.out.OntologyDraftRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;

/** Tenant-visible ontology catalog over immutable releases and actor-owned drafts. */
@Service
public class OntologyCatalogService {
    private final MetadataRepository metadataRepository;
    private final OntologyDraftRepository draftRepository;
    private final OntologyAdapter ontologyAdapter;
    private final ProjectAuthorizationService authorizationService;

    public OntologyCatalogService(
            MetadataRepository metadataRepository,
            OntologyDraftRepository draftRepository,
            OntologyAdapter ontologyAdapter,
            ProjectAuthorizationService authorizationService
    ) {
        this.metadataRepository = metadataRepository;
        this.draftRepository = draftRepository;
        this.ontologyAdapter = ontologyAdapter;
        this.authorizationService = authorizationService;
    }

    public List<OntologyCatalogEntry> listOntologies() {
        ProjectAuthorizationService.Actor actor = authorizationService.requireActor();
        Map<String, List<OntologyVersion>> releasesByOntology = new TreeMap<>();
        for (OntologyVersion version : metadataRepository.findAll(actor.tenantId())) {
            String ontologyId = version.ontologyId();
            if (ontologyId != null && !ontologyId.isBlank()) {
                releasesByOntology.computeIfAbsent(ontologyId, ignored -> new ArrayList<>()).add(version);
            }
        }
        Map<String, OntologyDraft> ownedDrafts = new LinkedHashMap<>();
        for (OntologyDraft draft : draftRepository.listDrafts(actor.tenantId(), actor.actorId())) {
            ownedDrafts.put(draft.ontologyId(), draft);
        }
        TreeSet<String> ontologyIds = new TreeSet<>(releasesByOntology.keySet());
        ontologyIds.addAll(ownedDrafts.keySet());
        List<OntologyCatalogEntry> entries = new ArrayList<>();
        for (String ontologyId : ontologyIds) {
            entries.add(entry(actor.tenantId(), ontologyId,
                    releasesByOntology.getOrDefault(ontologyId, List.of()),
                    ownedDrafts.get(ontologyId)));
        }
        return List.copyOf(entries);
    }

    public OntologyCatalogEntry getOntology(String ontologyId) {
        return listOntologies().stream()
                .filter(entry -> entry.ontologyId().equals(ontologyId))
                .findFirst()
                .orElseThrow(() -> new OntologyDraftNotFoundException(ontologyId));
    }

    private OntologyCatalogEntry entry(
            String tenantId, String ontologyId, List<OntologyVersion> releases, OntologyDraft draft) {
        Optional<OntologyVersion> active = releases.stream()
                .filter(version -> "ACTIVE".equals(version.status()))
                .max(Comparator.comparing(OntologyVersion::createdAt)
                        .thenComparing(version -> value(version.releaseId())));
        Optional<OntologyVersion> latest = releases.stream()
                .max(Comparator.comparing(OntologyVersion::createdAt)
                        .thenComparing(version -> value(version.releaseId())));
        OntologyVersion nameSource = active.orElse(latest.orElse(null));
        String name = draft != null && draft.name() != null && !draft.name().isBlank()
                ? draft.name() : nameSource != null && nameSource.label() != null ? nameSource.label() : ontologyId;
        String description = draft != null ? draft.description() : nameSource != null ? value(nameSource.description()) : "";
        String status = draft != null ? "DRAFT" : active.isPresent() ? "ACTIVE"
                : latest.isPresent() ? "PUBLISHED" : "DRAFT";
        List<String> namespaces = draft != null ? draft.namespaces()
                : releaseNamespaces(tenantId, active.orElse(latest.orElse(null)));
        List<Instant> created = new ArrayList<>();
        List<Instant> updated = new ArrayList<>();
        for (OntologyVersion release : releases) {
            created.add(release.createdAt());
            updated.add(release.createdAt());
        }
        if (draft != null) {
            created.add(draft.createdAt());
            updated.add(draft.updatedAt());
        }
        Instant createdAt = created.stream().min(Comparator.naturalOrder()).orElse(null);
        Instant updatedAt = updated.stream().max(Comparator.naturalOrder()).orElse(null);
        return new OntologyCatalogEntry(
                ontologyId, name, description, status, List.copyOf(namespaces),
                active.map(OntologyCatalogService::releaseSummary).orElse(null),
                latest.map(OntologyCatalogService::releaseSummary).orElse(null),
                draft == null ? null : new OntologyCatalogEntry.DraftSummary(
                        draft.revision(), draft.ownerActorId(), draft.updatedBy(),
                        draft.createdAt(), draft.updatedAt()),
                createdAt, updatedAt);
    }

    private List<String> releaseNamespaces(String tenantId, OntologyVersion release) {
        if (release == null) {
            return List.of();
        }
        try {
            OntologyGraph graph = ontologyAdapter.loadOntology(tenantId, release.version());
            TreeSet<String> namespaces = new TreeSet<>();
            for (OntologyGraph.GraphNode node : graph.nodes()) {
                String namespace = namespaceOf(node.id());
                if (namespace != null) {
                    namespaces.add(namespace);
                }
            }
            return List.copyOf(namespaces);
        } catch (RuntimeException unavailable) {
            throw new DataAccessResourceFailureException(
                    "Ontology release artifact could not be read", unavailable);
        }
    }

    private static String namespaceOf(String uri) {
        if (uri == null) {
            return null;
        }
        int hash = uri.lastIndexOf('#');
        int slash = uri.lastIndexOf('/');
        int split = Math.max(hash, slash);
        return split > 0 ? uri.substring(0, split + 1) : null;
    }

    private static OntologyCatalogEntry.ReleaseSummary releaseSummary(OntologyVersion version) {
        return new OntologyCatalogEntry.ReleaseSummary(
                version.releaseId(), version.version(), version.status(),
                version.releaseDigest(), version.createdAt());
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }
}
