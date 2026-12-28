package com.proff.backend.history;

import com.proff.backend.review.dto.ReviewResponse;
import java.security.Principal;
import java.time.Instant;
import java.util.*;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.*;

@RestController
@RequestMapping("/api/history")
public class HistoryController {

    private final ReviewStore store;
    private final ObjectMapper mapper;

    public HistoryController(ReviewStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    public record Completed(String owner, String language, ReviewResponse response) {}

    public record Row(
        UUID id,
        Instant createdAt,
        String language,
        String repository,
        Integer pullNumber,
        String state,
        String errorCode,
        JsonNode result
    ) {}

    @EventListener
    public void recordManual(Completed review) {
        var entry = new ReviewEntry(review.owner(), review.language(), null, null, null);
        entry.finish("COMPLETE", mapper.writeValueAsString(review.response()));
        store.save(entry);
    }

    public static String owner(Principal user) {
        return user == null ? "local" : user.getName();
    }

    public record Stats(long total, long reviewed, long pullRequests) {}
    public record Results(List<Row> rows, long total, int pages) {}

    @GetMapping("/stats")
    public Stats stats(Principal user) {
        String id = owner(user);
        return new Stats(store.countByOwnerId(id), store.countByOwnerIdAndResultIsNotNull(id),
            store.countByOwnerIdAndRepositoryIsNotNull(id));
    }

    @GetMapping("/search")
    public ResponseEntity<Results> search(Principal user, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "all") String source, @RequestParam(defaultValue = "") String q) {
        if (page < 0 || page > 100000 || q.length() > 100 || !Set.of("all", "manual", "github").contains(source)) {
            return ResponseEntity.badRequest().build();
        }
        var matches = store.search(owner(user), source, q.strip().toLowerCase(Locale.ROOT), PageRequest.of(page, 20));
        return ResponseEntity.ok(new Results(matches.stream().map(this::row).toList(),
            matches.getTotalElements(), matches.getTotalPages()));
    }

    @GetMapping
    public List<Row> history(Principal user, @RequestParam(defaultValue = "0") int page) {
        return store
            .findByOwnerIdOrderByCreatedAtDesc(owner(user), PageRequest.of(Math.clamp(page, 0, 100000), 20))
            .stream()
            .map(this::row)
            .toList();
    }

    private Row row(ReviewEntry e) {
        return new Row(e.id, e.createdAt, e.language, e.repository, e.pullNumber, e.state,
            e.errorCode, e.result == null ? null : mapper.readTree(e.result));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(Principal user, @PathVariable UUID id) {
        return store.removeManual(owner(user), id) == 1
            ? ResponseEntity.noContent().build()
            : ResponseEntity.notFound().build();
    }
}
