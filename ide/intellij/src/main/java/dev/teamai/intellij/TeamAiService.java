package dev.teamai.intellij;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.projectView.ProjectView;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.EditorNotifications;
import com.intellij.util.concurrency.AppExecutorUtil;

import dev.teamai.intellij.core.Balloons;
import dev.teamai.intellij.core.EditBatcher;
import dev.teamai.intellij.core.HiddenFiles;
import dev.teamai.intellij.core.RepoPaths;
import dev.teamai.intellij.core.TeamAiClient;
import dev.teamai.intellij.core.TeamAiConfig;
import dev.teamai.intellij.core.Texts;
import dev.teamai.intellij.core.TreeBadges;
import dev.teamai.intellij.core.WorkingNow;

/**
 * 프로젝트 하나의 team-ai 상태. 30초마다(그리고 파일을 열 때) working-now를 백그라운드에서 불러오고, 편집을 모아 1분마다 보낸다. 키가
 * 없으면 아무것도 시작하지 않는다.
 */
@Service(Service.Level.PROJECT)
public final class TeamAiService implements Disposable {

	private static final Logger LOG = Logger.getInstance(TeamAiService.class);

	private final Project project;

	private final AtomicBoolean started = new AtomicBoolean();

	private final HiddenFiles hidden = new HiddenFiles();

	private final EditBatcher edits = new EditBatcher();

	private final Map<String, List<WorkingNow.Worker>> lookups = new ConcurrentHashMap<>();

	private volatile TeamAiConfig config;

	private volatile TeamAiClient client;

	private volatile TeamAiClient.Me me;

	private volatile String statusText = Texts.DISCONNECTED;

	static final String NOTIFICATION_GROUP = "team-ai";

	static final String MUTED_KEY = "teamai.balloon.muted";

	private final Balloons balloons = new Balloons();

	private final Set<String> myEdited = ConcurrentHashMap.newKeySet();

	private volatile WorkingNow view;

	private volatile Map<String, TreeBadges.Badge> badges = Map.of();

	private ScheduledFuture<?> poll;

	private ScheduledFuture<?> flush;

	public TeamAiService(Project project) {
		this.project = project;
	}

	public static TeamAiService of(Project project) {
		return project.getService(TeamAiService.class);
	}

	/** 상태 표시줄·띠가 처음 만들어질 때 부른다. 여러 번 불러도 한 번만 시작한다. */
	public void start() {
		if (!started.compareAndSet(false, true) || project.getBasePath() == null) {
			return;
		}
		Optional<TeamAiConfig> loaded = TeamAiConfig.load(Path.of(project.getBasePath()));
		if (loaded.isEmpty()) {
			return;
		}
		config = loaded.get();
		client = new TeamAiClient(config);
		var exec = AppExecutorUtil.getAppScheduledExecutorService();
		poll = exec.scheduleWithFixedDelay(this::refreshQuietly, 0, 30, TimeUnit.SECONDS);
		flush = exec.scheduleWithFixedDelay(this::flushQuietly, 15, 15, TimeUnit.SECONDS);
		EditorFactory.getInstance().getEventMulticaster().addDocumentListener(new DocumentListener() {
			@Override
			public void documentChanged(DocumentEvent event) {
				VirtualFile file = FileDocumentManager.getInstance().getFile(event.getDocument());
				if (file != null && file.isInLocalFileSystem()) {
					String rel = relative(file);
					if (rel != null) {
						edits.edited(rel);
						firstEdit(rel);
					}
				}
			}
		}, this);
	}

	public boolean enabled() {
		return config != null;
	}

	public String statusText() {
		return statusText;
	}

	public String workingNowPage() {
		return config == null ? null : config.workingNowPage();
	}

	/** 연 파일의 띠. 숨긴 파일, 저장소 밖 파일, 아직 못 불러온 파일은 빈 값. */
	public Optional<Texts.Banner> banner(VirtualFile file) {
		if (config == null || me == null) {
			return Optional.empty();
		}
		String rel = relative(file);
		if (rel == null || hidden.isHidden(rel)) {
			return Optional.empty();
		}
		List<WorkingNow.Worker> workers = lookups.get(rel);
		return workers == null ? Optional.empty() : Texts.banner(workers, me.memberId(), Instant.now());
	}

	public void hide(VirtualFile file) {
		String rel = relative(file);
		if (rel != null) {
			hidden.hide(rel);
			EditorNotifications.getInstance(project).updateNotifications(file);
		}
	}

	/** 파일을 열 때 그 파일만 바로 다시 묻는다. */
	public void fileOpened(VirtualFile file) {
		if (client == null) {
			return;
		}
		AppExecutorUtil.getAppExecutorService().execute(() -> {
			String rel = ReadAction.compute(() -> relative(file));
			if (rel != null && ensureMe()) {
				lookupQuietly(rel);
				EditorNotifications.getInstance(project).updateNotifications(file);
			}
		});
	}

	private void refreshQuietly() {
		try {
			if (!ensureMe()) {
				setStatus(Texts.DISCONNECTED);
				return;
			}
			WorkingNow latest = client.workingNow(me.teamId(), null);
			view = latest;
			setStatus(Texts.status(latest));
			updateBadges();
			VirtualFile[] open = ReadAction.compute(() -> project.isDisposed() ? new VirtualFile[0]
					: FileEditorManager.getInstance(project).getSelectedFiles());
			for (VirtualFile f : open) {
				String rel = ReadAction.compute(() -> relative(f));
				if (rel != null) {
					lookupQuietly(rel);
				}
			}
			if (!project.isDisposed()) {
				EditorNotifications.getInstance(project).updateAllNotifications();
			}
		}
		catch (IOException | RuntimeException e) {
			me = null;
			setStatus(Texts.DISCONNECTED);
			LOG.debug("team-ai 서버에 닿지 않음: " + e.getClass().getSimpleName());
		}
	}

	/** 프로젝트 트리 표시. 저장소 밖 파일이나 표시할 사람이 없으면 null. 받아 둔 표만 본다. */
	public TreeBadges.Badge badge(VirtualFile file) {
		if (badges.isEmpty() || project.getBasePath() == null || file.isDirectory() || !file.isInLocalFileSystem()) {
			return null;
		}
		Path base = Path.of(project.getBasePath()).toAbsolutePath().normalize();
		Path p = file.toNioPath().toAbsolutePath().normalize();
		return p.startsWith(base) ? badges.get(base.relativize(p).toString().replace('\\', '/')) : null;
	}

	/** 처음 고친 파일이 다른 팀원 작업과 겹치면 풍선을 한 번 띄운다(EDT, 받아 둔 목록만 본다). */
	private void firstEdit(String rel) {
		boolean newlyEdited = myEdited.add(rel);
		TeamAiClient.Me who = me;
		if (who == null) {
			return;
		}
		if (newlyEdited && badges.containsKey(rel)) {
			AppExecutorUtil.getAppExecutorService().execute(this::updateBadges);
		}
		boolean muted = PropertiesComponent.getInstance(project).getBoolean(MUTED_KEY, false);
		balloons.firstEdit(rel, view, who.memberId(), muted).ifPresent(this::showBalloon);
	}

	private void showBalloon(Balloons.Balloon balloon) {
		Notification n = NotificationGroupManager.getInstance()
			.getNotificationGroup(NOTIFICATION_GROUP)
			.createNotification("team-ai", balloon.text(),
					balloon.planned() ? NotificationType.INFORMATION : NotificationType.WARNING);
		String page = workingNowPage();
		if (page != null) {
			n.addAction(NotificationAction.createSimple("지금 작업 중 보기", () -> BrowserUtil.browse(page)));
		}
		n.addAction(NotificationAction.createSimpleExpiring("이 프로젝트에서 다시 묻지 않기",
				() -> PropertiesComponent.getInstance(project).setValue(MUTED_KEY, true)));
		n.notify(project);
	}

	/** '지금 작업 중' 표가 달라졌을 때만 트리를 다시 그린다. */
	private void updateBadges() {
		TeamAiClient.Me who = me;
		if (who == null) {
			return;
		}
		Map<String, TreeBadges.Badge> next = TreeBadges.of(view, who.memberId(), Set.copyOf(myEdited));
		if (!TreeBadges.changed(badges, next)) {
			return;
		}
		badges = next;
		ApplicationManager.getApplication().invokeLater(() -> {
			if (!project.isDisposed()) {
				ProjectView.getInstance(project).refresh();
			}
		});
	}

	private void lookupQuietly(String rel) {
		try {
			lookups.put(rel, client.workingNow(me.teamId(), rel).lookup());
		}
		catch (IOException | RuntimeException e) {
			LOG.debug("team-ai 파일 조회 실패: " + e.getClass().getSimpleName());
		}
	}

	private boolean ensureMe() {
		if (me != null) {
			return true;
		}
		try {
			me = client.me();
			return true;
		}
		catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private void flushQuietly() {
		edits.drain(Instant.now()).ifPresent(files -> {
			// 보낼 때 한 번 더 무시 파일을 거른다(그 사이 .gitignore가 바뀌었을 수 있음).
			List<String> keep = ReadAction.compute(() -> files.stream().filter(this::stillTracked).toList());
			if (keep.isEmpty()) {
				return;
			}
			try {
				client.sendEditing(keep, Instant.now());
			}
			catch (IOException | RuntimeException e) {
				edits.retry(keep);
			}
		});
	}

	private boolean stillTracked(String rel) {
		VirtualFile f = LocalFileSystem.getInstance().findFileByPath(project.getBasePath() + "/" + rel);
		return f == null || relative(f) != null;
	}

	private String relative(VirtualFile file) {
		if (project.isDisposed() || project.getBasePath() == null) {
			return null;
		}
		ChangeListManager changes = ChangeListManager.getInstance(project);
		return RepoPaths.relative(Path.of(project.getBasePath()), file.toNioPath(), p -> changes.isIgnoredFile(file));
	}

	private void setStatus(String text) {
		statusText = text;
		ApplicationManager.getApplication().invokeLater(() -> {
			if (project.isDisposed()) {
				return;
			}
			var bar = WindowManager.getInstance().getStatusBar(project);
			if (bar != null) {
				bar.updateWidget(TeamAiStatusWidgetFactory.ID);
			}
		});
	}

	@Override
	public void dispose() {
		if (poll != null) {
			poll.cancel(false);
		}
		if (flush != null) {
			flush.cancel(false);
		}
	}

}
