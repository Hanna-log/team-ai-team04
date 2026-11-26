package dev.teamai.intellij;

import com.intellij.ide.projectView.PresentationData;
import com.intellij.ide.projectView.ProjectViewNode;
import com.intellij.ide.projectView.ProjectViewNodeDecorator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleTextAttributes;

import dev.teamai.intellij.core.TreeBadges;

/** 프로젝트 트리의 파일 이름 옆에 지금 작업 중인 사람을 붙인다. 받아 둔 표만 읽어 가볍다. */
public final class TeamAiTreeDecorator implements ProjectViewNodeDecorator {

	private static final SimpleTextAttributes WARNING = new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN,
			new JBColor(0xC7651A, 0xE89A4F));

	@Override
	public void decorate(ProjectViewNode<?> node, PresentationData data) {
		Project project = node.getProject();
		VirtualFile file = node.getVirtualFile();
		if (project == null || project.isDisposed() || file == null) {
			return;
		}
		TreeBadges.Badge badge = TeamAiService.of(project).badge(file);
		if (badge == null) {
			return;
		}
		if (data.getColoredText().isEmpty()) {
			data.addText(data.getPresentableText(), SimpleTextAttributes.REGULAR_ATTRIBUTES);
		}
		data.addText("  " + badge.text(), badge.mine() ? WARNING : SimpleTextAttributes.GRAYED_ATTRIBUTES);
	}

}
