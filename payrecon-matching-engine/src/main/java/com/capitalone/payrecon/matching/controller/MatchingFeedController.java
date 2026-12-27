package com.capitalone.payrecon.matching.controller;

import com.capitalone.payrecon.matching.pipeline.ReactiveReconciliationSubscriber;
import com.capitalone.payrecon.matching.pipeline.ReactiveReconciliationSubscriber.FeedItem;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * Reactive WebFlux feed endpoint streaming live reconciliation outcomes to the React 18 Dashboard.
 */
@RestController
@RequestMapping("/api/v1/reconciliation")
@CrossOrigin(origins = {"http://localhost:3000", "http://localhost:5173"})
public class MatchingFeedController {

    private final ReactiveReconciliationSubscriber subscriber;

    public MatchingFeedController(ReactiveReconciliationSubscriber subscriber) {
        this.subscriber = subscriber;
    }

    @GetMapping("/feed")
    public List<FeedItem> getRecentFeed() {
        return subscriber.getRecentFeed();
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<FeedItem> streamLiveFeed() {
        return subscriber.streamLiveFeed();
    }
}
