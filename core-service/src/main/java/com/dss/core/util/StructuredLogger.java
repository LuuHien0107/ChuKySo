package com.dss.core.util;

import org.slf4j.Logger;
import org.slf4j.MDC;

public final class StructuredLogger {

    private StructuredLogger() {
    }

    public static void log(Logger logger, String level, String traceId, String userId,
                           String action, String message, Long durationMs) {
        try {
            if (traceId != null) MDC.put("traceId", traceId);
            if (userId != null) MDC.put("userId", userId);
            if (action != null) MDC.put("action", action);
            if (durationMs != null) MDC.put("durationMs", String.valueOf(durationMs));

            switch (level) {
                case "WARN" -> logger.warn(message);
                case "ERROR" -> logger.error(message);
                default -> logger.info(message);
            }
        } finally {
            MDC.remove("traceId");
            MDC.remove("userId");
            MDC.remove("action");
            MDC.remove("durationMs");
        }
    }
}
