package dev.teamai.intellij;

import java.awt.Component;
import java.awt.event.MouseEvent;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.openapi.wm.StatusBarWidget;
import com.intellij.openapi.wm.StatusBarWidgetFactory;
import com.intellij.util.Consumer;

/** 아래 상태 표시줄의 "team-ai · 작업 중 N명 · 겹침 M". 누르면 웹 '지금 작업 중'을 연다. 키가 없는 프로젝트에는 나오지 않는다. */
public final class TeamAiStatusWidgetFactory implements StatusBarWidgetFactory {

	public static final String ID = "dev.teamai.status";

	@Override
	public String getId() {
		return ID;
	}

	@Override
	public String getDisplayName() {
		return "team-ai";
	}

	@Override
	public boolean isAvailable(Project project) {
		TeamAiService service = TeamAiService.of(project);
		service.start();
		return service.enabled();
	}

	@Override
	public StatusBarWidget createWidget(Project project) {
		return new Widget(TeamAiService.of(project));
	}

	static final class Widget implements StatusBarWidget, StatusBarWidget.TextPresentation {

		private final TeamAiService service;

		Widget(TeamAiService service) {
			this.service = service;
		}

		@Override
		public String ID() {
			return ID;
		}

		@Override
		public WidgetPresentation getPresentation() {
			return this;
		}

		@Override
		public String getText() {
			return service.statusText();
		}

		@Override
		public float getAlignment() {
			return Component.CENTER_ALIGNMENT;
		}

		@Override
		public String getTooltipText() {
			return "누르면 웹의 '지금 작업 중' 화면을 엽니다";
		}

		@Override
		public Consumer<MouseEvent> getClickConsumer() {
			return e -> {
				String page = service.workingNowPage();
				if (page != null) {
					BrowserUtil.browse(page);
				}
			};
		}

		@Override
		public void install(StatusBar statusBar) {
		}

		@Override
		public void dispose() {
		}

	}

}
