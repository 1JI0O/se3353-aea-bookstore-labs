package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.SemanticSearchResponse;
import org.sjtu.se.bookstore.dto.VectorCollectionStatus;
import org.sjtu.se.bookstore.dto.VectorSyncResponse;
import org.sjtu.se.bookstore.service.SemanticSearchService;
import org.sjtu.se.bookstore.vector.VectorSearchUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping({"/api/v1", "/api"})
public class SemanticSearchController {

    private final SemanticSearchService semanticSearchService;

    public SemanticSearchController(SemanticSearchService semanticSearchService) {
        this.semanticSearchService = semanticSearchService;
    }

    @GetMapping("/books/semantic-search")
    public SemanticSearchResponse semanticSearch(
            @RequestParam("query") String query,
            @RequestParam(value = "topK", required = false) Integer topK,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "minPrice", required = false) BigDecimal minPrice,
            @RequestParam(value = "maxPrice", required = false) BigDecimal maxPrice
    ) {
        return semanticSearchService.search(query, topK, category, minPrice, maxPrice);
    }

    @GetMapping("/books/semantic-search/status")
    public VectorCollectionStatus getVectorStatus() {
        return semanticSearchService.getStatus();
    }

    @PostMapping("/admin/books/vectors/sync")
    public VectorSyncResponse syncBookVectors() {
        return semanticSearchService.syncAllBooks();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(exception.getMessage()));
    }

    @ExceptionHandler(VectorSearchUnavailableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnavailable(VectorSearchUnavailableException exception) {
        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.fail(exception.getMessage()));
    }
}
