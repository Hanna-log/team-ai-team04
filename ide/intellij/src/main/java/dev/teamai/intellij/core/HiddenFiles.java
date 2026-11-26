package dev.teamai.intellij.core;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 숨기기를 누른 파일. IDE를 다시 열면(이번 세션이 끝나면) 비워진다. */
public final class HiddenFiles {

	private final Set<String> hidden = ConcurrentHashMap.newKeySet();

	public void hide(String path) {
		hidden.add(path);
	}

	public boolean isHidden(String path) {
		return hidden.contains(path);
	}

}
