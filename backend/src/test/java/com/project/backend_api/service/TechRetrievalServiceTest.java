package com.project.backend_api.service;

import com.project.backend_api.repository.CommunityPostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TechRetrievalServiceTest {
    private final TechPostSearchService keyword = mock(TechPostSearchService.class);
    private final CommunityPostRepository posts = mock(CommunityPostRepository.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<TechVectorClient> provider = mock(ObjectProvider.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TechRetrievalService service = new TechRetrievalService(keyword, posts, provider, transactions, "keyword");

    @Test
    void keywordKeepsExistingTransactionBoundary() {
        when(keyword.search("403")).thenReturn(List.of());
        assertEquals("keyword", service.evaluate("403", "keyword").effectiveMode());
        verifyNoInteractions(transactions, provider, posts);
    }

    @Test
    void invalidInputDoesNotCallProviders() {
        for (String text : List.of(" ", "x".repeat(4001), "password=example")) {
            assertEquals(HttpStatus.BAD_REQUEST,
                    assertThrows(ResponseStatusException.class, () -> service.evaluate(text, "hybrid")).getStatusCode());
        }
        verifyNoInteractions(keyword, posts, provider);
    }

    @Test
    void unavailableVectorFallsBackOnlyInHybridMode() throws Exception {
        var client = mock(TechVectorClient.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.search(anyString(), anyMap())).thenThrow(new IOException("VECTOR_TIMEOUT"));
        when(keyword.search("403")).thenReturn(List.of());
        var response = service.evaluate("403", "hybrid");
        assertEquals("keyword", response.effectiveMode());
        assertEquals("VECTOR_TIMEOUT", response.fallbackReason());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(ResponseStatusException.class, () -> service.evaluate("403", "vector")).getStatusCode());
    }

    @Test
    void transactionCreationFailureReturnsUnavailable() throws Exception {
        var client = mock(TechVectorClient.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.search(anyString(), anyMap())).thenReturn(List.of());
        when(transactions.getTransaction(any())).thenThrow(new CannotCreateTransactionException("db unavailable"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(ResponseStatusException.class, () -> service.evaluate("403", "hybrid")).getStatusCode());
    }
}
