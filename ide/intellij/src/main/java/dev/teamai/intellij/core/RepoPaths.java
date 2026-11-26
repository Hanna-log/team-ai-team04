package dev.teamai.intellij.core;

import java.nio.file.Path;
import java.util.function.Predicate;

/** 파일 경로를 저장소 상대 경로로 바꾼다. 저장소 밖, 무시된(.gitignore) 파일, team-ai 자체 비밀 파일은 뺀다. */
public final class RepoPaths {

	private RepoPaths() {
	}

	/**
	 * @param ignored 절대 경로가 git에서 무시되는지(IDE의 변경 관리자가 답한다)
	 * @return 보낼 상대 경로, 빼야 하면 {@code null}
	 */
	public static String relative(Path repoRoot, Path file, Predicate<Path> ignored) {
		Path root = repoRoot.toAbsolutePath().normalize();
		Path f = file.toAbsolutePath().normalize();
		if (!f.startsWith(root) || f.equals(root)) {
			return null;
		}
		String rel = root.relativize(f).toString().replace('\\', '/');
		if (rel.startsWith(".teamai/") || rel.startsWith(".git/") || rel.equals(".git") || ignored.test(f)) {
			return null;
		}
		return rel;
	}

}
