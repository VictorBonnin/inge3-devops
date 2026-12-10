package com.example.insurance.messaging;

import java.util.List;
import java.util.Map;

/** Operator operations on a consumer's dead letters (runbook, Labs 03 and 07). */
public interface DeadLetterAdmin {

    List<Map<String, Object>> peek(String consumer, int limit);

    int replay(String consumer, int limit);

    String transport();
}
