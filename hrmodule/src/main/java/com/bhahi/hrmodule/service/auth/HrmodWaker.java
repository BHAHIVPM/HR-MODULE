package com.bhahi.hrmodule.service.auth;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Wakes the hrmod mail service (a separate free Render service that sleeps when idle).
 * Fire-and-forget: it never delays or fails the caller, and it fires at most once per interval.
 */
@Slf4j
@Component
public class HrmodWaker {

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final AtomicLong lastWake = new AtomicLong(0);

    @Value("${hrmod.wake-url:}")
    private String wakeUrl;

    @Value("${hrmod.wake-min-interval-seconds:240}")
    private long minIntervalSeconds;

    public void wake() {
        if (wakeUrl == null || wakeUrl.isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        long previous = lastWake.get();
        if (now - previous < minIntervalSeconds * 1000L || !lastWake.compareAndSet(previous, now)) {
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(wakeUrl))
                    .timeout(Duration.ofSeconds(100)) // a cold start on Render takes about a minute
                    .GET()
                    .build();
            client.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((response, error) -> {
                        if (error != null) {
                            lastWake.set(0); // let the next call try again
                            log.warn("Could not wake hrmod: {}", error.toString());
                        }
                    });
        } catch (Exception e) {
            lastWake.set(0);
            log.warn("Could not wake hrmod: {}", e.toString());
        }
    }
}