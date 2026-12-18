package com.aiengineering.resilience;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Caches answers to save money and latency.
 *
 * <ul>
 *   <li><b>What</b>: exact-match cache keyed by tenant + normalized question.</li>
 *   <li><b>Why</b>: repeated FAQs shouldn't pay for a new LLM call each time.</li>
 *   <li><b>When</b>: deterministic, non-personalised, non-time-sensitive answers.</li>
 *   <li><b>Where</b>: Caffeine in-process (set spring.cache.type=caffeine); Redis when shared across instances.</li>
 *   <li><b>Who</b>: the tenant is part of the key so tenants never see each other's answers.</li>
 *   <li><b>Which</b>: set TTLs; invalidate when documents or prompt versions change. Semantic caching = learner stretch goal.</li>
 *   <li><b>How</b>: {@code @Cacheable} on a method; the proxy only works when called from ANOTHER bean.</li>
 * </ul>
 */
@Service
public class ResponseCacheService {
    private static final Logger log = LoggerFactory.getLogger(ResponseCacheService.class);


    private final ResilientChatService chat;

    public ResponseCacheService(ResilientChatService chat) {
        this.chat = chat;
    }

    @Cacheable(cacheNames = "answers", key = "#tenantId + '|' + #question.trim().toLowerCase()")
    public String cachedAnswer(String tenantId, String question) {
        log.debug("cache MISS for tenant={} -> calling the LLM (a HIT would skip this method entirely)", tenantId);
        return chat.ask(question);
    }
}
