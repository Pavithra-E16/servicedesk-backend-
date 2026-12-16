package com.sconex.ticketmanagement.ticket.workflow;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class AutoCloseScheduler {

    private final AutoCloseService service;

    @Scheduled(fixedRateString = "${app.scheduler.auto-close-interval-ms:60000}")
    public void run() {
        service.closeDueTickets();
    }
}
