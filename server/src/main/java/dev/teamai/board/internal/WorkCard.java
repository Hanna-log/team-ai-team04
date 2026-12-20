package dev.teamai.board.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.teamai.board.CardStatus;
import dev.teamai.board.GitHubIssue;

@Entity
@Table(name = "work_card")
public class WorkCard {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(nullable = false)
	private int number;

	@Column(nullable = false)
	private String title;

	@Column
	private String description;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private CardStatus status;

	@Column(name = "assignee_id")
	private UUID assigneeId;

	@Column(name = "due_date")
	private LocalDate dueDate;

	@Column(name = "file_scope", nullable = false)
	private String fileScope;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** 카드를 만든 팀원. 팀 키·GitHub Action으로 만들었거나 옛 카드면 {@code null}(팀 키로만 지운다). */
	@Column(name = "created_by")
	private UUID createdBy;

	/** 가져오기를 취소해 계획판에서 뺀 이슈 카드. 작업이 시작되면 값과 상관없이 다시 보인다. */
	@Column(nullable = false)
	private boolean hidden;

	@Embedded
	private GitHubIssueSnapshot githubIssue;

	public GitHubIssue getGitHubIssue() {
		return githubIssue == null ? null : githubIssue.view();
	}

	public void linkGitHubIssue(GitHubIssue issue) {
		githubIssue = issue == null ? null : new GitHubIssueSnapshot(issue);
		if (issue == null) {
			return;
		}
		// 닫힌 이슈의 카드가 '진행 중'으로 남아 겹침 검사 대상이 되지 않게 하고, 다시 열면 처음부터 시작한다.
		if (!issue.isOpen() && (status == CardStatus.IN_PROGRESS || status == CardStatus.IN_REVIEW)) {
			status = CardStatus.DONE;
		}
		else if (issue.isOpen() && status == CardStatus.DONE) {
			status = CardStatus.TODO;
		}
	}

	/** 화면과 알림에 보이는 제목. GitHub 이슈 카드는 이슈 제목이다. */
	public String shownTitle() {
		return githubIssue == null ? title : githubIssue.view().title();
	}

	/** 화면에 보이는 상태. GitHub 이슈 카드는 이슈가 닫히면 완료다. */
	public CardStatus shownStatus() {
		return githubIssue == null ? status : githubIssue.view().isOpen() ? status : CardStatus.DONE;
	}

	protected WorkCard() {
	}

	public WorkCard(UUID teamId, int number, String title, String description, UUID assigneeId, LocalDate dueDate,
			String fileScope, Instant now) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.number = number;
		this.title = title;
		this.description = description;
		this.status = CardStatus.TODO;
		this.assigneeId = assigneeId;
		this.dueDate = dueDate;
		this.fileScope = fileScope;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void createdBy(UUID memberId) {
		this.createdBy = memberId;
	}

	/** 계획판에서 뺐고 아직 시작하지 않은 카드인지. */
	public boolean isHidden() {
		return hidden && githubIssue != null && shownStatus() == CardStatus.TODO;
	}

	public void setHidden(boolean hidden) {
		this.hidden = hidden;
	}

	public UUID getCreatedBy() {
		return createdBy;
	}

	public void moveTo(CardStatus status, Instant now) {
		this.status = status;
		this.updatedAt = now;
	}

	/** 제목과 설명을 고친다. 설명이 없으면 {@code null}. */
	public void rename(String title, String description, Instant now) {
		this.title = title;
		this.description = description;
		this.updatedAt = now;
	}

	public void assignTo(UUID assigneeId, Instant now) {
		this.assigneeId = assigneeId;
		this.updatedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public int getNumber() {
		return number;
	}

	public String getTitle() {
		return title;
	}

	public String getDescription() {
		return description;
	}

	public CardStatus getStatus() {
		return status;
	}

	public UUID getAssigneeId() {
		return assigneeId;
	}

	public LocalDate getDueDate() {
		return dueDate;
	}

	public String getFileScope() {
		return fileScope;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
