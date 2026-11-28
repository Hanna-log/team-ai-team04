package dev.teamai.observability;

import java.net.URI;
import java.util.Locale;

import dev.teamai.common.ApiException;

public record ObservabilitySettings(Mode mode, Provider provider, String dashboardUrl) {

	public enum Mode { OFF, BASIC, EXTERNAL }

	public enum Provider { GRAFANA, DATADOG }

	public ObservabilitySettings {
		if (mode == null) {
			throw ApiException.badRequest("관측 모드를 선택해 주세요.");
		}
		if (mode == Mode.EXTERNAL) {
			validateDashboard(provider, dashboardUrl);
		}
		else if (provider != null || dashboardUrl != null) {
			throw ApiException.badRequest("자체 도구 연결에서만 대시보드 주소를 저장할 수 있습니다.");
		}
	}

	private static void validateDashboard(Provider provider, String url) {
		if (provider == null || url == null || url.length() > 2048) {
			throw invalidDashboard();
		}
		URI uri;
		try {
			uri = URI.create(url);
		}
		catch (IllegalArgumentException e) {
			throw invalidDashboard();
		}
		if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getPort() > 65535
				|| uri.getRawUserInfo() != null
				|| uri.getRawQuery() != null || uri.getRawFragment() != null) {
			throw invalidDashboard();
		}
		String host = uri.getHost().toLowerCase(Locale.ROOT);
		String path = uri.getRawPath();
		boolean supported = switch (provider) {
			case GRAFANA -> path.matches(".*/d/[^/]+(?:/[^/]+)?/?");
			case DATADOG -> host.matches("(?:[a-z0-9-]+\\.)+(?:datadoghq\\.(?:com|eu)|ddog-gov\\.com)")
					&& path.matches("/dashboard/[^/]+(?:/[^/]+)?/?");
		};
		if (!supported) {
			throw invalidDashboard();
		}
	}

	private static ApiException invalidDashboard() {
		return ApiException.badRequest("Grafana 또는 Datadog 대시보드의 HTTPS 주소를 입력해 주세요. 인증 정보, 쿼리와 프래그먼트는 제외해 주세요.");
	}

}
