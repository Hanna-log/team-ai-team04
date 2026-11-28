package dev.teamai.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecretMaskerTest {

	@Test
	void masksObservabilityCollectionKey() {
		assertThat(SecretMasker.mask("수집 키 tai_o_" + "a".repeat(48))).isEqualTo("수집 키 [REDACTED]");
	}

	@Test
	void masksKnownSecretsAndKeyValuePatterns() {
		String raw = """
				password=mySecret123 api_key: "sk-ant-abc1234567890123456789"
				POSTGRES_PASSWORD=pg_secret_val -Dpassword=jvm_secret_val OPENAI_API_KEY=short_key_val
				Authorization: Bearer super_secret_bearer_token_999
				ghp_1234567890abcdefghij1234567890abcd
				AKIAIOSFODNN7EXAMPLE
				tai_m_AbCdEfGhIjKlMnOpQrStUvWxYz123456
				eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ1c2VyMSJ9.signaturepart12345
				raw_token=a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6
				""";

		String masked = SecretMasker.mask(raw);

		assertThat(masked).doesNotContain("mySecret123", "pg_secret_val", "jvm_secret_val", "short_key_val",
				"sk-ant-abc1234567890123456789", "super_secret_bearer_token_999",
				"ghp_1234567890abcdefghij1234567890abcd", "AKIAIOSFODNN7EXAMPLE",
				"tai_m_AbCdEfGhIjKlMnOpQrStUvWxYz123456", "eyJhbGciOiJIUzI1NiJ9",
				"a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6");
		assertThat(masked).contains("password=[REDACTED]", "POSTGRES_PASSWORD=[REDACTED]", "-Dpassword=[REDACTED]",
				"Bearer [REDACTED]");
	}

	@Test
	void masksStandaloneLongAlphanumericTokensAndPemKeys() {
		String standalone = "token value is aB3dE5fG7hI9jK1lM3nO5pQ7rS9tU1vW2xY4 done";
		assertThat(SecretMasker.mask(standalone)).isEqualTo("token value is [REDACTED] done");

		String pem = "-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBgkqhkiG9w0BAQE\n-----END PRIVATE KEY-----";
		assertThat(SecretMasker.mask(pem)).isEqualTo("[REDACTED]");
	}

	@Test
	void preservesNormalPathsClassNamesAndUuids() {
		String path = "server/src/test/java/dev/teamai/SessionTestRunRepositoryIntegrationTest.java";
		String uuid = "session af9f50b6-f042-4773-b3e2-c3a4814765ce 완료";

		assertThat(SecretMasker.mask(path)).isEqualTo(path);
		assertThat(SecretMasker.mask(uuid)).isEqualTo(uuid);
	}

	@Test
	void maskAndTruncateNeverExceedsMaxLength() {
		String longInput = "a".repeat(1_200);
		String truncated = SecretMasker.maskAndTruncate(longInput, 1_000);

		assertThat(truncated).hasSize(1_000);
		assertThat(truncated).endsWith("…");
		assertThat(SecretMasker.maskAndTruncate("short", 10)).isEqualTo("short");
		assertThat(SecretMasker.maskAndTruncate(null, 10)).isNull();
	}

}
