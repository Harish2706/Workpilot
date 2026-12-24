package com.labslot.common;

import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Zero-dependency keep-alive endpoint for external uptime monitors (UptimeRobot, cron-job.org).
 * Never touches PostgreSQL, Hibernate, Flyway, disk storage, or workspace headers.
 */
@RestController
public class PingController {

    private static final Map<String, String> OK_BODY = Map.of("status", "ok");

    @RequestMapping(value = "/api/ping", method = {RequestMethod.GET, RequestMethod.HEAD})
    public ResponseEntity<Map<String, String>> ping() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(OK_BODY);
    }
}
