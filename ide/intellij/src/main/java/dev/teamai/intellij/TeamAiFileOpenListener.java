package dev.teamai.intellij;

import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.vfs.VirtualFile;

/** 파일을 열면 그 파일을 누가 작업 중인지 바로 다시 묻는다. */
public final class TeamAiFileOpenListener implements FileEditorManagerListener {

	@Override
	public void fileOpened(FileEditorManager source, VirtualFile file) {
		TeamAiService.of(source.getProject()).fileOpened(file);
	}

}
