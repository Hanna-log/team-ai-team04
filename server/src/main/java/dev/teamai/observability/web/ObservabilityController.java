package dev.teamai.observability.web;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import dev.teamai.common.ApiException;
import dev.teamai.observability.MetricBucket;
import dev.teamai.observability.ObservabilityService;
import dev.teamai.observability.ObservabilitySettings;
import dev.teamai.team.AuditLog;
import dev.teamai.team.TeamService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
class ObservabilityController {

	private static final String SETTINGS = "/api/teams/{teamId}/observability";
	private static final JsonMapper JSON = JsonMapper.builder()
			.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
			.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.build();

	private final TeamService teams;
	private final ObservabilityService observability;
	private final AuditLog audit;

	ObservabilityController(TeamService teams, ObservabilityService observability, AuditLog audit) {
		this.teams = teams;
		this.observability = observability;
		this.audit = audit;
	}

	@GetMapping(SETTINGS)
	ResponseEntity<ObservabilityService.View> read(@PathVariable UUID teamId, @RequestHeader(name = HttpHeaders.AUTHORIZATION,
			required = false) String authorization) {
		teams.resolve(authorization).requireTeam(teamId);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(observability.read(teamId));
	}

	@PutMapping(path = SETTINGS, consumes = "application/json")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void configure(@PathVariable UUID teamId, @RequestHeader(name = HttpHeaders.AUTHORIZATION,
			required = false) String authorization, HttpServletRequest request) throws IOException {
		var caller = teams.resolve(authorization).requireTeamKey(teamId);
		observability.requireEnabled();
		ObservabilitySettings settings;
		try {
			settings = JSON.readValue(readBody(request, 16384), ObservabilitySettings.class);
		}
		catch (JacksonException e) {
			if (e.getCause() instanceof ApiException invalidSettings) {
				throw invalidSettings;
			}
			throw ApiException.badRequest("관측 설정의 필드와 값을 확인해 주세요.");
		}
		if (settings == null) {
			throw ApiException.badRequest("관측 설정을 입력해 주세요.");
		}
		observability.configure(teamId, settings);
		audit.record(caller, AuditLog.Action.OBSERVABILITY_CHANGED, "팀 관측", switch (settings.mode()) {
			case OFF -> "끔";
			case BASIC -> "켬(기본 제공)";
			case EXTERNAL -> "켬(자체 도구 연결)";
		});
	}

	@PostMapping(SETTINGS + "/key")
	ResponseEntity<Map<String, String>> issue(@PathVariable UUID teamId, @RequestHeader(name = HttpHeaders.AUTHORIZATION,
			required = false) String authorization) {
		var caller = teams.resolve(authorization).requireTeamKey(teamId);
		String key = observability.issue(teamId);
		audit.record(caller, AuditLog.Action.INGEST_KEY_ISSUED, "수집 전용 키", "발급(옛 키 폐기)");
		return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
				.body(Map.of("key", key));
	}

	@DeleteMapping(SETTINGS + "/key")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void revoke(@PathVariable UUID teamId, @RequestHeader(name = HttpHeaders.AUTHORIZATION,
			required = false) String authorization) {
		var caller = teams.resolve(authorization).requireTeamKey(teamId);
		observability.revoke(teamId);
		audit.record(caller, AuditLog.Action.INGEST_KEY_REVOKED, "수집 전용 키", "폐기");
	}

	@PostMapping(path = "/v1/observability/buckets", consumes = "application/json")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void collect(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
			HttpServletRequest request) throws IOException {
		observability.requireEnabled();
		JsonNode node;
		try {
			node = JSON.readTree(readBody(request, 1024));
		}
		catch (JacksonException e) {
			throw invalidBucket();
		}
		if (node == null || !node.isObject() || node.size() != 4) {
			throw invalidBucket();
		}
		JsonNode start = node.path("startSecond");
		JsonNode counts = node.path("latencyCounts");
		if (!start.isIntegralNumber() || !start.canConvertToLong() || !counts.isArray() || counts.size() != 9) {
			throw invalidBucket();
		}
		int[] latencyCounts = new int[9];
		for (int i = 0; i < latencyCounts.length; i++) {
			latencyCounts[i] = integer(counts.get(i));
		}
		observability.collect(authorization, new MetricBucket(start.longValue(), integer(node.path("requests")),
				integer(node.path("errors")), latencyCounts));
	}

	private static int integer(JsonNode node) {
		if (!node.isIntegralNumber() || !node.canConvertToInt()) {
			throw invalidBucket();
		}
		return node.intValue();
	}

	private static byte[] readBody(HttpServletRequest request, int limit) throws IOException {
		byte[] bytes = request.getInputStream().readNBytes(limit + 1);
		if (bytes.length > limit) {
			throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "요청은 " + limit + "바이트까지 보낼 수 있습니다.");
		}
		return bytes;
	}

	private static ApiException invalidBucket() {
		return ApiException.badRequest("v1 지표 구간의 필드와 정수 값을 확인해 주세요.");
	}

}
