package com.simplejavaagent.knowledge;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * @param address where a web page is, otherwise null
 * @param active  whether the agent uses it
 * @param error   why it could not be read, if it failed
 */
record StoredDocument(UUID id, UUID agentId, String name, Source source, String address, boolean active,
        Status status, String error, OffsetDateTime createdAt) {

    enum Source { FILE, WEB_PAGE, TEXT }

    enum Status { WAITING, READY, FAILED }
}
