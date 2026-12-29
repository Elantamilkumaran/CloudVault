package com.cloudvault.cost;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReservationReaperJob {

    private static final Logger log = LoggerFactory.getLogger(ReservationReaperJob.class);
    private final CostProtectionService costProtectionService;

    public ReservationReaperJob(CostProtectionService costProtectionService) {
        this.costProtectionService = costProtectionService;
    }

    @Scheduled(fixedDelay = 30000)
    public void reapExpiredReservations() {
        int expired = costProtectionService.expireStaleReservations();
        if (expired > 0) {
            log.info("Expired {} stale budget reservation(s)", expired);
        }
    }
}
