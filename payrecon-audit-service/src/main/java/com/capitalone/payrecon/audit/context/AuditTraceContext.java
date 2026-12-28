package com.capitalone.payrecon.audit.context;

/**
 * Immutable request/event audit context propagated across Virtual Threads using
 * Java 25 Scoped Values (JEP 506) instead of mutable ThreadLocal variables.
 */
public record AuditTraceContext(
    String traceId,
    String merchantId,
    String sourceTopic,
    String actorId
) {
    public static final ScopedValue<AuditTraceContext> CURRENT = ScopedValue.newInstance();
}
