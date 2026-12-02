package dev.teamai.common;

import org.springframework.http.HttpStatus;

/** REST 응답 상태 코드를 담은 예외. 모든 모듈이 같은 오류 형식을 쓰도록 공유한다. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;

	/** 화면이 갈래를 나눌 때 쓰는 짧은 이름(예: {@code TEAM_DELETION_SCHEDULED}). 없으면 {@code null}. */
	private final String code;

	public ApiException(HttpStatus status, String message) {
		this(status, message, null);
	}

	public ApiException(HttpStatus status, String message, String code) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

	public static ApiException unauthorized() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "키가 없거나 올바르지 않습니다.");
	}

	public static ApiException forbidden(String message) {
		return new ApiException(HttpStatus.FORBIDDEN, message);
	}

	public static ApiException notFound(String message) {
		return new ApiException(HttpStatus.NOT_FOUND, message);
	}

	public static ApiException badRequest(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, message);
	}

	public static ApiException conflict(String message) {
		return new ApiException(HttpStatus.CONFLICT, message);
	}

}
