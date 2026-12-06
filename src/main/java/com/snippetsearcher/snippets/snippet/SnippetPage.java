package com.snippetsearcher.snippets.snippet;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

// Una página del listado, con el formato de PaginatedSnippets de la UI.
public record SnippetPage(
        int page,
        @JsonProperty("page_size") int pageSize,
        long count,
        List<SnippetResponse> snippets) {}
