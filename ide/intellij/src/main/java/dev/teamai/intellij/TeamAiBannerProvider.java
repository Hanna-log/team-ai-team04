package dev.teamai.intellij;

import java.util.function.Function;

import javax.swing.JComponent;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.EditorNotificationPanel;
import com.intellij.ui.EditorNotificationProvider;

/** 연 파일을 다른 팀원이 지금 작업 중이면 코드 위에 경고 띠를 띄운다. */
public final class TeamAiBannerProvider implements EditorNotificationProvider, DumbAware {

	@Override
	public Function<? super FileEditor, ? extends JComponent> collectNotificationData(Project project,
			VirtualFile file) {
		TeamAiService service = TeamAiService.of(project);
		service.start();
		return service.banner(file).<Function<? super FileEditor, ? extends JComponent>>map(banner -> editor -> {
			EditorNotificationPanel panel = new EditorNotificationPanel(editor,
					banner.planned() ? EditorNotificationPanel.Status.Info : EditorNotificationPanel.Status.Warning);
			panel.setText(banner.text());
			panel.createActionLabel("지금 작업 중 보기", () -> {
				String page = service.workingNowPage();
				if (page != null) {
					BrowserUtil.browse(page);
				}
			});
			panel.createActionLabel("숨기기", () -> service.hide(file));
			return panel;
		}).orElse(null);
	}

}
