package com.proff.backend.review;

import java.security.Principal;
import com.proff.backend.history.HistoryController;
import org.springframework.context.ApplicationEventPublisher;
import com.proff.backend.review.dto.ReviewRequest;
import com.proff.backend.review.dto.ReviewResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reviews")
public class ReviewController {
    private final ReviewService reviewService;

    private final ApplicationEventPublisher events;

    public ReviewController(ReviewService reviewService, ApplicationEventPublisher events) {
        this.events = events;
        this.reviewService = reviewService;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ReviewResponse review(@Valid @RequestBody ReviewRequest request, Principal principal) {
        var response = reviewService.review(request);
        events.publishEvent(new HistoryController.Completed(HistoryController.owner(principal), request.language(), response));
        return response;
    }
}
