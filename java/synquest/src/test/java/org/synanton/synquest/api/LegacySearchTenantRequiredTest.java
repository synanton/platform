package org.synanton.synquest.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.MissingTenantContextException;
import org.synanton.common.tenant.TenantContext;
import org.synanton.synquest.api.dto.IndexStats;
import org.synanton.synquest.api.dto.SearchRequest;
import org.synanton.synquest.api.dto.SearchResponse;
import org.synanton.synquest.service.SearchService;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Legacy endpoints retain explicit tenant parameters but must not let a caller
 * select a tenant other than the verified JWT tenant.
 */
class LegacySearchTenantRequiredTest {
    private SearchService searchService;
    private SearchController controller;

    @BeforeEach
    void setUp() {
        searchService = mock(SearchService.class);
        controller = new SearchController(searchService);
        TenantContext.set(new SubjectAssertion(
                "alice", 1, List.of(), "tenant-a", Instant.now().plusSeconds(60)));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static SearchRequest request(String tenant) {
        return new SearchRequest(tenant, "q", null, null, null, null,
                null, null, null, null, null);
    }

    @Test
    void searchWithoutExplicitTenantRejects() {
        assertThatThrownBy(() -> controller.search(
                request(null), new MockHttpServletRequest()))
                .isInstanceOf(MissingTenantContextException.class);
    }

    @Test
    void searchMatchingVerifiedTenantIsPreserved() throws Exception {
        SearchRequest request = request("tenant-a");
        when(searchService.search(request)).thenReturn(new SearchResponse(List.of(), null, null));

        ResponseEntity<SearchResponse> response =
                controller.search(request, new MockHttpServletRequest());

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(searchService).search(request);
    }

    @Test
    void searchWithAnotherTenantIsRejectedBeforeService() {
        assertThatThrownBy(() -> controller.search(
                request("tenant-b"), new MockHttpServletRequest()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(403));
        verifyNoInteractions(searchService);
    }

    @Test
    void reindexAndStatsKeepMatchingTenantBehavior() throws Exception {
        when(searchService.stats("tenant-a"))
                .thenReturn(new IndexStats("tenant-a", 1, 1L, "GREEN"));

        assertThat(controller.reindex("tenant-a").getStatusCode().value()).isEqualTo(200);
        assertThat(controller.stats("tenant-a", new MockHttpServletRequest())
                .getStatusCode().value()).isEqualTo(200);
        verify(searchService).reindex("tenant-a");
    }

    @Test
    void reindexAndStatsRejectAnotherTenant() {
        assertThatThrownBy(() -> controller.reindex("tenant-b"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(403));
        assertThatThrownBy(() -> controller.stats(
                "tenant-b", new MockHttpServletRequest()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(403));
        verifyNoInteractions(searchService);
    }
}
