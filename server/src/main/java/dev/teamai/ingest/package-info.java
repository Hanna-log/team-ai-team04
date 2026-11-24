/**
 * 훅 이벤트 수신(POST /v1/events). 저장 후 {@link dev.teamai.ingest.AgentEventRecorded}를 발행한다.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Ingest", allowedDependencies = { "common", "team" })
package dev.teamai.ingest;
